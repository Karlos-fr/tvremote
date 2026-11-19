# Tests of the core's plain-Java parts (no Android): .\test\run.ps1   (JDK 11 or later)
# Mdns.java needs Android: only its static helper is tested, through a copy without the Android parts.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $env:TEMP 'tvremote-test'
Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $out | Out-Null

# Mdns.suffixed is pure; a stub keeps the test free of android.*
$stub = Join-Path $out 'Mdns.java'
@'
package fr.tvremote.core;
final class Mdns {
    static String suffixed(String base, int n) {
        String s = "-" + n;
        return (base.length() + s.length() > 63 ? base.substring(0, 63 - s.length()) : base) + s;
    }
}
'@ | Set-Content -Encoding ASCII $stub
$real = Get-Content "$root\core\Mdns.java" -Raw
if ($real -notmatch [regex]::Escape('return (base.length() + s.length() > 63 ? base.substring(0, 63 - s.length()) : base) + s;')) {
    throw 'Mdns.suffixed changed: update the stub in test\run.ps1'
}

$src = @('Http', 'Guard', 'MdnsMessage', 'Net', 'QrCode') | ForEach-Object { "$root\core\$_.java" }
& javac -encoding UTF-8 -d $out @src $stub "$root\test\CoreTest.java"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -cp $out fr.tvremote.core.CoreTest
exit $LASTEXITCODE
