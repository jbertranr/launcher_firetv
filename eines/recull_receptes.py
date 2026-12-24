#!/usr/bin/env python3
"""Recull de receptes per al launcher de la cuina.

Per a cada web de la llista WEBS:
  1. llegeix robots.txt i respecta'l (si no deixa entrar, el web se salta);
  2. busca receptes als sitemaps del web;
  3. obre cada recepta (amb pausa entre peticions) i en llegeix les dades
     estructurades schema.org/Recipe (JSON-LD): nom, resum, foto, temps,
     ingredients i categoria;
  4. desa-ho tot a receptes.json.

Ús: python3 eines/recull_receptes.py SORTIDA.json [--max N] [--anterior URL|FITXER] [--tope N] [--web id ...]
  --max: receptes noves per web en aquesta passada; --tope: màxim guardat per web;
  --anterior: recull previ, se'n mantenen les receptes (el recull creix cada setmana).
Només fa servir la biblioteca estàndard de Python.
"""
import gzip, html, json, random, re, sys, time, urllib.parse, urllib.request
import urllib.robotparser
import ingredients as ING
from datetime import datetime, timezone

UA = "LauncherCuinaBot/0.8 (+https://jbertranr.github.io/launcher_firetv/)"
PAUSA = 2.0          # segons mínims entre peticions al mateix web
TEMPS_MAX = 25       # segons per petició

# nom visible, domini, patró d'adreça de recepta, sitemaps (si robots no en diu)
WEBS = [
    # Cuina.cat, de baixa el 23/12/2026: les receptes demanen subscripció i a la tele no es poden llegir.
    # {"id": "cuinacat", "nom": "Cuina.cat", "domini": "www.cuina.cat",
    #  "patro": r"cuina\.cat/receptes/.+_117\.html$", "llengua": "ca",
    #  "sitemaps": ["https://www.cuina.cat/sitemap.xml"]},
    {"id": "tv3cuines", "nom": "Cuines (TV3)", "domini": "www.3cat.cat",
     "patro": r"3cat\.cat/tv3/cuines/recepta/", "llengua": "ca",
     "sitemaps": ["https://www.3cat.cat/sitemap-3cat/ultimes-receptes/", "https://www.3cat.cat/sitemap-3cat/recepta/"]},
    {"id": "novachef", "nom": "Novachef", "domini": "receptes.novachef.cat",
     "patro": r"receptes\.novachef\.cat/receptes/[a-z0-9-]+$", "llengua": "ca"},
    {"id": "receptari", "nom": "Receptari.cat", "domini": "receptari.cat",
     "patro": r"receptari\.cat/[a-z0-9-]+/?$", "llengua": "ca"},
    {"id": "gourmet", "nom": "El Gourmet Català", "domini": "www.elgourmetcatala.cat",
     "patro": r"elgourmetcatala\.cat/recepta-[a-z0-9-]+/?$", "llengua": "ca", "meta": True,
     "sitemaps": ["https://www.elgourmetcatala.cat/sitemap_index.xml"]},
    {"id": "receptes", "nom": "Receptes.cat", "domini": "www.receptes.cat",
     "patro": r"receptes\.(cat|org)/recepta/", "llengua": "ca",
     "sitemaps": ["https://www.receptes.cat/sitemap.xml"]},
    {"id": "directo", "nom": "Directo al Paladar", "domini": "www.directoalpaladar.com",
     "patro": r"directoalpaladar\.com/recetas-", "llengua": "es"},
    {"id": "hogarmania", "nom": "Hogarmanía", "domini": "www.hogarmania.com",
     "patro": r"hogarmania\.com/cocina/recetas/.+\.html$", "llengua": "es"},
    {"id": "peque", "nom": "PequeRecetas", "domini": "www.pequerecetas.com",
     "patro": r"pequerecetas\.com/receta/", "llengua": "es"},
    {"id": "anna", "nom": "Anna Recetas Fáciles", "domini": "www.annarecetasfaciles.com",
     "patro": r"annarecetasfaciles\.com/[^/]+/?$", "llengua": "es"},
    {"id": "casera", "nom": "Cocina Casera", "domini": "cocina-casera.com",
     "patro": r"cocina-casera\.com/[a-z0-9-]+/?$", "llengua": "es"},
    {"id": "sbieta", "nom": "Recetas de Sbieta", "domini": "www.recetasdesbieta.com",
     "patro": r"recetasdesbieta\.com/[a-z0-9-]+/?$", "llengua": "es"},
    {"id": "javi", "nom": "Javi Recetas", "domini": "javirecetas.com",
     "patro": r"javirecetas\.com/[a-z0-9-]+/?$", "llengua": "es"},
]

