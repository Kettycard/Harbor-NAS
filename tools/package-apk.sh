#!/usr/bin/env bash
# Build with the standalone Android SDK and an existing signing key.
set -euo pipefail

project="$(cd "$(dirname "$0")/.." && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
: "${sdk:?Set ANDROID_HOME to the Android SDK directory}"
: "${HARBOR_KEYSTORE:?Set HARBOR_KEYSTORE to the keystore file}"
: "${HARBOR_KEY_PASSWORD_FILE:?Set HARBOR_KEY_PASSWORD_FILE to the password file}"
alias_name="${HARBOR_KEY_ALIAS:-harbornas}"
tools="${HARBOR_BUILD_TOOLS:-$sdk/build-tools/35.0.1}"
platform="$sdk/platforms/android-35/android.jar"
out="${1:-$project/build/Harbor-NAS-1.0.1.apk}"

staging="$(mktemp -d)"
trap 'rm -rf "$staging"' EXIT
mkdir -p "$staging/classes" "$staging/dex" "$(dirname "$out")"
find "$project/app/src/main/java" -name '*.java' | sort | sed 's/.*/"&"/' > "$staging/sources"
classpath="$platform:$tools/core-lambda-stubs.jar"

if [[ -n "${HARBOR_ECJ_JAR:-}" ]]; then
    java -jar "$HARBOR_ECJ_JAR" -source 1.8 -target 1.8 -encoding UTF-8 -proc:none -nowarn \
        -bootclasspath "$classpath" -d "$staging/classes" @"$staging/sources"
else
    javac -source 8 -target 8 -encoding UTF-8 -proc:none \
        -bootclasspath "$classpath" -d "$staging/classes" @"$staging/sources"
fi

(cd "$staging/classes" && zip -qr "$staging/classes.jar" io)
"$tools/d8" --min-api 26 --lib "$platform" --output "$staging/dex" "$staging/classes.jar"
"$tools/aapt2" compile --dir "$project/app/src/main/res" -o "$staging/resources.zip"
sed 's/^<manifest /<manifest package="io.harbornas.mobile" /' "$project/app/src/main/AndroidManifest.xml" \
    > "$staging/AndroidManifest.xml"
"$tools/aapt2" link -I "$platform" --manifest "$staging/AndroidManifest.xml" --min-sdk-version 26 \
    --target-sdk-version 35 --version-code 2 --version-name 1.0.1 -o "$staging/base.apk" "$staging/resources.zip"
(cd "$staging/dex" && zip -q "$staging/base.apk" classes.dex)
"$tools/zipalign" -f -p 4 "$staging/base.apk" "$staging/aligned.apk"
"$tools/apksigner" sign --ks "$HARBOR_KEYSTORE" --ks-pass "file:$HARBOR_KEY_PASSWORD_FILE" \
    --ks-key-alias "$alias_name" --v4-signing-enabled false --out "$out" "$staging/aligned.apk"
"$tools/apksigner" verify --verbose "$out"
"$tools/zipalign" -c -p 4 "$out"
