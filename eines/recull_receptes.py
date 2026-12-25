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
    # Les franceses i les italianes van a part: vegeu MON i recull_mon()
]

CATALA = 400       # receptes per web en català (les de castellà van amb --max i --tope)

# Receptes franceses i italianes (des del 24/12/2026): no es recorren webs senceres, sinó
# la llista de plats de receptes_mon.json (nom i resum en català fets a mà). La primera
# tanda entra de cop; dels plats marcats "cua" n'entren CUA_SETMANA per llengua a cada recull.
MON = "receptes_mon.json"
CUA_SETMANA = 5
TRAD_MAX = 4000    # caràcters que es poden enviar al traductor gratuït en un recull (un a un)
MASSIU_PER_TANDA = int(__import__("os").environ.get("MASSIU", "900"))   # receptes noves per llengua en cada recull, fins a arribar a l'objectiu
TRAD_PER_TANDA = 2000    # receptes per llengua que es tradueixen en cada recull
_trad = {"usats": 0}
CATEGORIES = {"plat principal": "Plat principal", "plats principaux": "Plat principal", "dessert": "Postres", "desserts": "Postres",
              "entrée": "Entrant", "entree": "Entrant", "accompagnement": "Acompanyament", "amuse-gueule": "Aperitiu",
              "sauce": "Salsa", "boisson": "Beguda", "confiserie": "Llaminadures", "primi piatti": "Primer plat",
              "secondi piatti": "Segon plat", "dolci": "Postres", "antipasti": "Entrant", "piatti unici": "Plat únic",
              "contorni": "Acompanyament", "lievitati": "Masses fermentades", "salse e sughi": "Salsa", "torte salate": "Coca salada"}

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


def vots_de(r):
    ag = r.get("aggregateRating") or {}
    try:
        return int(float(ag.get("ratingCount") or ag.get("reviewCount") or 0))
    except (TypeError, ValueError):
        return 0


def llegeix_recepta(url, web, vots=False):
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
            **({"vots": vots_de(r), "passos": bool(r.get("recipeInstructions"))} if vots else {}),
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


def tradueix(text, de):
    """Traducció automàtica gratuïta al català, sense clau: primer el traductor web de Google
    (adreça pública translate.googleapis.com), i si falla, MyMemory. Torna None si no pot."""
    text = (text or "").strip()[:450]
    if not text or _trad["usats"] + len(text) > TRAD_MAX:
        return None
    _trad["usats"] += len(text)
    u = "https://translate.googleapis.com/translate_a/single?" + urllib.parse.urlencode(
        {"client": "gtx", "sl": de, "tl": "ca", "dt": "t", "q": text})
    try:
        d = json.loads(baixa(u, "translate.googleapis.com") or "")
        t = "".join(x[0] for x in d[0] if x and x[0])
        if t:
            return t
    except (ValueError, TypeError, IndexError):
        pass
    u = "https://api.mymemory.translated.net/get?" + urllib.parse.urlencode({"q": text, "langpair": de + "|ca"})
    try:
        d = json.loads(baixa(u, "api.mymemory.translated.net") or "")
        t = (d.get("responseData") or {}).get("translatedText") or ""
        if d.get("responseStatus") == 200 and t and "MYMEMORY WARNING" not in t.upper():
            return html.unescape(t)
    except ValueError:
        pass
    return None


def tradueix_lots(textos, de):
    """Tradueix molts textos curts alhora (una línia cadascun, fins a 1.400 caràcters per petició).
    Torna una llista amb el text traduït o None on no s'ha pogut."""
    out, i, errors = [None] * len(textos), 0, 0
    while i < len(textos) and errors < 6:
        lot = []
        while i < len(textos) and (not lot or sum(len(textos[j]) + 1 for j in lot) + len(textos[i]) < 1400):
            lot.append(i); i += 1
        q = "\n".join(re.sub(r"\s+", " ", textos[j])[:450] for j in lot)
        u = "https://translate.googleapis.com/translate_a/single?" + urllib.parse.urlencode(
            {"client": "gtx", "sl": de, "tl": "ca", "dt": "t", "q": q})
        try:
            d = json.loads(baixa(u, "translate.googleapis.com") or "")
            ls = "".join(x[0] for x in d[0] if x and x[0]).split("\n")
        except (ValueError, TypeError, IndexError):
            ls = []
        if len(ls) == len(lot):
            for j, t in zip(lot, ls):
                out[j] = t.strip() or None
            errors = 0
        else:
            errors += 1
            time.sleep(20 * errors)
    return out


