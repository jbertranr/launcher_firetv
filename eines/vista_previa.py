"""Genera la vista prèvia: un sol HTML amb la pantalla de la tele (16:9) i un
comandament a sota, per mirar-la des del mòbil o l'ordinador sense Android.

Ús: python3 eines/vista_previa.py CARPETA
Escriu CARPETA/index.html (marc amb el comandament) i CARPETA/tv.html (la pantalla).
"""
import json
import pathlib
import sys

arrel = pathlib.Path(__file__).resolve().parent.parent
web = arrel / "app/src/main/assets/web"
pantalla = (web / "index.html").read_text(encoding="utf-8")
config = json.loads((web / "config.json").read_text(encoding="utf-8"))
versio = (arrel / "versio.txt").read_text(encoding="utf-8").strip()
injectat = ("<script>window.CONFIG_PREVIA = " + json.dumps(config, ensure_ascii=False)
            + "; window.VERSIO_PREVIA = " + json.dumps(versio + " (vista prèvia)") + ";</script>\n")
pantalla = pantalla.replace("<script>\n(function(){", injectat + "<script>\n(function(){", 1)

ICONA = {
    "a": '<path d="M12 7l6 7H6z"/>', "b": '<path d="M12 17l-6-7h12z"/>',
    "e": '<path d="M7 12l7-6v12z"/>', "d": '<path d="M17 12l-7 6V6z"/>',
}

def boto(cls, tecla, contingut, titol):
    return f'<button class="{cls}" data-k="{tecla}" aria-label="{titol}">{contingut}</button>'

def fletxa(dir_, tecla, titol):
    return boto("bt " + dir_, tecla, f'<svg viewBox="0 0 24 24">{ICONA[dir_]}</svg>', titol)

sortida = f"""<!DOCTYPE html>
<html lang="ca">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Launcher de la cuina · vista prèvia {versio}</title>
<meta name="claude:search" content="Vista prèvia de la pantalla d'inici d'un Fire TV per a la cuina: rajoles grans amb YouTube, receptes, navegador, ajustos i aplicacions. Es navega amb un comandament virtual de fletxes i OK sota una tele 16:9.">
<style>
*{{box-sizing:border-box;margin:0;padding:0}}
body{{background:#05070a;color:#c9d1d9;font-family:-apple-system,"Segoe UI",Roboto,Arial,sans-serif;
  min-height:100vh;display:flex;flex-direction:column;align-items:center;padding:16px 12px 28px;gap:18px}}
.cap{{width:100%;max-width:1100px;display:flex;justify-content:space-between;align-items:baseline;font-size:14px;color:#8b95a1}}
.cap b{{color:#eef1f4;font-weight:600;font-size:16px}}
.tele{{width:100%;max-width:1100px;aspect-ratio:16/9;border-radius:10px;overflow:hidden;
  border:6px solid #1b2128;box-shadow:0 10px 40px rgba(0,0,0,.6);background:#101418}}
.tele iframe{{width:100%;height:100%;border:0;display:block}}
.coman{{display:grid;grid-template-columns:repeat(3,64px);grid-template-rows:repeat(3,64px);gap:6px;
  background:#1b2128;padding:14px;border-radius:40px}}
.bt{{border:0;border-radius:50%;background:#2b343d;color:#eef1f4;display:flex;align-items:center;justify-content:center;
  font-size:16px;font-weight:600;cursor:pointer;-webkit-tap-highlight-color:transparent}}
.bt:active{{background:#3d4853}}
.bt svg{{width:26px;height:26px;fill:#eef1f4}}
.a{{grid-column:2;grid-row:1}} .e{{grid-column:1;grid-row:2}} .ok{{grid-column:2;grid-row:2;background:#f2a93b;color:#101418}}
.d{{grid-column:3;grid-row:2}} .b{{grid-column:2;grid-row:3}} .enr{{grid-column:1;grid-row:3;font-size:12px}}
.nota{{max-width:640px;text-align:center;font-size:13px;line-height:1.5;color:#8b95a1}}
</style>
</head>
<body>
<div class="cap"><b>Launcher de la cuina</b><span>Vista prèvia · versió {versio}</span></div>
<div class="tele"><iframe id="tv" title="Pantalla de la tele" src="tv.html?v={versio}"></iframe></div>
<div class="coman">
  {fletxa("a", "ArrowUp", "Amunt")}
  {fletxa("e", "ArrowLeft", "Esquerra")}
  {boto("bt ok", "Enter", "OK", "D'acord")}
  {fletxa("d", "ArrowRight", "Dreta")}
  {fletxa("b", "ArrowDown", "Avall")}
  {boto("bt enr", "Escape", "Enrere", "Enrere")}
</div>
<p class="nota">Fes servir el comandament de sota (o toca les rajoles). Aquí no s'obre res de debò: un avís diu què faria la tele.</p>
<script>
document.querySelectorAll(".coman .bt").forEach(function(b){{
  b.addEventListener("click", function(){{
    var w = document.getElementById("tv").contentWindow;
    w.document.dispatchEvent(new w.KeyboardEvent("keydown", {{key: b.dataset.k, bubbles: true}}));
  }});
}});
</script>
</body>
</html>
"""
dest = pathlib.Path(sys.argv[1])
dest.mkdir(parents=True, exist_ok=True)
(dest / "index.html").write_text(sortida, encoding="utf-8")
(dest / "tv.html").write_text(pantalla, encoding="utf-8")
import shutil
for carpeta in ("fons", "tele", "batuts"):
    if (web / carpeta).is_dir():
        shutil.copytree(web / carpeta, dest / carpeta, dirs_exist_ok=True)
print("Vista prèvia escrita a", dest)
