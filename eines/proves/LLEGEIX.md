# Prova de comprovació automàtica (experiment, 31/12/2026)

Experiment per a la proposta «Que la IA comprovi maite TV». No forma part de cap versió.

    python3 eines/vista_previa.py /tmp/v
    sed -i 's/^function obrePanellRadar(){/window.obrePanellRadar=obrePanellRadar;window.columnaRadarPanell=columnaRadarPanell;function obrePanellRadar(){/' /tmp/v/tv.html
    node eines/proves/comprova_panell_radar.js /tmp/v

Resultat: a la 1.51 avisa «LLISTA SENSE DESPLAÇAMENT» i «LA RODETA NO MOU LA LLISTA»; a la 1.52 la llista es mou.
L'avís de textos superposats encara dona falsos positius (títols retallats a dues línies i elements fora de la vista).
