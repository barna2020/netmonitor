#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Netmonitor - app del PC (abans EbreLand Cel·les)
Rep les dades del mòbil per Wi-Fi, les guarda a la base de dades principal
i les mostra en una pàgina web local amb mapa per revisar torres i cel·les.

Ús:  python netmonitor_pc.py            (dades a la carpeta pare d'aquesta, p. ex. D:\\0 netmonitor)
     python netmonitor_pc.py --dades RUTA --port 8765
Només fa servir la biblioteca estàndard de Python.
"""
import argparse
import csv
import io
import json
import math
import os
import re
import socket
import sqlite3
import sys
import tempfile
import threading
import time
import webbrowser
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
from urllib.parse import urlparse, parse_qs

VERSIO = "0.5"
AQUI = os.path.dirname(os.path.abspath(__file__))
WEB = os.path.join(AQUI, "web")
INICIALS = os.path.join(AQUI, "dades_inicials")
ID_TORRE_PC = 100000  # les torres creades al PC o al mòbil reben ids a partir d'aquí

ESQUEMA = """
CREATE TABLE IF NOT EXISTS torres (id INTEGER PRIMARY KEY, prov TEXT, municipi TEXT, lat REAL, lon REAL,
  operadors TEXT, adreca TEXT, nom TEXT, font TEXT, estat TEXT, notes TEXT, nom_enviat TEXT, estat_enviat TEXT);
CREATE TABLE IF NOT EXISTS mapa_torres (dispositiu TEXT, id_local INTEGER, id_pc INTEGER, PRIMARY KEY(dispositiu, id_local));
CREATE TABLE IF NOT EXISTS enllacos (node TEXT PRIMARY KEY, torre INTEGER, estat TEXT, temps INTEGER);
CREATE TABLE IF NOT EXISTS rebuigs (node TEXT, torre INTEGER, PRIMARY KEY(node, torre));
CREATE TABLE IF NOT EXISTS celles (id INTEGER PRIMARY KEY, tecnologia TEXT, lloc TEXT, provincia TEXT, amplada TEXT,
  notes TEXT, origen TEXT, primer_vist INTEGER, darrer_vist INTEGER, cops INTEGER DEFAULT 0, millor_senyal INTEGER,
  lat REAL, lon REAL, pci INTEGER, tac INTEGER, arfcn INTEGER, banda TEXT);
CREATE TABLE IF NOT EXISTS sessions (id INTEGER PRIMARY KEY AUTOINCREMENT, dispositiu TEXT, id_local INTEGER,
  inici INTEGER, final INTEGER, lectures INTEGER, UNIQUE(dispositiu, id_local));
CREATE TABLE IF NOT EXISTS lectures (id INTEGER PRIMARY KEY AUTOINCREMENT, dispositiu TEXT, id_local INTEGER,
  sessio INTEGER, temps INTEGER, lat REAL, lon REAL, precisio REAL, altitud REAL, velocitat REAL, registrada INTEGER,
  tec TEXT, mcc TEXT, mnc TEXT, cell_id INTEGER, enb INTEGER, sector INTEGER, pci INTEGER, tac INTEGER, arfcn INTEGER,
  banda TEXT, rsrp INTEGER, rsrq INTEGER, sinr INTEGER, ta INTEGER, dbm INTEGER, lloc TEXT, xarxa TEXT, node TEXT,
  torre INTEGER, torre_estat TEXT, UNIQUE(dispositiu, id_local));
CREATE INDEX IF NOT EXISTS idx_lect_node ON lectures(node);
CREATE INDEX IF NOT EXISTS idx_lect_sessio ON lectures(sessio);
CREATE TABLE IF NOT EXISTS esborrades (id INTEGER PRIMARY KEY);
CREATE TABLE IF NOT EXISTS migracions (nom TEXT PRIMARY KEY);
CREATE TABLE IF NOT EXISTS dispositius (dispositiu TEXT PRIMARY KEY, darrer_id INTEGER);
CREATE TABLE IF NOT EXISTS sincronitzacions (id INTEGER PRIMARY KEY AUTOINCREMENT, temps INTEGER, dispositiu TEXT,
  lectures_noves INTEGER, celles_noves INTEGER, torres_noves INTEGER);
CREATE TABLE IF NOT EXISTS config (clau TEXT PRIMARY KEY, valor TEXT);
CREATE TABLE IF NOT EXISTS mesures_ta (id INTEGER PRIMARY KEY AUTOINCREMENT, dispositiu TEXT, id_local INTEGER, temps INTEGER,
  lat REAL, lon REAL, precisio REAL, node TEXT, cell_id INTEGER, ta INTEGER, dist INTEGER, UNIQUE(dispositiu, id_local));
CREATE TABLE IF NOT EXISTS mobil_ordres (id INTEGER PRIMARY KEY AUTOINCREMENT, temps INTEGER, dispositiu TEXT, ordre TEXT,
  lliurada INTEGER, resultat TEXT);
"""

CONFIG_DEFECTE = {"capa": "OpenStreetMap", "lat": 40.818, "lon": 0.505, "zoom": 12, "mida": 1.3, "tema": "clar",
                  "copia_dies": 1, "copies_guardades": 10, "arxiva_dies": 0, "nom_mobil": "Redmi"}

# Movistar 4G: xifra de les unitats del número de cel·la -> banda
BANDA_4G = {0: "1800 (B3)", 1: "800 (B20)", 2: "2600 (B7)", 3: "900 (B8)", 4: "2100 (B1)", 5: "700 (B28)"}
MHZ_4G = {0: 1800, 1: 800, 2: 2600, 3: 900, 4: 2100, 5: 700}
# Movistar 5G SA: milers de la part baixa del NCI -> banda
BANDA_5G = {0: ("3500 (n78)", 3500), 1: ("700 (n28)", 700), 2: ("2100 (n1)", 2100)}
# Banda 5G pel canal detectat (NR-ARFCN)
NR_ARFCN = [(620000, 653333, "3500 (n78)", 3500), (151600, 160600, "700 (n28)", 700), (422000, 434000, "2100 (n1)", 2100),
            (361000, 376000, "1800 (n3)", 1800), (524000, 538000, "2600 (n7)", 2600)]


def banda_nr(arfcn):
    for lo, hi, nom, mhz in NR_ARFCN:
        if arfcn is not None and lo <= arfcn <= hi:
            return nom, mhz
    return None

COLS_LECT = ["temps", "lat", "lon", "precisio", "altitud", "velocitat", "registrada", "tec", "mcc", "mnc", "cell_id",
             "enb", "sector", "pci", "tac", "arfcn", "banda", "rsrp", "rsrq", "sinr", "ta", "dbm", "lloc", "xarxa",
             "node", "torre", "torre_estat"]

bloqueig = threading.Lock()


class Base:
    def __init__(self, ruta):
        self.ruta = ruta
        nova = not os.path.exists(ruta)
        with self.con() as c:
            c.executescript(ESQUEMA)
            if nova or c.execute("SELECT COUNT(*) FROM torres").fetchone()[0] == 0:
                self.importa_inicials(c)
            self.migra(c)

    def migra(self, c):
        cs = {r[1] for r in c.execute("PRAGMA table_info(sessions)")}
        if "nom" not in cs:
            c.execute("ALTER TABLE sessions ADD COLUMN nom TEXT")
        if "arxivada" not in cs:
            c.execute("ALTER TABLE sessions ADD COLUMN arxivada INTEGER DEFAULT 0")
        if "fitxer" not in cs:
            c.execute("ALTER TABLE sessions ADD COLUMN fitxer TEXT")
        cols = {r[1] for r in c.execute("PRAGMA table_info(torres)")}
        for col, tip in (("sectors", "INTEGER"), ("antenes", "TEXT"), ("suport", "TEXT"), ("alcada", "REAL")):
            if col not in cols:
                c.execute("ALTER TABLE torres ADD COLUMN %s %s" % (col, tip))
        fet = {r[0] for r in c.execute("SELECT nom FROM migracions")}
        if "operadors" not in fet:
            for t in c.execute("SELECT id, operadors FROM torres").fetchall():
                c.execute("UPDATE torres SET operadors=? WHERE id=?", (normalitza_ops(t["operadors"]), t["id"]))
            c.execute("INSERT INTO migracions VALUES ('operadors')")
        if "campredo" not in fet:
            for t in c.execute("SELECT id, font FROM torres WHERE municipi='Tortosa' AND adreca LIKE 'CL ECIJA%'").fetchall():
                if t["font"] == "mòbil":
                    c.execute("DELETE FROM enllacos WHERE torre=?", (t["id"],))
                    c.execute("DELETE FROM torres WHERE id=?", (t["id"],))
                    c.execute("INSERT OR IGNORE INTO esborrades VALUES (?)", (t["id"],))
                else:
                    c.execute("UPDATE torres SET estat='desmantellada', nom=COALESCE(nom,'Campredó (desmantellada)') WHERE id=?", (t["id"],))
            if not c.execute("SELECT 1 FROM torres WHERE municipi='Tortosa' AND adreca LIKE 'CL ECIJA%'").fetchone():
                ft = os.path.join(INICIALS, "torres.csv")
                if os.path.exists(ft):
                    with open(ft, encoding="utf-8") as f:
                        for r in csv.DictReader(f, delimiter=";"):
                            if r["municipi"] == "Tortosa" and r["adreca"].startswith("CL ECIJA"):
                                c.execute("INSERT OR REPLACE INTO torres (id, prov, municipi, lat, lon, operadors, adreca, nom, font, estat) "
                                          "VALUES (?,?,?,?,?,?,?, 'Campredó (desmantellada)', 'antenasmoviles.es', 'desmantellada')",
                                          (int(r["id"]), r["prov"], r["municipi"], float(r["lat"]), float(r["lon"]), r["operadors"], r["adreca"]))
                                c.execute("DELETE FROM esborrades WHERE id=?", (int(r["id"]),))
            c.execute("INSERT INTO migracions VALUES ('campredo')")
        if "xarxa_lte" not in fet:
            c.execute("UPDATE lectures SET xarxa='4G' WHERE tec='LTE' AND xarxa LIKE '5G+%'")
            c.execute("INSERT INTO migracions VALUES ('xarxa_lte')")
        if "nodes_3g2g" not in fet:
            # 3G i 2G: el lloc és la cel·la sense l'última xifra (abans el 3G s'agrupava per l'RNC)
            for q in NODES_3G_2G:
                c.execute(q)
            c.execute("DELETE FROM enllacos WHERE node LIKE 'W:%'")
            # Enllaços fets amb llocs 3G de l'Excel tractats per error com a eNB (ID >> 8): passen al lloc 3G correcte
            for r in c.execute("SELECT id, tecnologia FROM celles WHERE origen='excel' AND (tecnologia LIKE '%UMTS%' OR tecnologia LIKE '3G%')").fetchall():
                fals, bo = "E:%d" % (r[0] >> 8), node_excel(r[0], r[1])
                e = c.execute("SELECT torre, estat, temps FROM enllacos WHERE node=?", (fals,)).fetchone()
                if e:
                    c.execute("INSERT OR REPLACE INTO enllacos (node, torre, estat, temps) VALUES (?,?,?,?)", (bo, e[0], e[1], e[2]))
                    c.execute("DELETE FROM enllacos WHERE node=?", (fals,))
            c.execute("INSERT INTO migracions VALUES ('nodes_3g2g')")

    def con(self):
        c = sqlite3.connect(self.ruta, timeout=30)
        c.row_factory = sqlite3.Row
        return c

    # ---------- dades inicials (les mateixes que porta l'app del mòbil) ----------
    def importa_inicials(self, c):
        ft = os.path.join(INICIALS, "torres.csv")
        if os.path.exists(ft):
            with open(ft, encoding="utf-8") as f:
                for r in csv.DictReader(f, delimiter=";"):
                    c.execute("INSERT OR IGNORE INTO torres (id, prov, municipi, lat, lon, operadors, adreca, font) "
                              "VALUES (?,?,?,?,?,?,?, 'antenasmoviles.es')",
                              (int(r["id"]), r["prov"], r["municipi"], float(r["lat"]), float(r["lon"]),
                               r["operadors"], r["adreca"]))
        fc = os.path.join(INICIALS, "celles.csv")
        if os.path.exists(fc):
            with open(fc, encoding="utf-8") as f:
                for r in csv.DictReader(f, delimiter=";"):
                    c.execute("INSERT OR IGNORE INTO celles (id, tecnologia, lloc, provincia, amplada, notes, origen) "
                              "VALUES (?,?,?,?,?,?, 'excel')",
                              (int(r["id"]), r["tecnologia"], r["lloc"], r["provincia"], r["amplada"], r["notes"]))

    # ---------- rebre les dades del mòbil ----------
    def fusiona(self, fitxer_mobil, disp):
        with bloqueig, self.con() as c:
            m = sqlite3.connect(fitxer_mobil)
            m.row_factory = sqlite3.Row
            taules = {r[0] for r in m.execute("SELECT name FROM sqlite_master WHERE type='table'")}
            cols_m = {r[1] for r in m.execute("PRAGMA table_info(lectures)")}
            res = {"lectures_noves": 0, "celles_noves": 0, "torres_noves": 0, "sessions_noves": 0}

            # Torres del mòbil
            mapa = {}  # id del mòbil -> id del PC
            if "torres" in taules:
                cols_t = {r[1] for r in m.execute("PRAGMA table_info(torres)")}
                for t in m.execute("SELECT * FROM torres"):
                    t = dict(t)
                    estat_m = t.get("estat") if "estat" in cols_t else None
                    pc = c.execute("SELECT * FROM torres WHERE id=?", (t["id"],)).fetchone()
                    mp = c.execute("SELECT id_pc FROM mapa_torres WHERE dispositiu=? AND id_local=?", (disp, t["id"])).fetchone()
                    if mp:
                        mapa[t["id"]] = mp[0]
                        continue
                    if c.execute("SELECT 1 FROM esborrades WHERE id=?", (t["id"],)).fetchone():
                        continue
                    if pc is not None and abs(pc["lat"] - t["lat"]) < 1e-5 and abs(pc["lon"] - t["lon"]) < 1e-5:
                        mapa[t["id"]] = t["id"]
                        # canvis fets al mòbil des de la darrera sincronització
                        if (t.get("nom") or None) != (pc["nom_enviat"] or None) and t.get("nom"):
                            c.execute("UPDATE torres SET nom=? WHERE id=?", (t["nom"], t["id"]))
                        if (estat_m or None) != (pc["estat_enviat"] or None):
                            c.execute("UPDATE torres SET estat=? WHERE id=?", (estat_m, t["id"]))
                        continue
                    # torre nova creada al mòbil
                    nou = max(ID_TORRE_PC, c.execute("SELECT COALESCE(MAX(id),0) FROM torres").fetchone()[0]) + 1
                    c.execute("INSERT INTO torres (id, prov, municipi, lat, lon, operadors, adreca, nom, font, estat) "
                              "VALUES (?,?,?,?,?,?,?,?,?,?)",
                              (nou, t.get("prov"), t.get("municipi"), t["lat"], t["lon"], t.get("operadors"),
                               t.get("adreca"), t.get("nom"), "mòbil", estat_m))
                    c.execute("INSERT INTO mapa_torres VALUES (?,?,?)", (disp, t["id"], nou))
                    mapa[t["id"]] = nou
                    res["torres_noves"] += 1

            # Torres esborrades al mòbil
            if "esborrades" in taules:
                for r in m.execute("SELECT id FROM esborrades"):
                    tid = mapa.get(r["id"], r["id"])
                    if c.execute("SELECT 1 FROM torres WHERE id=?", (tid,)).fetchone():
                        c.execute("DELETE FROM enllacos WHERE torre=?", (tid,))
                        c.execute("DELETE FROM torres WHERE id=?", (tid,))
                    c.execute("INSERT OR IGNORE INTO esborrades VALUES (?)", (tid,))

            # Rebuigs
            if "rebuigs" in taules:
                for r in m.execute("SELECT node, torre FROM rebuigs"):
                    tid = mapa.get(r["torre"], r["torre"])
                    c.execute("INSERT OR IGNORE INTO rebuigs VALUES (?,?)", (r["node"], tid))
                    c.execute("DELETE FROM enllacos WHERE node=? AND torre=?", (r["node"], tid))

            # Enllaços: guanya el més recent
            if "enllacos" in taules:
                for e in m.execute("SELECT node, torre, estat, temps FROM enllacos"):
                    tid = mapa.get(e["torre"], e["torre"])
                    if c.execute("SELECT 1 FROM rebuigs WHERE node=? AND torre=?", (e["node"], tid)).fetchone():
                        continue
                    pc = c.execute("SELECT temps FROM enllacos WHERE node=?", (e["node"],)).fetchone()
                    if pc is None or (e["temps"] or 0) > (pc["temps"] or 0):
                        c.execute("INSERT OR REPLACE INTO enllacos VALUES (?,?,?,?)", (e["node"], tid, e["estat"], e["temps"]))

            # Cel·les
            for ce in m.execute("SELECT * FROM celles"):
                ce = dict(ce)
                pc = c.execute("SELECT millor_senyal FROM celles WHERE id=?", (ce["id"],)).fetchone()
                if pc is None:
                    c.execute("INSERT INTO celles (id, tecnologia, lloc, provincia, amplada, notes, origen, primer_vist, "
                              "darrer_vist, cops, millor_senyal, lat, lon, pci, tac, arfcn, banda) "
                              "VALUES (:id,:tecnologia,:lloc,:provincia,:amplada,:notes,:origen,:primer_vist,:darrer_vist,"
                              ":cops,:millor_senyal,:lat,:lon,:pci,:tac,:arfcn,:banda)", ce)
                    res["celles_noves"] += 1
                else:
                    c.execute("UPDATE celles SET primer_vist=MIN(COALESCE(primer_vist,:primer_vist),COALESCE(:primer_vist,primer_vist)), "
                              "darrer_vist=MAX(COALESCE(darrer_vist,0),COALESCE(:darrer_vist,0)), cops=MAX(COALESCE(cops,0),COALESCE(:cops,0)), "
                              "pci=COALESCE(:pci,pci), tac=COALESCE(:tac,tac), arfcn=COALESCE(:arfcn,arfcn), banda=COALESCE(:banda,banda), "
                              "amplada=CASE WHEN COALESCE(amplada,'')='' THEN :amplada ELSE amplada END "
                              "WHERE id=:id", ce)
                    if ce.get("millor_senyal") is not None and (pc[0] is None or ce["millor_senyal"] > pc[0]):
                        c.execute("UPDATE celles SET millor_senyal=?, lat=?, lon=? WHERE id=?",
                                  (ce["millor_senyal"], ce["lat"], ce["lon"], ce["id"]))

            # Mesures de TA (cercles de distància)
            if "mesures_ta" in taules:
                for r in m.execute("SELECT * FROM mesures_ta"):
                    c.execute("INSERT OR IGNORE INTO mesures_ta (dispositiu, id_local, temps, lat, lon, precisio, node, cell_id, ta, dist) "
                              "VALUES (?,?,?,?,?,?,?,?,?,?)", (disp, r["id"], r["temps"], r["lat"], r["lon"], r["precisio"],
                                                               r["node"], r["cell_id"], r["ta"], r["dist"]))

            # Sessions
            ses = {}
            for s in m.execute("SELECT * FROM sessions"):
                c.execute("INSERT OR IGNORE INTO sessions (dispositiu, id_local, inici, final, lectures) VALUES (?,?,?,?,?)",
                          (disp, s["id"], s["inici"], s["final"], s["lectures"]))
                c.execute("UPDATE sessions SET final=?, lectures=? WHERE dispositiu=? AND id_local=? AND (arxivada=0 OR arxivada IS NULL)",
                          (s["final"], s["lectures"], disp, s["id"]))
                ses[s["id"]] = c.execute("SELECT id FROM sessions WHERE dispositiu=? AND id_local=?", (disp, s["id"])).fetchone()[0]

            # Lectures noves
            darrer = c.execute("SELECT COALESCE(MAX(id_local),0) FROM lectures WHERE dispositiu=?", (disp,)).fetchone()[0]
            guardat = c.execute("SELECT darrer_id FROM dispositius WHERE dispositiu=?", (disp,)).fetchone()
            if guardat and guardat[0] and guardat[0] > darrer:
                darrer = guardat[0]  # lectures ja rebudes i després arxivades: no es tornen a importar
            disponibles = [k for k in COLS_LECT if k in cols_m]
            sel = "SELECT id, sessio, " + ", ".join(disponibles) + " FROM lectures WHERE id>? ORDER BY id"
            ins = ("INSERT OR IGNORE INTO lectures (dispositiu, id_local, sessio, " + ", ".join(disponibles) + ") VALUES (?,?,?"
                   + ",?" * len(disponibles) + ")")
            for l in m.execute(sel, (darrer,)):
                vals = [l[k] for k in disponibles]
                if "torre" in disponibles:
                    i = disponibles.index("torre")
                    if vals[i] is not None:
                        vals[i] = mapa.get(vals[i], vals[i])
                c.execute(ins, [disp, l["id"], ses.get(l["sessio"])] + vals)
                res["lectures_noves"] += 1
            nou_darrer = m.execute("SELECT COALESCE(MAX(id),0) FROM lectures").fetchone()[0]
            c.execute("INSERT OR REPLACE INTO dispositius VALUES (?, ?)", (disp, max(darrer, nou_darrer)))
            m.close()
            res["sessions_tocades"] = sorted(set(v for v in ses.values() if v))
            for q in NODES_3G_2G:
                c.execute(q)
            c.execute("INSERT INTO sincronitzacions (temps, dispositiu, lectures_noves, celles_noves, torres_noves) VALUES (?,?,?,?,?)",
                      (int(time.time() * 1000), disp, res["lectures_noves"], res["celles_noves"], res["torres_noves"]))
            return res

    def per_al_mobil(self):
        with bloqueig, self.con() as c:
            torres = [dict(r) for r in c.execute("SELECT id, prov, municipi, lat, lon, operadors, adreca, nom, font, estat, sectors, antenes, suport, alcada FROM torres")]
            c.execute("UPDATE torres SET nom_enviat=nom, estat_enviat=estat")
            enll = [dict(r) for r in c.execute("SELECT node, torre, estat, temps FROM enllacos")]
            reb = [dict(r) for r in c.execute("SELECT node, torre FROM rebuigs")]
            return {"torres": torres, "enllacos": enll, "rebuigs": reb}


# ---------- càlculs ----------
OPERADORS = ["Movistar", "Vodafone", "Orange", "Digi"]


def normalitza_ops(text):
    t = (text or "").lower()
    out = [o for o in OPERADORS if o.lower() in t or (o == "Digi" and ("ds mobile" in t))]
    return ",".join(out)


def nom_node(n):
    n = str(n or "")
    p = {"E": "eNB ", "G": "gNB ", "U": "lloc 3G ", "M": "lloc 2G "}.get(n[:1])
    return p + n[2:] if p else n


def distancia(lat1, lon1, lat2, lon2):
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp, dl = p2 - p1, math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(a))


def operador(mnc):
    return {"05": "Movistar", "07": "Movistar", "01": "Vodafone", "06": "Vodafone", "03": "Orange", "09": "Orange",
            "22": "Digi"}.get(mnc or "")


def posicio_estimada(punts):
    """Centre ponderat pel senyal dels punts més forts (com més senyal, més a prop de la torre)."""
    p = [x for x in punts if x["lat"] is not None and x["s"] is not None and -140 <= x["s"] <= -30]
    if not p:
        return None
    p.sort(key=lambda x: -x["s"])
    p = p[:max(5, len(p) // 5)]
    w = [10 ** ((x["s"] + 140) / 20.0) for x in p]
    sw = sum(w)
    return {"lat": sum(x["lat"] * wi for x, wi in zip(p, w)) / sw,
            "lon": sum(x["lon"] * wi for x, wi in zip(p, w)) / sw,
            "punts": len(p)}


class App:
    def __init__(self, base):
        self.b = base

    def info(self):
        with self.b.con() as c:
            q = lambda s: c.execute(s).fetchone()[0]
            return {"versio": VERSIO, "dades": os.path.dirname(self.b.ruta), "ips": ips_locals(), "port": PORT,
                    "torres": q("SELECT COUNT(*) FROM torres"), "celles": q("SELECT COUNT(*) FROM celles"),
                    "lectures": q("SELECT COUNT(*) FROM lectures WHERE registrada=1"),
                    "sessions": q("SELECT COUNT(*) FROM sessions"), "enllacos": q("SELECT COUNT(*) FROM enllacos"),
                    "darrera_sync": [dict(r) for r in c.execute("SELECT * FROM sincronitzacions ORDER BY id DESC LIMIT 1")]}

    def torres(self):
        with self.b.con() as c:
            nodes = {}
            for r in c.execute("SELECT node, torre, estat FROM enllacos"):
                nodes.setdefault(r["torre"], []).append({"node": r["node"], "estat": r["estat"]})
            out = []
            for r in c.execute("SELECT id, prov, municipi, lat, lon, operadors, adreca, nom, font, estat, notes, sectors, antenes, suport, alcada FROM torres"):
                d = dict(r)
                d["nodes"] = nodes.get(r["id"], [])
                out.append(d)
            return out

    def desa_torre(self, d):
        with bloqueig, self.b.con() as c:
            if d.get("id"):
                ant = c.execute("SELECT * FROM torres WHERE id=?", (d["id"],)).fetchone()
                if not ant:
                    raise ValueError("Torre inexistent")
                g = lambda k: d.get(k, ant[k])
                alc = g("alcada")
                c.execute("UPDATE torres SET nom=?, lat=?, lon=?, estat=?, notes=?, operadors=?, sectors=?, antenes=?, suport=?, alcada=? WHERE id=?",
                          (g("nom") or None, float(g("lat")), float(g("lon")), g("estat") or None, g("notes"),
                           normalitza_ops(g("operadors")), int(g("sectors")) if g("sectors") not in (None, "") else None,
                           g("antenes") or None, g("suport") or None, float(alc) if alc not in (None, "") else None, d["id"]))
                return {"id": d["id"]}
            nou = max(ID_TORRE_PC, c.execute("SELECT COALESCE(MAX(id),0) FROM torres").fetchone()[0]) + 1
            c.execute("INSERT INTO torres (id, prov, municipi, lat, lon, operadors, adreca, nom, font, estat, notes) "
                      "VALUES (?,?,?,?,?,?,?,?, 'pc', NULL, ?)",
                      (nou, d.get("prov", ""), d.get("municipi", ""), float(d["lat"]), float(d["lon"]),
                       normalitza_ops(d.get("operadors", "Movistar")), d.get("adreca", ""), d.get("nom"), d.get("notes")))
            return {"id": nou}

    def esborra_torre(self, tid):
        with bloqueig, self.b.con() as c:
            c.execute("DELETE FROM enllacos WHERE torre=?", (tid,))
            c.execute("DELETE FROM torres WHERE id=?", (tid,))
            c.execute("INSERT OR IGNORE INTO esborrades VALUES (?)", (tid,))
        return {"ok": True}

    def fusiona_torres(self, de, a):
        """Ajunta la torre 'de' dins la torre 'a' (enllaços, lectures, dades) i esborra 'de'."""
        de, a = int(de), int(a)
        if de == a:
            raise ValueError("És la mateixa torre")
        with bloqueig, self.b.con() as c:
            td = c.execute("SELECT * FROM torres WHERE id=?", (de,)).fetchone()
            ta = c.execute("SELECT * FROM torres WHERE id=?", (a,)).fetchone()
            if not td or not ta:
                raise ValueError("Torre inexistent")
            for camp in ("nom", "notes", "sectors", "antenes", "suport", "alcada"):
                if ta[camp] in (None, "") and td[camp] not in (None, ""):
                    c.execute("UPDATE torres SET %s=? WHERE id=?" % camp, (td[camp], a))
            ops = normalitza_ops((ta["operadors"] or "") + "," + (td["operadors"] or ""))
            c.execute("UPDATE torres SET operadors=? WHERE id=?", (ops, a))
            c.execute("UPDATE enllacos SET torre=? WHERE torre=?", (a, de))
            c.execute("UPDATE OR IGNORE rebuigs SET torre=? WHERE torre=?", (a, de))
            c.execute("DELETE FROM rebuigs WHERE torre=?", (de,))
            c.execute("UPDATE lectures SET torre=? WHERE torre=?", (a, de))
            c.execute("UPDATE mapa_torres SET id_pc=? WHERE id_pc=?", (a, de))
            c.execute("DELETE FROM torres WHERE id=?", (de,))
            c.execute("INSERT OR IGNORE INTO esborrades VALUES (?)", (de,))
        return {"id": a}

    def logos(self):
        d = os.path.join(WEB, "logos")
        if not os.path.isdir(d):
            return {}
        out = {}
        for f in os.listdir(d):
            n, e = os.path.splitext(f)
            if e.lower() in (".png", ".svg", ".jpg", ".jpeg", ".webp"):
                out[n.lower()] = "/logos/" + f
        return out

    def enllac(self, d):
        with bloqueig, self.b.con() as c:
            c.execute("DELETE FROM rebuigs WHERE node=? AND torre=?", (d["node"], d["torre"]))
            c.execute("INSERT OR REPLACE INTO enllacos VALUES (?,?,?,?)",
                      (d["node"], int(d["torre"]), d.get("estat", "suposada"), int(time.time() * 1000)))
        return {"ok": True}

    def treu_enllac(self, d):
        with bloqueig, self.b.con() as c:
            r = c.execute("SELECT torre FROM enllacos WHERE node=?", (d["node"],)).fetchone()
            c.execute("DELETE FROM enllacos WHERE node=?", (d["node"],))
            if d.get("rebutja") and r:
                c.execute("INSERT OR IGNORE INTO rebuigs VALUES (?,?)", (d["node"], r[0]))
        return {"ok": True}

    def nodes(self):
        with self.b.con() as c:
            enll = {r["node"]: dict(r) for r in c.execute("SELECT * FROM enllacos")}
            torres = {r["id"]: dict(r) for r in c.execute("SELECT id, nom, municipi, adreca FROM torres")}
            out = []
            q = ("SELECT node, MIN(tec) tec, MIN(mnc) mnc, COUNT(*) n, MIN(temps) primer, MAX(temps) darrer, "
                 "MAX(CASE WHEN COALESCE(rsrp,dbm) BETWEEN -140 AND -30 THEN COALESCE(rsrp,dbm) END) millor, GROUP_CONCAT(DISTINCT xarxa) xarxes, GROUP_CONCAT(DISTINCT banda) bandes, "
                 "MIN(enb) lloc_num FROM lectures WHERE registrada=1 AND node IS NOT NULL AND node<>'' GROUP BY node ORDER BY darrer DESC")
            for r in c.execute(q):
                d = dict(r)
                d["operador"] = operador(d["mnc"])
                nom_excel = None
                if d["node"].startswith("E:"):
                    enb = int(d["node"][2:])
                    x = c.execute("SELECT lloc FROM celles WHERE id BETWEEN ? AND ? AND lloc<>'' AND origen='excel' LIMIT 1",
                                  (enb << 8, (enb << 8) + 255)).fetchone()
                    nom_excel = x[0] if x else None
                elif d["node"][:2] in ("U:", "M:"):
                    for e in c.execute("SELECT id, tecnologia, lloc FROM celles WHERE origen='excel' AND lloc<>'' AND "
                                       "(tecnologia LIKE '%UMTS%' OR tecnologia LIKE '3G%' OR tecnologia LIKE '2G%')"):
                        if node_excel(e["id"], e["tecnologia"]) == d["node"]:
                            nom_excel = e["lloc"]; break
                d["nom_excel"] = nom_excel
                e = enll.get(d["node"])
                if e:
                    t = torres.get(e["torre"]) or {}
                    d["torre"] = e["torre"]
                    d["torre_estat"] = e["estat"]
                    d["torre_nom"] = t.get("nom") or ((t.get("municipi") or "") + " · " + (t.get("adreca") or ""))
                out.append(d)
            return out

    def punts(self, node=None, sessio=None, limit=20000, cell=None):
        w, a = ["registrada=1", "lat IS NOT NULL"], []
        if cell:
            w.append("cell_id=?"); a.append(int(cell))
        if node:
            w.append("node=?"); a.append(node)
        if sessio:
            w.append("sessio=?"); a.append(int(sessio))
        with self.b.con() as c:
            return [dict(r) for r in c.execute(
                "SELECT id, temps, lat, lon, precisio, xarxa, tec, banda, node, cell_id, pci, arfcn, rsrp, rsrq, sinr, ta, dbm, "
                "lloc, torre, torre_estat, sessio FROM lectures WHERE " + " AND ".join(w) + " ORDER BY id DESC LIMIT ?",
                a + [int(limit)])]

    def cerca_rutes(self, q):  # noqa: C901
        """Cerca un ID de cel·la, una estació (eNB/gNB/lloc 3G/2G) o una torre a totes les rutes."""
        q = (q or "").strip()
        if not q:
            return {"error": "Escriu què vols cercar"}
        conds, args, que, torres_ids = [], [], [], set()
        m = re.match(r"^(?:(e|g|u|m)\s*:|enb|gnb|lloc\s*3g|lloc\s*2g|3g|2g|4g|5g)?\s*(\d+)$", q, re.I)
        if m:
            pre, num = q.lower(), int(m.group(2))
            nodes = []
            if pre.startswith(("e:", "enb", "4g")): nodes = ["E:%d" % num]
            elif pre.startswith(("g:", "gnb", "5g")): nodes = ["G:%d" % num]
            elif pre.startswith(("u:", "lloc 3g", "lloc3g", "3g")): nodes = ["U:%d" % num]
            elif pre.startswith(("m:", "lloc 2g", "lloc2g", "2g")): nodes = ["M:%d" % num]
            elif num >= 1000000:
                conds.append("cell_id=?"); args.append(num); que.append("cel·la %d" % num)
            elif num >= 10000:
                nodes = ["E:%d" % num, "G:%d" % num]
            else:
                nodes = ["U:%d" % num, "M:%d" % num]
            if nodes:
                conds.append("node IN (%s)" % ",".join("?" * len(nodes))); args += nodes
                que += [nom_node(n) for n in nodes]
        else:
            with self.b.con() as c:
                ts = c.execute("SELECT id, nom, municipi FROM torres WHERE (nom LIKE ? OR municipi LIKE ?) "
                               "AND (estat IS NULL OR estat<>'desmantellada') ORDER BY nom LIMIT 8", ("%" + q + "%", "%" + q + "%")).fetchall()
                for t in ts:
                    torres_ids.add(t["id"])
                    que.append(t["nom"] or t["municipi"] or "torre %d" % t["id"])
                if torres_ids:
                    ids = list(torres_ids)
                    nodes = [r[0] for r in c.execute("SELECT node FROM enllacos WHERE torre IN (%s)" % ",".join("?" * len(ids)), ids)]
                    # les estacions enllaçades a la torre; si no en té cap, el que el mòbil va apuntar
                    if nodes:
                        w, a = "node IN (%s)" % ",".join("?" * len(nodes)), nodes
                    else:
                        w, a = "torre IN (%s)" % ",".join("?" * len(ids)), list(ids)
                    conds.append(w); args += a
        if not conds:
            return {"que": q, "punts": [], "rutes": [], "torres": [], "error": "No s'ha trobat cap torre amb aquest nom"}
        where = "l.registrada=1 AND l.lat IS NOT NULL AND (" + " OR ".join(conds) + ")"
        with self.b.con() as c:
            pts = c.execute("SELECT l.id, l.sessio, l.temps, l.lat, l.lon, l.cell_id, l.banda, l.node, "
                            "COALESCE(NULLIF(l.xarxa,''), l.tec) x, COALESCE(l.rsrp, l.dbm) s, l.ta "
                            "FROM lectures l WHERE " + where.replace("cell_id", "l.cell_id").replace("node IN", "l.node IN").replace("torre IN", "l.torre IN")
                            + " ORDER BY l.temps LIMIT 30000", args).fetchall()
            ses = {r["id"]: dict(r) for r in c.execute("SELECT id, nom, inici, final, fitxer FROM sessions")}
            rutes = {}
            for p in pts:
                r = rutes.get(p["sessio"])
                if r is None:
                    s0 = ses.get(p["sessio"], {})
                    r = rutes[p["sessio"]] = {"id": p["sessio"], "nom": s0.get("nom"), "inici": s0.get("inici"), "fitxer": s0.get("fitxer"),
                                              "n": 0, "des_de": p["temps"], "fins": p["temps"], "millor": None, "ta": None, "nodes": set(), "trams": []}
                r["n"] += 1
                r["fins"] = p["temps"]
                r["nodes"].add(p["node"])
                if p["s"] is not None and (r["millor"] is None or p["s"] > r["millor"]): r["millor"] = p["s"]
                if p["ta"] is not None and (r["ta"] is None or p["ta"] < r["ta"]): r["ta"] = p["ta"]
                # trams: talls de més de 2 minuts
                if not r["trams"] or p["temps"] - r["trams"][-1][1] > 120000:
                    r["trams"].append([p["temps"], p["temps"]])
                else:
                    r["trams"][-1][1] = p["temps"]
            for r in rutes.values():
                r["nodes"] = sorted(n for n in r["nodes"] if n)
            # torres relacionades: les cercades, o les enllaçades a les estacions trobades
            nodes = sorted({p["node"] for p in pts if p["node"]})
            if m and nodes:
                que = [nom_node(n) for n in nodes] if not any(x.startswith("cel·la") for x in que) else que
                for e in c.execute("SELECT torre FROM enllacos WHERE node IN (%s)" % ",".join("?" * len(nodes)), nodes):
                    torres_ids.add(e[0])
            torres = []
            for tid in torres_ids:
                t = c.execute("SELECT id, nom, municipi, lat, lon FROM torres WHERE id=?", (tid,)).fetchone()
                if t:
                    t = dict(t)
                    t["nodes"] = [r[0] + "|" + r[1] for r in c.execute("SELECT node, estat FROM enllacos WHERE torre=? AND node IN (%s)"
                                                                        % ",".join("?" * max(1, len(nodes))), [tid] + (nodes or [""]))]
                    torres.append(t)
        return {"que": ", ".join(que) or q,
                "punts": [[round(p["lat"], 6), round(p["lon"], 6), p["sessio"], p["temps"], p["cell_id"], p["banda"], p["node"], p["x"], p["s"], p["ta"]] for p in pts],
                "rutes": sorted(rutes.values(), key=lambda r: r["des_de"], reverse=True),
                "torres": torres, "limit": len(pts) >= 30000}

    def analitza_node(self, node):
        pts = self.punts(node=node, limit=50000)
        est = posicio_estimada([{"lat": p["lat"], "lon": p["lon"], "s": p["rsrp"] if p["rsrp"] is not None else p["dbm"]} for p in pts])
        with self.b.con() as c:
            rebuts = {r[0] for r in c.execute("SELECT torre FROM rebuigs WHERE node=?", (node,))}
            mnc = c.execute("SELECT mnc FROM lectures WHERE node=? AND mnc IS NOT NULL LIMIT 1", (node,)).fetchone()
            op = operador(mnc[0]) if mnc else None
            sug = []
            if est:
                for t in c.execute("SELECT id, nom, municipi, adreca, lat, lon, operadors, estat FROM torres"):
                    if op and op not in (t["operadors"] or ""):
                        continue
                    dd = distancia(est["lat"], est["lon"], t["lat"], t["lon"])
                    if dd < 15000:
                        s = dict(t); s["dist"] = round(dd); s["rebutjada"] = t["id"] in rebuts
                        sug.append(s)
                sug.sort(key=lambda s: s["dist"])
            # TA mínim observat: distància màxima possible a la torre
            tas = [p["ta"] for p in pts if p["ta"] is not None and p["ta"] >= 0 and p["tec"] == "LTE"]
            tas2g = [p["ta"] for p in pts if p["ta"] is not None and p["ta"] >= 0 and p["tec"] == "GSM"]
            # Llocs d'una altra tecnologia vistos als mateixos llocs on aquest node arriba més fort
            propers = []
            forts = sorted([p for p in pts if p["rsrp"] is not None and -140 <= p["rsrp"] <= -30], key=lambda p: -p["rsrp"])[:40]
            if forts:
                vist = {}
                for f in forts:
                    for r in c.execute("SELECT node, lloc FROM lectures WHERE registrada=1 AND node<>? AND node<>'' "
                                       "AND lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? AND substr(node,1,1)<>?",
                                       (node, f["lat"] - 0.002, f["lat"] + 0.002, f["lon"] - 0.0027, f["lon"] + 0.0027, node[:1])):
                        vist.setdefault(r["node"], [0, r["lloc"]])[0] += 1
                for n, (k, ll) in sorted(vist.items(), key=lambda x: -x[1][0])[:6]:
                    nom = ll
                    if n.startswith("E:") and not nom:
                        enb = int(n[2:])
                        x = c.execute("SELECT lloc FROM celles WHERE id BETWEEN ? AND ? AND lloc<>'' LIMIT 1", (enb << 8, (enb << 8) + 255)).fetchone()
                        nom = x[0] if x else None
                    propers.append({"node": n, "vegades": k, "nom": nom})
        with self.b.con() as c:
            mesures = [dict(r) for r in c.execute("SELECT temps, lat, lon, cell_id, ta, dist FROM mesures_ta WHERE node=? ORDER BY temps DESC", (node,))]
        return {"node": node, "estimada": est, "suggeriments": sug[:8], "punts": len(pts), "propers": propers, "mesures": mesures,
                "ta_min_m": round(min(tas) * 78.12) if tas else (round(min(tas2g) * 553.5) if tas2g else None), "operador": op}

    def sessions(self):
        with self.b.con() as c:
            return [dict(r) for r in c.execute(
                "SELECT s.id, s.dispositiu, s.inici, s.final, s.nom, s.arxivada, s.fitxer, "
                "(SELECT COUNT(*) FROM lectures l WHERE l.sessio=s.id AND l.registrada=1) n, "
                "(SELECT COUNT(DISTINCT node) FROM lectures l WHERE l.sessio=s.id AND l.registrada=1) nodes "
                "FROM sessions s ORDER BY s.inici DESC")]

    # ---------- rutes en fitxers ----------
    def carpeta_rutes(self):
        d = os.path.join(os.path.dirname(self.b.ruta), "rutes")
        os.makedirs(d, exist_ok=True)
        return d

    def nom_fitxer(self, s):
        base = time.strftime("%Y-%m-%d_%H%M", time.localtime((s["inici"] or 0) / 1000))
        if s["nom"]:
            net = "".join(ch if ch.isalnum() or ch in " -_" else "" for ch in s["nom"]).strip().replace(" ", "-")
            if net:
                base += "_" + net[:60]
        return base

    def desa_fitxer_ruta(self, sid):
        """Escriu la ruta en CSV (totes les dades) i GPX. Torna el nom del CSV."""
        with self.b.con() as c:
            s = c.execute("SELECT * FROM sessions WHERE id=?", (sid,)).fetchone()
            if not s:
                return None
            cur = c.execute("SELECT * FROM lectures WHERE sessio=? ORDER BY id", (sid,))
            cols = [d[0] for d in cur.description]
            files = cur.fetchall()
            if not files:
                return s["fitxer"]
            d = self.carpeta_rutes()
            nom = self.nom_fitxer(s)
            if s["fitxer"] and s["fitxer"] != nom + ".csv":
                for ext in (".csv", ".gpx"):
                    vell = os.path.join(d, os.path.splitext(s["fitxer"])[0] + ext)
                    if os.path.exists(vell):
                        try:
                            os.remove(vell)
                        except OSError:
                            pass
            with open(os.path.join(d, nom + ".csv"), "w", encoding="utf-8", newline="") as f:
                f.write("# Netmonitor - ruta;%s;%s;%s\n" % (s["nom"] or "", s["inici"] or "", s["final"] or ""))
                w = csv.writer(f, delimiter=";")
                w.writerow(cols)
                for r in files:
                    w.writerow(["" if x is None else x for x in r])
            with open(os.path.join(d, nom + ".gpx"), "w", encoding="utf-8") as f:
                f.write('<?xml version="1.0" encoding="UTF-8"?>\n<gpx version="1.1" creator="Netmonitor" xmlns="http://www.topografix.com/GPX/1/1">\n')
                f.write("<trk><name>%s</name><trkseg>\n" % esc_xml(s["nom"] or nom))
                for r in files:
                    r = dict(zip(cols, r))
                    if r["registrada"] != 1 or r["lat"] is None:
                        continue
                    t = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime((r["temps"] or 0) / 1000))
                    desc = "%s %s %s RSRP %s" % (r.get("xarxa") or r.get("tec") or "", r.get("banda") or "", r.get("node") or "", r.get("rsrp") if r.get("rsrp") is not None else r.get("dbm"))
                    f.write('<trkpt lat="%.7f" lon="%.7f">%s<time>%s</time><desc>%s</desc></trkpt>\n' % (
                        r["lat"], r["lon"], "<ele>%.1f</ele>" % r["altitud"] if r["altitud"] is not None else "", t, esc_xml(desc)))
                f.write("</trkseg></trk></gpx>\n")
            c.execute("UPDATE sessions SET fitxer=? WHERE id=?", (nom + ".csv", sid))
            return nom + ".csv"

    def nom_sessio(self, sid, nom):
        with bloqueig, self.b.con() as c:
            c.execute("UPDATE sessions SET nom=? WHERE id=?", (nom.strip() or None, int(sid)))
        return {"fitxer": self.desa_fitxer_ruta(int(sid))}

    def arxiva_sessio(self, sid):
        sid = int(sid)
        f = self.desa_fitxer_ruta(sid)
        if not f:
            raise ValueError("No s'ha pogut desar el fitxer de la ruta")
        with bloqueig, self.b.con() as c:
            c.execute("DELETE FROM lectures WHERE sessio=?", (sid,))
            c.execute("UPDATE sessions SET arxivada=1 WHERE id=?", (sid,))
        return {"fitxer": f}

    def importa_ruta(self, text, nom_fitxer):
        linies = text.lstrip("\ufeff").splitlines()
        capca = {}
        if linies and (linies[0].startswith("# EbreLand") or linies[0].startswith("# Netmonitor")):
            p = linies[0].split(";")
            capca = {"nom": p[1] if len(p) > 1 else "", "inici": p[2] if len(p) > 2 else "", "final": p[3] if len(p) > 3 else ""}
            linies = linies[1:]
        rd = list(csv.DictReader(linies, delimiter=";"))
        if not rd or "temps" not in rd[0]:
            raise ValueError("Aquest fitxer no és una ruta de Netmonitor")
        disp = "importat:" + os.path.basename(nom_fitxer)
        num = lambda v: None if v in ("", None) else (float(v) if any(ch in v for ch in ".eE") else int(v))
        with bloqueig, self.b.con() as c:
            # si la ruta ja hi és (mateix dispositiu i ids), es reactiva
            d0, i0 = rd[0].get("dispositiu"), rd[0].get("id_local")
            ex = c.execute("SELECT id FROM sessions WHERE dispositiu=? AND inici=?", (d0, num(capca.get("inici") or "") )).fetchone() if capca.get("inici") else None
            if ex:
                sid = ex[0]
                c.execute("DELETE FROM lectures WHERE sessio=?", (sid,))
                c.execute("UPDATE sessions SET arxivada=0 WHERE id=?", (sid,))
            else:
                temps = [int(r["temps"]) for r in rd if r.get("temps")]
                c.execute("INSERT INTO sessions (dispositiu, id_local, inici, final, nom, arxivada) VALUES (?,?,?,?,?,0)",
                          (disp, int(time.time()), min(temps) if temps else None, max(temps) if temps else None,
                           capca.get("nom") or os.path.splitext(os.path.basename(nom_fitxer))[0]))
                sid = c.execute("SELECT last_insert_rowid()").fetchone()[0]
            n = 0
            for r in rd:
                vals = {k: num(r.get(k, "")) if k not in ("tec", "mcc", "mnc", "banda", "lloc", "xarxa", "node", "torre_estat") else (r.get(k) or None) for k in COLS_LECT}
                dsp = r.get("dispositiu") or disp
                idl = num(r.get("id_local", "")) or n
                c.execute("INSERT OR REPLACE INTO lectures (dispositiu, id_local, sessio, " + ", ".join(COLS_LECT) + ") VALUES (?,?,?" + ",?" * len(COLS_LECT) + ")",
                          [dsp, idl, sid] + [vals[k] for k in COLS_LECT])
                n += 1
        self.desa_fitxer_ruta(sid)
        return {"sessio": sid, "lectures": n}

    # ---------- canals de cada torre ----------
    def canals_torre(self, tid):
        with self.b.con() as c:
            nodes = [r[0] for r in c.execute("SELECT node FROM enllacos WHERE torre=?", (int(tid),))]
            out = []
            for node in nodes:
                tipus, num_ = node.split(":", 1)
                num_ = int(num_)
                if tipus == "E":
                    lo, hi = num_ << 8, (num_ << 8) + 255
                elif tipus == "G":
                    lo, hi = num_ << 14, (num_ << 14) + 16383
                elif tipus in ("U", "M"):
                    tecx = "WCDMA" if tipus == "U" else "GSM"
                    for r in c.execute("SELECT cell_id, COUNT(*) n, MAX(temps) darrer, "
                                       "MAX(CASE WHEN COALESCE(rsrp,dbm) BETWEEN -140 AND -30 THEN COALESCE(rsrp,dbm) END) millor "
                                       "FROM lectures WHERE node=? AND registrada=1 AND cell_id IS NOT NULL GROUP BY cell_id", (node,)):
                        ra = c.execute("SELECT arfcn, COUNT(*) FROM lectures WHERE cell_id=? AND tec=? AND arfcn IS NOT NULL "
                                       "GROUP BY arfcn ORDER BY 2 DESC LIMIT 1", (r["cell_id"], tecx)).fetchone()
                        out.append({"node": node, "cell_id": r["cell_id"], "tec": "3G" if tipus == "U" else "2G",
                                    "banda": banda_3g2g(tecx, ra[0] if ra else None), "sector": r["cell_id"] % 10,
                                    "n": r["n"], "millor": r["millor"], "darrer": r["darrer"], "nom_excel": None, "tec_excel": None})
                    continue
                else:
                    continue
                vistes = {}
                for r in c.execute("SELECT cell_id, MIN(tec) tec, MAX(banda) banda, MAX(pci) pci, MAX(arfcn) arfcn, COUNT(*) n, "
                                   "MAX(CASE WHEN COALESCE(rsrp,dbm) BETWEEN -140 AND -30 THEN COALESCE(rsrp,dbm) END) millor, MAX(temps) darrer "
                                   "FROM lectures WHERE cell_id BETWEEN ? AND ? GROUP BY cell_id", (lo, hi)):
                    vistes[r["cell_id"]] = dict(r)
                excel = {r["id"]: dict(r) for r in c.execute("SELECT id, tecnologia, lloc, origen FROM celles WHERE id BETWEEN ? AND ?", (lo, hi))}
                for cid in sorted(set(vistes) | set(excel)):
                    v, e = vistes.get(cid, {}), excel.get(cid, {})
                    part = cid - lo
                    if tipus == "E":
                        sector, codi = part // 10, part % 10
                        banda = v.get("banda") or e.get("tecnologia") or ""
                        tec = "4G"
                    else:
                        sector = part % 1000
                        banda = v.get("banda") or {0: "3500 (n78)", 1: "700 (n28)", 2: "2100 (n1)"}.get(part // 1000, "")
                        tec = "5G SA"
                    out.append({"node": node, "cell_id": cid, "tec": tec, "banda": banda, "sector": sector,
                                "pci": v.get("pci"), "arfcn": v.get("arfcn"), "n": v.get("n", 0), "millor": v.get("millor"),
                                "darrer": v.get("darrer"), "origen": e.get("origen") or ("detectada" if v else ""),
                                "nom_excel": e.get("lloc"), "tec_excel": e.get("tecnologia")})
            out.sort(key=lambda x: (x["tec"], x["sector"], str(x["banda"])))
            return out

    # ---------- configuració ----------
    def config(self):
        out = dict(CONFIG_DEFECTE)
        with self.b.con() as c:
            for r in c.execute("SELECT clau, valor FROM config"):
                try:
                    out[r["clau"]] = json.loads(r["valor"])
                except Exception:
                    out[r["clau"]] = r["valor"]
        return out

    def desa_config(self, d):
        with bloqueig, self.b.con() as c:
            for k, v in d.items():
                if k in CONFIG_DEFECTE:
                    c.execute("INSERT OR REPLACE INTO config VALUES (?,?)", (k, json.dumps(v)))
        return self.config()

    def copia_seguretat(self, forca=False):
        """Còpia de netmonitor.db a la carpeta 'copies' (com a molt una per dia, o quan es demana)."""
        cfg = self.config()
        dies = float(cfg.get("copia_dies") or 0)
        if dies <= 0 and not forca:
            return None
        d = os.path.join(os.path.dirname(self.b.ruta), "copies")
        os.makedirs(d, exist_ok=True)
        fets = sorted(f for f in os.listdir(d) if f.startswith("netmonitor_") and f.endswith(".db"))
        if fets and not forca:
            darrera = os.path.getmtime(os.path.join(d, fets[-1]))
            if time.time() - darrera < dies * 86400 - 600:
                return None
        nom = "netmonitor_%s.db" % time.strftime("%Y-%m-%d_%H%M")
        with self.b.con() as c:
            c.execute("VACUUM INTO ?", (os.path.join(d, nom),))
        fets = sorted(f for f in os.listdir(d) if f.startswith("netmonitor_") and f.endswith(".db"))
        guarda = max(1, int(cfg.get("copies_guardades") or 10))
        for vell in fets[:-guarda]:
            try:
                os.remove(os.path.join(d, vell))
            except OSError:
                pass
        return nom

    # ---------- pendents ----------
    def pendents(self):
        """Estacions captades sense torre i llocs de l'Excel sense torre (amb torres candidates pel nom)."""
        with self.b.con() as c:
            enll = {r["node"]: r["torre"] for r in c.execute("SELECT node, torre FROM enllacos")}
            torres = [dict(r) for r in c.execute("SELECT id, nom, municipi, adreca, lat, lon, operadors, estat FROM torres "
                                                 "WHERE estat IS NULL OR estat<>'desmantellada'")]
            llocs = {}
            for r in c.execute("SELECT id, tecnologia, lloc, provincia FROM celles WHERE origen='excel' AND (id>1000000 OR tecnologia LIKE '2G%') AND lloc<>''"):
                d = llocs.setdefault(r["lloc"], {"lloc": r["lloc"], "enb": set(), "celles": 0, "tec": set(), "prov": r["provincia"]})
                d["enb"].add(node_excel(r["id"], r["tecnologia"])); d["celles"] += 1; d["tec"].add(r["tecnologia"])
            vistos = {r[0] for r in c.execute("SELECT DISTINCT node FROM lectures WHERE registrada=1 AND node LIKE 'E:%'")}
        sense = []
        with self.b.con() as c:
            for n in self.nodes():
                if n.get("torre"):
                    continue
                ids = []
                for r in c.execute("SELECT cell_id, COUNT(*) n, MAX(arfcn) arfcn, MAX(banda) banda FROM lectures "
                                   "WHERE node=? AND registrada=1 AND cell_id IS NOT NULL GROUP BY cell_id ORDER BY cell_id", (n["node"],)):
                    cid = r["cell_id"]
                    if n["node"].startswith("E:"):
                        tec, banda = "4G", BANDA_4G.get((cid & 255) % 10, r["banda"] or "")
                    elif n["node"].startswith("G:"):
                        ra = c.execute("SELECT arfcn, COUNT(*) FROM lectures WHERE cell_id=? AND registrada=1 AND arfcn IS NOT NULL "
                                       "GROUP BY arfcn ORDER BY 2 DESC LIMIT 1", (cid,)).fetchone()
                        bn = banda_nr(ra[0] if ra else None)
                        tec, banda = "5G SA", bn[0] if bn else (r["banda"] or "")
                    else:
                        tecx = "WCDMA" if n["node"][:1] == "U" else "GSM"
                        ra = c.execute("SELECT arfcn, COUNT(*) FROM lectures WHERE cell_id=? AND tec=? AND arfcn IS NOT NULL "
                                       "GROUP BY arfcn ORDER BY 2 DESC LIMIT 1", (cid, tecx)).fetchone()
                        tec, banda = ("3G" if tecx == "WCDMA" else "2G"), banda_3g2g(tecx, ra[0] if ra else None)
                    ids.append({"id": cid, "tec": tec, "banda": banda, "n": r["n"]})
                sense.append({"node": n["node"], "nom_excel": n.get("nom_excel"), "n": n["n"], "millor": n["millor"],
                              "xarxes": n["xarxes"], "darrer": n["darrer"], "ids": ids,
                              "candidates": candidates_nom(n["nom_excel"], torres) if n.get("nom_excel") else []})
        excel = []
        for l, d in sorted(llocs.items()):
            nodes = sorted(d["enb"])
            fet = [enll[n] for n in nodes if n in enll]
            if fet:
                continue
            excel.append({"lloc": l, "nodes": nodes, "celles": d["celles"], "tec": sorted(d["tec"]), "prov": d["prov"],
                          "vist": any(n in vistos for n in nodes), "candidates": candidates_nom(l, torres)})
        return {"sense_torre": sense, "excel": excel}

    def enllaca_lloc(self, d):
        """Enllaça totes les estacions d'un lloc de l'Excel a una torre (confirmades: l'Excel és fiable)."""
        with self.b.con() as c:
            enbs = sorted({node_excel(r[0], r[1]) for r in c.execute("SELECT id, tecnologia FROM celles WHERE origen='excel' AND lloc=? AND (id>1000000 OR tecnologia LIKE '2G%')", (d["lloc"],))})
        for e in enbs:
            self.enllac({"node": e, "torre": int(d["torre"]), "estat": "confirmada"})
        return {"nodes": len(enbs)}

    # ---------- quadre de freqüències de la torre ----------
    def frequencies(self, tid):
        """Agrupat per banda i estació: cada ID amb la seva tecnologia. 'vista' diu si s'ha captat."""
        grups = {}
        for x in self.canals_torre(tid):
            cid, node = x["cell_id"], x["node"]
            if node[:2] in ("U:", "M:"):
                b = x["banda"] or "?"
                mhz = 900 if b.startswith("900") else 1800 if b.startswith("1800") else 2100 if b.startswith("2100") else 9999
                tec, rep = x["tec"], ("Lloc 3G " if node[0] == "U" else "Lloc 2G ") + node[2:]
                g = grups.setdefault((mhz, x["tec"] + " " + b, rep), {"banda": b, "mhz": mhz, "repetidor": rep, "ids": []})
                g["ids"].append({"id": cid, "tec": tec, "vista": True, "n": x["n"]})
                continue
            if node.startswith("E:"):
                u = (cid & 255) % 10
                banda, mhz = BANDA_4G.get(u, x["banda"] or "?"), MHZ_4G.get(u, 9999)
                tex = (x.get("tec_excel") or "")
                tec = "4G" + (" · àncora 5G" if tex.upper().startswith("5G") else "")
                rep = "eNB " + node[2:]
            else:
                # 5G SA: només el que s'ha detectat (banda pel canal més repetit d'aquesta cel·la)
                if not x["n"]:
                    continue
                with self.b.con() as c:
                    r = c.execute("SELECT arfcn, COUNT(*) FROM lectures WHERE cell_id=? AND registrada=1 AND arfcn IS NOT NULL "
                                  "GROUP BY arfcn ORDER BY 2 DESC LIMIT 1", (cid,)).fetchone()
                b = banda_nr(r[0] if r else None)
                banda, mhz = b if b else ("canal " + str(r[0]) if r else "?", 9999)
                tec, rep = "5G SA", "gNB " + node[2:]
            g = grups.setdefault((mhz, banda, rep), {"banda": banda, "mhz": mhz, "repetidor": rep, "ids": []})
            g["ids"].append({"id": cid, "tec": tec, "vista": bool(x["n"]), "n": x["n"]})
        out = sorted(grups.values(), key=lambda g: (g["mhz"], g["repetidor"]))
        for g in out:
            g["ids"].sort(key=lambda i: i["id"])
        return out

    # ---------- resum ----------
    def resum(self):
        with self.b.con() as c:
            q = lambda s, *a: c.execute(s, a).fetchone()[0]
            ops = {o: q("SELECT COUNT(*) FROM torres WHERE operadors LIKE ? AND (estat IS NULL OR estat<>'desmantellada')", "%" + o + "%") for o in OPERADORS}
            excel_ids = {r[0] for r in c.execute("SELECT id FROM celles WHERE origen='excel'")}
            vistes = {r[0] for r in c.execute("SELECT DISTINCT cell_id FROM lectures WHERE registrada=1 AND cell_id IS NOT NULL AND mnc IN ('07','05')")}
            xarxes = [dict(r) for r in c.execute("SELECT COALESCE(NULLIF(xarxa,''), tec) x, COUNT(*) n FROM lectures WHERE registrada=1 GROUP BY 1 ORDER BY 2 DESC")]
            sync = [dict(r) for r in c.execute("SELECT * FROM sincronitzacions ORDER BY id DESC LIMIT 5")]
            nodes = q("SELECT COUNT(DISTINCT node) FROM lectures WHERE registrada=1 AND node<>''")
            enll = {r["estat"]: r["n"] for r in c.execute("SELECT estat, COUNT(*) n FROM enllacos GROUP BY estat")}
            return {"torres_operador": ops, "torres": q("SELECT COUNT(*) FROM torres"),
                    "torres_meves": q("SELECT COUNT(*) FROM torres WHERE font IN ('pc','mòbil','usuari')"),
                    "celles_excel": len(excel_ids), "celles_excel_vistes": len(excel_ids & vistes),
                    "celles_noves": len(vistes - excel_ids), "celles_vistes": len(vistes), "estacions": nodes,
                    "enllacos": enll, "xarxes": xarxes, "sincronitzacions": sync,
                    "lectures": q("SELECT COUNT(*) FROM lectures WHERE registrada=1"),
                    "sessions": q("SELECT COUNT(*) FROM sessions")}

    # ---------- sortides amb estadístiques ----------
    def sessions_detall(self):
        out = []
        with self.b.con() as c:
            for s in self.sessions():
                if s["arxivada"]:
                    out.append(s); continue
                pts = c.execute("SELECT temps, lat, lon, COALESCE(NULLIF(xarxa,''), tec) x FROM lectures WHERE sessio=? AND registrada=1 "
                                "AND lat IS NOT NULL ORDER BY temps", (s["id"],)).fetchall()
                dist, temps_x, prev = 0.0, {}, None
                for p in pts:
                    if prev is not None:
                        dd = distancia(prev["lat"], prev["lon"], p["lat"], p["lon"])
                        dt = (p["temps"] - prev["temps"]) / 1000.0
                        if dd < 3000:
                            dist += dd
                        if 0 < dt < 300:
                            temps_x[prev["x"] or "?"] = temps_x.get(prev["x"] or "?", 0) + dt
                    prev = p
                pas = max(1, len(pts) // 80)
                s["km"] = round(dist / 1000, 1)
                s["temps_xarxa"] = temps_x
                s["traca"] = [[round(p["lat"], 5), round(p["lon"], 5)] for p in pts[::pas]]
                out.append(s)
        return out

    def cobertura(self, s, w, n, e, limit=30000):
        with self.b.con() as c:
            files = c.execute("SELECT lat, lon, COALESCE(NULLIF(xarxa,''), tec) x, COALESCE(rsrp, dbm) s FROM lectures "
                              "WHERE registrada=1 AND lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? ORDER BY id DESC LIMIT ?",
                              (float(s), float(n), float(w), float(e), int(limit))).fetchall()
            return [[round(r["lat"], 5), round(r["lon"], 5), r["x"], r["s"]] for r in files]

    def torre_de_punt(self, lid):
        """Per a un punt d'una ruta: la torre on era connectat (de la lectura o de l'enllaç del seu lloc)."""
        with self.b.con() as c:
            l = c.execute("SELECT node, torre FROM lectures WHERE id=?", (int(lid),)).fetchone()
            if not l:
                return {}
            tid = l["torre"]
            if not tid and l["node"]:
                e = c.execute("SELECT torre FROM enllacos WHERE node=?", (l["node"],)).fetchone()
                tid = e[0] if e else None
            if not tid:
                return {}
            t = c.execute("SELECT id, nom, municipi, adreca, lat, lon FROM torres WHERE id=?", (tid,)).fetchone()
            return dict(t) if t else {}

    # ---------- mòbil en directe ----------
    def mobil_estat(self, d, disp):
        d["rebut"] = int(time.time() * 1000)
        d["dispositiu"] = disp
        ESTAT_MOBIL[disp] = d
        with bloqueig, self.b.con() as c:
            ordres = [dict(r) for r in c.execute("SELECT id, ordre FROM mobil_ordres WHERE (dispositiu=? OR dispositiu IS NULL) "
                                                  "AND lliurada IS NULL ORDER BY id", (disp,))]
            for o in ordres:
                c.execute("UPDATE mobil_ordres SET lliurada=? WHERE id=?", (int(time.time() * 1000), o["id"]))
            for r in d.get("resultats") or []:
                c.execute("UPDATE mobil_ordres SET resultat=? WHERE id=?", (str(r.get("resultat", "")), int(r.get("id", 0))))
        return {"ordres": [{**json.loads(o["ordre"]), "id": o["id"]} for o in ordres]}

    def mobil_consulta(self):
        with self.b.con() as c:
            ordres = [dict(r) for r in c.execute("SELECT * FROM mobil_ordres ORDER BY id DESC LIMIT 15")]
        ara = time.time() * 1000
        mobils = []
        for disp, e in ESTAT_MOBIL.items():
            e = dict(e); e["fa_s"] = round((ara - e["rebut"]) / 1000)
            mobils.append(e)
        return {"mobils": mobils, "ordres": ordres}

    def mobil_ordre(self, d):
        if d.get("ordre") not in ("config", "sincronitza", "esborra_ruta", "grava", "atura"):
            raise ValueError("Ordre desconeguda")
        with bloqueig, self.b.con() as c:
            c.execute("INSERT INTO mobil_ordres (temps, dispositiu, ordre) VALUES (?,?,?)",
                      (int(time.time() * 1000), d.get("dispositiu"), json.dumps(d, ensure_ascii=False)))
        return {"ok": True}

    def csv(self, taula):
        consultes = {
            "lectures": "SELECT l.*, t.nom AS torre_nom, t.lat AS torre_lat, t.lon AS torre_lon FROM lectures l LEFT JOIN torres t ON t.id=l.torre ORDER BY l.id",
            "torres": "SELECT id, nom, prov, municipi, adreca, lat, lon, operadors, estat, font, notes, "
                      "(SELECT GROUP_CONCAT(node || ' (' || estat || ')', ', ') FROM enllacos e WHERE e.torre=torres.id) AS llocs FROM torres ORDER BY id",
            "celles": "SELECT id, id/256 AS enb, id%256 AS cella, * FROM celles ORDER BY id",
            "enllacos": "SELECT e.*, t.nom, t.municipi, t.adreca, t.lat, t.lon FROM enllacos e LEFT JOIN torres t ON t.id=e.torre ORDER BY node",
        }
        if taula not in consultes:
            raise ValueError("Taula desconeguda")
        out = io.StringIO()
        w = csv.writer(out, delimiter=";")
        with self.b.con() as c:
            cur = c.execute(consultes[taula])
            w.writerow([d[0] for d in cur.description])
            for r in cur:
                w.writerow([str(x).replace(".", ",") if isinstance(x, float) else ("" if x is None else x) for x in r])
        return "\ufeff" + out.getvalue()


ESTAT_MOBIL = {}  # darrer estat rebut de cada mòbil (només a la memòria)
PARAULES_BUIDES = {"torre", "bts", "repetidor", "movistar", "de", "del", "la", "el", "l", "d", "dalt", "zona", "i", "en",
                   "les", "els", "central", "telefonica"}


def paraules(t):
    import unicodedata, re
    t = unicodedata.normalize("NFKD", t or "").encode("ascii", "ignore").decode().lower()
    return set(re.sub(r"[^a-z0-9]+", " ", t).split()) - PARAULES_BUIDES


def candidates_nom(lloc, torres, maxim=6):
    """Torres que poden ser el lloc de l'Excel: primer pel nom, després pel municipi."""
    lw = paraules(lloc)
    if not lw:
        return []
    exactes, munis = [], []
    for t in torres:
        if "movistar" not in (t.get("operadors") or "").lower() and not t.get("nom"):
            continue
        tw, mw = paraules(t.get("nom")), paraules(t.get("municipi"))
        if tw and tw <= lw | mw and lw <= tw | mw:
            exactes.append(t)
        elif mw and mw <= lw:
            munis.append(t)
    sel = exactes or munis
    return [{"id": t["id"], "nom": t.get("nom") or ((t.get("municipi") or "") + " · " + (t.get("adreca") or "")),
             "municipi": t.get("municipi"), "lat": t["lat"], "lon": t["lon"], "pel_nom": bool(exactes)} for t in sel[:maxim]]


NODES_3G_2G = ("UPDATE lectures SET node='U:' || ((cell_id & 65535) / 10) WHERE tec='WCDMA' AND cell_id > 0 AND (node IS NULL OR node NOT LIKE 'U:%')",
               "UPDATE lectures SET node='M:' || (cell_id / 10) WHERE tec='GSM' AND cell_id > 0 AND (node IS NULL OR node NOT LIKE 'M:%')")


def node_excel(cid, tecnologia):
    """Estació d'una cel·la de l'Excel: U:lloc per al 3G (UMTS), M:lloc per al 2G, E:eNB per al 4G."""
    t = (tecnologia or "").upper()
    if "UMTS" in t or t.startswith("3G"):
        return "U:%d" % ((cid & 65535) // 10)
    if t.startswith("2G"):
        return "M:%d" % (cid // 10)
    return "E:%d" % (cid >> 8)


def banda_3g2g(tec, arfcn):
    """Banda del 3G (UARFCN) o 2G (ARFCN) pel canal detectat."""
    if arfcn is None:
        return ""
    if tec == "WCDMA":
        if 2937 <= arfcn <= 3088: return "900 (B8)"
        if 10562 <= arfcn <= 10838: return "2100 (B1)"
    elif tec == "GSM":
        if 1 <= arfcn <= 124 or 975 <= arfcn <= 1023: return "900"
        if 512 <= arfcn <= 885: return "1800"
    return "canal %s" % arfcn


def esc_xml(t):
    return str(t).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;")


def ips_locals():
    ips = set()
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ips.add(s.getsockname()[0])
        s.close()
    except Exception:
        pass
    try:
        for i in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            if not i[4][0].startswith("127."):
                ips.add(i[4][0])
    except Exception:
        pass
    return sorted(ips)


TIPUS = {".html": "text/html; charset=utf-8", ".js": "application/javascript", ".css": "text/css", ".png": "image/png",
         ".svg": "image/svg+xml"}


def fes_handler(app):
    class H(BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def envia(self, codi, cos, tipus="application/json; charset=utf-8", extra=None):
            if isinstance(cos, (dict, list)):
                cos = json.dumps(cos, ensure_ascii=False)
            if isinstance(cos, str):
                cos = cos.encode("utf-8")
            self.send_response(codi)
            self.send_header("Content-Type", tipus)
            self.send_header("Content-Length", str(len(cos)))
            self.send_header("Cache-Control", "no-store")
            for k, v in (extra or {}).items():
                self.send_header(k, v)
            self.end_headers()
            self.wfile.write(cos)

        def cos_json(self):
            n = int(self.headers.get("Content-Length", 0))
            return json.loads(self.rfile.read(n).decode("utf-8") or "{}")

        def do_GET(self):
            u = urlparse(self.path)
            q = {k: v[0] for k, v in parse_qs(u.query).items()}
            try:
                if u.path == "/api/info": return self.envia(200, app.info())
                if u.path == "/api/torres": return self.envia(200, app.torres())
                if u.path == "/api/nodes": return self.envia(200, app.nodes())
                if u.path == "/api/punts": return self.envia(200, app.punts(q.get("node"), q.get("sessio"), q.get("limit", 20000), q.get("cell")))
                if u.path == "/api/canals": return self.envia(200, app.canals_torre(q["id"]))
                if u.path == "/api/node": return self.envia(200, app.analitza_node(q["node"]))
                if u.path == "/api/sessions": return self.envia(200, app.sessions())
                if u.path == "/api/descarrega": return self.envia(200, app.b.per_al_mobil())
                if u.path == "/api/logos": return self.envia(200, app.logos())
                if u.path == "/api/config": return self.envia(200, app.config())
                if u.path == "/api/pendents": return self.envia(200, app.pendents())
                if u.path == "/api/frequencies": return self.envia(200, app.frequencies(q["id"]))
                if u.path == "/api/resum": return self.envia(200, app.resum())
                if u.path == "/api/sortides": return self.envia(200, app.sessions_detall())
                if u.path == "/api/cobertura": return self.envia(200, app.cobertura(q["s"], q["w"], q["n"], q["e"]))
                if u.path == "/api/torre_punt": return self.envia(200, app.torre_de_punt(q["id"]))
                if u.path == "/api/mobil": return self.envia(200, app.mobil_consulta())
                if u.path == "/api/cerca_rutes": return self.envia(200, app.cerca_rutes(q.get("q", "")))
                if u.path.startswith("/exporta/") and u.path.endswith(".csv"):
                    t = u.path[len("/exporta/"):-4]
                    return self.envia(200, app.csv(t), "text/csv; charset=utf-8",
                                      {"Content-Disposition": "attachment; filename=%s.csv" % t})
                if u.path.startswith("/rutes/"):
                    nom = os.path.basename(u.path[len("/rutes/"):])
                    from urllib.parse import unquote
                    nom = unquote(nom)
                    ruta = os.path.join(app.carpeta_rutes(), nom)
                    if not os.path.isfile(ruta):
                        return self.envia(404, {"error": "no trobat"})
                    with open(ruta, "rb") as f:
                        return self.envia(200, f.read(), "application/octet-stream",
                                          {"Content-Disposition": "attachment; filename*=UTF-8''" + u.path[len("/rutes/"):]})
                # fitxers de la pàgina
                rel = "index.html" if u.path in ("/", "") else u.path.lstrip("/")
                ruta = os.path.normpath(os.path.join(WEB, rel))
                if not ruta.startswith(WEB) or not os.path.isfile(ruta):
                    return self.envia(404, {"error": "no trobat"})
                with open(ruta, "rb") as f:
                    return self.envia(200, f.read(), TIPUS.get(os.path.splitext(ruta)[1], "application/octet-stream"))
            except Exception as e:
                return self.envia(500, {"error": str(e)})

        def do_POST(self):
            u = urlparse(self.path)
            try:
                if u.path == "/api/pujada":
                    n = int(self.headers.get("Content-Length", 0))
                    disp = self.headers.get("X-Dispositiu", "mobil")
                    fd, tmp = tempfile.mkstemp(suffix=".db")
                    with os.fdopen(fd, "wb") as f:
                        rest = n
                        while rest > 0:
                            b = self.rfile.read(min(65536, rest))
                            if not b:
                                break
                            f.write(b)
                            rest -= len(b)
                    try:
                        r = app.b.fusiona(tmp, disp)
                    finally:
                        os.remove(tmp)
                    for sid in r.pop("sessions_tocades", []):
                        try:
                            app.desa_fitxer_ruta(sid)
                        except Exception as e:
                            print("No s'ha pogut desar la ruta", sid, e, flush=True)
                    print(time.strftime("%H:%M:%S"), "Sincronització de", disp, r, flush=True)
                    return self.envia(200, r)
                d = self.cos_json()
                if u.path == "/api/torre": return self.envia(200, app.desa_torre(d))
                if u.path == "/api/torre/esborra": return self.envia(200, app.esborra_torre(int(d["id"])))
                if u.path == "/api/torre/fusiona": return self.envia(200, app.fusiona_torres(d["de"], d["a"]))
                if u.path == "/api/enllac": return self.envia(200, app.enllac(d))
                if u.path == "/api/sessio/nom": return self.envia(200, app.nom_sessio(d["id"], d.get("nom", "")))
                if u.path == "/api/sessio/arxiva": return self.envia(200, app.arxiva_sessio(d["id"]))
                if u.path == "/api/sessio/importa": return self.envia(200, app.importa_ruta(d["text"], d.get("fitxer", "ruta.csv")))
                if u.path == "/api/sessio/fitxers":
                    with app.b.con() as c:
                        ids = [r[0] for r in c.execute("SELECT id FROM sessions WHERE arxivada=0 OR arxivada IS NULL")]
                    return self.envia(200, {"fitxers": [app.desa_fitxer_ruta(i) for i in ids]})
                if u.path == "/api/enllac/treu": return self.envia(200, app.treu_enllac(d))
                if u.path == "/api/enllac/lloc": return self.envia(200, app.enllaca_lloc(d))
                if u.path == "/api/config": return self.envia(200, app.desa_config(d))
                if u.path == "/api/copia": return self.envia(200, {"fitxer": app.copia_seguretat(True)})
                if u.path == "/api/mobil/estat": return self.envia(200, app.mobil_estat(d, self.headers.get("X-Dispositiu", "mobil")))
                if u.path == "/api/mobil/ordre": return self.envia(200, app.mobil_ordre(d))
                return self.envia(404, {"error": "no trobat"})
            except Exception as e:
                return self.envia(500, {"error": str(e)})
    return H


PORT = 8765


def main():
    global PORT
    ap = argparse.ArgumentParser()
    ap.add_argument("--dades", default=os.path.dirname(AQUI), help="carpeta on es guarda netmonitor.db")
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--sense-navegador", action="store_true")
    a = ap.parse_args()
    PORT = a.port
    os.makedirs(a.dades, exist_ok=True)
    base = Base(os.path.join(a.dades, "netmonitor.db"))
    app = App(base)
    with base.con() as c:
        pendents = [r[0] for r in c.execute("SELECT id FROM sessions WHERE (arxivada=0 OR arxivada IS NULL) AND fitxer IS NULL")]
    for sid in pendents:
        try:
            app.desa_fitxer_ruta(sid)
        except Exception as e:
            print("No s'ha pogut desar la ruta", sid, e)
    try:
        f = app.copia_seguretat()
        if f:
            print("Còpia de seguretat:", f)
    except Exception as e:
        print("No s'ha pogut fer la còpia de seguretat:", e)
    try:
        dies = float(app.config().get("arxiva_dies") or 0)
        if dies > 0:
            limit = (time.time() - dies * 86400) * 1000
            with base.con() as c:
                velles = [r[0] for r in c.execute("SELECT id FROM sessions WHERE (arxivada=0 OR arxivada IS NULL) AND final < ?", (limit,))]
            for sid in velles:
                app.arxiva_sessio(sid)
                print("Sortida arxivada automàticament:", sid)
    except Exception as e:
        print("No s'han pogut arxivar sortides velles:", e)
    srv = ThreadingHTTPServer(("0.0.0.0", PORT), fes_handler(app))
    print("Netmonitor PC", VERSIO)
    print("Base de dades:", base.ruta)
    print("Obre al navegador:  http://localhost:%d" % PORT)
    for ip in ips_locals():
        print("Adreça per al mòbil:  %s:%d" % (ip, PORT))
    print("(Tanca aquesta finestra per aturar l'app)")
    if not a.sense_navegador:
        threading.Timer(1.0, lambda: webbrowser.open("http://localhost:%d" % PORT)).start()
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
