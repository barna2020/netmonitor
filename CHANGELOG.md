# Historial de versions

## App del mòbil

### 0.11.1 (12/12/2026)
- 3G/2G: els canals sense banda coneguda agafen la de la resta de canals de la mateixa estació (si només en té una).

### 0.11 (12/12/2026)
- Fitxa de torre al mapa: canals agrupats per tecnologia (5G, 4G, 3G, 2G, amb colors) i per banda, de menys a més freqüència; els no vistos en gris.

### 0.10.3 (12/12/2026)
- Correcció de la 0.10.2: la consulta dels canals 3G/2G no trobava res (Android passava el número com a text).

### 0.10.2 (12/12/2026)
- Correcció: a la fitxa de la torre del mòbil no sortien els canals de 3G i 2G (només 4G i 5G).

### 0.10 (8/12/2026)
- **Estudi de repetidor** (botó a Directe): tries la torre (proposa la més propera), passes per 5G, 4G, 3G i 2G i l'app apunta totes les estacions, bandes i sectors. Llista de control (5G SA, 5G NSA, 4G, 3G, 2G). Les que tenen senyal fluix (< −105 dBm), TA de més d'1,5 km o ja enllaçades a una altra torre surten desmarcades. En acabar, les marcades s'enllacen com a confirmades i l'estudi queda desat (taula `estudis`).
- Botons **5G · 4G · 3G · 2G**: amb **Shizuku** actiu canvien la xarxa directament; sense, obren el menú *#*#4636#*#* i diuen quina opció triar. En acabar es torna a la xarxa d'abans.
- **Amplada del canal** (10, 15, 20, 100 MHz…) a Directe i a l'estudi; es desa a les cel·les si no en tenien.

### 0.9 (8/12/2026)
- 3G i 2G agrupats pel **lloc**: 3G = (ID mod 65536) ÷ 10 (abans s'agrupava per l'RNC 543, que és el mateix per a tota la zona); 2G = ID ÷ 10. L'última xifra és el sector. Es poden enllaçar a les torres com les eNB/gNB (U:4056, M:1416).
- Banda del 3G i el 2G pel canal (3034 = 900 MHz, 10788 = 2100 MHz).

### 0.8 (6/12/2026)
- Cada mesura de TA es desa amb la posició i es dibuixa al **Mapa** com un anell (la torre és dins l'anell). Botó "Cercles TA: sí/no" (mantenir premut per esborrar-los). Les mesures passen al PC en sincronitzar.

### 0.7.1
- La mesura del TA espera 3 s de trànsit real abans d'acceptar el valor (abans podia agafar un TA vell). Botó vermell i "● Mesurant TA" a dalt mentre està actiu.
- Ja no surten veïnes 2G buides ("2G 2G · PCI –").

### 0.7
- Botó **Mesura la distància (TA)** a Més dades: genera una mica de trànsit per dades mòbils (uns 30–50 kB) fins que el mòbil dona el TA i s'atura sol (màx. 30 s). Només en 4G.

### 0.6
- L'app passa a dir-se **Netmonitor**. Tema fosc.
- **Directe** nou: en gran la torre, l'ECI/NCI, l'eNB/gNB i la banda; la resta a **Més dades**. Botons: Grava a tot l'ample; Sincronitza i Exporta; Surt.
- La pregunta "és d'aquesta torre?" surt en una barra a baix i **marxa sola** (temps a Opcions); si no es contesta, queda pendent.
- Els missatges "aquesta cel·la és d'aquella torre" són opcionals (apagats).
- **Torres** amb targetes (icona d'operadors, distància i fletxa, bandes de colors, eNB/gNB) i filtres. **Opcions** per blocs amb interruptors i barres.
- Veïnes deduïdes pel PCI i el canal quan coincideixen amb una cel·la ja vista.
- Correccions: banda calculada pel canal; TA i PCI que es quedaven "enganxats" de la cel·la anterior.
- Envia l'estat al PC per Wi-Fi i executa les seves ordres.

### 0.5
- Opcions, botó de sortir, esborrar torres pròpies, rutes (mostrar, esborrar, ✔ al PC), canals de cada torre, mida de les icones.

### 0.4
- Icones per operador, edició de torres, dades físiques, torres apagades/desmantellades, regla del 5G SA.

### 0.3
- Enllaços estació → torre suposats/confirmats/rebutjats, torres apagades, sincronització amb el PC.

### 0.2
- Tecnologia (4G, 4G+, 5G NSA, 5G+ SA), gNB, mapa de torres, assignar torre, proposta per GPS.

### 0.1
- Lectura de cel·les, identificació per l'Excel, gravació en segon pla, exportació a CSV.

## Programa del PC

### 0.5 (8/12/2026)
- **Cerca a rutes** (nova secció a l'esquerra, i des del buscador de dalt amb «Cerca … a les rutes»): un ID de cel·la, una estació (eNB/gNB/lloc 3G/2G) o una torre. Al mapa surten tots els punts de totes les rutes on apareix, un color per ruta; en passar el ratolí, la ruta, l'hora, la cel·la, el senyal i el TA, i «Aquí també» amb les altres rutes que hi passen. Llista de rutes amb les franges horàries, millor senyal i TA mínim; «Veure al mapa» i «Amaga» per ruta.
- Desa l'amplada del canal que envia el mòbil.

### 0.4.1 (8/12/2026)
- 3G i 2G per lloc (U:/M:) a tot arreu: fitxa de la torre, pendents, llocs 3G/2G de l'Excel. Els enllaços fets amb llocs 3G de l'Excel tractats per error com a eNB passen al lloc 3G correcte.
- En 5G SA la banda surt del canal detectat. TA del 2G (cada punt 553 m).

### 0.4 (6/12/2026)
- Nom **Netmonitor**. **Mapa a pantalla completa**; en clicar una torre, la fitxa surt a la dreta (no damunt del mapa) amb les **freqüències agrupades per banda** i estació (eNB/gNB).
- Barra de dalt: cercador (torre, eNB/gNB o ID de cel·la), filtres d'operador, capa del mapa, **Cobertura**, **Mesura** i **Afegeix torre** (botons sempre amb text).
- Columna d'icones: **Pendents** (estacions captades sense torre amb els seus ID; llocs de l'Excel sense torre amb candidates pel nom), **Sortides** (traç, km, durada, temps per tecnologia), **Resum**, **Mòbil** (estat en directe i ordres), **Opcions** (capa i zona en obrir, mida, tema clar/fosc, còpies de seguretat, arxivar sortides velles), **Exporta**.
- Clic en un punt d'una ruta: línia fins a la torre on estava connectat.
- Mesures de TA del mòbil dibuixades com a anells a la fitxa de l'estació.

### 0.3
- Rutes en fitxers (CSV i GPX), arxivar i importar rutes, canals de cada torre, mida d'icones.

### 0.2
- Icones per operador, edició de torres, ortofotos (PNOA, ICGC), dades físiques, fusionar torres, desmantellades.

### 0.1
- Sincronització amb el mòbil, mapa de torres editable, llocs i sortides.
