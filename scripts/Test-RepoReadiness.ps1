[CmdletBinding()]
param(
    [switch]$IncludeUntracked,
    [ValidateRange(1, 1024)][int]$ReviewFileSizeMiB = 20
)

$ErrorActionPreference = 'Stop'
try {
$roots = @(git -C $PSScriptRoot rev-parse --show-toplevel)
if ($LASTEXITCODE -ne 0 -or $roots.Count -ne 1) { throw 'Run this script from a Git checkout.' }
$repo = $roots[0]

$files = @(git -C $repo -c core.quotepath=false ls-files --cached)
if ($LASTEXITCODE -ne 0) { throw 'Could not read the Git index.' }
if ($IncludeUntracked) {
    $files += @(git -C $repo -c core.quotepath=false ls-files --others --exclude-standard)
    if ($LASTEXITCODE -ne 0) { throw 'Could not list non-ignored untracked files.' }
}
$files = @($files | Where-Object { $_ } | Sort-Object -Unique)
$block = [Collections.Generic.List[string]]::new()
$review = [Collections.Generic.List[string]]::new()
$privatePath = '(?i)(^|/)(local\.properties|key\.properties|google-services\.json|\.env(?!\.(example|sample)(?:$|/))[^/]*)(?:$|/)|\.(?:keystore|jks|p12|pfx|apk|aab|ap_|onnx(?:_data)?|gguf|litertlm|sqlite3?|db)(?:$|-(?:wal|shm)$)'
$mediaPath = '(?i)\.(?:pcm|wav|flac|mp3|ogg|m4a|mp4|webm|png|jpe?g|webp|pdf)$'
$maximum = [long]$ReviewFileSizeMiB * 1MB
foreach ($path in $files) {
    if ($path.StartsWith('"') -or [IO.Path]::IsPathRooted($path) -or ($path -split '/') -contains '..') {
        $review.Add("Escaped or unusual Git path needs manual inspection: $path")
        continue
    }
    if ($path -match $privatePath) { $block.Add("Private configuration or machine artifact: $path") }
    if ($path -match $mediaPath) { $review.Add("Confirm media/fixture provenance and publishing permission: $path") }
    $item = Get-Item -LiteralPath (Join-Path $repo $path) -ErrorAction SilentlyContinue
    if ($null -eq $item) { continue }
    if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) {
        $review.Add("Inspect symbolic link before sharing: $path")
    } elseif (!$item.PSIsContainer -and $item.Length -gt $maximum) {
        $review.Add("Over $ReviewFileSizeMiB MiB in the working tree: $path")
    }
}

$scanArgs = if ($IncludeUntracked) { @('--untracked', '--exclude-standard') } else { @('--cached') }
$privateKey = '-----BEGIN ([[:alnum:] ]+ )?PRIVATE KEY-----'
$providerAssignment = '^[[:space:]]*(GEMINI_API_KEY|BRAVE_API_KEY|SEARCH_API_KEY)[[:space:]]*=[[:space:]]*[^[:space:]#]+'
$argv = @('-C', $repo, 'grep') + @($scanArgs) + @('-I', '-l', '-E', '-e', $privateKey, '-e', $providerAssignment, '--', '.')
$findings = @(& git @argv)
if ($LASTEXITCODE -gt 1) { throw 'Content scan failed; do not treat the result as clean.' }
foreach ($path in $findings) { $block.Add("Possible private key or configured provider credential: $path") }

if (!($files | Where-Object { $_ -match '^(LICENSE|COPYING)(\.[A-Za-z0-9]+)?$' })) {
    $review.Add('No root LICENSE/COPYING filename found. The owner must choose permissions before sharing for reuse.')
}

$scope = if ($IncludeUntracked) { 'working tree: tracked files plus non-ignored untracked files' } else { 'Git index (staged content); file sizes are from the working tree' }
Write-Output "Repository pre-share check, $scope. $($files.Count) candidate paths."
foreach ($line in $block) { Write-Output "BLOCK: $line" }
foreach ($line in $review) { Write-Output "REVIEW: $line" }
Write-Output 'No matched contents are printed. This is a limited scan, not a secret-history, ownership, or licensing audit.'
if ($block.Count -gt 0) { exit 2 }
if ($review.Count -gt 0) { exit 1 }

} catch {
    Write-Output ("ERROR: " + $_.Exception.Message)
    exit 3
}