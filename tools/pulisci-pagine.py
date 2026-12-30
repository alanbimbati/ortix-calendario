#!/usr/bin/env python3
"""Copia le pagine 3D da Nuova Cronologia e le adatta. Uso: tools/pulisci-pagine.py <Nuova Cronologia> [destinazione]

Si copia SOLO da Nuova Cronologia: mai da ~/Documenti/OrologioPraga, che ha ancora ciò che la 1.2 ha tolto.
Ogni sostituzione deve trovare il suo testo: se le pagine cambiano, lo script si ferma invece di tacere.
"""
import pathlib, re, shutil, sys

qui = pathlib.Path(__file__).resolve().parent.parent
src = pathlib.Path(sys.argv[1]) / "app/src/main/assets"
dst = pathlib.Path(sys.argv[2]) if len(sys.argv) > 2 else qui / "app/src/main/assets/cronologia"
shutil.rmtree(dst, ignore_errors=True)
shutil.copytree(src, dst)

def cambia(testo, regola, nuovo, volte=1):
    testo, n = re.subn(regola, nuovo, testo, flags=re.M)
    assert n == volte, f"{regola!r}: {n} volte invece di {volte}"
    return testo

mappe = dst / "www/mappe.html"
s = mappe.read_text()
# Resti inattivi: il cursore verso il disco, la cupola, il faro e il riquadro nascosto della Luna.
s = cambia(s, r'^<input type="hidden" id="piatto" value="0">\n', '')
s = cambia(s, r'<select id="luce" hidden>.*?</select><input type="hidden" id="faroKm" value="6000"><span id="faroLab" hidden></span>\n', '')
s = cambia(s, r'^<section id="s-lu"(?:.*\n)*?<canvas id="cv4"></canvas></section>\n', '')
s = cambia(s, r"morph: 0, centro: 'geo', hover: null, flat: 0 \}", "morph: 0, centro: 'geo', hover: null }")
s = cambia(s, r"c\.height = \(c\.id === 'cv4' \? w \* 0\.95 : w\) \* dpr; c\.style\.height = \(c\.id === 'cv4' \? w \* 0\.95 : w\) \+ 'px';", "c.height = w * dpr; c.style.height = w + 'px';")
s = cambia(s, r"^function panelMoon\(sk\) \{\n(?:.*\n)*?(?=^// ---------- 3D)", '')
s = cambia(s, r"^// ---------- 3D: globe <-> .*$", "// ---------- 3D: il globo ----------")
s = cambia(s, r"^const DOME = 2\.35, RD = 2;\nfunction place\(lat, lon, globeR, flatH, k\) \{.*\n(?:.*\n)*?^\}\n",
           "const place = (lat, lon, r) => v3(lat, lon).multiplyScalar(r);\n")
s = cambia(s, r", spotLine = lineObj\(0xfff1a0\);", ";")
s = cambia(s, r", domeLines = lineObj\(0x6070a0, 0\.25\);", ";")
s = cambia(s, r"^const discXY = .*\nconst discLL = .*\nconst discKm = .*\n", '')
s = cambia(s, r"^let last3 = \{ k: -1 \};", "let last3 = null;")
s = cambia(s, r"^  const k = S\.flat, o = OSS\[S\.oss\];\n  const E = \(la, lo, h = 0\) => place\(la, lo, 1 \+ h, h, k\);\n  if \(last3\.k !== k \|\| last3\.oss !== S\.oss\) \{",
           "  const o = OSS[S.oss];\n  const E = (la, lo, h = 0) => place(la, lo, 1 + h);\n  if (last3 !== S.oss) {")
s = cambia(s, r"^    const dome = \[\];.*\n    for \(let la = -60.*\n    segs\(domeLines.*\n    last3 = \{ k, oss: S\.oss \};", "    last3 = S.oss;")
s = cambia(s, r"^  // day/night: either the flat.*\n  const col = .*\n  eLL\.forEach\(\(\[la, lo\], i\) => \{\n    let t;\n    if \(faro\).*\n    else \{ const a = altOf\(la, lo, \.\.\.sk\.sun\); t = (.*); \}\n",
           "  // giorno e notte misurati\n  const col = earthGeo.attributes.color;\n  eLL.forEach(([la, lo], i) => {\n    const a = altOf(la, lo, ...sk.sun), t = \\1;\n")
s = cambia(s, r"const SUNH = \(la, lo\) => place\(la, lo, 6, 0\.5, k\), MOONH = \(la, lo\) => place\(la, lo, 3\.2, 0\.5, k\);",
           "const SUNH = (la, lo) => place(la, lo, 6), MOONH = (la, lo) => place(la, lo, 3.2);")
