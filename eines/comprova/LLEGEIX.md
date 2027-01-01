# Revisió automàtica de maite TV

Pas 1 de la proposta «Que la IA comprovi maite TV» (Xoldi la va acceptar l'1/1/2027).

Què fa: obre la vista prèvia en un navegador sense pantalla (960x540, com la tele) i, per a cada botó de l'inici
(principal amb la Maite, Proves amb la Maite i amb en Jordi, amb 40 ofertes d'exemple al Radar), mira:

| Comprovació | Tipus |
| --- | --- |
| Errors de programa | ERROR |
| Llistes amb coses amagades que no es poden moure | ERROR |
| La rodeta del ratolí no mou una llista que en té de més | ERROR |
| Amb les fletxes, la part triada queda fora de la vista o tapada | ERROR |
| Textos que en tapen d'altres, textos tallats, files que no es mouen amb el ratolí, imatges que no carreguen | avís |
| Amb Enrere no es torna a l'inici | avís |

Un ERROR fa fallar la compilació i la versió no es publica. Els avisos i les captures de cada pantalla queden a
l'artefacte «comprova-resultat» de la compilació (informe.md, informe.json i les imatges).

On corre:
- `.github/workflows/compila.yml`: a cada pujada a main, abans de crear la versió.
- `.github/workflows/comprova.yml`: a cada pujada a una branca de treball que toqui la pantalla, per saber-ho abans.

A mà:

    python3 eines/vista_previa.py /tmp/v
    node eines/comprova/comprova.js /tmp/v /tmp/resultat       # COMPROVA_NOMES=proves:jordi per fer-ne només una part

La pàgina deixa que la revisió obri cada botó només si l'adreça porta `?prova=1` (window.PROVA_MAITE a index.html).
Prova feta: amb la 1.51 dona l'ERROR de la llista del Radar que no es movia; amb la 1.54 no en dona cap.

No ho veu: so, vídeo de debò, Spotify, Bluetooth, la part Android (reproductor, navegador propi, instal·lació) i si el
navegador de la tele (WebView del Fire TV) entén tot el que entén Chromium. Això és el pas 2 (la tele informa).
