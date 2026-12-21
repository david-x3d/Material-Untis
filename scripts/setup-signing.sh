#!/usr/bin/env bash
# Run once as the repository owner on a trusted machine.
set +x
set -euo pipefail
umask 077
export GH_HOST=github.com
repo=david-x3d/Material-Untis
dir="$HOME/.material-untis-signing"
alias_name=material-untis
keystore="$dir/release.p12"
password="$dir/password"

for tool in gh keytool base64; do
    command -v "$tool" >/dev/null || { echo "Missing $tool (requires GitHub CLI and a JDK)." >&2; exit 1; }
done
# Check access before generating a key. Never replace an active signing identity.
list_secrets() {
    gh api --paginate "repos/$repo/actions/secrets?per_page=100" --jq '.secrets[].name'
}
existing=$(list_secrets)
if grep -qx RELEASE_KEYSTORE_BASE64 <<<"$existing"; then
    echo "A release keystore already exists on GitHub. No changes made." >&2
    exit 1
fi
if [[ ! -d "$dir" ]]; then
    if grep -Eq '^RELEASE_(KEYSTORE_PASSWORD|KEY_ALIAS|KEY_PASSWORD)$' <<<"$existing"; then
        echo "Partial signing configuration found. Restore the original backup first." >&2
        exit 1
    fi
    mkdir -m 700 "$dir"
    head -c 36 /dev/urandom | base64 > "$password"
    keytool -genkeypair -storetype PKCS12 -keystore "$keystore" -alias "$alias_name" \
        -storepass:file "$password" -keypass:file "$password" -validity 14610 \
        -keyalg RSA -keysize 3072 -sigalg SHA256withRSA -dname "CN=Material-Untis"
fi
# Reuse the same local backup if an earlier upload stopped midway.
[[ -s "$keystore" && -s "$password" ]] || { echo "Incomplete backup in $dir. Restore it first." >&2; exit 1; }
keytool -list -keystore "$keystore" -alias "$alias_name" -storepass:file "$password"
echo "Store an encrypted offline backup of $dir (both files). Never commit or share it."

# gh encrypts values locally. Upload the keystore last so a partial setup cannot sign.
for name in RELEASE_KEY_PASSWORD RELEASE_KEYSTORE_PASSWORD; do
    tr -d '\r\n' < "$password" | gh secret set "$name" -R "$repo"
done
printf '%s' "$alias_name" | gh secret set RELEASE_KEY_ALIAS -R "$repo"
base64 < "$keystore" | tr -d '\r\n' | gh secret set RELEASE_KEYSTORE_BASE64 -R "$repo"
uploaded=$(list_secrets)
for name in RELEASE_KEY_PASSWORD RELEASE_KEYSTORE_PASSWORD RELEASE_KEY_ALIAS RELEASE_KEYSTORE_BASE64; do
    grep -qx "$name" <<<"$uploaded" || { echo "Missing $name" >&2; exit 1; }
done
echo "Signing secrets configured for $repo."
