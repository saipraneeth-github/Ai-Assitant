#Requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$SpecPath,
    [Parameter(Mandatory)][string]$OutputDirectory,
    [string]$WavePath,
    [string]$Adb = 'C:\Program Files\platform-tools\adb.exe',
    [switch]$TrialFirst,
    [ValidateSet('models','agc_on','agc_off')][string]$GainMode = 'models',
    [ValidateSet('fp32_encoder','parakeet','shruti_te','whisper_base','whisper_gain_pair')][string]$Comparison = 'fp32_encoder',
    [ValidateSet('primary','pre_boost','whole')][string]$WhisperInput = 'primary',
    [switch]$PairedIndic,
    [switch]$NaturalSpeech,
    [switch]$ExpectSilence,
    [switch]$PrepareOnly
)
$ErrorActionPreference = 'Stop'
if (($NaturalSpeech -or $ExpectSilence) -and !$PairedIndic) { throw 'Use -PairedIndic for natural speech or silence.' }
if ($PairedIndic -and ($GainMode -ne 'models' -or $Comparison -ne 'fp32_encoder')) { throw 'Run each comparison separately.' }
if (($NaturalSpeech -or $ExpectSilence) -and $WavePath) { throw 'This mode must not play a waveform.' }
$listenOnly = $NaturalSpeech -or $ExpectSilence
$spec = Get-Content -LiteralPath $SpecPath -Raw | ConvertFrom-Json
if ([string]::IsNullOrWhiteSpace($spec.reference) -or !$spec.fields) {
    throw 'Provide a synthetic reference and a fields object: field name -> acceptable phrase strings.'
}
New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$out = (Resolve-Path -LiteralPath $OutputDirectory).Path
$id = 'mic-' + [guid]::NewGuid().ToString('N')
$specLocal = Join-Path $out "$id.json"
$pcmLocal = Join-Path $out "$id.pcm"
if ($listenOnly) {
    $frames = 320
    Copy-Item -LiteralPath $SpecPath -Destination $specLocal
    Write-Host "Prepared ${id}: no speaker playback."
} else {
if (!$WavePath) {
    Add-Type -AssemblyName System.Speech
    $synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
    try {
        $format = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo -ArgumentList 16000, ([System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen), ([System.Speech.AudioFormat.AudioChannel]::Mono)
        $WavePath = Join-Path $out "$id.wav"
        $synth.SetOutputToWaveFile($WavePath, $format)
        $synth.Speak($spec.reference)
    } finally { $synth.Dispose() }
}
$WavePath = (Resolve-Path -LiteralPath $WavePath).Path

# Use the exact same locally generated waveform for the direct model input and the speaker.
$bytes = [IO.File]::ReadAllBytes($WavePath)
$ascii = [Text.Encoding]::ASCII
if ($bytes.Length -lt 44 -or $ascii.GetString($bytes, 0, 4) -ne 'RIFF' -or $ascii.GetString($bytes, 8, 4) -ne 'WAVE') { throw 'Expected a PCM WAV.' }
$valid = $false
$pcm = $null
for ($off = 12; $off + 8 -le $bytes.Length;) {
    $chunk = $ascii.GetString($bytes, $off, 4)
    $length = [BitConverter]::ToUInt32($bytes, $off + 4)
    $start = $off + 8
    if ($start + $length -gt $bytes.Length) { throw 'Invalid WAV chunk.' }
    if ($chunk -eq 'fmt ') {
        $valid = $length -ge 16 -and [BitConverter]::ToUInt16($bytes, $start) -eq 1 -and
            [BitConverter]::ToUInt16($bytes, $start + 2) -eq 1 -and
            [BitConverter]::ToUInt32($bytes, $start + 4) -eq 16000 -and
            [BitConverter]::ToUInt16($bytes, $start + 14) -eq 16
    }
    if ($chunk -eq 'data') {
        if (!$valid -or $length % 2 -ne 0 -or $length -lt 3200 -or $length -gt 256000) {
            throw 'Expected 0.1–8 seconds of 16 kHz, mono, signed-int16 PCM.'
        }
        $pcm = [byte[]]::new($length)
        [Array]::Copy($bytes, $start, $pcm, 0, $length)
        break
    }
    $off = $start + $length + ($length % 2)
}
if (!$pcm) { throw 'No audio data in the WAV.' }
$frames = [int][Math]::Clamp([Math]::Ceiling(($pcm.Length / 32000.0 + 2.0) * 31.25), 96, 320)
[IO.File]::WriteAllBytes($pcmLocal, $pcm)
Copy-Item -LiteralPath $SpecPath -Destination $specLocal
Write-Host "Prepared synthetic fixture ${id}: $($pcm.Length / 2) direct samples, $frames microphone frames."
}
if ($PrepareOnly) { return }

$pkg = 'com.example.myassistant'
$cache = 'cache/shared-mic-bench'
$usb = "/data/local/tmp/$id"
$remote = @("$id.json")
if (!$PairedIndic) { $remote += "$id.pcm" }
function Invoke-Adb {
    & $Adb -d @args
    if ($LASTEXITCODE) { throw "ADB failed ($LASTEXITCODE)" }
}

Invoke-Adb shell mkdir $usb
try {
    Invoke-Adb shell run-as $pkg mkdir -p $cache
    foreach ($name in $remote) {
        Invoke-Adb push (Join-Path $out $name) "$usb/$name"
        Invoke-Adb shell chmod 644 "$usb/$name"
        Invoke-Adb shell run-as $pkg cp "$usb/$name" "$cache/$name"
    }
    $i = [Diagnostics.ProcessStartInfo]::new()
    $i.FileName = $Adb
    $i.UseShellExecute = $false
    $i.CreateNoWindow = $true
    $i.RedirectStandardOutput = $true
    $order = if ($TrialFirst) { 'true' } else { 'false' }
    foreach ($arg in '-d','shell','am','instrument','-w','-r','-e','class',
        'com.example.myassistant.voice.SharedMicEncoderPhoneTest','-e','runSharedMicEncoder','true',
        '-e','fixture',$id,'-e','frames',"$frames",'-e','trialFirst',$order,'-e','gainMode',$GainMode,
        '-e','comparison',$Comparison,
        '-e','whisperPairedInput',$WhisperInput,
        '-e','pairedIndic',$PairedIndic.ToString().ToLowerInvariant(),
        '-e','expectSilence',$ExpectSilence.ToString().ToLowerInvariant(),
        'com.example.myassistant.test/androidx.test.runner.AndroidJUnitRunner') { $i.ArgumentList.Add($arg) }
    $proc = [Diagnostics.Process]::Start($i)
    $played = $false
    $passed = $false
    $rows = 0
    try {
        $audio = if (!$listenOnly) { New-Object System.Media.SoundPlayer $WavePath }
        try {
            if ($audio) { $audio.Load() }
            while ($null -ne ($line = $proc.StandardOutput.ReadLine())) {
                Write-Output $line
                if (!$played -and $line -eq "INSTRUMENTATION_STATUS: mic_ready=$id") {
                    $played = $true
                    if ($audio) { $audio.PlaySync() }
                    elseif ($ExpectSilence) { Write-Host 'Capturing silence now.' }
                    else { Write-Host 'Speak the agreed prompt now.' }
                }
                if ($line -like 'INSTRUMENTATION_STATUS: mic_score=*') { $rows++ }
                if ($line -match 'OK \(1 test\)') { $passed = $true }
            }
        } finally { if ($audio) { $audio.Dispose() } }
        $proc.WaitForExit()
        $minimumRows = if ($ExpectSilence) { 0 } elseif ($PairedIndic) { 2 } elseif ($Comparison -eq 'whisper_base') { 4 } elseif ($Comparison -eq 'whisper_gain_pair') { 2 } elseif ($GainMode -eq 'models') { 4 } else { 3 }
        if ($proc.ExitCode -or !$played -or !$passed -or $rows -lt $minimumRows) {
            throw 'No successful shared-microphone comparison. Check the app and runner builds, both model packs, USB, mic permission, and whether the audio cue fired.'
        }
    } finally { $proc.Dispose() }
} finally {
    # Exact session-owned names only; no recursive cleanup or removal of pre-existing audio/models.
    foreach ($name in $remote) {
        & $Adb -d shell run-as $pkg rm -f "$cache/$name" | Out-Null
        & $Adb -d shell rm -f "$usb/$name" | Out-Null
    }
    & $Adb -d shell rmdir $usb | Out-Null
}

