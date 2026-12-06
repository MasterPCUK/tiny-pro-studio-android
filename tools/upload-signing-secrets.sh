#!/usr/bin/env bash
# Store the Tiny Pro Studio release signing key in this repo's GitHub Actions secrets
# so GitHub can build signed APKs (see .github/workflows/release.yml) even if this PC is lost.
# Secrets are encrypted and cannot be read back from GitHub, only used by workflows.
set -euo pipefail
PROPS="${TINYPRO_KEYSTORE_PROPERTIES:-$HOME/.android-keys/tinypro-keystore.properties}"
[ -f "$PROPS" ] || { echo "No keystore properties at $PROPS" >&2; exit 1; }

get() { sed -n "s/^$1=//p" "$PROPS"; }
STORE_FILE=$(get storeFile)
[ -f "$STORE_FILE" ] || { echo "Keystore $STORE_FILE not found" >&2; exit 1; }

cd "$(dirname "$0")/.."
base64 -w0 "$STORE_FILE" | gh secret set TINYPRO_KEYSTORE_B64
get storePassword | tr -d '\n' | gh secret set TINYPRO_KEYSTORE_PASSWORD
get keyAlias      | tr -d '\n' | gh secret set TINYPRO_KEY_ALIAS
gh secret list
