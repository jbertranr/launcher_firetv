#!/usr/bin/env python3
"""Genera app/src/main/assets/web/batuts/batuts.js amb els batuts i smoothies propis de maite TV.

Les dades són a eines/batuts_dades.py (escrites per a maite TV, no copiades de cap web,
per això sí que porten els passos). Els passos es fan per a una batedora de got individual
(Ninja): l'ordre d'omplir el got, quant triturar i com endur-se'l.

Ús: python3 eines/batuts.py   (cal tornar-lo a executar cada vegada que es canvien les dades)
"""
import json
import pathlib
import re
import sys
import unicodedata

aqui = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(aqui))
from batuts_dades import B, CATEGORIES  # noqa: E402
import ingredients as I  # noqa: E402

SORTIDA = aqui.parent / "app/src/main/assets/web/batuts/batuts.js"

# Ingredients que el diccionari general no té i que als batuts surten molt
EXTRA = {
    "kiwi": ["kiwi"], "nabius": ["nabius"], "gerds": ["gerds"], "mores": ["mores"], "fruits vermells": ["fruits vermells", "fruits del bosc"],
    "dàtils": ["dàtils"], "cafè": ["cafè", "cafès"], "cacau": ["cacau"], "llavors de xia": ["xia"], "cacauet": ["cacauet"],
    "beguda vegetal": ["beguda d'ametlles", "beguda de civada", "beguda de soja", "llet de coco"], "proteïna": ["proteïna"],
    "gelat": ["gelat"], "te": ["te negre", "te verd", "te matcha"], "espinacs": ["espinacs"], "quefir": ["quefir"],
    "mató": ["mató", "ricotta"], "llima": ["llima"], "magrana": ["magrana"], "mandarina": ["mandarines"], "raïm": ["raïm"],
    "caqui": ["caqui"], "papaia": ["papaia"], "fruita de la passió": ["fruites de la passió"], "aigua de coco": ["aigua de coco"],
    "cúrcuma": ["cúrcuma"], "kale": ["kale"], "nectarina": ["nectarines"],
}
LACTIS = re.compile(r"\b(llet|iogurt|iogurts|gelat|formatge|nata|quefir|mató|ricotta|flam|dolç de llet|galetes|torró|xocolata blanca|proteïna)\b")
NO_LACTIS = re.compile(r"llet de coco|iogurt de soja|beguda d")


def slug(t):
    t = unicodedata.normalize("NFD", t.lower())
    t = "".join(c for c in t if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9]+", "-", t).strip("-")


def llista(xs):
    xs = [x for x in xs if x]
    return xs[0] if len(xs) == 1 else ", ".join(xs[:-1]) + " i " + xs[-1]


def passos(ing, cat, tags, ex):
    per = {}
    for x in ing:
        per.setdefault(x[0], []).append(x[2:])
    p = list(ex.get("abans", []))
    fresc = per.get("F", [])
    if fresc:
        sencers = any(re.search(k, " ".join(fresc)) for k in ("dàtil", "ametll", "\\bnous\\b", "avellan", "anacard", "galet", "castany", "lichi"))
        p.append("Prepara els sòlids: renta i pela la fruita que ho necessiti i talla-la a trossos d'uns 2 cm"
                 + (" (els fruits secs, els dàtils i les galetes hi van sencers)" if sencers else "") + ". Necessites " + llista(fresc) + ".")
    ordre = []
    primer = (["els sòlids que has preparat"] if fresc else []) + per.get("V", [])
    if primer:
        ordre.append("primer " + llista(primer))
    mig = per.get("P", []) + per.get("Y", []) + per.get("L", [])
    if mig:
        ordre.append(("després " if ordre else "primer ") + llista(mig))
    fred = per.get("C", []) + per.get("G", [])
    if fred:
        ordre.append("i, al final, " + llista(fred))
    frase = ", ".join(ordre)
    p.append("Omple el got de la batedora en aquest ordre: " + frase + ". No passis de la ratlla de màxim del got.")
    dur = any(k in " ".join(fresc + per.get("P", [])) for k in ("dàtil", "ametll", "nous", "avellan", "anacard", "civada", "castany", "galet", "torró", "gingebre", "xocolata"))
    if cat == "bo":
        p.append("Enrosca-hi les fulles, gira el got i posa'l a la base. Tritura a polsades curtes, unes 8 o 10, i sacseja el got entre polsada i polsada: ha de quedar espès com un gelat. Si es queda encallat, afegeix-hi una cullerada més de líquid.")
    else:
        seg = 60 if (fred or per.get("V") or dur) else 40
        p.append(f"Enrosca-hi les fulles, gira el got i posa'l a la base. Tritura uns {seg} segons, fins que quedi ben fi. Si es queda encallat, atura, sacseja el got i torna-hi.")
    p.append("Tasta'l: si el vols més dolç, afegeix-hi una mica de mel o un dàtil; si és massa espès, un raig més de líquid, i tritura uns segons més.")
    if ex.get("nota"):
        p.append(ex["nota"])
    if cat == "bo":
        p.append("Aboca'l en un bol, posa-hi a sobre " + ex.get("dalt", "fruita tallada") + ", i menja-te'l de seguida amb cullera.")
    elif "f" in tags:
        p.append("Per endur-te'l a la feina: treu les fulles, posa-hi la tapa per emportar i guarda'l a la nevera. Aguanta bé fins a l'endemà; abans de beure'l, sacseja'l." + (" Si vols servir-ne dos gots, reparteix-lo abans de tapar-lo." if "2" in tags else ""))
    else:
        p.append("Serveix-lo de seguida, ben fred" + (": és millor acabat de fer." if fred else "."))
    return p


