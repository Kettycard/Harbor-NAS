#!/usr/bin/env bash
set -euo pipefail
project="$(cd "$(dirname "$0")/.." && pwd)"
: "${HARBOR_JSON_JAR:?Set HARBOR_JSON_JAR to org.json:json 20250107}"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
sources="$project/app/src/main/java/io/harbornas/mobile"
if [[ -n "${HARBOR_ECJ_JAR:-}" ]]; then
    compiler=(java -jar "$HARBOR_ECJ_JAR" -17 -proc:none -nowarn)
else
    compiler=(javac --release 17)
fi
"${compiler[@]}" -encoding UTF-8 -cp "$HARBOR_JSON_JAR" -d "$tmp" \
    "$sources/Nas.java" "$sources/DsmNas.java" "$sources/DemoNas.java" "$project/test/ApiIntegrationTest.java"
for alias in dsm other; do
    keytool -genkeypair -alias "$alias" -keyalg EC -dname "CN=$alias.test" -validity 2 \
        -keystore "$tmp/dsm-test.p12" -storepass harbor-test -noprompt 2>"$tmp/keytool.log" || {
        cat "$tmp/keytool.log" >&2
        exit 1
    }
done
java --add-modules jdk.httpserver -cp "$tmp:$HARBOR_JSON_JAR" io.harbornas.mobile.ApiIntegrationTest "$tmp/dsm-test.p12"
