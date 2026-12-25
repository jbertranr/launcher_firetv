#!/usr/bin/env python3
"""Puntuació de qualitat de les receptes (0 a 10), des del 25/12/2026.

Per a cada recepta de receptes.json llegeix la web original (dades schema.org/Recipe
o, si no n'hi ha, el text de la pàgina) i en calcula una nota amb cinc criteris:

  1. Completesa (35 %): hi ha passos, cada ingredient surt als passos, els passos
     són prou llargs per al nombre d'ingredients, diu per a quantes persones és.
  2. Temps coherent (20 %): el temps declarat no és molt menor que la suma dels
     minuts que diuen els passos; forn amb menys de 15 minuts, malament.
  3. Tècnica i ingredients (25 %): productes preparats (pastilles de brou, sobres,
     salsa de pot...), títols d'esquer, i el microones només quan el plat sencer
     s'hi fa sense que el títol ho digui (com un biquini). Un pas auxiliar al
     microones no resta res.
  4. Fotos i vídeos de la web original (10 %): foto del plat, vídeo, fotos dels passos.
  5. Opinió de la gent (10 %): puntuació dels usuaris, si en té 5 vots o més.
     Si no en té, el pes es reparteix entre els altres quatre.

Sense passos llegibles la nota màxima és 3 (a la tele no es pot seguir al mode cuina).

Desa a cada recepta: "q" (nota amb un decimal), "qm" (fins a 2 motius curts en català, només si la nota és menor de 8),
"qv" (versió de les regles) i "qd" (data). Els passos no es desen mai (el repositori és públic).
Si la web no respon, la recepta es queda sense nota i es torna a provar al recull següent.

Ús: python3 eines/valora_receptes.py receptes.json [--minuts N] [--refes N]
  --minuts: temps màxim de la passada (per defecte 150); --refes: receptes ja puntuades
  que es tornen a llegir (les més velles), per si la web ha canviat (per defecte 150).
Només fa servir la biblioteca estàndard de Python.
"""
import html, json, re, sys, threading, time
from datetime import datetime, timezone
import recull_receptes as RR

VERSIO = 1
PAUSA = 1.5

def net(t):
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", str(t or "")))).strip()


def passos_de(ins):
    out, imgs = [], 0
    def rec(x):
        nonlocal imgs
        if isinstance(x, str):
            out.extend(s for s in re.split(r"\n+", net(x)) if s.strip())
        elif isinstance(x, list):
            for y in x:
                rec(y)
        elif isinstance(x, dict):
            if x.get("image"):
                imgs += 1
            if "itemListElement" in x:
                rec(x["itemListElement"])
            else:
                out.append(net(x.get("text") or x.get("name")))
    rec(ins)
    return [p for p in out if p], imgs


def minuts_iso(d):
    m = re.match(r"P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?", str(d or ""))
    if not m or not any(m.groups()):
        return None
    a, b, c = (int(x or 0) for x in m.groups())
    return a * 1440 + b * 60 + c


UNITATS = r"(min\w*|minut\w*|h|hr|hrs|hora\w*|heure\w*|ora|ore|hour\w*)"
def temps_als_passos(t):
    s = 0
    for n1, n2, u in re.findall(r"(\d+)(?:\s*(?:-|a|à|o|ou|y|i|e)\s*(\d+))?\s*" + UNITATS + r"\b", t):
        n = int(n2 or n1)
        if n > 600:
            continue
        s += n if u.startswith("min") else n * 60
    if re.search(r"toda la noche|tota la nit|toute la nuit|tutta la notte|overnight", t):
        s += 480
    return s


MICRO = r"micro-?ond|microones|microonde"
AUXILIAR = (r"fundir|derretir|fondre|fondu|sciogl|templar|tebi|escalf|calentar|réchauff|chauff|scald|lait|leche|llet|latte|"
            r"brodo|bouillon|caldo|brou|mantequilla|mantega|beurre|burro|chocolate|xocolata|chocolat|cioccolato|gelatina|gélatine")
