[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$OutputDirectory,
    [string]$VoiceName,
    [switch]$Cricket
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech
$sampleRate = 16000
$format = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo -ArgumentList $sampleRate, ([System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen), ([System.Speech.AudioFormat.AudioChannel]::Mono)

# These five exact texts are the references in OfflineAsrBenchmarkPhoneTest.
$fixtures = [ordered]@{
    call_amma = 'Call Amma.'
    open_settings = 'Open Settings.'
    timer_five = 'Set a timer for five minutes.'
    weather_hyderabad = 'What is the weather in Hyderabad tomorrow?'
    science_blue_sky = 'Why does the sky look blue on a clear day?'
}
if ($Cricket) {
    $fixtures = [ordered]@{
        sa19_score = 'What is the score between India versus Sri Lanka?'
        sa19_winner = 'Who won the second O D I in the India versus Sri Lanka series?'
        sa19_award = 'Who won the player of the match in the second O D I?'
    }
}

function Get-PcmBytes([byte[]]$Wave) {
    $str = [Text.Encoding]::ASCII
    if ($Wave.Length -lt 44 -or $str.GetString($Wave, 0, 4) -ne 'RIFF' -or $str.GetString($Wave, 8, 4) -ne 'WAVE') {
        throw 'Speech synthesizer did not emit a RIFF/WAVE stream.'
    }
    $validFormat = $false
    for ($offset = 12; $offset + 8 -le $Wave.Length;) {
        $type = $str.GetString($Wave, $offset, 4)
        $size = [BitConverter]::ToUInt32($Wave, $offset + 4)
        $start = $offset + 8
        if ($start + $size -gt $Wave.Length) { throw 'Invalid WAVE chunk size.' }
        if ($type -eq 'fmt ') {
            $validFormat = $size -ge 16 -and
                [BitConverter]::ToUInt16($Wave, $start) -eq 1 -and
                [BitConverter]::ToUInt16($Wave, $start + 2) -eq 1 -and
                [BitConverter]::ToUInt32($Wave, $start + 4) -eq 16000 -and
                [BitConverter]::ToUInt16($Wave, $start + 14) -eq 16
        }
        if ($type -eq 'data') {
            if (!$validFormat -or $size % 2 -ne 0 -or $size -lt 3200) { throw 'Expected 16-kHz 16-bit mono PCM.' }
            $pcm = New-Object byte[] ([int]$size)
            [Array]::Copy($Wave, $start, $pcm, 0, [int]$size)
            return ,$pcm
        }
        $offset = $start + $size + ($size % 2)
    }
    throw 'WAVE stream contained no PCM data chunk.'
}

function Trim-PcmSilence([byte[]]$Pcm) {
    $start = -1
    $end = 0
    for ($i = 0; $i -lt $Pcm.Length; $i += 2) {
        if ([Math]::Abs([int][BitConverter]::ToInt16($Pcm, $i)) -gt 64) {
            if ($start -lt 0) { $start = $i }
            $end = $i + 2
        }
    }
    if ($start -lt 0) { throw 'Synthesizer emitted silence only.' }
    # Trim only leading/trailing silence with a small pad, keeping the identical samples for each engine.
    $first = [Math]::Max(0, $start - 2560)
    $last = [Math]::Min($Pcm.Length, $end + 3840)
    $out = New-Object byte[] ($last - $first)
    [Array]::Copy($Pcm, $first, $out, 0, $out.Length)
    return ,$out
}

$synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
try {
    # System.Speech uses a locally installed Windows desktop SAPI voice; no service or microphone.
    $voices = @($synth.GetInstalledVoices() | Where-Object { $_.Enabled -and $_.VoiceInfo.Culture.TwoLetterISOLanguageName -eq 'en' })
    if ($VoiceName) {
        $voice = $voices | Where-Object { $_.VoiceInfo.Name -eq $VoiceName } | Select-Object -First 1
    } else {
        $voice = $voices | Where-Object { $_.VoiceInfo.Culture.Name -eq 'en-IN' } | Select-Object -First 1
        if (!$voice) { $voice = $voices | Select-Object -First 1 }
    }
    if (!$voice) { throw 'No matching enabled Windows desktop SAPI English voice is installed.' }
    $synth.SelectVoice($voice.VoiceInfo.Name)
    $synth.Volume = 100
    $synth.Rate = 0
    New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
    $directory = (Resolve-Path -LiteralPath $OutputDirectory).Path
    foreach ($name in @($fixtures.Keys | ForEach-Object { "$_.pcm" }) + 'fixtures.json') {
        if (Test-Path -LiteralPath (Join-Path $directory $name)) { throw "Will not overwrite existing fixture file: $name" }
    }
    $results = foreach ($entry in $fixtures.GetEnumerator()) {
        $temporaryWave = Join-Path $directory ("fixture-" + [guid]::NewGuid().ToString("N") + ".wav")
        try {
            $synth.SetOutputToWaveFile($temporaryWave, $format)
            $synth.Speak($entry.Value)
            $synth.SetOutputToNull()
            $pcm = Trim-PcmSilence (Get-PcmBytes ([IO.File]::ReadAllBytes($temporaryWave)))
        } finally {
            $synth.SetOutputToNull()
            if (Test-Path -LiteralPath $temporaryWave) { Remove-Item -LiteralPath $temporaryWave }
        }
        $name = "$($entry.Key).pcm"
        $file = Join-Path $directory $name
        [IO.File]::WriteAllBytes($file, $pcm)
        [ordered]@{
            file = $name
            reference = $entry.Value
            samples = [int]($pcm.Length / 2)
            sha256 = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant()
        }
    }
    $manifest = [ordered]@{
        voice = $voice.VoiceInfo.Name
        culture = $voice.VoiceInfo.Culture.Name
        format = '16000 Hz, mono, signed 16-bit little-endian PCM'
        fixtures = @($results)
    }
    $manifest | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $directory 'fixtures.json') -Encoding UTF8
    "Offline fixture voice: $($manifest.voice) [$($manifest.culture)]"
    foreach ($row in $results) { "$($row.file) $($row.samples) samples sha256=$($row.sha256)" }
} finally {
    $synth.Dispose()
}

