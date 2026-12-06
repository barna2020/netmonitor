# EbreLand Cel·les (netmonitor)

App d'Android tipus *netmonitor* per veure a quina BTS està connectat el mòbil, desar les lectures amb la posició GPS i ampliar la base de dades de cel·les.

Mòbil de proves: Redmi Note 12 5G (Android 14, HyperOS 2).

## Versió 0.1
- Pantalla en directe: cel·la connectada (4G/5G/3G/2G), operador, ECI, eNB, sector, PCI, TAC, EARFCN, banda, RSRP/RSRQ/SINR, TA i distància aproximada, i cel·les veïnes.
- Identificació de la BTS amb la base de dades dels Excel (`app/src/main/assets/celles.csv`):
  1. ECI conegut → BTS coneguda.
  2. ECI nou però eNB conegut (ECI ÷ 256) → cel·la nova del mateix repetidor.
  3. eNB desconegut → repetidor desconegut.
- Gravació amb la pantalla apagada (notificació fixa): desa al moment quan canvia la cel·la; si et mous, cada 5 s o 20 m; aturat, cada 30 s. Sense cobertura també desa el punt com a "SENSE SERVEI".
- Les cel·les noves s'afegeixen soles a la base de dades.
- Exportació a CSV (Excel) a `Baixades/EbreLandCelles`.

## Regla de Movistar per a l'ECI
`ECI = eNB × 256 + cel·la`. A la cel·la, les desenes indiquen el sector (1, 2, 3) i les unitats la banda:
0 = 1800, 1 = 800, 2 = 2600, 3 = 900, 4 = 2100, 5 = 700.

## Compilació
GitHub Actions compila l'APK a cada canvi a `main` i el publica a **Releases**. Es signa amb la clau de `signatura/`.
