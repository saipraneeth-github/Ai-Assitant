param(
    [ValidateSet('te', 'or')]
    [string[]]$Language = @('te', 'or'),
    [string]$Adb = 'adb',
    [switch]$Cached,
    [switch]$DownloadOnly,
    [switch]$Preview
)

$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$app = if ($Preview) { 'com.example.myassistant.englishqa' } else { 'com.example.myassistant' }
$wheelSource = 'https://files.pythonhosted.org/packages/6a/60/2fa469a2ee674c35ab48821a1039762ae7b9d0b88188ac1012e779477f76/onnx_asr-0.12.0-py3-none-any.whl'
$packs = @{
    te = @{
        Name = 'Telugu'
        Revision = 'd952dec2a1d256a1569cdfc9a9615cba05a1a2e3'
        Vocabulary = 'DC0B7BBB9ECA8D3C8AEBF1EB86E3144C90D692B4008CF5A32D46437B942B23AC'
        Model = 'D615ACECBFCFFCA3FA04ED8BC62284BA30CF48F90F537D4D0040B1B0E75F0B1C'
    }
    or = @{
        Name = 'Odia'
        Revision = 'd22557deb8610706dcd841b10ff5edeab9ec4b64'
        Vocabulary = '5D0DD452E34581C34F5636ED1860C2EF086988BC837570E0805045101CEF9130'
        Model = '175D16B83013D0426883BEEB5783808F9B08FA3117827606CAC417EC14C0223F'
    }
}

function Test-PackFile([string]$Path, [string]$Checksum) {
    (Test-Path -LiteralPath $Path -PathType Leaf) -and (Get-FileHash -LiteralPath $Path).Hash -eq $Checksum
}

function Receive-PackFile([string]$Origin, [string]$Path, [string]$Checksum) {
    & curl.exe --fail --silent --show-error --location --retry 2 --max-time 300 --output "$Path.part" $Origin
    if ($LASTEXITCODE -ne 0) { throw "Could not download $Origin" }
    if (!(Test-PackFile "$Path.part" $Checksum)) { throw "Checksum mismatch for $Origin" }
    Move-Item -LiteralPath "$Path.part" -Destination $Path -Force
}

function Invoke-PackAdb {
    $output = & $Adb -d @args
    if ($LASTEXITCODE -ne 0) { throw 'ADB failed. Connect and unlock the phone and install the debug APK first.' }
    $output
}

function Receive-Frontend([string]$Path, [string]$Checksum) {
    $wheel = Join-Path $project '.gradle/telugu-recognition/onnx-asr.whl'
    $wheelHash = '5E7CECA454609819EA7833F61E2302E0C8F6ECE4F8A78B66C5DABA53CB51DE4A'
    if (!(Test-PackFile $wheel $wheelHash)) {
        New-Item -ItemType Directory -Path (Split-Path -Parent $wheel) -Force | Out-Null
        Receive-PackFile $wheelSource $wheel $wheelHash
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($wheel)
    try {
        $entry = $zip.GetEntry('onnx_asr/preprocessors/data/nemo80.onnx')
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, "$Path.part", $true)
    } finally {
        $zip.Dispose()
    }
    if (!(Test-PackFile "$Path.part" $Checksum)) { throw 'Checksum mismatch for the audio frontend' }
    Move-Item -LiteralPath "$Path.part" -Destination $Path -Force
}

foreach ($code in $Language) {
    $pack = $packs[$code]
    $cache = Join-Path $project ".gradle/$($pack.Name.ToLowerInvariant())-recognition"
    $destination = "files/recognition/$code"
    $modelSource = "https://huggingface.co/OpenVoiceOS/ai4bharat-indicconformer-$code-onnx/resolve/$($pack.Revision)"
    $checksums = [ordered]@{
        'vocab.txt' = $pack.Vocabulary
        'nemo80.onnx' = '7AB6B0D1F57832E56F59AA7CAB4289DE50DF7F8D5296CDFD281D9C9B7B8D73E0'
        'model.int8.onnx' = $pack.Model
    }
    New-Item -ItemType Directory -Path $cache -Force | Out-Null
    foreach ($file in $checksums.Keys) {
        $path = Join-Path $cache $file
        if (Test-PackFile $path $checksums[$file]) { continue }
        if ($Cached) { throw "Missing or corrupt cached file: $code/$file" }
        if ($file -eq 'nemo80.onnx') {
            Receive-Frontend $path $checksums[$file]
        } else {
            Receive-PackFile "$modelSource/$file" $path $checksums[$file]
        }
    }
    Write-Output "Verified the $($pack.Name) offline recognition pack."
    if ($DownloadOnly) { continue }

    Invoke-PackAdb shell run-as $app mkdir -p $destination | Out-Null
    foreach ($file in $checksums.Keys) {
        & $Adb -d shell run-as $app test -s "$destination/$file"
        if ($LASTEXITCODE -eq 0) {
            $existing = (Invoke-PackAdb shell run-as $app sha256sum "$destination/$file") -split ' '
            if ($existing[0] -eq $checksums[$file]) { continue }
        }
        $temporary = "/data/local/tmp/myassistant-recognition-$([Guid]::NewGuid().ToString('N'))"
        try {
            Invoke-PackAdb push (Join-Path $cache $file) $temporary | Out-Null
            Invoke-PackAdb shell run-as $app cp $temporary "$destination/$file.part" | Out-Null
            $deviceHash = (Invoke-PackAdb shell run-as $app sha256sum "$destination/$file.part") -split ' '
            if ($deviceHash[0] -ne $checksums[$file]) { throw "Phone checksum mismatch for $code/$file" }
            Invoke-PackAdb shell run-as $app mv "$destination/$file.part" "$destination/$file" | Out-Null
        } finally {
            & $Adb -d shell rm -f $temporary | Out-Null
        }
    }
    Write-Output "Installed $($pack.Name) offline microphone recognition into $app."
}
