# Netmonitor

Eina per estudiar la xarxa mòbil (Movistar, Terres de l'Ebre): saber a quina **torre (BTS)** està connectat el mòbil, desar-ho amb el GPS i anar completant una base de dades de torres, estacions (eNB/gNB) i cel·les.

Té dues parts que treballen juntes:

| Part | Què fa | On és |
|---|---|---|
| **App del mòbil** (Android) | Llegeix contínuament la cel·la connectada i les veïnes, identifica la torre, grava rutes amb el GPS, mesura la distància (TA) | `app/` |
| **Programa del PC** (Windows, Python + navegador) | És el magatzem principal: rep les dades del mòbil, mapa de totes les torres, enllaços estació → torre, rutes, pendents, resum, estat del mòbil en directe | `pc/` |

Mòbil de proves: Redmi Note 12 5G (Android 14, HyperOS 2). Dades al PC: `D:\0 Carpeta IAs\netmonitor` (`netmonitor.db`, carpetes `rutes` i `copies`).

## Com funciona
1. El **mòbil** recull: cel·la connectada (ECI/NCI, eNB/gNB, banda, senyal, TA), veïnes i posició. Mentre grava, ho desa tot en rutes.
2. Amb la mateixa Wi-Fi, el mòbil **sincronitza** amb el PC: li envia les lectures noves i rep les torres i enllaços revisats.
3. Al **PC** es revisa: a quina torre és cada estació (eNB/gNB), torres noves (ER5 i altres que no surten a la web), rutes i cobertura.
4. Amb l'app oberta i Wi-Fi, el mòbil també envia el seu **estat en directe** al PC, i el PC li pot canviar opcions, fer-lo sincronitzar o esborrar-li rutes.

## Fonts de dades
- **Excel de canals de Movistar** de l'usuari (`app/src/main/assets/celles.csv`, també `pc/dades_inicials/celles.csv`): ID de cel·la → lloc. Són dades contrastades durant mesos: es donen per bones.
- **Torres** d'antenasmoviles.es (Tarragona, Castelló, Terol, Lleida, i la Cerdanya, el Ripollès i l'Alt Berguedà): `torres.csv`. L'usuari hi canvia noms i hi afegeix les que falten.

## Instal·lació
- **Mòbil**: l'APK de cada versió es publica a *Releases* (també es copia a `D:\0 Carpeta IAs\netmonitor`). S'instal·la per sobre de l'anterior sense perdre dades.
- **PC**: cal Python 3. Doble clic a `pc\Inicia Netmonitor.bat` (obre http://localhost:8765). Detalls a [`pc/README.md`](pc/README.md).

## Documentació
- [Com funciona una xarxa mòbil i la numeració de Movistar](docs/xarxa-mobil.md)
- [Decisions del projecte](docs/decisions.md)
- [Historial de versions](CHANGELOG.md)

## Compilació
GitHub Actions compila l'APK a cada canvi de l'app a `main` i el publica a **Releases**, signat amb la clau de `signatura/`. Els canvis que només toquen documentació o el programa del PC no compilen (per estalviar minuts).
