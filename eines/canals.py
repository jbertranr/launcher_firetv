#!/usr/bin/env python3
"""Llista de canals de televisió que es poden veure en obert per internet.

Font: TDTChannels (https://www.tdtchannels.com, recull públic d'emissions
oficials dels canals). Només s'agafen els canals amb emissió HLS (.m3u8),
que el reproductor de Cuina pot obrir. Escriu canals.json.
Ús: python3 eines/canals.py SORTIDA.json
"""
import json, sys, urllib.request

FONT = "https://www.tdtchannels.com/lists/tv.json"
UA = "CuinaLauncher/0.15 (+https://jbertranr.github.io/launcher_firetv/)"
GRUPS = [("Cataluña", "Catalunya"), ("Generalistas", "Generalistes"), ("Informativos", "Informatius"),
         ("Infantiles", "Infantils"), ("Deportivos", "Esports")]

dades = json.loads(urllib.request.urlopen(urllib.request.Request(FONT, headers={"User-Agent": UA}), timeout=60).read())
ambits = {a["name"]: a for c in dades["countries"] if c["name"] == "Spain" for a in c["ambits"]}
sortida, vistos = [], set()
for clau, nom in GRUPS:
    canals = []
    for ch in ambits.get(clau, {}).get("channels", []):
        urls = [o["url"] for o in ch.get("options", []) if o.get("format") == "m3u8" and o.get("url", "").startswith("https://")]
        n = ch["name"].lower()
        if not urls or ch["name"] in vistos or "radio" in n or "ràdio" in n or "rne" in n:
            continue
        vistos.add(ch["name"])
        canals.append({"nom": ch["name"], "logo": ch.get("logo") or "", "urls": urls[:3],
                       "web": ch.get("web") or ""})
    if canals:
        sortida.append({"nom": nom, "canals": canals})
json.dump({"font": "TDTChannels", "grups": sortida}, open(sys.argv[1], "w", encoding="utf-8"), ensure_ascii=False)
print(sum(len(g["canals"]) for g in sortida), "canals en", len(sortida), "grups")
