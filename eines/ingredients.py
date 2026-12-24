#!/usr/bin/env python3
"""Ingredients nets per al filtre de Receptes de maite TV.

Converteix les llistes d'ingredients tal com venen de les webs («200 g de xocolata
negra», «2 dientes de ajo») en una llista curta de noms unificats en català
(«xocolata», «all»), perquè la tele pugui filtrar sense processar res.

Funciona amb regles i un diccionari (sense cap servei de fora):
  - es treuen accents, majúscules i signes;
  - cada ingredient del diccionari té les seves formes en català, castellà,
    francès i italià (aquestes dues des del 24/12/2026);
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
    "patata": ["patata", "papa=", "pomme de terre", "pommes de terre", "patate", "patata"], "ceba": ["ceba", "cebeta", "cebolla", "cebolleta", "oignon", "echalote", "cipoll", "scalogn"],
    "all": ["all=", "alls=", "ajo=", "ajos=", "dents d'all", "dientes de ajo", "ail=", "gousse d'ail", "aglio="],
    "tomàquet": ["tomaquet", "tomate", "tomatito", "tomat", "pomodor", "passata", "pelati", "concentre de tomate"], "pebrot": ["pebrot", "pimiento", "pimenton=", "pebre vermell", "poivron", "peperon="],
    "carbassó": ["carbasso", "calabacin", "courgette", "zucchin"], "carbassa": ["carbassa", "calabaza", "potiron", "citrouille", "courge", "zucca="], "albergínia": ["albergini", "berenjena", "aubergine", "melanzan"],
    "pastanaga": ["pastanag", "zanahoria", "carotte", "carota", "carote"], "porro": ["porro", "puerro", "poireau", "porri="], "api": ["api=", "apio=", "celeri", "sedano"],
    "espinacs": ["espinac", "espinaca", "epinard", "spinaci"], "bròquil": ["broquil", "brocoli"], "coliflor": ["coliflor"],
    "col": ["col=", "cols=", "repollo", "berza", "chou=", "choux=", "cavolo", "cavolfiore"], "enciam": ["enciam", "lechuga", "laitue", "salade verte", "lattuga"], "cogombre": ["cogombre", "pepino"],
    "carxofa": ["carxof", "alcachof", "artichaut", "carciof"], "espàrrecs": ["esparrec", "esparrag"], "mongeta tendra": ["mongeta tendra", "mongetes tendres", "judia verde", "judias verdes", "haricots verts", "haricot vert", "fagiolini"],
    "pèsols": ["pesol", "guisant", "guisante", "petits pois", "petit pois", "piselli"], "bolets": ["bolet", "seta", "xampinyo", "champinon", "rovello", "niscalo", "cep=", "ceps=", "trompeta", "camagroc", "moixernon", "shiitake", "boletus", "champignon", "girolle", "cepe", "morille", "funghi", "fungo", "porcini", "champignons de paris"],
    "moniato": ["moniato", "boniato"], "remolatxa": ["remolatx", "remolacha"], "nap": ["nap=", "naps=", "nabo"],
    "blat de moro": ["blat de moro", "maiz", "panis"], "alvocat": ["alvocat", "aguacate"], "olives": ["oliva", "aceituna", "olive", "olive nere", "olive verdi"],
    "escarola": ["escarola"], "rúcula": ["rucula"], "julivert": ["julivert", "perejil", "persil", "prezzemolo"], "alfàbrega": ["alfabrega", "albahaca", "basilic", "basilico"],
    "coriandre": ["coriandre", "cilantro"], "menta": ["menta=", "hierbabuena", "herba-sana", "menthe"], "romaní": ["romani", "romero", "romarin", "rosmarino"],
    "farigola": ["farigola", "tomillo", "frigola", "thym=", "timo="], "llorer": ["llorer", "laurel", "laurier", "alloro"], "gingebre": ["gingebre", "jengibre"],
    # Llegums, cereals i pasta
    "arròs": ["arros", "arroz", "riz=", "riso=", "carnaroli", "arborio"], "pasta": ["pasta=", "macarron", "espagueti", "spaghetti", "tallarin", "fideu", "fideo", "lasanya", "lasana", "canelo", "canelon", "raviol", "tagliatelle", "penne", "fusilli", "spaghett", "penne", "rigatoni", "bucatini", "linguine", "tagliatell", "fettuccine", "orecchiette", "trofie", "pappardelle", "tortellini", "lasagne", "pates="],
    "cigrons": ["cigro", "garbanzo", "pois chiche", "ceci="], "llenties": ["llentia", "llenties", "lenteja", "lentille", "lenticchie"], "mongetes": ["mongetes seques", "mongeta blanca", "mongetes blanques", "fesol", "alubia", "judia blanca", "frijol", "haricots blancs", "haricots secs", "flageolet", "fagioli", "cannellini", "borlotti"],
    "farina": ["farina", "harina", "farine", "farina"], "pa": ["pa=", "pan=", "panets", "pa ratllat", "pan rallado", "molla de pa", "miga de pan", "pain=", "baguette", "chapelure", "pane=", "pangrattato", "mollica"],
    "cuscús": ["cuscus"], "quinoa": ["quinoa"], "civada": ["civada", "avena"],
    # Carn
    "pollastre": ["pollastre", "pollo", "pit de pollastre", "pechuga", "poulet", "volaille", "pollo"], "gall dindi": ["gall dindi", "pavo", "dinde", "tacchino"],
    "porc": ["porc=", "cerdo", "llom", "lomo", "costella de porc", "secret", "presa iberica", "galta", "carrillada", "porc=", "maiale", "lardo=", "jarret de porc", "echine"],
    "vedella": ["vedella", "ternera", "bou=", "buey", "vaca=", "boeuf", "veau=", "vitello", "manzo", "paleron", "macreuse", "jarret de boeuf"], "xai": ["xai=", "cordero", "agneau", "agnello"], "conill": ["conill", "conejo", "lapin", "coniglio"],
    "ànec": ["anec", "pato", "canard", "anatra"], "botifarra": ["botifarr", "butifarr"], "pernil": ["pernil", "jamon", "jambon", "prosciutto"], "cansalada": ["cansalada", "panceta", "bacon", "beicon", "tocino", "lardon", "guanciale", "poitrine fumee", "pancetta"],
    "xoriço": ["xoric", "chorizo"], "carn picada": ["carn picada", "carne picada", "viande hachee", "boeuf hache", "macinato", "carne trita"], "salsitxa": ["salsitx", "salchich", "saucisse", "salsiccia"], "fetge": ["fetge", "higado", "foie=", "fegato"],
    # Peix i marisc
    "bacallà": ["bacalla", "bacalao", "morue", "cabillaud", "baccala", "stoccafisso"], "tonyina": ["tonyina", "atun", "thon=", "tonno"], "salmó": ["salmo=", "salmon", "saumon", "salmone"], "lluç": ["lluc=", "merluza", "merlu", "nasello"],
    "sardines": ["sardin"], "anxoves": ["anxova", "anxoves", "anchoa", "seito", "boqueron", "anchois", "acciugh", "alici="], "rap": ["rap=", "rape", "lotte="], "orada": ["orada", "dorada"],
    "llobarro": ["llobarro", "lubina", "bar=", "spigola", "branzino"], "verat": ["verat", "caballa"], "calamars": ["calamar", "calamarsets", "chipiron", "calmar", "encornet", "calamari"], "sèpia": ["sepia", "seiche", "seppi"],
    "pop": ["pop=", "pulpo", "poulpe", "polpo"], "gambes": ["gamba", "gambo", "llagostin", "langostino", "crevette", "gamberi", "gambero", "scampi"], "musclos": ["musclo", "mejillon", "moule", "cozze"],
    "cloïsses": ["cloiss", "almeja", "palourde", "coque=", "vongole"], "escamarlans": ["escamarla", "cigala"], "peix blanc": ["peix blanc", "pescado blanco"],
    "brou de peix": ["brou de peix", "fumet", "caldo de pescado", "caldo de peix", "fumet de poisson", "fumetto"],
    # Ous i làctics
    "ous": ["ou=", "ous=", "huevo", "rovell", "yema", "clara d'ou", "claras", "oeuf", "uova", "uovo", "tuorl", "jaune d'oeuf", "blanc d'oeuf"], "llet": ["llet", "leche", "lait=", "latte="],
    "nata": ["nata=", "crema de llet", "crema de leche", "creme fraiche", "creme liquide", "creme epaisse", "panna="], "mantega": ["mantega", "mantequilla", "beurre", "burro="], "iogurt": ["iogurt", "yogur", "yaourt", "yogourt"],
    "formatge": ["formatge", "queso", "parmesa", "parmesano", "mozzarella", "mato", "brossat", "ricotta", "mascarpone", "feta=", "rocafort", "gorgonzola", "emmental", "gruyere", "fromage", "comte=", "reblochon", "beaufort", "cantal", "tomme", "pecorino", "parmigiano", "grana padano", "fontina", "provola", "scamorza", "stracchino", "taleggio"],
    # Fruita i fruits secs
    "poma": ["poma=", "pomes=", "manzana", "pomme=", "pommes=", "mela=", "mele="], "pera": ["pera=", "peres=", "poire=", "pere="], "llimona": ["llimona", "limon", "llima", "lima=", "citron", "limone"], "taronja": ["taronja", "naranja", "orange=", "arancia", "arance"],
    "plàtan": ["platan", "platano"], "maduixes": ["maduix", "fresa", "freson", "fraise", "fragol"], "préssec": ["pressec", "melocoton", "peche=", "pesche"], "albercoc": ["albercoc", "albaricoque", "abricot", "albicocc"],
    "síndria": ["sindria", "sandia"], "meló": ["melo=", "melon="], "figues": ["figa", "figues", "higo"], "raïm": ["raim", "uva="],
    "pinya": ["pinya=", "pina=", "anana"], "mango": ["mango"], "cireres": ["cirer", "cereza", "cerise", "ciliegi"], "nous": ["nou=", "nous=", "nuez", "nueces", "noix", "noci="],
    "ametlles": ["ametll", "almendra", "amande", "mandorl"], "avellanes": ["avellan", "noisette", "nocciol"], "pinyons": ["pinyo", "pinon", "pignon", "pinoli"], "panses": ["pansa", "panses", "pasa=", "pasas=", "raisins secs", "uvetta", "uva passa"],
    "castanyes": ["castany", "castana", "chataign", "marron=", "castagn"], "coco": ["coco=", "coco ratllat"],
    # Rebost
    "oli d'oliva": ["oli=", "aceite", "huile", "olio="], "sal": ["sal=", "sal fina", "sal grossa", "sel=", "sale="], "sucre": ["sucre", "azucar", "sucre", "zucchero"], "mel": ["mel=", "miel=", "miel=", "miele"],
    "xocolata": ["xocolat", "chocolat", "cacau", "cacao", "cioccolat"], "vi": ["vi=", "vino", "cava=", "moscatell", "conyac", "brandi", "rom=", "vin=", "vin blanc", "vin rouge", "vino=", "marsala", "rhum", "rum="], "cervesa": ["cervesa", "cerveza", "biere", "birra"],
    "vinagre": ["vinagre", "vinaigre", "aceto"], "mostassa": ["mostass", "mostaza", "moutarde", "senape"], "llevat": ["llevat", "levadura", "impulsor", "levure", "lievito"], "canyella": ["canyella", "canela", "cannelle", "cannella"],
    "safrà": ["safra", "azafran", "safran", "zafferano"], "comí": ["comi=", "comino"], "curri": ["curri", "curry"], "pebre": ["pebre=", "pebre negre", "pimienta", "poivre", "pepe="],
    "nyora": ["nyora", "nora="], "bitxo": ["bitxo", "guindilla", "chile=", "piment=", "piment d'espelette", "peperoncino"], "salsa de soja": ["soja", "soya"], "tofu": ["tofu"],
    "brou": ["brou", "caldo", "bouillon", "brodo"], "gelatina": ["gelatina", "coletta", "agar", "gelatine"], "vainilla": ["vainilla", "vanille", "vaniglia"],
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
    t = re.sub(r"\b(oli d'oliva|oli de oliva|aceite de oliva|huile d'olive|olio d'oliva|olio extravergine d'oliva|olio di oliva)\b", " oli ", t)
    # «pomme de terre» és patata, no poma
    t = re.sub(r"\bpommes? de terre\b", " patata ", t)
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
