# EbreLand Cel·les · app del PC

El mòbil recull les dades i el PC les processa.

## Com s'engega
Doble clic a **Inicia EbreLand Celles.bat**. S'obre el navegador a http://localhost:8765
La primera vegada, Windows pot preguntar si deixa que Python faci servir la xarxa: cal dir **Sí (xarxes privades)**, si no el mòbil no s'hi podrà connectar.

La base de dades principal és `netmonitor.db`, a la carpeta pare d'aquesta (D:\0 netmonitor).

## Sincronitzar amb el mòbil
1. Mòbil i PC a la mateixa Wi-Fi, i l'app del PC engegada.
2. Al mòbil: Directe → **Sincronitza amb el PC** i escriu l'adreça que surt a dalt de la pàgina (p. ex. 192.168.1.40:8765).
3. El mòbil envia les lectures noves i rep les torres i enllaços revisats al PC.

## Què es pot fer
- **Llocs (eNB/gNB)**: cada lloc vist, on s'ha vist (punts acolorits pel senyal), la posició estimada de la torre (★) i les torres candidates per enllaçar-lo.
- **Torres**: canviar el nom, moure-les, marcar-les com a apagades, crear-ne o esborrar-ne.
- **Sortides**: cada gravació al mapa, acolorida per lloc.
- Exportar a CSV (Excel).

## Estats dels enllaços cel·la-torre
- **suposada**: algú ha dit que és aquesta, però encara no està comprovat.
- **confirmada**: comprovat.
- **No és**: es treu l'enllaç i es recorda que no és aquesta torre (no es torna a proposar).

Només fa servir la biblioteca estàndard de Python (3.8 o més nou).
