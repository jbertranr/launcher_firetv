#!/usr/bin/env python3
"""Ingredients nets per al filtre de Receptes de maite TV.

Converteix les llistes d'ingredients tal com venen de les webs («200 g de xocolata
negra», «2 dientes de ajo») en una llista curta de noms unificats en català
(«xocolata», «all»), perquè la tele pugui filtrar sense processar res.

Funciona amb regles i un diccionari (sense cap servei de fora):
  - es treuen accents, majúscules i signes;
  - cada ingredient del diccionari té les seves formes en català i en castellà;
  - una forma acabada en «=» ha de ser la paraula sencera (amb plural o sense),
    les altres valen com a començament de paraula («pebrot» troba «pebrots»).
Les receptes que no porten llista d'ingredients es miren pel nom,
i queden marcades amb "ingn": true (aproximat).

Ús: python3 eines/ingredients.py receptes.json   (hi afegeix el camp "ing")
"""
import json, re, sys, unicodedata

# nom en català: formes que el troben (sense accents)
DICCIONARI = {
    # Verdures i hortalisses
    "patata": ["patata", "papa="], "ceba": ["ceba", "cebeta", "cebolla", "cebolleta"],
    "all": ["all=", "alls=", "ajo=", "ajos=", "dents d'all", "dientes de ajo"],
    "tomàquet": ["tomaquet", "tomate", "tomatito"], "pebrot": ["pebrot", "pimiento", "pimenton=", "pebre vermell"],
    "carbassó": ["carbasso", "calabacin"], "carbassa": ["carbassa", "calabaza"], "albergínia": ["albergini", "berenjena"],
    "pastanaga": ["pastanag", "zanahoria"], "porro": ["porro", "puerro"], "api": ["api=", "apio="],
    "espinacs": ["espinac", "espinaca"], "bròquil": ["broquil", "brocoli"], "coliflor": ["coliflor"],
    "col": ["col=", "cols=", "repollo", "berza"], "enciam": ["enciam", "lechuga"], "cogombre": ["cogombre", "pepino"],
    "carxofa": ["carxof", "alcachof"], "espàrrecs": ["esparrec", "esparrag"], "mongeta tendra": ["mongeta tendra", "mongetes tendres", "judia verde", "judias verdes"],
    "pèsols": ["pesol", "guisant", "guisante"], "bolets": ["bolet", "seta", "xampinyo", "champinon", "rovello", "niscalo", "cep=", "ceps=", "trompeta", "camagroc", "moixernon", "shiitake", "boletus"],
    "moniato": ["moniato", "boniato"], "remolatxa": ["remolatx", "remolacha"], "nap": ["nap=", "naps=", "nabo"],
    "blat de moro": ["blat de moro", "maiz", "panis"], "alvocat": ["alvocat", "aguacate"], "olives": ["oliva", "aceituna"],
    "escarola": ["escarola"], "rúcula": ["rucula"], "julivert": ["julivert", "perejil"], "alfàbrega": ["alfabrega", "albahaca"],
    "coriandre": ["coriandre", "cilantro"], "menta": ["menta=", "hierbabuena", "herba-sana"], "romaní": ["romani", "romero"],
    "farigola": ["farigola", "tomillo", "frigola"], "llorer": ["llorer", "laurel"], "gingebre": ["gingebre", "jengibre"],
    # Llegums, cereals i pasta
    "arròs": ["arros", "arroz"], "pasta": ["pasta=", "macarron", "espagueti", "spaghetti", "tallarin", "fideu", "fideo", "lasanya", "lasana", "canelo", "canelon", "raviol", "tagliatelle", "penne", "fusilli"],
    "cigrons": ["cigro", "garbanzo"], "llenties": ["llentia", "llenties", "lenteja"], "mongetes": ["mongetes seques", "mongeta blanca", "mongetes blanques", "fesol", "alubia", "judia blanca", "frijol"],
    "farina": ["farina", "harina"], "pa": ["pa=", "pan=", "panets", "pa ratllat", "pan rallado", "molla de pa", "miga de pan"],
    "cuscús": ["cuscus"], "quinoa": ["quinoa"], "civada": ["civada", "avena"],
    # Carn
    "pollastre": ["pollastre", "pollo", "pit de pollastre", "pechuga"], "gall dindi": ["gall dindi", "pavo"],
    "porc": ["porc=", "cerdo", "llom", "lomo", "costella de porc", "secret", "presa iberica", "galta", "carrillada"],
    "vedella": ["vedella", "ternera", "bou=", "buey", "vaca="], "xai": ["xai=", "cordero"], "conill": ["conill", "conejo"],
    "ànec": ["anec", "pato"], "botifarra": ["botifarr", "butifarr"], "pernil": ["pernil", "jamon"], "cansalada": ["cansalada", "panceta", "bacon", "beicon", "tocino"],
    "xoriço": ["xoric", "chorizo"], "carn picada": ["carn picada", "carne picada"], "salsitxa": ["salsitx", "salchich"], "fetge": ["fetge", "higado"],
    # Peix i marisc
    "bacallà": ["bacalla", "bacalao"], "tonyina": ["tonyina", "atun"], "salmó": ["salmo=", "salmon"], "lluç": ["lluc=", "merluza"],
    "sardines": ["sardin"], "anxoves": ["anxova", "anxoves", "anchoa", "seito", "boqueron"], "rap": ["rap=", "rape"], "orada": ["orada", "dorada"],
    "llobarro": ["llobarro", "lubina"], "verat": ["verat", "caballa"], "calamars": ["calamar", "calamarsets", "chipiron"], "sèpia": ["sepia"],
    "pop": ["pop=", "pulpo"], "gambes": ["gamba", "gambo", "llagostin", "langostino"], "musclos": ["musclo", "mejillon"],
    "cloïsses": ["cloiss", "almeja"], "escamarlans": ["escamarla", "cigala"], "peix blanc": ["peix blanc", "pescado blanco"],
    "brou de peix": ["brou de peix", "fumet", "caldo de pescado", "caldo de peix"],
    # Ous i làctics
    "ous": ["ou=", "ous=", "huevo", "rovell", "yema", "clara d'ou", "claras"], "llet": ["llet", "leche"],
    "nata": ["nata=", "crema de llet", "crema de leche"], "mantega": ["mantega", "mantequilla"], "iogurt": ["iogurt", "yogur"],
    "formatge": ["formatge", "queso", "parmesa", "parmesano", "mozzarella", "mato", "brossat", "ricotta", "mascarpone", "feta=", "rocafort", "gorgonzola", "emmental", "gruyere"],
    # Fruita i fruits secs
    "poma": ["poma=", "pomes=", "manzana"], "pera": ["pera=", "peres="], "llimona": ["llimona", "limon", "llima", "lima="], "taronja": ["taronja", "naranja"],
    "plàtan": ["platan", "platano"], "maduixes": ["maduix", "fresa", "freson"], "préssec": ["pressec", "melocoton"], "albercoc": ["albercoc", "albaricoque"],
    "síndria": ["sindria", "sandia"], "meló": ["melo=", "melon="], "figues": ["figa", "figues", "higo"], "raïm": ["raim", "uva="],
    "pinya": ["pinya=", "pina=", "anana"], "mango": ["mango"], "cireres": ["cirer", "cereza"], "nous": ["nou=", "nous=", "nuez", "nueces"],
    "ametlles": ["ametll", "almendra"], "avellanes": ["avellan"], "pinyons": ["pinyo", "pinon"], "panses": ["pansa", "panses", "pasa=", "pasas="],
    "castanyes": ["castany", "castana"], "coco": ["coco=", "coco ratllat"],
    # Rebost
    "oli d'oliva": ["oli=", "aceite"], "sal": ["sal=", "sal fina", "sal grossa"], "sucre": ["sucre", "azucar"], "mel": ["mel=", "miel="],
    "xocolata": ["xocolat", "chocolat", "cacau", "cacao"], "vi": ["vi=", "vino", "cava=", "moscatell", "conyac", "brandi", "rom="], "cervesa": ["cervesa", "cerveza"],
    "vinagre": ["vinagre"], "mostassa": ["mostass", "mostaza"], "llevat": ["llevat", "levadura", "impulsor"], "canyella": ["canyella", "canela"],
    "safrà": ["safra", "azafran"], "comí": ["comi=", "comino"], "curri": ["curri", "curry"], "pebre": ["pebre=", "pebre negre", "pimienta"],
    "nyora": ["nyora", "nora="], "bitxo": ["bitxo", "guindilla", "chile="], "salsa de soja": ["soja", "soya"], "tofu": ["tofu"],
    "brou": ["brou", "caldo"], "gelatina": ["gelatina", "coletta", "agar"], "vainilla": ["vainilla"],
}