CATALA = 400       # receptes per web en català (les de castellà van amb --max i --tope)

_ultima = {}


def baixa(url, domini):
    """Petició HTTP amb pausa per web. Torna text o None."""
    espera = PAUSA - (time.time() - _ultima.get(domini, 0))
    if espera > 0:
        time.sleep(espera)
    _ultima[domini] = time.time()
    req = urllib.request.Request(url, headers={
        "User-Agent": UA, "Accept-Language": "ca,es;q=0.8",
        "Accept-Encoding": "gzip"})
    try:
        with urllib.request.urlopen(req, timeout=TEMPS_MAX) as r:
            dades = r.read(6_000_000)
            if r.headers.get("Content-Encoding") == "gzip" or url.endswith(".gz"):
                try:
                    dades = gzip.decompress(dades)
                except OSError:
                    pass
            return dades.decode("utf-8", "replace")
    except Exception as e:  # noqa: BLE001
        print(f"   avís: {url[:90]}: {str(e)[:80]}", file=sys.stderr)
        return None


def llocs(xml):
    return [html.unescape(u.strip()) for u in re.findall(r"<loc>\s*(.*?)\s*</loc>", xml, re.S)]


def senyal_cerca(robots_txt):
    """Respecta Content-Signal (Cloudflare): si diu search=no, no hi entrem."""
    for linia in (robots_txt or "").splitlines():
        if linia.lower().startswith("content-signal:") and re.search(r"search\s*=\s*no", linia, re.I):
            return False
    return True


def adreces_receptes(web, robots, maxim):
    """Recorre sitemaps (índexs inclosos) fins a tenir prou adreces de receptes."""
    patro = re.compile(web["patro"])
    pendents = list(web.get("sitemaps") or []) or list(robots.site_maps() or []) or [
        f"https://{web['domini']}/sitemap_index.xml", f"https://{web['domini']}/sitemap.xml"]
    vistos, trobades = set(), []
    # Prioritza sitemaps que semblen de receptes o d'entrades
    while pendents and len(vistos) < 14 and len(trobades) < 3000:
        sm = pendents.pop(0)
        if sm in vistos:
            continue
        vistos.add(sm)
        xml = baixa(sm, web["domini"])
        if not xml:
            continue
        urls = llocs(xml)
        if "<sitemapindex" in xml:
            fills = [u for u in urls if not re.search(r"(categor|tag|author|autor|page|video|image|imagen|news|noticia)", u, re.I)]
            fills.sort(key=lambda u: (not re.search(r"(recet|recept|post|receta)", u, re.I)))
            pendents = fills[:12] + pendents
            continue
        for u in urls:
            if patro.search(u) and robots.can_fetch(UA, u) and u not in trobades:
                trobades.append(u)
    # Barreja (llavor = setmana) per no quedar-nos sempre amb les mateixes
    random.Random(datetime.now().strftime("%G-%V") + web["id"]).shuffle(trobades)
    return trobades


def text_net(t, maxim=None):
    if not t:
        return ""
    if isinstance(t, list):
        t = " ".join(str(x) for x in t)
    t = re.sub(r"<[^>]+>", " ", html.unescape(str(t)))
    t = re.sub(r"\s+", " ", t).strip()
    if maxim and len(t) > maxim:
        t = t[:maxim].rsplit(" ", 1)[0] + "…"
    return t


