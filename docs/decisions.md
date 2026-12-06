# Decisions del projecte

- **El PC és el magatzem principal.** El mòbil recull i mostra; el PC guarda, revisa i decideix. Les rutes es desen també com a fitxers (una per ruta) per poder arxivar les velles.
- **L'Excel de Movistar és fiable.** Els ID de cel·la i el lloc de cada un estan contrastats: es donen per bons. Els enllaços que surten de l'Excel es marquen com a *confirmats*.
- **Els enllaços es fan per estació (eNB o gNB), no per cel·la.** Quan una estació està enllaçada, qualsevol cel·la nova d'aquella estació va sola a la mateixa torre.
- **Una torre pot tenir diverses estacions**: el 4G i el 5G tenen números diferents (p. ex. Collredó: eNB 430068 i gNB 430074) i hi pot haver dues eNB a la mateixa torre (Pescadors: 430006 i 430009).
- **Noms repetits**: totes les torres que s'enllacen són de Movistar; si n'hi ha dues amb el mateix nom, la bona és la de Movistar.
- **Enllaços nous amb l'Excel**: abans d'enllaçar, l'usuari revisa la llista amb els ID de cada lloc i dona l'OK un per un.
- **Pensat per anar en cotxe**: a Directe només el que es mira (torre, ECI, eNB/gNB, banda, senyal); la pregunta de torre marxa sola; botons grans i **sempre amb text**.
- **TA (distància)**: només quan es demana (botó), no generant trànsit tota l'estona. Un TA de N vol dir entre N×78 m i (N+1)×78 m. El TA pot sortir més llarg que la realitat (rebots), gairebé mai més curt. En 5G SA aquest mòbil no el dona.
- **Root i bloqueig de bandes**: pendent de desbloquejar el bootloader del Redmi (sol·licitud a Xiaomi Community, regió Global, quota diària a les 17:00).

## Pendent
- Llocs de l'Excel encara sense torre (al PC, Pendents → Llocs de l'Excel).
- Identificar l'eNB 430678 (1800, Roquetes; TA 3–4 des de casa: torre a uns 250–390 m, no coincideix amb cap torre del mapa).
- Assignar torre automàticament quan sigui clar i preguntar només si hi ha dubte; aprendre del 4G per proposar la torre d'un gNB nou; marcar enllaços que no quadren.
- "Mode estudi de torre" (sota una BTS, recórrer tecnologies i bandes), primer sense root i després amb root.