s = cambia(s, r"^  spotLine\.visible = faro;\n  if \(faro\).*\n  \$\('faroLab'\).*\n", '')
s = cambia(s, r"place\(\.\.\.sk\.sun, 6, 0\.5, k\)", "place(...sk.sun, 6)")
s = cambia(s, r"place\(\.\.\.sk\.moon, 3\.2, 0\.5, k\)", "place(...sk.moon, 3.2)")
s = cambia(s, r"FIRM\(\.\.\.sk\.gp", "CIELO(...sk.gp")
s = cambia(s, r"segs\(eclLines, \[ecl\], FIRM\);", "segs(eclLines, [ecl], CIELO);")
s = cambia(s, r"FIRM\(o\.lat, o\.lon\)\], ax = \[E\(90, 0\), FIRM\(90, 0\), E\(-90, 0\), place\(-90, 0, 7\.5, -0\.3, k\)\];",
           "CIELO(o.lat, o.lon)], ax = [E(90, 0), CIELO(90, 0), E(-90, 0), CIELO(-90, 0)];")
s = cambia(s, r"^  // the same Sun, seen from the observer.*\n", '')
s = cambia(s, r"^  const dS = discKm.*nm = ", "  const nm = ")
s = cambia(s, r"^const FIRM = .*$", "const CIELO = (la, lo) => v3(la, lo).multiplyScalar(7);")
s = cambia(s, r"^\$\('piatto'\)\.oninput.*\n\['mScala', 'mRot'\].*\n", '')
s = cambia(s, r"^  if \(vis\(4\)\) panelMoon\(sk\);\n", '')
mappe.write_text(s)

# La guida richiamava immagini di Wikimedia: qui la rete è chiusa, restano i collegamenti.
guida = dst / "www/guida.html"
s = guida.read_text()
s = cambia(s, r'<img src="https://[^"]*"[^>]*>', '', 14)
guida.write_text(s)

# Due opzioni del faro che nessuno legge più.
s = mappe.read_text()
s = cambia(s, r"faro: L\.sole && m < 0\.02 && S\.centro === 'geo', ", '')
s = cambia(s, r"faro: true, ", '')
mappe.write_text(s)

s = mappe.read_text()
s = cambia(s, r"const CV = \[0, 1, 2, 3, 4\]\.map", "const CV = [0, 1, 2, 3].map")
s = cambia(s, r"CV\.slice\(0, 4\)\.forEach", "CV.forEach")
mappe.write_text(s)

# .gitignore di Nuova Cronologia escludeva three.module.js (cartella "build"): controlliamo che ci sia.
assert (dst / "www/vendor/three/build/three.module.js").stat().st_size > 1_000_000, "manca three.module.js"

# La fotografia della Luna (CC BY-SA) serviva solo al riquadro tolto e alla pagina d'indice: l'app ha il suo elenco.
s = mappe.read_text()
s = cambia(s, r"^const moonImg = new Image\(\); moonImg\.src = 'luna\.jpg';\nconst MI = .*\nconst tychoXY = .*\n", '')
mappe.write_text(s)
mobile = dst / "www/mobile.js"
s = mobile.read_text()
s = cambia(s, r"^  const home = document\.createElement\('a'\); home\.href = 'index\.html';.*\n  if \(document\.querySelector\('link\[data-app\]'\)\) bar\.appendChild\(home\);\n", '')
mobile.write_text(s)
for nome in ["index.html", "luna.jpg", "tre_quarti.png", "retro.png", "meccanismo_luna.png"]:
    (dst / "www" / nome).unlink()
for f in (dst / "www").glob("*.html"):
    for nome in ["index.html", "luna.jpg", "tre_quarti.png", "retro.png", "meccanismo_luna.png"]:
        assert nome not in f.read_text(), f"{f.name} usa ancora {nome}"

# Gli avvisi di licenza viaggiano con i file: la licenza MIT chiede che il testo accompagni ogni copia.
mit = (pathlib.Path(sys.argv[1]) / "LICENSE").read_text()
assert mit.startswith("MIT License") and "Nuova Cronologia contributors" in mit
testo = mit.split("\n\n", 2)[2]
(dst / "LICENZE.txt").write_text(f"""Sezione Cronologia di Ortix Calendario: da dove vengono le sue parti.

1. Calcoli, feste, disegni dei widget e pagine (orologio, astrolabio, mappa, guida)
   Dall'app Nuova Cronologia e da fomenko-calendar, adattati. Licenza MIT.
   Copyright (c) 2026 Nuova Cronologia contributors
   Copyright (c) 2026 Fomenko calendar contributors

2. three.js r170 (www/vendor/three). Licenza MIT.
   Copyright (c) 2010-2024 Three.js Authors
   https://github.com/mrdoob/three.js

3. Coste (land.json, www/mappe_terre.json): Natural Earth, pubblico dominio.
   https://www.naturalearthdata.com

4. Città e coordinate (zone1970.tab): tz database della IANA, pubblico dominio.
   https://www.iana.org/time-zones

Modelli 3D (.glb) e figure della guida (.svg, .png) sono disegnati dagli script di Nuova Cronologia.

Testo della licenza MIT, valido per i punti 1 e 2:

{testo}""")
