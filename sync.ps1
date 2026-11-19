# Copies the TV Remote core into an app. Run it again after each change of the core.
#   .\sync.ps1 -Java <app's Java source root> -Assets <app's assets folder> [-Force]
#   e.g. a Gradle app:      .\sync.ps1 -Java ..\myapp\app\src\main\java -Assets ..\myapp\app\src\main\assets
#        an app without Gradle: .\sync.ps1 -Java ..\myapp\src -Assets ..\myapp\assets
# Java files go to <Java>\fr\tvremote\core\, core.js to <Assets>\tvremote\core.js.
# The copies are not to be edited in the app: change them here, then sync. Each sync records a
# SHA-256 of every copy (<Java>\fr\tvremote\core\sync.sha256); a copy changed since then by hand
# stops the sync, unless -Force. The copies and sync.sha256 also name the commit (and tag) of the
# core they come from: sync from a tagged version (git checkout v0.2.1) for a clean "v0.2.1 <commit>".
# ASCII only: Windows PowerShell 5.1 reads a script without BOM as ANSI.
param(
    [Parameter(Mandatory)] [string]$Java,
    [Parameter(Mandatory)] [string]$Assets,
    [switch]$Force
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$version = (Get-Content "$root\VERSION" -Raw).Trim()

$javaOut = Join-Path $Java 'fr\tvremote\core'
$webOut = Join-Path $Assets 'tvremote'
New-Item -ItemType Directory -Force $javaOut, $webOut | Out-Null
$record = Join-Path $javaOut 'sync.sha256'

# SHA-256 of the text without CR: git may turn LF into CRLF on checkout, which is not a change.
function Get-Sha([string]$path) {
    $text = [IO.File]::ReadAllText($path, [Text.Encoding]::UTF8).Replace("`r", "")
    $sha = [Security.Cryptography.SHA256]::Create()
    try {
        return ([BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($text)))).Replace('-', '')
    } finally {
        $sha.Dispose()
    }
}

# Copies changed by hand since the last sync?
if ((Test-Path $record) -and -not $Force) {
    $changed = @()
    foreach ($line in Get-Content $record) {
        if ($line.StartsWith('#')) { continue }                  # the source line
        $parts = $line -split ' ', 2
        if ($parts.Count -ne 2) { continue }
        $path = Join-Path $Java $parts[1]
        if ($parts[1] -like 'assets:*') { $path = Join-Path $Assets $parts[1].Substring(7) }
        if ((Test-Path $path) -and (Get-Sha $path) -ne $parts[0]) { $changed += $path }
    }
    if ($changed.Count -gt 0) {
        Write-Host "These copies were changed in the app since the last sync (move the change to $root, or use -Force):"
        $changed | ForEach-Object { Write-Host "  $_" }
        exit 1
    }
}

# Files of the core removed since the last sync go too
Get-ChildItem $javaOut -Filter *.java | Where-Object { -not (Test-Path "$root\core\$($_.Name)") } | Remove-Item

# Where the copies come from: the commit of https://github.com/Karlos-fr/tvremote (and its tag),
# "+modified" when the core has uncommitted changes; "no git" outside a clone.
$source = 'no git'
$eap = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
try {
    $commit = (& git -C $root rev-parse --short HEAD 2>$null)
    if ($LASTEXITCODE -eq 0 -and $commit) {
        $source = "$commit".Trim()
        $tag = (& git -C $root describe --tags --exact-match HEAD 2>$null)
        if ($LASTEXITCODE -eq 0 -and $tag) { $source = "$("$tag".Trim()) $source" }
        $dirty = (& git -C $root status --porcelain -- core web 2>$null)
        if ($dirty) { $source += '+modified' }
    }
} catch {
    $source = 'no git'
} finally {
    $ErrorActionPreference = $eap
}

$utf8 = New-Object Text.UTF8Encoding $false
$lines = @("# TV Remote core $version from $source")
$header = "// TV Remote core $version ($source) - copied by tvremote\sync.ps1, do not edit here.`r`n"
foreach ($f in Get-ChildItem "$root\core" -Filter *.java) {
    $text = [IO.File]::ReadAllText($f.FullName, [Text.Encoding]::UTF8)
    $out = Join-Path $javaOut $f.Name
    [IO.File]::WriteAllText($out, $header + $text, $utf8)
    $lines += "$(Get-Sha $out) fr\tvremote\core\$($f.Name)"
}
$js = [IO.File]::ReadAllText("$root\web\core.js", [Text.Encoding]::UTF8)
$jsOut = Join-Path $webOut 'core.js'
[IO.File]::WriteAllText($jsOut, "/* TV Remote core $version ($source) - do not edit here. */`n" + $js, $utf8)
$lines += "$(Get-Sha $jsOut) assets:tvremote\core.js"
[IO.File]::WriteAllText($record, ($lines -join "`r`n") + "`r`n", $utf8)

Write-Host "TV Remote $version ($source) -> $javaOut, $jsOut"
