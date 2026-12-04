param(
    [ValidateSet('State','Physical','Injected','System')][string]$Mode = 'State',
    [string]$Adb = 'adb',
    [ValidateRange(4,90)][int]$Seconds = 15
)
$ErrorActionPreference = 'Stop'
$env:ANDROID_SDK_HOME = Join-Path (Split-Path -Parent $PSScriptRoot) '.gradle\android-adb'
function Phone([string[]]$Arguments) {
    $result = & $Adb -d @Arguments
    if ($LASTEXITCODE -ne 0) { throw "ADB $($Arguments -join ' ') failed with exit code $LASTEXITCODE." }
    $result
}
function Snapshot {
    $audio = Phone @('shell','dumpsys','audio')
    $active = $audio | Select-String '^\s*(?:mActiveCommunicationDevice|Active communication device)\s*[:=]' | Select-Object -First 1
    $route = 'unknown'
    if ($active -match '(?i)bluetooth_sco|ble_headset|bt_sco|type:\s*(7|26)\b') { $route = 'headset' }
    elseif ($active -match '(?i)null|none|not set') { $route = 'system default' }
    elseif ($active -match '(?i)speaker|earpiece') { $route = 'phone' }
    $state = Phone @('shell','dumpsys','activity','activities')
    $foreground = [bool]($state -match '(?:topResumedActivity|mResumedActivity).*com\.example\.myassistant/')
    [pscustomobject]@{ Time=(Get-Date -Format HH:mm:ss); CommunicationRoute=$route; AssistantForeground=$foreground }
}
Phone @('get-state')
Phone @('shell','settings','get','secure','voice_interaction_service')
Snapshot
if ($Mode -eq 'State') { return }
# Device time avoids host/phone clock skew and old logcat events.
$start = (Phone @('shell','date','+%m-%d_%H:%M:%S.000')).Trim().Replace('_',' ')
if ($Mode -eq 'Injected') {
    Phone @('shell','input','keyevent','KEYCODE_VOICE_ASSIST')
} elseif ($Mode -eq 'System') {
    $response = & $Adb -d shell cmd voiceinteraction show
    if ($LASTEXITCODE -ne 0) { throw ($response -join ' ') }
    $response
} else {
    Write-Host 'Press the headset assistant gesture once now. Say "What is one plus one?" after listening starts.'
}
$until = (Get-Date).AddSeconds($Seconds)
do { Snapshot; Start-Sleep -Milliseconds 350 } while ((Get-Date) -lt $until)
$events = & $Adb -d logcat -d -T $start -s AssistantHeadset:D AssistantAudio:D AndroidSttEngine:D
if ($LASTEXITCODE -ne 0) { throw 'Could not read device diagnostics.' }
$summary = [ordered]@{
    AcceptedMediaButtons=@($events | Select-String 'button accepted').Count
    SystemAssistSessions=@($events | Select-String 'system assist session shown').Count
    ActiveHeadsetRoutes=@($events | Select-String 'active=true').Count
    ReleasedHeadsetRoutes=@($events | Select-String 'route released').Count
    RecognizerReady=@($events | Select-String 'armToReadyMs=').Count
    SpeechDetected=@($events | Select-String 'firstPartialAtMs=').Count
    FinalTranscripts=@($events | Select-String 'finalAtMs=.*usable=true').Count
    RecognizerErrors=@($events | Select-String 'segment=\d+ error=').Count
}
$summary.GetEnumerator() | ForEach-Object { Write-Output "$($_.Key)=$($_.Value)" }
