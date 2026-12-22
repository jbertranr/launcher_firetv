#!/usr/bin/env python3
"""Llista de canals de televisió que es poden veure en obert per internet.

Font: TDTChannels (https://www.tdtchannels.com, recull públic d'emissions
oficials dels canals). Només s'agafen els canals amb emissió HLS (.m3u8),
que el reproductor de Cuina pot obrir. Escriu canals.json.
Ús: python3 eines/canals.py SORTIDA.json
"""
import json, os, sys, urllib.request

FONT = "https://www.tdtchannels.com/lists/tv.json"
UA = "CuinaLauncher/0.15 (+https://jbertranr.github.io/launcher_firetv/)"
GRUPS = [("Cataluña", "Catalunya"), ("Generalistas", "Generalistes"), ("Informativos", "Informatius"),
         ("Infantiles", "Infantils"), ("Deportivos", "Esports")]
# Grups nous fets a mà: nom del grup a Cuina -> (àmbit de TDTChannels, noms dels canals que s'hi agafen)
TRIA = [
    ("Sèries i cinema", "Eventuales", ["Somos Cine (RTVE)", "Cuéntame (RTVE)", "La Promesa (RTVE)",
                                       "Al cielo con ella (RTVE)", "Cocina (RTVE)", "¡HOLA! Play"]),
    ("Documentals i cultura", "Int. Otros", ["Classic Arts Showcase", "Bloomberg Originals", "Tastemade",
                                             "Fashion TV", "AKC TV Dogs", "ServusTV WetterPanorama"]),
    ("Notícies en castellà", None, []),
    ("Europa", "Int. Europa", ["ARD Das Erste Alemania", "WDR Westdeutscher Alemania", "NDR Niedersachsen Alemania",
                               "BR Bayerischer Alemania", "Tagesschau24 Alemania", "La7 Italia", "San Marino RTV",
                               "RÚV Islandia"]),
    ("Notícies internacionals", "Int. Europa", ["CNN Internacional", "Sky News Reino Unido", "Bloomberg Europe",
                                                "TRT World Turquía", "TVE Internacional Europa", "Star TVE Europa"]),
]
EXTRA = os.path.join(os.path.dirname(os.path.abspath(__file__)), "canals_extra.json")

dades = json.loads(urllib.request.urlopen(urllib.request.Request(FONT, headers={"User-Agent": UA}), timeout=60).read())
ambits = {}
for c in dades["countries"]:
    for a in c["ambits"]:
        ambits.setdefault(a["name"], {"channels": []})["channels"].extend(a["channels"])
extra = json.load(open(EXTRA, encoding="utf-8"))
sortida, vistos = [], set()

def canal(ch):
    urls = [o["url"] for o in ch.get("options", []) if o.get("format") == "m3u8" and o.get("url", "").startswith("https://")]
    n = ch["name"].lower()
    if not urls or ch["name"] in vistos or "radio" in n or "ràdio" in n or "rne" in n:
        return None
    vistos.add(ch["name"])
    return {"nom": ch["name"], "logo": ch.get("logo") or "", "urls": urls[:3], "web": ch.get("web") or ""}

for clau, nom in GRUPS:
    canals = [x for x in (canal(ch) for ch in ambits.get(clau, {}).get("channels", [])) if x]
    if canals:
        sortida.append({"nom": nom, "canals": canals})
for nom, clau, noms in TRIA:
    per_nom = {ch["name"]: ch for ch in ambits.get(clau, {}).get("channels", [])} if clau else {}
    canals = [x for x in (canal(per_nom[n]) for n in noms if n in per_nom) if x]
    # Treu el país del nom ("La7 Italia" -> "La7") perquè ja és dins del grup
    for c in canals:
        for pais in (" Alemania", " Italia", " Islandia", " Reino Unido", " Turquía"):
            if c["nom"].endswith(pais): c["nom"] = c["nom"][: -len(pais)]
        c["nom"] = c["nom"].replace(" (RTVE)", "")
    canals += [c for c in extra.get(nom, []) if c["nom"] not in vistos]
    if canals:
        sortida.append({"nom": nom, "canals": canals})
# Logotips de tots els canals d'Espanya (també dels que no emeten per internet), per a les rajoles de l'antena
logos = {}
for c in dades["countries"]:
    if c["name"] != "Spain": continue
    for a in c["ambits"]:
        for ch in a["channels"]:
            if ch.get("logo"): logos.setdefault(ch["name"], ch["logo"])
json.dump({"font": "TDTChannels i canals oficials", "grups": sortida, "logos": logos}, open(sys.argv[1], "w", encoding="utf-8"), ensure_ascii=False)
print(sum(len(g["canals"]) for g in sortida), "canals en", len(sortida), "grups")
