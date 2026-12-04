param([string]$Adb = 'adb', [switch]$PrepareOnly)

$ErrorActionPreference = 'Stop'
$cache = Join-Path (Split-Path -Parent $PSScriptRoot) '.gradle/hey-echo-pack'
$source = 'https://github.com/dscripka/openWakeWord/releases/download/v0.5.1'
$englishSource = 'https://huggingface.co/onnx-community/moonshine-tiny-ONNX/resolve/a6da1241cd305dcd64eab1edbd615f2bb9aabb95'
$app = 'com.example.myassistant'
$destination = 'files/wake-word'
$files = @{
    'melspectrogram.onnx' = 'BA2B0E0F8B7B875369A2C89CB13360FF53BAC436F2895CCED9F479FA65EB176F'
    'embedding_model.onnx' = '70D164290C1D095D1D4EE149BC5E00543250A7316B59F31D056CFF7BD3075C1F'
}
$englishFiles = @{
    'encoder_model_int8.onnx' = '2981B85CFD6A4647EC37FE139E268CBC2C8A24102BF1FBB70DEDEB7964995BE8'
    'decoder_model_int8.onnx' = '2E7DB65F157A0C1B7A2CA2E9BF682766DE9304664DF8E74605838EA75751AFFA'
    'tokenizer.json' = '7B913404BDD039AF4756783218AF4440BC07FB7D6D8258D677E34F95B3EC416F'
}

function Invoke-WakeAdb {
    & $Adb -d @args
    if ($LASTEXITCODE -ne 0) { throw 'ADB failed. Connect the phone and install the debug APK first.' }
}

function Get-WakePackFile([string]$url, [string]$path, [string]$hash) {
    if ((Test-Path -LiteralPath $path) -and (Get-FileHash -LiteralPath $path).Hash -eq $hash) { return }
    & curl.exe --fail --silent --show-error --location --retry 2 --max-time 120 --output "$path.part" $url
    if ($LASTEXITCODE -ne 0) { throw "Could not download $file" }
    if ((Get-FileHash -LiteralPath "$path.part").Hash -ne $hash) { throw "Checksum mismatch for $file" }
    Move-Item -LiteralPath "$path.part" -Destination $path -Force
}

New-Item -ItemType Directory -Path (Join-Path $cache 'command-en') -Force | Out-Null
foreach ($file in $files.Keys) {
    Get-WakePackFile "$source/$file" (Join-Path $cache $file) $files[$file]
}
foreach ($file in $englishFiles.Keys) {
    $remote = if ($file.EndsWith('.onnx')) { "onnx/$file" } else { $file }
    Get-WakePackFile "$englishSource/$remote" (Join-Path $cache "command-en/$file") $englishFiles[$file]
}

Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Media.SpeechSynthesis.SpeechSynthesizer,Windows.Media.SpeechSynthesis,ContentType=WindowsRuntime]
$streamType = [Windows.Media.SpeechSynthesis.SpeechSynthesisStream,Windows.Media.SpeechSynthesis,ContentType=WindowsRuntime]
$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.IsGenericMethodDefinition -and $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
} | Select-Object -First 1
$asTask = $asTask.MakeGenericMethod($streamType)
$voices = @([Windows.Media.SpeechSynthesis.SpeechSynthesizer]::AllVoices | Where-Object Language -Like 'en-*')
if ($voices.Count -eq 0) { throw 'Install an English Windows text-to-speech voice and try again.' }

$examples = [ordered]@{
    'wake' = @('Hey Echo', 'Hey! Echo', 'Hey, Echo')
    'near-miss' = @(
        'Hey!', 'Echo', 'Hey there', 'Hey Gecko', 'Hey Nico', 'Hey I go', 'Here we go',
        'Hey Rico', 'Hey Nova', 'Okay Echo', 'I heard an echo',
        'Hey Echo can you help me', 'Please say Hey Echo again'
    )
}
$synth = [Windows.Media.SpeechSynthesis.SpeechSynthesizer]::new()
try {
    foreach ($label in $examples.Keys) {
        $folder = Join-Path $cache $label
        New-Item -ItemType Directory -Path $folder -Force | Out-Null
        foreach ($voice in $voices) {
            $synth.Voice = $voice
            $voiceName = $voice.Id -replace '[^a-zA-Z0-9_-]', '_'
            for ($i = 0; $i -lt $examples[$label].Count; $i++) {
                $path = Join-Path $folder "$voiceName-$i.wav"
                if (Test-Path -LiteralPath $path) { continue }
                $task = $asTask.Invoke($null, @($synth.SynthesizeTextToStreamAsync($examples[$label][$i])))
                $stream = $task.GetAwaiter().GetResult()
                $inputStream = [System.IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($stream)
                $outputStream = [IO.File]::Create("$path.part")
                try { $inputStream.CopyTo($outputStream) } finally {
                    $outputStream.Dispose()
                    $inputStream.Dispose()
                    $stream.Dispose()
                }
                Move-Item -LiteralPath "$path.part" -Destination $path -Force
            }
        }
    }
} finally {
    $synth.Dispose()
}
if ($PrepareOnly) { return }

$archive = Join-Path $cache 'hey-echo.tar'
& tar.exe -cf $archive -C $cache 'melspectrogram.onnx' 'embedding_model.onnx' 'wake' 'near-miss' 'command-en'
if ($LASTEXITCODE -ne 0) { throw 'Could not package the model and pronunciation examples.' }
$temporary = "/data/local/tmp/myassistant-wake-$([Guid]::NewGuid().ToString('N')).tar"
try {
    Invoke-WakeAdb push $archive $temporary | Out-Null
    Invoke-WakeAdb shell run-as $app mkdir -p $destination
    Invoke-WakeAdb shell run-as $app tar -xf $temporary -C $destination
    foreach ($file in $files.Keys) {
        $deviceHash = (Invoke-WakeAdb shell run-as $app sha256sum "$destination/$file") -split ' '
        if ($deviceHash[0] -ne $files[$file]) { throw "Phone checksum mismatch for $file" }
    }
    foreach ($file in $englishFiles.Keys) {
        $deviceHash = (Invoke-WakeAdb shell run-as $app sha256sum "$destination/command-en/$file") -split ' '
        if ($deviceHash[0] -ne $englishFiles[$file]) { throw "Phone checksum mismatch for $file" }
    }
} finally {
    & $Adb -d shell rm -f $temporary | Out-Null
}
Write-Output "Installed the offline Hey Echo pack using $($voices.Count) English voices."
