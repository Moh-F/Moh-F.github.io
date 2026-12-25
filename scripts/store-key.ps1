# One-time setup, run on Moh's own PC: creates the signing key of the store app and saves it as the four
# repository secrets the workflow needs, then starts the first trial build (nothing is published by this). Nothing secret is printed.
#   irm https://raw.githubusercontent.com/Moh-F/Moh-F.github.io/main/scripts/store-key.ps1 | iex
& {
  $ErrorActionPreference = 'Stop'
  $repo = 'Moh-F/Moh-F.github.io'
  $dir = Join-Path $HOME 'app-keystores\moh-store'
  $ks = Join-Path $dir 'moh-store.p12'
  $props = Join-Path $dir 'key.properties'
  $alias = 'moh-store-release'

  if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { throw 'GitHub CLI not found: winget install --id GitHub.cli -e, then open a new PowerShell window and run: gh auth login' }
  gh auth status *> $null
  if ($LASTEXITCODE -ne 0) { throw 'Not signed in to GitHub. Run: gh auth login' }
  if (-not (Get-Command keytool -ErrorAction SilentlyContinue)) {
    $jbr = "$env:ProgramFiles\Android\Android Studio\jbr\bin"
    if (Test-Path "$jbr\keytool.exe") { $env:Path += ";$jbr" }
    else { throw 'keytool not found: winget install --id EclipseAdoptium.Temurin.17.JDK -e, then open a new PowerShell window' }
  }

  if (Test-Path $ks) {
    # An existing key is reused: a new one would make updates of installed copies impossible.
    $line = Get-Content $props | Where-Object { $_ -like 'storePassword=*' } | Select-Object -First 1
    if (-not $line) { throw "The key exists but its password is missing in $props" }
    $pass = $line.Substring('storePassword='.Length)
    Write-Host 'Using the key that already exists.'
  } else {
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $bytes = New-Object byte[] 24
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    $rng.GetBytes($bytes)
    $pass = -join ($bytes | ForEach-Object { $_.ToString('x2') })
    # Saved before the key is made, so a key can never exist without its password.
    Set-Content -Path $props -Encoding ascii -Value @("storePassword=$pass", "keyPassword=$pass", "keyAlias=$alias")
    $old = $ErrorActionPreference; $ErrorActionPreference = 'Continue' # keytool writes its messages to stderr
    keytool -genkeypair -storetype PKCS12 -keystore $ks -alias $alias -keyalg RSA -keysize 4096 -validity 36500 -storepass $pass -keypass $pass -dname 'CN=Moh Store, O=Moh, C=DE' *> $null
    $ErrorActionPreference = $old
    if (-not (Test-Path $ks)) { throw 'keytool could not create the key' }
  }

  $secrets = [ordered]@{
    KEYSTORE_B64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($ks))
    KEYSTORE_PASSWORD = $pass
    KEY_ALIAS = $alias
    KEY_PASSWORD = $pass
  }
  foreach ($name in $secrets.Keys) {
    gh secret set $name --repo $repo --body $secrets[$name] | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Could not save the secret $name" }
  }
  gh workflow run store-app.yml --repo $repo | Out-Null
  if ($LASTEXITCODE -ne 0) { throw 'The secrets are saved, but the trial build did not start. Start "Store app" by hand on the Actions page.' }

  Write-Host ''
  Write-Host 'OK: 4 secrets saved, the signed trial build has started.' -ForegroundColor Green
  Write-Host "Copy this folder to a second safe place (USB stick): $dir"
}
