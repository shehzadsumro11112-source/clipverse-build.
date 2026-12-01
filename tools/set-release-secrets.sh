#!/usr/bin/env bash
# Sets the 4 GitHub Actions secrets used by the "Build release (AAB + APK)" workflow.
# Run it on YOUR server (Termius). Passwords are read from your signing-key-info.txt on that server
# and sent straight to GitHub. They are never printed, never put in the repo and never sent to chat.
set -euo pipefail

REPO="shehzadsumro11112-source/clipverse-build."
KS="${1:-$HOME/signing.keystore}"
INFO="${2:-$HOME/signing-key-info.txt}"

[ -f "$KS" ]   || { echo "Keystore file nahi mili: $KS (pehle SFTP se upload karo)"; exit 1; }
[ -f "$INFO" ] || { echo "Info file nahi mili: $INFO (pehle SFTP se upload karo)"; exit 1; }

# 1) GitHub CLI (downloaded straight from GitHub, no sudo / no dnf needed)
export PATH="$HOME/.local/gh/bin:$PATH"
if ! command -v gh >/dev/null 2>&1; then
  echo "GitHub CLI (gh) download ho raha hai (1-2 minute)..."
  case "$(uname -m)" in
    x86_64) A=amd64 ;;
    aarch64|arm64) A=arm64 ;;
    *) echo "Ye CPU support nahi: $(uname -m)"; exit 1 ;;
  esac
  V="$(curl -fsSLI --max-time 60 -o /dev/null -w '%{url_effective}' https://github.com/cli/cli/releases/latest | sed -E 's#.*/tag/v##')"
  [[ "$V" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "gh ka version nahi mila (mila: $V). Internet check karo."; exit 1; }
  D="$HOME/.local/gh"; mkdir -p "$D"
  curl -fsSL --max-time 300 "https://github.com/cli/cli/releases/download/v${V}/gh_${V}_linux_${A}.tar.gz" | tar -xz -C "$D" --strip-components=1
  export PATH="$D/bin:$PATH"
  gh --version | head -1
fi
if ! gh auth status >/dev/null 2>&1; then
  echo "GitHub login: neeche jo code aur link aaye, phone ke browser me kholo aur code daalo."
  gh auth login -h github.com -p https -w --skip-ssh-key || true
  gh auth status >/dev/null 2>&1 || { echo "GitHub login nahi hua. Script dobara chalao."; exit 1; }
fi

# 2) read values from the info file
val() { grep -i -m1 -E "$1" "$INFO" | sed -E 's/^[^:]*:[[:space:]]*//' | tr -d '\r' || true; }
STOREPW="$(val 'store ?password')"
ALIAS="$(val 'alias')"
KEYPW="$(val '^[[:space:]]*key ?password')"
if [ -z "$STOREPW" ]; then read -rsp "Keystore password: " STOREPW; echo; fi
if [ -z "$ALIAS" ];    then read -rp  "Key alias: " ALIAS; fi
if [ -z "$KEYPW" ];    then read -rsp "Key password: " KEYPW; echo; fi
echo "Key alias mili: $ALIAS"

# 3) check the keystore opens with these values (only if java's keytool is on the server)
if command -v keytool >/dev/null 2>&1; then
  if keytool -list -keystore "$KS" -storepass "$STOREPW" -alias "$ALIAS" >/dev/null 2>&1; then
    echo "Keystore check: theek hai (password aur alias match)."
  else
    echo "Keystore check FAIL: password ya alias galat hai. Kuch set nahi kiya."; exit 1
  fi
else
  echo "(keytool nahi hai, keystore check skip)"
fi

# 4) set the secrets
base64 -w0 "$KS" | gh secret set KEYSTORE_BASE64   -R "$REPO"
printf %s "$STOREPW" | gh secret set KEYSTORE_PASSWORD -R "$REPO"
printf %s "$ALIAS"   | gh secret set KEY_ALIAS         -R "$REPO"
printf %s "$KEYPW"   | gh secret set KEY_PASSWORD       -R "$REPO"
echo; echo "Secrets set ho gaye:"; gh secret list -R "$REPO"

# 5) clean up
echo
read -rp "Keystore aur info file is server se ab delete kar dun? [y/N] " a
if [ "${a:-N}" = "y" ] || [ "${a:-N}" = "Y" ]; then shred -u "$KS" "$INFO" 2>/dev/null || rm -f "$KS" "$INFO"; echo "Delete ho gayi."; fi
read -rp "Release build abhi chalaun (Build release workflow)? [y/N] " r
if [ "${r:-N}" = "y" ] || [ "${r:-N}" = "Y" ]; then gh workflow run release.yml -R "$REPO" && echo "Release build shuru ho gaya."; fi
read -rp "Is server se GitHub login hata dun (recommended)? [Y/n] " l
if [ "${l:-Y}" != "n" ] && [ "${l:-Y}" != "N" ]; then gh auth logout -h github.com >/dev/null 2>&1 || true; echo "Logout ho gaya."; fi
echo "Ho gaya."
