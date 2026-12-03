#!/usr/bin/env bash
# Run on a trusted private computer/server. Never commit this key or password.
set -euo pipefail
umask 077
repo=AshokGfsd/HYDRA-Assistant
for tool in gh keytool openssl base64; do command -v "$tool" >/dev/null || { echo "Install $tool first."; exit 1; }; done
gh auth status
dir="$HOME/.hydra-signing"
mkdir -p "$dir"
chmod 700 "$dir"
key="$dir/hydra.p12"
pass="$dir/password"
existing=$(gh secret list --repo "$repo" --json name --jq '.[].name')
if printf '%s\n' "$existing" | grep -q '^HYDRA_\(KEYSTORE_BASE64\|KEYSTORE_PASSWORD\|CERT_SHA256\)$'; then
  echo "Signing secrets already exist (or setup is partial). Do not replace an existing signing identity. Check repository settings before proceeding."
  exit 1
fi
if [ ! -f "$key" ]; then
  if [ ! -f "$pass" ]; then openssl rand -hex 24 > "$pass"; fi
  keytool -genkeypair -storetype PKCS12 -keystore "$key" -storepass:file "$pass" -alias hydra -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=HYDRA Android"
fi
test -s "$pass"
fp=$(keytool -exportcert -keystore "$key" -storepass:file "$pass" -alias hydra | openssl dgst -sha256 -r | awk '{print $1}')
test "${#fp}" -eq 64
printf 'Signing certificate SHA256: %s\n' "$fp"
echo "Back up $dir securely before continuing. Losing the key prevents future updates."
read -r -p "Upload the same key as encrypted GitHub Actions secrets? [y/N] " confirm
case "$confirm" in y|Y) ;; *) exit 0;; esac
base64 -w 0 "$key" | gh secret set HYDRA_KEYSTORE_BASE64 --repo "$repo"
tr -d '\r\n' < "$pass" | gh secret set HYDRA_KEYSTORE_PASSWORD --repo "$repo"
printf '%s' "$fp" | gh secret set HYDRA_CERT_SHA256 --repo "$repo"
echo "Persistent signing configured. Run the Build HYDRA APK workflow from the Actions page."