def minuts(durada):
    m = re.match(r"P(?:\d+D)?T?(?:(\d+)H)?(?:(\d+)M)?", str(durada or ""))
    if not m or not (m.group(1) or m.group(2)):
        return None
    return int(m.group(1) or 0) * 60 + int(m.group(2) or 0)


def imatge(v):
    if isinstance(v, list):
        v = v[0] if v else None
    if isinstance(v, dict):
        v = v.get("url") or v.get("contentUrl")
    return v if isinstance(v, str) and v.startswith("http") else None


def busca_recepta(obj):
    if isinstance(obj, list):
        for o in obj:
            r = busca_recepta(o)
            if r:
                return r
    elif isinstance(obj, dict):
        tipus = obj.get("@type")
        if tipus == "Recipe" or (isinstance(tipus, list) and "Recipe" in tipus):
            return obj
        for clau in ("@graph", "mainEntity", "itemListElement"):
            if clau in obj:
                r = busca_recepta(obj[clau])
                if r:
                    return r
    return None


def llegeix_recepta(url, web):
    pag = baixa(url, web["domini"])
    if not pag:
        return None
    for bloc in re.findall(r'<script[^>]+application/ld\+json[^>]*>(.*?)</script>', pag, re.S | re.I):
        try:
            dades = json.loads(bloc.strip(), strict=False)
        except ValueError:
            continue
        r = busca_recepta(dades)
        if not r or not r.get("name"):
            continue
        crus = r.get("recipeIngredient") or []
        if isinstance(crus, str):
            crus = [crus]
        ingr = [text_net(i, 60) for i in crus][:15]
        # Ingredients nets per al filtre, a partir de la llista sencera (abans de retallar-la)
        ing = ING.extreu([text_net(i) for i in crus] + [text_net(r.get("name"))]) if crus else None
        temps = minuts(r.get("totalTime")) or (
            (minuts(r.get("prepTime")) or 0) + (minuts(r.get("cookTime")) or 0)) or None
        cat = r.get("recipeCategory")
        if isinstance(cat, list):
            cat = cat[0] if cat else ""
        resum = r.get("description")
        if not resum:
            m = re.search(r'<meta[^>]+(?:name="description"|property="og:description")[^>]+content="([^"]*)"', pag, re.I) \
                or re.search(r'<meta[^>]+content="([^"]*)"[^>]+(?:name="description"|property="og:description")', pag, re.I)
            resum = m.group(1) if m else ""
        return {
            "nom": text_net(r.get("name"), 120),
            "resum": text_net(resum, 220),
            "url": url,
            "foto": imatge(r.get("image")),
            "minuts": temps,
            "racions": text_net(r.get("recipeYield"), 30) or None,
            "categoria": text_net(cat, 40) or None,
            "ingredients": ingr,
            **({"ing": ing, "ingc": True} if ing is not None else {}),
        }
    if web.get("meta"):
        # Web sense dades de recepta: només títol, resum i foto de la pàgina
        def meta(nom):
            m = re.search(r'<meta[^>]+property="og:%s"[^>]+content="([^"]*)"' % nom, pag, re.I)
            return html.unescape(m.group(1)) if m else ""
        nom = re.sub(r"\s*[-|]\s*El Gourmet Catal.*$", "", meta("title"))
        if nom:
            return {"nom": text_net(nom, 120), "resum": text_net(meta("description"), 220), "url": url,
                    "foto": meta("image") or None, "minuts": None, "racions": None, "categoria": None,
                    "ingredients": []}
    return None


