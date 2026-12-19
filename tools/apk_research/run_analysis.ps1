param(
  [Parameter(Mandatory=$true)][string]$Apk,
  [string]$Output = ".\apk-research-48.2.3",
  [string]$ExpectedSha256 = "cd28260148eb0aeba1a6fdc98f5274101932f3e3e934bf138545f4d2556e254d"
)
$ErrorActionPreference = "Stop"
foreach ($tool in @("python","jadx","apktool")) {
  if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) {
    throw "Required command '$tool' is not in PATH. Install it before running."
  }
}
if (-not (Test-Path -LiteralPath $Apk -PathType Leaf)) { throw "APK not found: $Apk" }
$actual = (Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($ExpectedSha256 -and $actual -ne $ExpectedSha256.ToLowerInvariant()) {
  throw "APK SHA-256 mismatch. Expected $ExpectedSha256, got $actual"
}
Write-Host "APK SHA-256 verified: $actual"
python tools/apk_research/analyze_apk.py build --apk $Apk --out $Output --expected-sha256 $ExpectedSha256
if ($LASTEXITCODE -ne 0) { throw "APK analysis failed with exit code $LASTEXITCODE" }
