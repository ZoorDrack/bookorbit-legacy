# Run from a PowerShell prompt on the Windows account that owns this project.
[CmdletBinding()]
param([switch]$Create, [switch]$Copy)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Security
$folder = Join-Path (Split-Path $PSScriptRoot -Parent) '.signing'
$store = Join-Path $folder 'legacy-debug.dpapi'
$protection = [Security.Cryptography.DataProtectionScope]::CurrentUser
if ($Create) {
    if (Test-Path -LiteralPath $store) { throw 'Signing identity already exists.' }
    $tool = Get-Command keytool.exe -ErrorAction SilentlyContinue
    if ($tool) { $path = $tool.Source }
    elseif ($env:JAVA_HOME) { $path = Join-Path $env:JAVA_HOME 'bin\keytool.exe' }
    else { $path = (Get-ChildItem "$env:ProgramFiles\Java\jdk-*\bin\keytool.exe" | Select-Object -Last 1).FullName }
    if (!$path) { throw 'A JDK with keytool is required.' }
    [void][IO.Directory]::CreateDirectory($folder)
    $tmp = Join-Path $env:TEMP ("legacy-" + [Guid]::NewGuid().ToString('N') + '.jks')
    try {
        & $path -genkeypair -storetype JKS -keystore $tmp -alias androiddebugkey -storepass android -keypass android -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=BookOrbit Legacy Debug,O=BookOrbit Legacy,C=XX'
        if ($LASTEXITCODE -ne 0) { throw 'Key generation failed.' }
        $bytes = [IO.File]::ReadAllBytes($tmp)
        $sealed = [Security.Cryptography.ProtectedData]::Protect($bytes, $null, $protection)
        $file = [IO.File]::Open($store, [IO.FileMode]::CreateNew)
        try { $file.Write($sealed,0,$sealed.Length) } finally { $file.Dispose() }
    } finally {
        if (Test-Path -LiteralPath $tmp) { Remove-Item -LiteralPath $tmp }
    }
}
if (!(Test-Path -LiteralPath $store)) { throw 'Restore the original signing identity. Do not generate a replacement for existing installs.' }
$raw = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($store), $null, $protection)
try {
    $sha = [Security.Cryptography.SHA256]::Create()
    $hash = [BitConverter]::ToString($sha.ComputeHash($raw)).Replace('-', '').ToLowerInvariant()
    Write-Output "Store SHA256 $hash"
    if ($Copy) {
        Set-Clipboard -Value ([Convert]::ToBase64String($raw))
        Write-Output 'Paste only into GitHub Actions secret LEGACY_DEBUG_KEYSTORE_B64. Clear your clipboard afterwards.'
    }
} finally { [Array]::Clear($raw,0,$raw.Length) }
