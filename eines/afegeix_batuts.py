#!/usr/bin/env python3
"""Afegeix a receptes.json els batuts de webs de receptes que hi ha a eines/batuts_webs.json
(des del 27/12/2026, apartat Batuts de maite TV). Només hi posa els que encara no hi són
(per adreça) i actualitza el nombre de receptes de cada web. Els passos no es desen mai (només els del llibre, escrits amb paraules nostres).

Ús: python3 eines/afegeix_batuts.py receptes.json
"""
import json
import pathlib
import sys

aqui = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(aqui))
import ingredients as ING  # noqa: E402

NOMS = {"llibre": ("Llibre «Smoothies» de Fern Green", "", "ca"), "ninja": ("Receptes de Ninja", "sharkninja.com.au", "en"), "marmiton": ("Marmiton", "www.marmiton.org", "fr"), "giallozafferano": ("GialloZafferano", "ricette.giallozafferano.it", "it")}


def main():
    fitxer = sys.argv[1] if len(sys.argv) > 1 else "receptes.json"
    d = json.load(open(fitxer, encoding="utf-8"))
    bat = json.load(open(aqui / "batuts_webs.json", encoding="utf-8"))["receptes"]
    # Ninja i el llibre es reescriuen sencers a cada versió (així s'hi apliquen els canvis i les baixes)
    PROPIS = {"ninja", "llibre"}
    d["receptes"] = [r for r in d["receptes"] if r.get("web") not in PROPIS]
    per = {r["url"]: r for r in d["receptes"]}
    nous = 0
    for b in bat:
        if b["url"] in per:
            # Ja hi era: s'hi posa el nom traduït si la recepta encara és en l'original
            r = per[b["url"]]
            if b.get("nom_or") and r.get("nom") == b.get("nom_or"):
                r["nom"], r["nom_or"] = b["nom"], b["nom_or"]
            continue
        d["receptes"].append(ING.afegeix(dict(b)))
        nous += 1
    webs = {w["id"]: w for w in d.get("webs", [])}
    for r in d["receptes"]:
        if r["web"] not in webs:
            nom, dom, ll = NOMS.get(r["web"], (r["web"], "", "es"))
            webs[r["web"]] = {"id": r["web"], "nom": nom, "domini": dom, "llengua": ll, "estat": "ok", "receptes": 0}
            d.setdefault("webs", []).append(webs[r["web"]])
    compte = {}
    for r in d["receptes"]:
        compte[r["web"]] = compte.get(r["web"], 0) + 1
    for w in d["webs"]:
        if w["id"] in compte:
            w["receptes"] = compte[w["id"]]
    json.dump(d, open(fitxer, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    print(f"batuts: {nous} afegits de {len(bat)}; {len(d['receptes'])} receptes en total")


if __name__ == "__main__":
    main()
