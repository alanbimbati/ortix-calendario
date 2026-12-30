#!/usr/bin/env bash
# Rifà app/src/test/resources/riferimento-nc.txt con le classi ORIGINALI di Nuova Cronologia (le legge soltanto).
# Uso: tools/riferimento-nc.sh <cartella di Nuova Cronologia> <json.jar di org.json>
set -euo pipefail
nc=$1/app/src/main; json=$(readlink -f "$2"); here=$(cd "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/src" "$tmp/out"
cp "$nc/java/dev/ortix/fomenko/Dates.java" "$nc/java/dev/ortix/fomenko/Feasts.java" "$tmp/src/"
sed 's/^package .*/package dev.ortix.fomenko;/' "$here/app/src/test/java/it/ortix/calendario/cronologia/Riferimento.java" > "$tmp/src/Riferimento.java"
cat > "$tmp/src/Ui.java" <<'J'
package dev.ortix.fomenko;
final class Ui { static final boolean IT = true; static String L(String it, String en) { return it; } }
J
cat > "$tmp/src/Scrivi.java" <<'J'
package dev.ortix.fomenko;
public class Scrivi { public static void main(String[] a) throws Exception { System.out.print(String.join("\n", Riferimento.righe()) + "\n"); } }
J
javac -encoding utf-8 -cp "$json" -d "$tmp/out" "$tmp"/src/*.java
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$tmp/out:$json:$nc/resources" dev.ortix.fomenko.Scrivi > "$here/app/src/test/resources/riferimento-nc.txt"
wc -l "$here/app/src/test/resources/riferimento-nc.txt"
