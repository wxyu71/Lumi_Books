#!/usr/bin/env bash
set -euo pipefail

sdk="$1"
unsigned="$2"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

for signer in first second; do
  keytool -genkeypair -keystore "$work/$signer.p12" -storetype PKCS12 \
    -storepass test-only -keypass test-only -alias "$signer" \
    -keyalg RSA -keysize 2048 -validity 1 -dname "CN=CI $signer" >/dev/null 2>&1
done
expected="$(keytool -exportcert -keystore "$work/first.p12" -storepass test-only -alias first | sha256sum | cut -d' ' -f1)"
other="$(keytool -exportcert -keystore "$work/second.p12" -storepass test-only -alias second | sha256sum | cut -d' ' -f1)"

verify() {
  java -cp "$sdk/lib/apksigner.jar" tools/VerifyLumiSigningIdentity.java "$@"
}

reject() {
  local reason="$1"
  shift
  local output
  if output="$(verify "$@" 2>&1)"; then
    echo "Unexpectedly accepted $*" >&2
    exit 1
  fi
  if [[ "$output" != *"$reason"* ]]; then
    printf '%s\n' "$output" >&2
    exit 1
  fi
  printf 'Rejected as expected: %s\n' "$reason"
}

"$sdk/apksigner" sign --ks "$work/first.p12" --ks-type PKCS12 --ks-key-alias first --ks-pass pass:test-only --key-pass pass:test-only \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --out "$work/single.apk" "$unsigned"
verify "$work/single.apk" "$expected"
reject 'signing certificate does not match' "$work/single.apk" "$other"
reject 'APK signature verification failed' "$unsigned" "$expected"
reject 'Usage:' "$work/single.apk" ""

"$sdk/apksigner" sign --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled false \
  --ks "$work/first.p12" --ks-type PKCS12 --ks-key-alias first --ks-pass pass:test-only --key-pass pass:test-only \
  --next-signer --ks "$work/second.p12" --ks-type PKCS12 --ks-key-alias second --ks-pass pass:test-only --key-pass pass:test-only \
  --out "$work/multiple.apk" "$unsigned"
"$sdk/apksigner" verify "$work/multiple.apk"
reject 'expected exactly one signer' "$work/multiple.apk" "$expected"

"$sdk/apksigner" sign --ks "$work/first.p12" --ks-type PKCS12 --ks-key-alias first --ks-pass pass:test-only --key-pass pass:test-only \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled false \
  --out "$work/v2-only.apk" "$unsigned"
"$sdk/apksigner" verify "$work/v2-only.apk"
reject 'must verify with both V2 and V3' "$work/v2-only.apk" "$expected"