DRECERES = [
    (r"pastilla de caldo|pastilla d.?brou|cubito|dado da brodo|dado di brodo|cube de bouillon|cube or|bouillon cube|avecrem|maggi", "pastilla de brou"),
    (r"sobre de (sopa|salsa|levadura qu)|sopa de sobre|sachet de (soupe|sauce)|busta di", "sobre preparat"),
    (r"preparado (para|de)|preparato per|préparation pour", "preparat comercial"),
    (r"salsa de bote|tomate frito de bote|sauce en pot|sugo pronto", "salsa de pot"),
    (r"pur[eé] instant|pur[eé] en copos|flocons de pur[eé]e|pur[eè] istantaneo", "puré instantani"),
    (r"surimi", "surimi"),
]
ESQUER = r"truco|olv[ií]date|te enseño|nunca m[aá]s|no volver[aá]s|el secreto|ni te imaginas|sin salpicaduras|astuce|segreto|trucchetto|el truc|oblida't"
PARAULES_BUIDES = set("""de del la las los el un una y o en con para por al a d les els i amb per du des le et au aux ou di e il lo gli
da in ml g gr kg cl dl l cucharada cucharadas cucharadita cucharaditas cuchara cullerada cullerades cullaradeta gram grams unidades
unidad taza tazas vaso pizca pessic cuillère cuillères soupe café pincée verre sachet cucchiaio cucchiai cucchiaino pizzico grande
grandes petit petite petits gros grosse fresco fresca fresc medio mitja demi bien gusto gust sal sale poivre pebre pimienta peu
some para unes uns tasse tasses""".split())


def paraules_clau(linia):
    return [x for x in re.findall(r"[a-záàéèíïóòúüñçâêîôûëœ]+", linia.lower()) if len(x) >= 4 and x not in PARAULES_BUIDES]


def busca_recepta(o):
    return RR.busca_recepta(o)


def seccio_html(pag, titols):
    """Text d'una secció de la pàgina: des d'un títol (h2-h4) que digui alguna de les paraules fins al títol
    següent; si queda massa curt (subtítols dins la secció), fins al h2 següent."""
    cap = r"<h[2-4][^>]*>(?:(?!</h[2-4]>).){0,200}?(?:" + titols + r")(?:(?!</h[2-4]>).)*</h[2-4]>"
    for fi in (r"<h[1-4][^>]*>", r"<h[12][^>]*>"):
        for m in re.finditer(cap + r"(.*?)(?=" + fi + r"|$)", pag, re.S | re.I):
            if len(net(m.group(1)).split()) > 25:
                return m.group(1)[:20000]
    return ""


def dades_pagina(pag):
    """Torna (recepta schema.org o {}, passos, imatges dels passos, ingredients, si els passos venen del text)."""
    d = None
    for bloc in re.findall(r'<script[^>]+application/ld\+json[^>]*>(.*?)</script>', pag, re.S | re.I):
        try:
            d = busca_recepta(json.loads(bloc.strip(), strict=False))
        except ValueError:
            continue
        if d:
            break
    d = d or {}
    passos, imgs = passos_de(d.get("recipeInstructions"))
    ingr = d.get("recipeIngredient") or []
    ingr = [net(x) for x in ([ingr] if isinstance(ingr, str) else ingr) if net(x)]
    de_text = False
    if not passos:   # llista marcada com a instruccions (<ol class="instrucciones">...)
        m = re.search(r'<(ol|ul|div)[^>]+(?:class|itemprop)="[^"]*(?:instruc|instruction|steps|method|elaboraci|preparaci|procedimiento)[^"]*"[^>]*>(.*?)</\1>', pag, re.S | re.I)
        if m:
            passos = [net(x) for x in re.findall(r"<li[^>]*>(.*?)</li>", m.group(2), re.S | re.I) if net(x)]
            de_text = bool(passos)
    if not passos:
        t = net(seccio_html(pag, r"paso a paso|c[oó]mo hacer|preparaci[oó]n|elaboraci[oó]|instrucciones|pr[eé]paration|procedimento|preparazione|com es fa|procediment"))
        if len(t.split()) > 25:
            passos = [x for x in re.split(r"(?<=[.!?])\s+", t) if x]
            de_text = True
    if not ingr:
        m = re.search(r'<(ul|ol)[^>]+class="[^"]*ingredient[^"]*"[^>]*>(.*?)</\1>', pag, re.S | re.I)
        if m:
            ingr = [net(x) for x in re.findall(r"<li[^>]*>(.*?)</li>", m.group(2), re.S | re.I) if net(x)][:60]
    if not ingr:
        s = seccio_html(pag, r"ingredient")
        ingr = [net(x) for x in re.findall(r"<li[^>]*>(.*?)</li>", s, re.S | re.I) if net(x)][:60]
    return d, passos, imgs, ingr, de_text


