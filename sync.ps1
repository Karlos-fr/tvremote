# Copies the TV Remote core into an app. Run it again after each change of the core.
#   .\sync.ps1 -Java <app's Java source root> -Assets <app's assets folder> [-Force]
#   e.g. a Gradle app:      .\sync.ps1 -Java ..\myapp\app\src\main\java -Assets ..\myapp\app\src\main\assets
#        an app without Gradle: .\sync.ps1 -Java ..\myapp\src -Assets ..\myapp\assets
# Java files go to <Java>\fr\tvremote\core\, core.js to <Assets>\tvremote\core.js.
# The copies are not to be edited in the app: change them here, then sync. Each sync records a
# SHA-256 of every copy (<Java>\fr\tvremote\core\sync.sha256); a copy changed since then by hand
# stops the sync, unless -Force.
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

$utf8 = New-Object Text.UTF8Encoding $false
$lines = @()
$header = "// TV Remote core $version - copied by tvremote\sync.ps1, do not edit here.`r`n"
foreach ($f in Get-ChildItem "$root\core" -Filter *.java) {
    $text = [IO.File]::ReadAllText($f.FullName, [Text.Encoding]::UTF8)
    $out = Join-Path $javaOut $f.Name
    [IO.File]::WriteAllText($out, $header + $text, $utf8)
    $lines += "$(Get-Sha $out) fr\tvremote\core\$($f.Name)"
}
$js = [IO.File]::ReadAllText("$root\web\core.js", [Text.Encoding]::UTF8)
$jsOut = Join-Path $webOut 'core.js'
[IO.File]::WriteAllText($jsOut, "/* TV Remote core $version - do not edit here. */`n" + $js, $utf8)
$lines += "$(Get-Sha $jsOut) assets:tvremote\core.js"
[IO.File]::WriteAllText($record, ($lines -join "`r`n") + "`r`n", $utf8)

Write-Host "TV Remote $version -> $javaOut, $jsOut"
