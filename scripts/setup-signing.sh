#!/usr/bin/env bash
# Run once as the repository owner on a trusted machine.
set +x
set -euo pipefail
umask 077
export GH_HOST=github.com
repo=david-x3d/Material-Untis
alias_name=material-untis
keystore=release.p12
password=password
expected=c740b4e808126e4735c03e8a873309cf725ea2a97ec1091def8ede638b8458fc

if [[ ! -s "$keystore" || ! -s "$password" ]]; then
    echo "Run inside the private backup folder with release.p12 and password." >&2
    exit 1
fi
chmod 600 "$keystore" "$password"
actual=$(openssl pkcs12 -in "$keystore" -passin file:"$password" -clcerts -nokeys |
    openssl x509 -outform DER | openssl dgst -sha256 -binary | od -An -tx1 | tr -d ' \n')
[[ "$actual" == "$expected" ]] || { echo "Unexpected signing certificate." >&2; exit 1; }
echo "Verified certificate SHA-256: $actual"
if [[ ${1:-} == --check ]]; then exit 0; fi

list_secrets() {
    gh api --paginate "repos/$repo/actions/secrets?per_page=100" --jq '.secrets[].name'
}
existing=$(list_secrets)
if grep -qx RELEASE_KEYSTORE_BASE64 <<<"$existing"; then
    echo "A release keystore already exists on GitHub. No changes made." >&2
    exit 1
fi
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