def puntua(r, pag):
    d, P, imgp, I, de_text = dades_pagina(pag)
    if not d and not P:
        if len(pag) < 30000 and re.search(r"one moment|un moment|loader|captcha|cloudflare|access denied", pag[:3000], re.I):
            return None   # pantalla d'espera o de bloqueig: es torna a provar al recull següent
        return {"q": 2.0, "qm": ["la web no té els passos en un format que es pugui llegir"]}
    tp = " ".join(P).lower()
    nom = (net(d.get("name")) or r.get("nom_or") or r.get("nom") or "").lower()
    motius = []
    # 1. Completesa
    if not P:
        c = 0
        motius.append("sense passos")
    else:
        usats = tot = 0
        for linia in I:
            w = paraules_clau(linia)
            if not w:
                continue
            tot += 1
            if any(x[:5] in tp for x in w):
                usats += 1
        cob = usats / tot if tot else 0.5
        nparaules, ni = len(tp.split()), max(len(I), 1)
        det = min(1, nparaules / (14 * ni))
        c = 10 * (0.45 * cob + 0.35 * det + 0.1 * (len(I) >= 2) + 0.1 * bool(d.get("recipeYield") or r.get("racions")))
        if tot and cob < 0.6:
            motius.append(f"{tot - usats} de {tot} ingredients no surten als passos")
        if det < 0.6:
            motius.append(f"passos molt curts ({nparaules} paraules per a {ni} ingredients)")
    # 2. Temps
    dec = minuts_iso(d.get("totalTime")) or ((minuts_iso(d.get("prepTime")) or 0) + (minuts_iso(d.get("cookTime")) or 0)) or r.get("minuts")
    tps = temps_als_passos(tp)
    if not dec:
        t = 5
        motius.append("no diu quant temps cal")
    else:
        t = 10
        if tps and dec < 0.6 * tps:
            t = max(0, 10 * dec / (0.6 * tps) - 2)
            motius.append(f"diu {dec} min però els passos en sumen {tps}")
        if re.search(r"\bhorn|horno|\bfour\b|forno", tp) and dec < 15:
            t = min(t, 4)
            motius.append("forn amb menys de 15 min en total")
    # 3. Tècnica i ingredients
    k = 10
    text_ing = tp + " " + " ".join(I).lower()
    if not re.search(MICRO, nom) and 0 < len(P) <= 4 and any(re.search(MICRO, p.lower()) and not re.search(AUXILIAR, p.lower()) for p in P):
        k -= 1
        motius.append("el plat es fa al microones")
    for patro, text in DRECERES:
        if re.search(patro, text_ing):
            k -= 1.5
            motius.append("producte preparat: " + text)
    if re.search(ESQUER, nom) or nom.count("!") or nom.count("¡"):
        k -= 1.5
        motius.append("títol d'esquer")
    k = max(0, k)
    # 4. Fotos i vídeos
    foto = bool(d.get("image") or r.get("foto"))
    video = bool(d.get("video")) or bool(re.search(r"youtube(-nocookie)?\.com/embed|<video|player\.vimeo|dailymotion\.com/embed|jwplayer|brightcove", pag, re.I))
    m = 10 * (0.5 * foto + 0.3 * video + 0.2 * (imgp > 0))
    if not foto:
        motius.append("sense foto")
    # 5. Opinió de la gent
    ag = d.get("aggregateRating") or {}
    o = None
    try:
        nv = int(float(ag.get("ratingCount") or ag.get("reviewCount") or 0))
        val, mx = float(ag.get("ratingValue") or 0), float(ag.get("bestRating") or 5)
        if nv >= 5 and val and mx:
            o = max(0, min(10, (val / mx * 5 - 2.5) / 2.5 * 10))
            if o < 5:
                motius.append(f"mal valorada per la gent ({val:g} de {mx:g})")
    except (TypeError, ValueError, AttributeError):
        pass
    pesos = {"c": .35, "t": .20, "k": .25, "m": .10, "o": .10}
    v = {"c": c, "t": t, "k": k, "m": m, "o": o}
    if o is None:
        del pesos["o"]
    nota = sum(pesos[x] * v[x] for x in pesos) / sum(pesos.values())
    if not P:
        nota = min(nota, 3)
    nota = round(nota, 1)
    # Els motius només es desen quan la nota no és bona, perquè el fitxer no creixi gaire a la tele
    return {"q": nota, "qm": motius[:2]} if nota < 8 and motius else {"q": nota}