def main():
    sortida = sys.argv[1] if len(sys.argv) > 1 else "receptes.json"
    maxim = int(sys.argv[sys.argv.index("--max") + 1]) if "--max" in sys.argv else 40
    anterior = {}
    if "--anterior" in sys.argv:
        font = sys.argv[sys.argv.index("--anterior") + 1]
        try:
            if font.startswith("http"):
                txt = urllib.request.urlopen(urllib.request.Request(font, headers={"User-Agent": UA}), timeout=30).read().decode()
            else:
                txt = open(font, encoding="utf-8").read()
            for r in json.loads(txt).get("receptes", []):
                anterior.setdefault(r["web"], []).append(r)
        except Exception as e:  # noqa: BLE001
            print(f"sense recull anterior: {e}", file=sys.stderr)
    tope = int(sys.argv[sys.argv.index("--tope") + 1]) if "--tope" in sys.argv else 200
    llista = [w for w in WEBS if "--web" not in sys.argv or w["id"] in sys.argv]
    webs, receptes = [], []
    for web in llista:
        print(f"== {web['nom']}", file=sys.stderr)
        rob = baixa(f"https://{web['domini']}/robots.txt", web["domini"])
        if rob is None:  # de vegades la web tarda: un segon intent
            time.sleep(10)
            rob = baixa(f"https://{web['domini']}/robots.txt", web["domini"])
        rp = urllib.robotparser.RobotFileParser()
        rp.parse((rob or "").splitlines())
        if rob is None or not rp.can_fetch(UA, f"https://{web['domini']}/") or not senyal_cerca(rob):
            print("   robots.txt no deixa entrar o no respon: se salta", file=sys.stderr)
            velles = anterior.get(web["id"], []) if rob is None else []
            receptes.extend(velles)
            webs.append({**{k: web[k] for k in ("id", "nom", "domini", "llengua")},
                         "estat": "sense resposta" if rob is None else "sense permís", "receptes": len(velles)})
            continue
        global PAUSA
        pausa_web = max(PAUSA, float(rp.crawl_delay(UA) or 0))
        PAUSA, desa = pausa_web, PAUSA
        urls = adreces_receptes(web, rp, maxim)
        print(f"   {len(urls)} adreces candidates", file=sys.stderr)
        # Webs en català: se'n guarden més (en aquest cas, fins a CATALA receptes)
        max_web = max(maxim, CATALA) if web["llengua"] == "ca" else maxim
        tope_web = max(tope, CATALA) if web["llengua"] == "ca" else tope
        velles = anterior.get(web["id"], [])
        ja = {r["url"] for r in velles}
        max_web = max(maxim, tope_web - len(velles)) if web["llengua"] == "ca" else max_web
        # Receptes velles sense ingredients nets complets: se'n tornen a llegir unes quantes
        refes = int(sys.argv[sys.argv.index("--reprocessa") + 1]) if "--reprocessa" in sys.argv else 0
        # (només les webs en català: les castellanes es queden amb la llista que ja tenien)
        if refes and not web.get("meta") and web["llengua"] == "ca":
            fetes = 0
            for i, v in enumerate(velles):
                if fetes >= refes:
                    break
                if v.get("ingc"):
                    continue
                fetes += 1
                nova = llegeix_recepta(v["url"], web)
                if nova:
                    nova["web"] = web["id"]
                    velles[i] = nova
            print(f"   {fetes} receptes velles tornades a llegir", file=sys.stderr)
        noves, intents = [], 0
        for u in urls:
            if len(noves) >= max_web or intents >= max_web * 2 + 5:
                break
            if u in ja:
                continue
            intents += 1
            r = llegeix_recepta(u, web)
            if r:
                r["web"] = web["id"]
                noves.append(r)
        PAUSA = desa
        totes = (noves + velles)[:tope_web]
        receptes.extend(totes)
        print(f"   {len(noves)} receptes noves, {len(totes)} en total", file=sys.stderr)
        webs.append({**{k: web[k] for k in ("id", "nom", "domini", "llengua")}, "estat": "ok", "receptes": len(totes)})
    for rc in receptes:
        ING.afegeix(rc)
    out = {"actualitzat": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "webs": webs, "receptes": receptes}
    with open(sortida, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print(f"Desat {sortida}: {len(receptes)} receptes de {sum(1 for w in webs if w['receptes'])} webs", file=sys.stderr)


if __name__ == "__main__":
    main()
