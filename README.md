# Launcher de la cuina (Fire TV)

Pantalla d'inici pròpia per al Fire TV Stick 4K Max de la tele de la cuina
(Fire OS 7.6.9.7, Android 9, API 28). Projecte PRJ-LAUNCHER-FIRETV de l'ecosistema.

- **Un sol APK**: Kotlin + WebView. La pantalla és HTML/CSS/JavaScript local
  (`app/src/main/assets/web/index.html`).
- **Rajoles**: YouTube (app nativa), Receptes i Navegador (s'obren amb Silk),
  Configuració (ajustos del Fire TV) i Aplicacions (totes les instal·lades).
- **Configuració sense recompilar**: `config.json`. L'APK porta la de
  `app/src/main/assets/web/config.json`; si al Fire TV hi ha
  `/sdcard/Android/data/cat.llar.launcher/files/config.json`, mana aquesta:

      adb push config.json /sdcard/Android/data/cat.llar.launcher/files/config.json

  Tipus de rajola: `app` (llista `paquets`, s'obre el primer instal·lat),
  Camp general `nota`: text que surt al costat de la data.
  `web` (`url`; s'obre al navegador propi del launcher, o amb Silk si
  la rajola porta `"navegador": "silk"`), `ajustos`, `apps`, `cerca` (camp amb el teclat de pantalla;
  busca a YouTube amb `paquets` o al navegador amb `cercador`). El botó del
  micròfon del comandament és de l'Alexa i no arriba a l'app. Camps opcionals: `color`, `icona`
  (youtube, receptes, navegador, configuracio, apps, web, app), `descripcio`.
- **Compilació**: GitHub Actions compila i signa l'APK a cada canvi; no cal
  Android Studio. La versió és a `versio.txt`.
- **Vista prèvia**: `python3 eines/vista_previa.py carpeta` genera la
  pantalla amb un comandament virtual per mirar-la al mòbil.

## Signatura

`signatura/launcher.jks` és la clau del projecte, al repositori a propòsit
perquè cada versió es pugui instal·lar damunt l'anterior sense esborrar res.
És una app privada que s'instal·la a mà; si mai es vol una clau secreta,
es posen els secrets `CLAU_FITXER`, `CLAU_CONTRASENYA` i `CLAU_ALIES`.

## Actualitzacions

El launcher consulta `versio.json` a l'adreça fixa en obrir-se, en tornar-hi i
cada 6 hores. Si hi ha una compilació nova, surt un avís a la pantalla: amb OK
la baixa i obre l'instal·lador del Fire TV (la primera vegada cal permetre que
«Cuina» instal·li aplicacions). Funciona a partir de la versió 0.2.

## Fons de pantalla

La rajola «Fons de pantalla» deixa triar el fons blau de sempre (per defecte),
una foto de Vilassar de Mar o el carrusel (canvia cada 10 minuts). Les fotos són
de Wikimedia Commons amb llicència lliure; a baix a la dreta surt l'autor i la
llicència, com demanen. La llista és a `eines/fons.json`: quan canvia, el flux
«Baixa les fotos de fons» les baixa, les redueix i les desa a `assets/web/fons/`.

## Cerques

Totes les cerques (rajola «Cerca a Google», navegador i receptes que no es
troben al recull) van a Google dins del navegador del launcher. YouTube va a part,
amb el seu propi cercador.

## Receptes

La rajola Receptes obre un panell amb receptes recollides de webs de cuina
(webs a l'esquerra, llista vertical amb foto, temps i resum; OK obre la recepta
original dins del launcher). La cerca filtra a mesura que s'escriu i entén
paraules en català encara que la recepta sigui en castellà (pollastre, pollo).

El recull el fa `eines/recull_receptes.py` a GitHub Actions cada dilluns
i es publica a `receptes.json`, sense haver de compilar l'APK:

- llegeix el `robots.txt` de cada web i el respecta (també `Content-Signal:
  search=no`); si una web no deixa entrar, se salta;
- només fa servir els sitemaps de la web i les dades estructurades de la
  recepta (schema.org/Recipe): nom, resum curt, foto, temps, racions i
  ingredients (per poder buscar). La recepta sempre es llegeix a la web original;
- fa una pausa de 2 segons (o la que demani la web) entre peticions;
- webs en català: Cuina.cat, Cuines (TV3), Novachef, Receptari.cat, El Gourmet Català
  (aquesta només dona títol, resum i foto) i Receptes.cat;
- webs en castellà: cada setmana fins a 30 receptes noves i se'n guarden fins a 200;
- webs en català: se'n guarden unes 200 per web (cada setmana n'entren de noves i
  surten les més antigues).

Per afegir una web: una línia a `WEBS` dins de l'script. Per refer el recull
ara mateix: Actions > «Compila l'APK i publica» > Run workflow > «Només refés
el recull de receptes».

## Adreces

- APK, sempre la darrera versió: https://jbertranr.github.io/launcher_firetv/cuina.apk
  (també a https://github.com/jbertranr/launcher_firetv/releases/latest/download/cuina.apk)
- Vista prèvia per al mòbil: https://jbertranr.github.io/launcher_firetv/
- Recull de receptes: https://jbertranr.github.io/launcher_firetv/receptes.json

## Instal·lar al Fire TV

Amb el Downloader: escriure `jbertranr.github.io/launcher_firetv/cuina.apk`,
baixar i prémer Instal·la. Per actualitzar, el mateix: s'instal·la damunt.
Per ADB: `adb install -r cuina.apk`.

## Antena (tele LG)

La rajola Antena parla amb la tele LG per la xarxa (webOS, «LG Connect Apps»):
la posa a l'antena i mostra els canals que té sintonitzats; en triar-ne un, la tele
hi va directament. El primer cop cal acceptar el missatge que surt a la tele.
El manifest d'aparellament (`assets/tele/registre.json`) és el públic de LG, tal
com el fa servir la biblioteca aiowebostv (Apache-2.0).

## Tele per internet

Dins del panell Antena, el botó «Canals per internet» mostra els canals que emeten
en obert per internet (TV3, 33, La 1, Clan, 24h, teles locals...). La llista surt
de TDTChannels (recull públic d'emissions oficials) amb `eines/canals.py` i es
publica a `canals.json` a cada compilació. El reproductor (`assets/web/tele/`, amb
hls.js, Apache-2.0) canvia de canal amb amunt i avall. Molts canals només es poden
veure des d'Espanya.

## Les meves webs (0.16)

Rajola amb adreces pròpies, desades al `localStorage` ("webs"), que es conserven en actualitzar.
Tres maneres d'afegir-ne: triar d'una llista (notícies, temps, tele i ràdio, poble, esports, eines),
escriure l'adreça amb el teclat de la pantalla, o desar la pàgina que es mira al navegador amb el
botó ☰ del comandament («Desa a les meves webs»). Amb ☰ sobre una rajola: canviar el nom, moure-la o esborrar-la.
