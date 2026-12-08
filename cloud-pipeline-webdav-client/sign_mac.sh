#!/bin/bash

set -e

CLOUD_DATA_PATH="$1"
if [ -z "$CLOUD_DATA_PATH" ]; then
  echo "[ERROR] Path to cloud data is not defined"
  exit 1
fi

if [ ! -d "$CLOUD_DATA_PATH" ]; then
  echo "[ERROR] cloud data path is not a directory, might be does not exist"
  exit 1
fi

CLOUD_DATA_PATH="$(cd "$(dirname "$CLOUD_DATA_PATH")" && pwd)/$(basename "$CLOUD_DATA_PATH")"

echo "Starting cloud data signing for MacOS"

# The certificate, the notarization key and the keychain are removed however the script ends
_SIGN_WORK_DIR="$(mktemp -d)"
# A keychain of its own, at a new path, rather than MAC_SIGN_KEYCHAIN: the pipe CLI signing, earlier in the
# same CI job, creates and deletes MAC_SIGN_KEYCHAIN, and codesign does not find the identity in a keychain
# created again at that path ("The specified item could not be found in the keychain")
_KEYCHAIN="$_SIGN_WORK_DIR/cloud-data-signing.keychain-db"
_KEYCHAIN_CREATED=""
_SEARCH_LIST=()
while IFS= read -r _item; do
  _item="$(echo "$_item" | sed -e 's/^ *"//' -e 's/" *$//')"
  if [ -n "$_item" ]; then
    _SEARCH_LIST+=("$_item")
  fi
done < <(security list-keychains -d user)
function cleanup() {
  echo "Cleanup..."
  if [ -n "$_KEYCHAIN_CREATED" ]; then
    security list-keychains -d user -s "${_SEARCH_LIST[@]}" || true
    security delete-keychain "$_KEYCHAIN" || true
  fi
  rm -rf "$_SIGN_WORK_DIR"
}
trap cleanup EXIT
cd "$_SIGN_WORK_DIR"

echo "Creating keychain..."
security create-keychain -p "$MAC_SIGN_KEYCHAIN_PASSWORD" "$_KEYCHAIN"
_KEYCHAIN_CREATED="true"
security set-keychain-settings -t 3600 -u "$_KEYCHAIN"
security unlock-keychain -p "$MAC_SIGN_KEYCHAIN_PASSWORD" "$_KEYCHAIN"
# codesign looks for the identity in the keychains of the search list
security list-keychains -d user -s "$_KEYCHAIN" "${_SEARCH_LIST[@]}"

echo "Importing certificate..."
echo "$MAC_SIGN_P12" | base64 --decode > cert.p12
security import cert.p12 -k "$_KEYCHAIN" -P "$MAC_SIGN_P12_PASSWORD" -T /usr/bin/codesign
security set-key-partition-list -S apple-tool:,apple:,codesign: -s -k "$MAC_SIGN_KEYCHAIN_PASSWORD" "$_KEYCHAIN"

echo "Writing entitlements..."
cat > entitlements.plist <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN"
 "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>com.apple.security.cs.allow-jit</key>
    <true/>
    <key>com.apple.security.cs.allow-unsigned-executable-memory</key>
    <true/>
    <key>com.apple.security.cs.disable-library-validation</key>
    <true/>
</dict>
</plist>
EOF

echo "Signing $CLOUD_DATA_PATH"
# "{} +": find fails if codesign fails ("{} \;" would ignore it)
find "$CLOUD_DATA_PATH" -type f \( -name "*.node" \) -exec \
  codesign --force --options runtime \
  --entitlements entitlements.plist \
  --keychain "$_KEYCHAIN" \
  --sign "$MAC_SIGN_IDENTITY" {} +

codesign --deep --force --verify --verbose \
  --options runtime \
  --entitlements entitlements.plist \
  --keychain "$_KEYCHAIN" \
  --sign "$MAC_SIGN_IDENTITY" \
  "$CLOUD_DATA_PATH"

echo "Verifying signature..."
codesign --verify --deep --strict --verbose=2 "$CLOUD_DATA_PATH"

echo "Creating ZIP for notarization..."
ditto -c -k --keepParent "$CLOUD_DATA_PATH" cloud-data.zip

echo "Submitting for notarization..."
echo "$MAC_SIGN_P8" > AuthKey.p8
xcrun notarytool submit cloud-data.zip \
  --key AuthKey.p8 \
  --key-id "$MAC_SIGN_KEY_ID" \
  --issuer "$MAC_SIGN_ISSUER_ID" \
  --team-id "$MAC_SIGN_TEAM_ID" \
  --wait

echo "Stapling the notarization ticket..."
xcrun stapler staple "$CLOUD_DATA_PATH"

echo "Signing for cloud data completed"
