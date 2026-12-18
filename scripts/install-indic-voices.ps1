param(
    [ValidateSet('or', 'bn', 'hi', 'te', 'ta', 'kn', 'en', 'ml')]
    [string[]]$Language = @('or'),
    [string]$Adb = 'adb',
    [switch]$Cached,
    [switch]$DownloadOnly,
    [switch]$Preview
)

$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$cache = Join-Path $project '.gradle/indic-voice-packs'
$app = if ($Preview) { 'com.example.myassistant.englishqa' } else { 'com.example.myassistant' }
$models = @{
    or = @('odia', '3e5000e9af5e76f508a7f79b4e965343cab1fe7e')
    bn = @('bengali', '0a0f0eebe61646138f5968248c2680219d589db8')
    hi = @('hindi', 'ccd6b151e33eddc3a2d0afc6bdf582d63a83b0b7')
    te = @('telugu', 'fa3137cc55e4be4bb318a59c1528696bc17db045')
    ta = @('tamil', '39997481d9297ea3fb0ae2d417fe6b91f17cf1d7')
    kn = @('kannada', 'c9081b69626e8803236e55bae2012563684944f5')
    en = @('english', 'bc79a9779ec01a1679e9245cf59296a4630dfcdd')
    ml = @('malayalam', '9069008871542a03f7a737da99f4bc91af5f76bb')
}
$graphs = @('text_encoder', 'flow_decoder', 'vocoder')
$verifiedVocoders = @{}

function Get-VoiceFile([string]$origin, [string]$target) {
    & curl.exe --fail --silent --show-error --location --retry 2 --max-time 300 --output "$target.part" $origin
    if ($LASTEXITCODE -ne 0) { throw "Download failed for $origin" }
    Move-Item -LiteralPath "$target.part" -Destination $target -Force
}

function Invoke-VoiceAdb {
    for ($attempt = 0; $attempt -lt 3; $attempt++) {
        $output = & $Adb -d @args
        if ($LASTEXITCODE -eq 0) { return $output }
        Start-Sleep -Milliseconds 800
    }
    throw 'ADB command failed. Check the USB connection and confirm the debug app is installed.'
}

function Test-VoiceFile([string]$path, [string]$sha) {
    & $Adb -d shell run-as $app test -s $path
    if ($LASTEXITCODE -ne 0) { return $false }
    $deviceHash = (Invoke-VoiceAdb shell run-as $app sha256sum $path) -split ' '
    return $deviceHash[0] -eq $sha
}

function Install-VoiceFile([string]$source, [string]$target, [string]$sha, [string]$deviceCopy = '') {
    $id = [Guid]::NewGuid().ToString('N')
    $temporary = "/data/local/tmp/myassistant-voice-$id"
    $staged = "$target.$id.part"
    try {
        if ($deviceCopy) {
            Invoke-VoiceAdb shell run-as $app cp $deviceCopy $staged | Out-Null
        } else {
            Invoke-VoiceAdb push $source $temporary | Out-Null
            Invoke-VoiceAdb shell run-as $app cp $temporary $staged | Out-Null
        }
        if (!(Test-VoiceFile $staged $sha)) { throw "Device checksum mismatch for $target" }
        Invoke-VoiceAdb shell run-as $app mv $staged $target | Out-Null
    } finally {
        & $Adb -d shell rm -f $temporary | Out-Null
        & $Adb -d shell run-as $app rm -f $staged | Out-Null
    }
}

function Install-SharedVocoder([string]$source, [string]$target, [string]$sha) {
    $shared = "files/voices/shared/$sha.onnx"
    if (!$verifiedVocoders[$sha]) {
        Invoke-VoiceAdb shell run-as $app mkdir -p 'files/voices/shared' | Out-Null
        if (!(Test-VoiceFile $shared $sha)) {
            $deviceCopy = if (Test-VoiceFile $target $sha) { $target } else { '' }
            Install-VoiceFile $source $shared $sha $deviceCopy
        }
        $verifiedVocoders[$sha] = $true
    }
    $link = "../../shared/$sha.onnx"
    $currentLink = & $Adb -d shell run-as $app readlink $target
    if ($LASTEXITCODE -eq 0 -and $currentLink -eq $link) { return }
    $staged = "$target.$([Guid]::NewGuid().ToString('N')).part"
    try {
        & $Adb -d shell run-as $app ln -s $link $staged
        if ($LASTEXITCODE -eq 0 -and (Test-VoiceFile $staged $sha)) {
            Invoke-VoiceAdb shell run-as $app mv $staged $target | Out-Null
        } elseif (!(Test-VoiceFile $target $sha)) {
            Install-VoiceFile $source $target $sha
        }
    } finally {
        & $Adb -d shell run-as $app rm -f $staged | Out-Null
    }
}

foreach ($code in $Language) {
    $name, $revision = $models[$code]
    $origin = "https://huggingface.co/sulabhkatiyar/indic-tiny-tts-$name/resolve/$revision"
    $folder = Join-Path $cache $code
    New-Item -ItemType Directory -Path (Join-Path $folder 'onnx') -Force | Out-Null
    foreach ($relative in @('config.json', 'LICENSE.md', 'onnx/onnx_manifest.json')) {
        $target = Join-Path $folder $relative
        if (!$Cached) { Get-VoiceFile "$origin/$relative" $target }
    }
    $manifest = Get-Content -LiteralPath (Join-Path $folder 'onnx/onnx_manifest.json') -Raw | ConvertFrom-Json
    foreach ($graph in $graphs) {
        $relative = "onnx/$graph.onnx"
        $target = Join-Path $folder $relative
        $sha = $manifest.graphs.$graph.sha256
        if (!(Test-Path -LiteralPath $target) -or (Get-FileHash -LiteralPath $target).Hash -ne $sha) {
            if ($Cached) { throw "The cached voice file is missing or corrupt for $code/$graph" }
            $shared = Join-Path $cache "or/$relative"
            if ($graph -eq 'vocoder' -and $code -ne 'or' -and (Test-Path -LiteralPath $shared) -and
                (Get-FileHash -LiteralPath $shared).Hash -eq $sha) {
                Copy-Item -LiteralPath $shared -Destination $target
            } else {
                Get-VoiceFile "$origin/$relative" $target
            }
        }
        if ((Get-FileHash -LiteralPath $target).Hash -ne $sha) { throw "Checksum mismatch for $code/$graph" }
    }
    Write-Output "Verified $name pack"
    if ($DownloadOnly) { continue }

    $destination = "files/voices/$code"
    Invoke-VoiceAdb shell run-as $app mkdir -p "$destination/onnx" | Out-Null
    foreach ($relative in @('onnx/text_encoder.onnx', 'onnx/flow_decoder.onnx', 'onnx/vocoder.onnx', 'LICENSE.md', 'config.json')) {
        $target = "$destination/$relative"
        $source = Join-Path $folder $relative
        $sha = (Get-FileHash -LiteralPath $source).Hash
        if ($relative -eq 'onnx/vocoder.onnx') {
            Install-SharedVocoder $source $target $sha
        } elseif (!(Test-VoiceFile $target $sha)) {
            Install-VoiceFile $source $target $sha
        }
    }
    Write-Output "Installed $name into $app"
}
