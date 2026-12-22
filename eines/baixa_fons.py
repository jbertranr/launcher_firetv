#!/usr/bin/env python3
"""Baixa de Wikimedia Commons les fotos de fons de Vilassar de Mar (eines/fons.json),
les redueix a 1920 px i les desa a app/src/main/assets/web/fons/ amb fons.json
(nom, autor i llicència, que la pantalla mostra a la cantonada), miniatures _m.jpg
i fons.js per a la pantalla.
Ús: python3 eines/baixa_fons.py   (cal Pillow)"""
import io, json, os, sys, time, urllib.parse, urllib.request
from PIL import Image, ImageOps

UA = "CuinaLauncherBot/0.10 (https://jbertranr.github.io/launcher_firetv/)"
ARREL = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DESTI = os.path.join(ARREL, "app/src/main/assets/web/fons")
import shutil
shutil.rmtree(DESTI, ignore_errors=True)
os.makedirs(DESTI, exist_ok=True)
llista, fet = json.load(open(os.path.join(ARREL, "eines/fons.json"), encoding="utf-8")), []
for f in llista:
    sortida = os.path.join(DESTI, f["id"] + ".jpg")
    url = "https://commons.wikimedia.org/wiki/Special:FilePath/" + urllib.parse.quote(f["fitxer"]) + "?width=1920"
    for intent in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            dades = urllib.request.urlopen(req, timeout=60).read()
            im = ImageOps.exif_transpose(Image.open(io.BytesIO(dades))).convert("RGB")
            im.thumbnail((1920, 1080 * 2))
            im.save(sortida, "JPEG", quality=82, optimize=True, progressive=True)
            mini = im.copy(); mini.thumbnail((480, 480))
            mini.save(os.path.join(DESTI, f["id"] + "_m.jpg"), "JPEG", quality=78, optimize=True)
            fet.append({k: f[k] for k in ("id", "nom", "autor", "llicencia")} | {
                "font": "https://commons.wikimedia.org/wiki/File:" + urllib.parse.quote(f["fitxer"])})
            print("ok", f["id"], im.size, os.path.getsize(sortida) // 1024, "kB")
            break
        except Exception as e:  # noqa: BLE001
            print("reintent", f["id"], e, file=sys.stderr)
            time.sleep(10 * (intent + 1))
    time.sleep(3)
json.dump(fet, open(os.path.join(DESTI, "fons.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
# La pantalla es carrega des de file:// i no pot llegir JSON: també en fem un .js
with open(os.path.join(DESTI, "fons.js"), "w", encoding="utf-8") as js:
    js.write("window.FONS = " + json.dumps(fet, ensure_ascii=False) + ";\n")
print(len(fet), "fotos")