def nom_batut(nom):
    if re.match(r"(Batut|Bol|Granissat|Llimonada|Gaspatxo|Aigua|Pinya colada|Mango lassi|Matcha|Te |Moca|Llet daurada|Cafè|Xocolata desfeta|Esmorzar|Civada|Monstre|Arc |Panellets)", nom):
        return nom
    if nom.startswith("Verd "):
        return "Batut verd " + nom[5:]
    if nom.startswith("Proteic "):
        return "Batut proteic " + nom[8:]
    if nom.startswith("Pastís"):
        return "Batut de pastís" + nom[6:]
    return "Batut de " + nom[0].lower() + nom[1:]


def main():
    noms = {c[0]: c[1] for c in CATEGORIES}
    vist, out = set(), []
    for nom, cat, c1, c2, tags, resum, ing, ex in B:
        s = slug(nom)
        assert s not in vist, "nom repetit: " + nom
        vist.add(s)
        assert cat in noms, cat
        for x in ing:
            assert x[0] in "FVPLYCG" and x[1] == " ", (nom, x)
        textos = [x[2:] for x in ing]
        tot = " ".join(textos).lower()
        trobats = set(I.extreu(textos + [nom]))
        for k, formes in EXTRA.items():
            if any(re.search(r"(?<![a-zàèéíòóúç])" + re.escape(f) + r"(?![a-zàèéíòóúç])", tot + " | " + nom.lower()) for f in formes):
                trobats.add(k)
        if cat not in ("vd", "rf"):
            trobats.discard("sal")
        if "pinyons" not in tot:
            trobats.discard("pinyons")
        sense = not LACTIS.search(NO_LACTIS.sub(" ", tot))
        out.append({
            "nom": nom_batut(nom),
            "resum": resum,
            "url": "maitetv:batut/" + s,
            "web": "batuts",
            "categoria": noms[cat],
            "cat": cat,
            "col": [c1, c2],
            "minuts": ex.get("min", 5),
            "racions": "1 bol" if cat == "bo" else "2 gots" if "2" in tags else "1 got",
            "ingredients": textos,
            "passos": passos(ing, cat, tags, ex),
            "ing": sorted(trobats),
            "feina": "f" in tags,
            "sl": sense,
        })
    dades = {"categories": [{"id": c[0], "nom": c[1], "c": c[2]} for c in CATEGORIES], "receptes": out}
    SORTIDA.write_text("/* Generat per eines/batuts.py a partir d'eines/batuts_dades.py: no l'editis a mà */\nwindow.BATUTS = "
                       + json.dumps(dades, ensure_ascii=False, separators=(",", ":")) + ";\n", encoding="utf-8")
    print(len(out), "batuts;", sum(r["feina"] for r in out), "per a la feina;", sum(r["sl"] for r in out), "sense lactosa ->", SORTIDA)


if __name__ == "__main__":
    main()