def norm(t):
    t = unicodedata.normalize("NFD", (t or "").lower())
    t = "".join(c for c in t if unicodedata.category(c) != "Mn")
    t = t.replace("’", "'").replace("·", "")
    return " " + re.sub(r"[^a-zñ' ]+", " ", t) + " "


def _patro(forma):
    sencera = forma.endswith("=")
    f = re.escape(forma.rstrip("=")).replace(r"\ ", r"\s+")
    return re.compile(r"(?<![a-zñ])" + f + (r"(?:s|es)?(?![a-zñ])" if sencera else ""))


PATRONS = [(nom, [_patro(norm(f).strip() + ("=" if f.endswith("=") else "")) for f in formes]) for nom, formes in DICCIONARI.items()]


def extreu(textos):
    t = norm(" | ".join(textos))
    # «oli d'oliva» és oli, no olives
    t = re.sub(r"\b(oli d'oliva|oli de oliva|aceite de oliva)\b", " oli ", t)
    trobats = [nom for nom, pats in PATRONS if any(p.search(t) for p in pats)]
    # «brou de peix» ja diu «brou»; «oli d'oliva» no ha de sortir per «olives»
    if "brou de peix" in trobats and "brou" in trobats:
        trobats.remove("brou")
    return sorted(trobats)


def afegeix(recepta):
    if recepta.get("ingc") and "ing" in recepta:
        return recepta  # ja es va treure de la llista sencera, en recollir-la
    ingr = [i for i in (recepta.get("ingredients") or []) if i]
    if ingr:
        recepta["ing"] = extreu(ingr + [recepta.get("nom") or ""])
        recepta.pop("ingn", None)
    else:
        recepta["ing"] = extreu([recepta.get("nom") or ""])  # el resum sovint parla d'altres coses
        recepta["ingn"] = True
    return recepta


def main():
    fitxer = sys.argv[1] if len(sys.argv) > 1 else "receptes.json"
    d = json.load(open(fitxer, encoding="utf-8"))
    for r in d["receptes"]:
        afegeix(r)
    json.dump(d, open(fitxer, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    amb = sum(1 for r in d["receptes"] if r.get("ing") and not r.get("ingn"))
    print(len(d["receptes"]), "receptes;", amb, "amb ingredients de la llista,",
          sum(1 for r in d["receptes"] if r.get("ingn")), "pel nom")


if __name__ == "__main__":
    main()