def recull_massiu(mon, velles, ja, receptes_altres, noves):
    """Receptes franceses i italianes trobades als sitemaps fins a arribar a objectiu_total
    (decisió de l'usuari del 25/12/2026: 5.000 receptes en total). Nom i resum es tradueixen
    automàticament; si la traducció falla es queden en l'original i es reprova al recull següent."""
    objectiu = int(mon.get("objectiu_total") or 0)
    ara = receptes_altres + sum(len(v) for v in velles.values()) + sum(len(v) for v in noves.values())
    falten = objectiu - ara
    fonts = mon.get("massiu") or []
    if falten <= 0 or not fonts:
        return
    per_llengua = {}
    for f in fonts:
        per_llengua.setdefault(f["llengua"], []).append(f)
    quota = -(-falten // len(per_llengua))
    for ll, llista in per_llengua.items():
        quota_ll = min(quota, MASSIU_PER_TANDA)
        for f in llista:
            if quota_ll <= 0:
                break
            web = next(w for w in mon["webs"] if w["id"] == f["web"])
            rob = baixa(f"https://{web['domini']}/robots.txt", web["domini"])
            rp = urllib.robotparser.RobotFileParser(); rp.parse((rob or "").splitlines())
            if rob is None or not senyal_cerca(rob):
                continue
            patro, urls = re.compile(f["patro"]), []
            for sm in f["sitemaps"]:
                xml = baixa(sm, web["domini"]) or ""
                urls += [u for u in llocs(xml) if patro.search(u) and u not in ja and rp.can_fetch(UA, u)]
            random.Random("massiu" + web["id"]).shuffle(urls)
            print(f"   {web['nom']}: {len(urls)} adreces candidates, en calen {quota_ll}", file=sys.stderr)
            trobades, intents = [], 0
            for u in urls:
                if len(trobades) >= quota_ll or intents >= quota_ll * 4:
                    break
                intents += 1
                r = llegeix_recepta(u, web, vots=True)
                if not r or not r.get("foto") or not r.get("passos") or (r.get("vots") or 0) < f.get("vots_min", 0):
                    continue
                r.pop("passos", None); r.pop("vots", None)
                r["nom_or"] = netja_nom(r["nom"])
                r["categoria"] = CATEGORIES.get((r.get("categoria") or "").strip().lower())
                if re.match(r"\s*Recette de .*meilleure recette", r.get("resum") or "", re.I):
                    r["resum"] = ""  # Marmiton hi posa sempre el mateix text de propaganda
                r["ingredients"] = []  # per estalviar espai a la tele: el filtre fa servir "ing"
                r["web"] = web["id"]; r["tp"] = True
                ja.add(u); trobades.append(r)
            quota_ll -= len(trobades)
            noves[web["id"]].extend(trobades)
            print(f"   {web['nom']}: {len(trobades)} receptes noves (de {intents} provades)", file=sys.stderr)


def tradueix_pendents(receptes_mon, llengua_web):
    """Tradueix nom i resum de les receptes marcades "tp" (traducció pendent)."""
    for ll in set(llengua_web.values()):
        rs = [r for r in receptes_mon if r.get("tp") and llengua_web.get(r["web"]) == ll][:TRAD_PER_TANDA]
        if not rs:
            continue
        tr = tradueix_lots([r["nom_or"] for r in rs] + [r.get("resum") or "-" for r in rs], ll)
        n, fetes = len(rs), 0
        for k, r in enumerate(rs):
            nom, resum = tr[k], tr[n + k]
            if nom and (resum or not r.get("resum")):
                r["nom"] = text_net(nom[:1].upper() + nom[1:], 120)
                if r.get("resum"):
                    r["resum"] = text_net(resum, 220)
                r.pop("tp", None); fetes += 1
        print(f"   traduïdes {fetes} de {n} receptes ({ll})", file=sys.stderr)


def netja_nom(nom):
    return re.sub(r"\s*[:|-]\s*(la )?(meilleure|vraie|ricetta|recette).*$", "", nom, flags=re.I)[:80]


def recull_mon(anterior, receptes, webs):
    """Afegeix les receptes franceses i italianes de la llista MON."""
    import os
    try:
        mon = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), MON), encoding="utf-8"))
    except (OSError, ValueError) as e:
        print(f"sense {MON}: {e}", file=sys.stderr)
        return
    per_domini = {w["domini"]: w for w in mon["webs"]}
    velles = {w["id"]: list(anterior.get(w["id"], [])) for w in mon["webs"]}
    ja = {r["url"] for v in velles.values() for r in v}
    robots, noves = {}, {w["id"]: [] for w in mon["webs"]}
    cua = {}
    for p in mon["plats"]:
        if not p.get("url") or p["url"] in ja:
            continue
        if p.get("cua"):
            cua[p["ll"]] = cua.get(p["ll"], 0) + 1
            if cua[p["ll"]] > CUA_SETMANA:
                continue
        domini = urllib.parse.urlparse(p["url"]).netloc
        web = per_domini.get(domini)
        if not web:
            continue
        if domini not in robots:
            rob = baixa(f"https://{domini}/robots.txt", domini)
            rp = urllib.robotparser.RobotFileParser(); rp.parse((rob or "").splitlines())
            robots[domini] = rp if rob is not None and senyal_cerca(rob) else None
        rp = robots[domini]
        if not rp or not rp.can_fetch(UA, p["url"]):
            continue
        r = llegeix_recepta(p["url"], web)
        if not r:
            print(f"   no s'ha pogut llegir {p['url']}", file=sys.stderr)
            continue
        r["nom_or"] = netja_nom(r["nom"])
        r["categoria"] = CATEGORIES.get((r.get("categoria") or "").strip().lower())
        r["nom"] = p["nom"]
        if p.get("resum"):
            r["resum"] = p["resum"]
        else:
            t = tradueix(r.get("resum"), web["llengua"])
            if t:
                r["resum"] = text_net(t, 220)
            else:
                r["resum_or"] = True  # es tornarà a provar de traduir en el proper recull
        r["web"] = web["id"]
        noves[web["id"]].append(r)
    if "--sense-massiu" not in sys.argv:
        recull_massiu(mon, velles, ja, len(receptes), noves)
    llengua_web = {w["id"]: w["llengua"] for w in mon["webs"]}
    tradueix_pendents([r for v in list(noves.values()) + list(velles.values()) for r in v], llengua_web)
    # Resums que no es van poder traduir: es torna a provar
    for v in velles.values():
        for r in v:
            if r.get("resum_or"):
                w = next((x for x in mon["webs"] if x["id"] == r["web"]), None)
                t = tradueix(r.get("resum"), w["llengua"]) if w else None
                if t:
                    r["resum"] = text_net(t, 220); r.pop("resum_or", None)
    for w in mon["webs"]:
        totes = noves[w["id"]] + velles[w["id"]]
        receptes.extend(totes)
        print(f"== {w['nom']}: {len(noves[w['id']])} receptes noves, {len(totes)} en total", file=sys.stderr)
        webs.append({**{k: w[k] for k in ("id", "nom", "domini", "llengua")}, "estat": "ok", "receptes": len(totes)})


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
    if "--web" not in sys.argv or "mon" in sys.argv:
        recull_mon(anterior, receptes, webs)
    for rc in receptes:
        ING.afegeix(rc)
    out = {"actualitzat": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "webs": webs, "receptes": receptes}
    with open(sortida, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print(f"Desat {sortida}: {len(receptes)} receptes de {sum(1 for w in webs if w['receptes'])} webs", file=sys.stderr)


if __name__ == "__main__":
    main()