def main():
    fitxer = sys.argv[1] if len(sys.argv) > 1 else "receptes.json"
    minuts = float(sys.argv[sys.argv.index("--minuts") + 1]) if "--minuts" in sys.argv else 150
    refes = int(sys.argv[sys.argv.index("--refes") + 1]) if "--refes" in sys.argv else 150
    dades = json.load(open(fitxer, encoding="utf-8"))
    rec = dades["receptes"]
    avui = datetime.now(timezone.utc).strftime("%Y-%m-%d")
    pendents = [r for r in rec if r.get("qv") != VERSIO or "q" not in r]
    velles = sorted((r for r in rec if r.get("qv") == VERSIO and "q" in r), key=lambda r: r.get("qd", ""))[:refes]
    feina = {}
    for r in pendents + velles:
        domini = re.sub(r"^https?://([^/]+).*", r"\1", r.get("url", ""))
        if domini:
            feina.setdefault(domini, []).append(r)
    fins = time.time() + minuts * 60
    compte = {"fetes": 0, "errors": 0}
    bloqueig = threading.Lock()
    RR.PAUSA = PAUSA

    def fil(domini, llista):
        seguits = 0
        for r in llista:
            if time.time() > fins or seguits >= 15:   # 15 errors seguits: la web no respon, es deixa per la propera
                break
            pag = RR.baixa(r["url"], domini)
            if not pag:
                seguits += 1
                with bloqueig:
                    compte["errors"] += 1
                continue
            seguits = 0
            try:
                res = puntua(r, pag)
            except Exception as e:  # noqa: BLE001
                print(f"   avís puntuant {r['url'][:80]}: {e}", file=sys.stderr)
                continue
            if res is None:
                continue
            r.pop("qm", None)
            r.update(res, qv=VERSIO, qd=avui)
            with bloqueig:
                compte["fetes"] += 1

    fils = [threading.Thread(target=fil, args=(dm, ll), daemon=True) for dm, ll in feina.items()]
    for f in fils:
        f.start()
    for f in fils:
        f.join(max(1, fins - time.time() + 60))
    amb = [r["q"] for r in rec if "q" in r]
    print(f"Puntuació: {compte['fetes']} receptes llegides ({len(pendents)} pendents, {len(velles)} per refer), "
          f"{compte['errors']} errors; {len(amb)} de {len(rec)} amb nota, mitjana {sum(amb) / max(len(amb), 1):.1f}, "
          f"{sum(1 for q in amb if q < 5)} per sota de 5", file=sys.stderr)
    with open(fitxer, "w", encoding="utf-8") as f:
        json.dump(dades, f, ensure_ascii=False, separators=(",", ":"))


if __name__ == "__main__":
    main()
