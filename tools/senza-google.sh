#!/bin/bash
# Verifica che la release non contenga Play Services, Firebase, ML Kit, Play Core/Billing o altre librerie proprietarie Google.
set -u
cd "$(dirname "$0")/.."
APK=${1:-app/build/outputs/apk/release/app-release.apk}
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
BAD='com[./]google[./](android[./](gms|play|finsky|datatransport|ump)|firebase|mlkit|ads|api-client)|com[./]android[./](vending|installreferrer)|play-services|firebase|mlkit'
bad=0
check() { if [ -n "$2" ]; then echo "TROVATO in $1:"; echo "$2"; bad=1; else echo "ok: $1"; fi; }

deps=$(./gradlew -q :app:dependencies --configuration releaseRuntimeClasspath) || { echo "impossibile leggere le dipendenze"; exit 2; }
echo "gruppi: $(grep -oE '[a-zA-Z0-9_.-]+:[a-zA-Z0-9_.-]+:[0-9]' <<<"$deps" | cut -d: -f1 | sort -u | tr '\n' ' ')"
check "albero delle dipendenze release" "$(grep -E "$BAD|com\.google\.(android|firebase|mlkit)" <<<"$deps" | sort -u)"

dir=$(mktemp -d); trap 'rm -rf "$dir"' EXIT
unzip -qo "$APK" -d "$dir" || exit 2
check "classi e stringhe nei dex" "$(cat "$dir"/*.dex | strings -n 8 | grep -E "$BAD" | sort -u | head -20)"
aapt=$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1)
check "manifest" "$("$aapt/aapt2" dump xmltree --file AndroidManifest.xml "$APK" | grep -E "$BAD|com\.google")"
check "file nell'APK" "$(cd "$dir" && find . -type f | grep -iE 'gms|firebase|mlkit|play-services')"
echo "permessi: $("$aapt/aapt2" dump permissions "$APK" | grep -oE "name='[^']+" | cut -c7- | sed 's/.*\.permission\.//' | tr '\n' ' ')"
"$aapt/apksigner" verify --print-certs "$APK" | grep -E 'SHA-256|DN' | head -2
exit $bad
