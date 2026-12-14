[CmdletBinding()]
param()

# Hermetic app configuration smoke: never read or replace the original local.properties.
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$scratch = Join-Path $repo ('.gradle/provider-isolation-' + [guid]::NewGuid().ToString('N'))
$null = New-Item -ItemType Directory -Path $scratch
foreach ($relative in 'settings.gradle.kts','build.gradle.kts','app/build.gradle.kts','gradle/libs.versions.toml') {
    $dest = Join-Path $scratch $relative
    $null = New-Item -ItemType Directory -Path (Split-Path $dest) -Force
    Copy-Item -LiteralPath (Join-Path $repo $relative) -Destination $dest
}
$main = Join-Path $scratch 'app/src/main'
$null = New-Item -ItemType Directory -Path $main -Force
Set-Content -LiteralPath (Join-Path $main 'AndroidManifest.xml') -Encoding ASCII -Value '<manifest xmlns:android="http://schemas.android.com/apk/res/android"/>'
Set-Content -LiteralPath (Join-Path $scratch 'gradle.properties') -Encoding ASCII -Value 'android.useAndroidX=true'
$names = @('GEMINI_API_KEY','SEARCH_API_KEY','SEARCH_ENGINE_ID','BRAVE_API_KEY')
$fake = $names | ForEach-Object { "$_=QA_SENTINEL_$($_)_NOT_A_CREDENTIAL" }
Set-Content -LiteralPath (Join-Path $scratch 'local.properties') -Encoding ASCII -Value $fake
Push-Location $repo
try {
    & .\.gradle\run-android-build.ps1 -Tasks @('--offline','--project-dir',$scratch,':app:generateDebugBuildConfig',':app:generateReleaseBuildConfig')
    if ($LASTEXITCODE -ne 0) { throw 'Synthetic variant generation failed.' }
} finally { Pop-Location }
foreach ($variant in 'debug','release') {
    $files = @(Get-ChildItem -Path (Join-Path $scratch 'app/build/generated') -Filter BuildConfig.java -Recurse |
        Where-Object { $_.FullName -match ('[\\/]' + $variant + '[\\/]') })
    if ($files.Count -ne 1) { throw "Expected exactly one synthetic $variant BuildConfig." }
    $generated = Get-Content -LiteralPath $files[0].FullName -Raw
    foreach ($name in $names) {
        $expect = if ($variant -eq 'debug') { "QA_SENTINEL_${name}_NOT_A_CREDENTIAL" } else { '' }
        $pattern = '\b' + $name + '\s*=\s*"' + $expect + '"\s*;'
        if ($generated -notmatch $pattern) { throw "Unexpected $variant provider isolation: $name (values suppressed)." }
    }
}
Write-Output 'PASS: four fake developer values present in debug; all four empty in release.'
