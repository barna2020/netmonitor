# Com funciona una xarxa mòbil (i com la numera Movistar)

## Les peces
1. **Torre (emplaçament)**: el lloc físic (pal, torre de gelosia, terrat, silo…). Hi pot haver antenes de diversos operadors.
2. **Estació base**: l'equip de ràdio d'un operador a la torre. En 4G es diu **eNB** i en 5G **gNB**; cadascun té el seu número.
3. **Sector**: cada estació sol cobrir tres direccions (sectors 1, 2 i 3), amb antenes que miren cap a cada costat.
4. **Cel·la**: un sector en una banda concreta. Un sector amb 4 bandes són 4 cel·les.

Les bandes baixes (700, 800, 900 MHz) arriben lluny i entren bé als edificis; les altes (1800, 2100, 2600, 3500 MHz) arriben menys però donen més velocitat.

## Identificadors
| Nom | Què és | Exemple |
|---|---|---|
| MCC / MNC | País i operador (Espanya 214, Movistar 07) | 214 / 07 |
| TAC | Zona de localització (grup de torres) | 43600 |
| ECI (4G) | Identificador únic de la cel·la 4G = eNB × 256 + cel·la | 110097441 |
| NCI (5G) | Identificador únic de la cel·la 5G = gNB × 16384 + cel·la | 7046316033 |
| PCI | Codi curt que es repeteix per tot arreu; només distingeix les cel·les del voltant | 361 |
| EARFCN / ARFCN | Número de canal: diu la freqüència i per tant la banda | 1301 = 1800 MHz |

## Tecnologies
| Al mòbil | Què és |
|---|---|
| 4G | Una cel·la LTE |
| 4G+ | Diverses bandes 4G alhora (agregació) |
| 5G | **5G NSA**: el control va per una cel·la 4G ("àncora"); el netmonitor veu una cel·la 4G |
| 5G+ | **5G SA**: tot per 5G; el netmonitor veu una cel·la 5G (NCI) |

A l'Excel de Movistar, quan una cel·la 4G posa "5G" vol dir que fa d'àncora per al 5G NSA.

## Com tria cel·la el mòbil
El mòbil mesura la servidora (RSRP = potència, RSRQ = qualitat, SINR = senyal/interferències) i les veïnes; la xarxa li ordena canviar (*handover*) quan una veïna és millor, o per repartir càrrega. En repòs el mòbil mira les veïnes pel seu compte; connectat (amb trànsit), la xarxa li diu quines ha de mesurar i hi poden aparèixer altres bandes de la mateixa torre.

El **TA** (avançament temporal) només el dona la cel·la 4G quan hi ha trànsit: cada punt són uns 78 m.

## La numeració de Movistar
Les estacions porten el prefix de la província: 43 Tarragona, 12 Castelló, 44 Terol, 25 Lleida.

**4G** — l'últim byte de l'ECI (ECI − eNB × 256) té dues xifres:
- desenes = **sector** (1, 2, 3; de vegades 4)
- unitats = **banda**: 0 = 1800, 1 = 800, 2 = 2600, 3 = 900, 4 = 2100, 5 = 700

Exemple: 110097441 → eNB 430068, cel·la 33 → sector 3, 900 MHz.

**5G SA** — la part baixa del NCI (NCI − gNB × 16384) és *banda × 1000 + sector*:
- 1, 2, 3 → 3500 MHz (n78)
- 1001, 1002, 1003 → 700 MHz (n28)
- 2001, 2002, 2003 → 2100 MHz (n1)

El número del gNB **no** és el mateix que el de l'eNB de la mateixa torre (Silos de Fabra: eNB 430147, gNB 430241).

## Què diuen les dades (desembre 2026)
- Les 56 cel·les captades en directe compleixen la regla (17 de 4G i 39 de 5G SA).
- A l'Excel la compleix el 97,6 % (10 excepcions, on el lloc és correcte però la xifra de banda no quadra).
- Tortosa i Roquetes són una sola zona (TAC 43600) i cada banda té un sol canal: 4G 1301 (1800), 6400 (800), 3600 (900), 2850 (2600); 5G 636576 (n78), 156510 (n28), 432290 (n1).
