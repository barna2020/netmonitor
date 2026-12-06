# Netmonitor · app del PC

El mòbil recull les dades i el PC les guarda i les processa (la base de dades principal és `netmonitor.db`, a la carpeta pare d'aquesta: D:\0 Carpeta IAs\netmonitor).

## Com s'engega
Doble clic a **Inicia Netmonitor.bat**. S'obre el navegador a http://localhost:8765.
La primera vegada, Windows pot preguntar si deixa que Python faci servir la xarxa: cal dir **Sí (xarxes privades)**, si no el mòbil no s'hi podrà connectar.

## Pantalla
- **Mapa a pantalla completa** amb totes les torres. Dalt: cercador (torre, eNB/gNB o ID de cel·la), filtres d'operador, capa del mapa, **Cobertura** (punts de les rutes pintats per tecnologia), **Mesura** i **+ Torre**.
- Clic en una torre: a la dreta surt la seva fitxa (freqüències agrupades per banda, estacions enllaçades, dades físiques, Edita / Mou / Fusiona / Esborra).
- Columna de l'esquerra:
  - **Pendents**: estacions captades sense torre i llocs de l'Excel sense torre (enllaçar amb una candidata o «Tria al mapa»).
  - **Sortides**: cada ruta amb el seu traç, km, durada i temps per tecnologia. Mostra-la al mapa; clic en un punt per veure la torre on estaves connectat.
  - **Resum**: xifres generals.
  - **Mòbil**: estat del mòbil en directe (si és a la mateixa WiFi i té l'app 0.6 o posterior), canviar-ne les opcions, esborrar-ne rutes, sincronitzar.
  - **Opcions**: capa i zona en obrir, mida de les icones, tema clar/fosc, còpies de seguretat automàtiques (carpeta `copies`), arxivar sortides velles.
  - **Exporta**: CSV per a l'Excel.

## Sincronitzar amb el mòbil
Mòbil i PC a la mateixa WiFi i l'app del PC engegada. Al mòbil, **Sincronitza** amb l'adreça que surt a Opcions (p. ex. 192.168.1.40:8765).
