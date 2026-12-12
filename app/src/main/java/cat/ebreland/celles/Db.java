package cat.ebreland.celles;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.location.Location;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Base de dades: cel·les, torres, enllaços cel·la-torre, sessions i lectures. */
public class Db extends SQLiteOpenHelper {
    private static Db inst;

    public static synchronized Db get(Context c) {
        if (inst == null) inst = new Db(c.getApplicationContext());
        return inst;
    }

    private final Context ctx;

    private Db(Context c) {
        super(c, "celles.db", null, 8);
        ctx = c;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE celles (id INTEGER PRIMARY KEY, tecnologia TEXT, lloc TEXT, provincia TEXT, "
                + "amplada TEXT, notes TEXT, origen TEXT, primer_vist INTEGER, darrer_vist INTEGER, cops INTEGER DEFAULT 0, "
                + "millor_senyal INTEGER, lat REAL, lon REAL, pci INTEGER, tac INTEGER, arfcn INTEGER, banda TEXT)");
        db.execSQL("CREATE TABLE sessions (id INTEGER PRIMARY KEY AUTOINCREMENT, inici INTEGER, final INTEGER, lectures INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE lectures (id INTEGER PRIMARY KEY AUTOINCREMENT, sessio INTEGER, temps INTEGER, "
                + "lat REAL, lon REAL, precisio REAL, altitud REAL, velocitat REAL, registrada INTEGER, tec TEXT, "
                + "mcc TEXT, mnc TEXT, cell_id INTEGER, enb INTEGER, sector INTEGER, pci INTEGER, tac INTEGER, arfcn INTEGER, "
                + "banda TEXT, rsrp INTEGER, rsrq INTEGER, sinr INTEGER, ta INTEGER, dbm INTEGER, lloc TEXT)");
        db.execSQL("CREATE INDEX idx_lect_sessio ON lectures(sessio)");
        importaExcel(db);
        onUpgrade(db, 1, 8);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int o, int n) {
        if (o < 2) {
            db.execSQL("ALTER TABLE lectures ADD COLUMN xarxa TEXT");
            db.execSQL("ALTER TABLE lectures ADD COLUMN node TEXT");
            db.execSQL("ALTER TABLE lectures ADD COLUMN torre INTEGER");
            db.execSQL("ALTER TABLE lectures ADD COLUMN torre_estat TEXT");
            db.execSQL("CREATE TABLE torres (id INTEGER PRIMARY KEY AUTOINCREMENT, prov TEXT, municipi TEXT, lat REAL, lon REAL, "
                    + "operadors TEXT, adreca TEXT, nom TEXT, font TEXT)");
            db.execSQL("CREATE TABLE enllacos (node TEXT PRIMARY KEY, torre INTEGER, estat TEXT, temps INTEGER)");
            importaTorres(db);
        }
        if (o < 3) {
            db.execSQL("CREATE TABLE IF NOT EXISTS rebuigs (node TEXT, torre INTEGER, PRIMARY KEY(node, torre))");
            db.execSQL("ALTER TABLE torres ADD COLUMN estat TEXT");
            db.execSQL("UPDATE enllacos SET estat='suposada' WHERE estat='confirmada'");
        }
        if (o < 4) {
            db.execSQL("ALTER TABLE torres ADD COLUMN sectors INTEGER");
            db.execSQL("ALTER TABLE torres ADD COLUMN antenes TEXT");
            db.execSQL("ALTER TABLE torres ADD COLUMN suport TEXT");
            db.execSQL("ALTER TABLE torres ADD COLUMN alcada REAL");
            db.execSQL("UPDATE lectures SET xarxa='4G' WHERE tec='LTE' AND xarxa LIKE '5G+%'");
        }
        if (o < 5) {
            db.execSQL("CREATE TABLE IF NOT EXISTS esborrades (id INTEGER PRIMARY KEY)");
        }
        if (o < 7) {
            // 3G i 2G agrupats pel lloc (CID sense l'última xifra), no per l'RNC
            db.execSQL("UPDATE lectures SET node='U:' || ((cell_id & 65535) / 10) WHERE tec='WCDMA' AND cell_id > 0");
            db.execSQL("UPDATE lectures SET node='M:' || (cell_id / 10) WHERE tec='GSM' AND cell_id > 0");
            db.execSQL("DELETE FROM enllacos WHERE node LIKE 'W:%'");
        }
        if (o < 8) {
            db.execSQL("CREATE TABLE IF NOT EXISTS estudis (id INTEGER PRIMARY KEY AUTOINCREMENT, temps INTEGER, torre INTEGER, "
                    + "lat REAL, lon REAL, nodes TEXT, resum TEXT)");
        }
        if (o < 6) {
            db.execSQL("CREATE TABLE IF NOT EXISTS mesures_ta (id INTEGER PRIMARY KEY AUTOINCREMENT, temps INTEGER, lat REAL, lon REAL, "
                    + "precisio REAL, node TEXT, cell_id INTEGER, ta INTEGER, dist INTEGER)");
        }
    }

    private void importaExcel(SQLiteDatabase db) {
        db.beginTransaction();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                ctx.getAssets().open("celles.csv"), StandardCharsets.UTF_8))) {
            String line = r.readLine();
            while ((line = r.readLine()) != null) {
                String[] p = line.split(";", -1);
                if (p.length < 6) continue;
                ContentValues v = new ContentValues();
                v.put("id", Long.parseLong(p[0].trim()));
                v.put("tecnologia", p[1]);
                v.put("lloc", p[2]);
                v.put("provincia", p[3]);
                v.put("amplada", p[4]);
                v.put("notes", p[5]);
                v.put("origen", "excel");
                db.insertWithOnConflict("celles", null, v, SQLiteDatabase.CONFLICT_IGNORE);
            }
            db.setTransactionSuccessful();
        } catch (Exception ignored) {
        } finally {
            db.endTransaction();
        }
    }

    private void importaTorres(SQLiteDatabase db) {
        db.beginTransaction();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                ctx.getAssets().open("torres.csv"), StandardCharsets.UTF_8))) {
            String line = r.readLine();
            while ((line = r.readLine()) != null) {
                String[] p = line.split(";", -1);
                if (p.length < 7) continue;
                ContentValues v = new ContentValues();
                v.put("id", Long.parseLong(p[0]));
                v.put("prov", p[1]);
                v.put("municipi", p[2]);
                v.put("lat", Double.parseDouble(p[3]));
                v.put("lon", Double.parseDouble(p[4]));
                v.put("operadors", p[5]);
                v.put("adreca", p[6]);
                v.put("font", "antenasmoviles.es");
                db.insertWithOnConflict("torres", null, v, SQLiteDatabase.CONFLICT_IGNORE);
            }
            db.setTransactionSuccessful();
        } catch (Exception ignored) {
        } finally {
            db.endTransaction();
        }
    }

    // ---------------- torres ----------------

    public static class Torre {
        public long id;
        public String prov, municipi, operadors, adreca, nom, estat, antenes, suport;
        public Integer sectors;
        public Double alcada;
        public boolean fora() { return "apagada".equals(estat) || "desmantellada".equals(estat); }
        public double lat, lon;
        public float dist = -1;   // metres fins a la posició actual
        public String titol() {
            String t = (nom != null && !nom.isEmpty()) ? nom : municipi + " · " + adreca;
            return "apagada".equals(estat) ? t + " [apagada]" : "desmantellada".equals(estat) ? t + " [desmantellada]" : t;
        }
        public boolean te(String operador) { return operadors != null && operadors.contains(operador); }
    }

    private static Torre torre(Cursor c) {
        Torre t = new Torre();
        t.id = c.getLong(0); t.prov = c.getString(1); t.municipi = c.getString(2);
        t.lat = c.getDouble(3); t.lon = c.getDouble(4); t.operadors = c.getString(5);
        t.adreca = c.getString(6); t.nom = c.getString(7); t.estat = c.getString(8);
        t.sectors = c.isNull(9) ? null : c.getInt(9); t.antenes = c.getString(10); t.suport = c.getString(11);
        t.alcada = c.isNull(12) ? null : c.getDouble(12);
        return t;
    }

    private static final String COLS_T = "id, prov, municipi, lat, lon, operadors, adreca, nom, estat, sectors, antenes, suport, alcada";

    public Torre torre(long id) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS_T + " FROM torres WHERE id=?",
                new String[]{String.valueOf(id)})) {
            return c.moveToFirst() ? torre(c) : null;
        }
    }

    /** Torres properes a una posició (opcionalment només d'un operador), ordenades per distància. */
    public List<Torre> properes(double lat, double lon, String operador, int max, double radiKm) {
        return properes(lat, lon, operador, max, radiKm, null);
    }

    /** Igual, però sense les torres rebutjades per a aquest node ni les apagades. */
    public List<Torre> properes(double lat, double lon, String operador, int max, double radiKm, String excloureNode) {
        double dLat = radiKm / 111.0, dLon = radiKm / (111.0 * Math.cos(Math.toRadians(lat)));
        List<Torre> out = new ArrayList<>();
        String sql = "SELECT " + COLS_T + " FROM torres WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?"
                + (operador != null ? " AND operadors LIKE ?" : "");
        String[] a = operador != null
                ? new String[]{"" + (lat - dLat), "" + (lat + dLat), "" + (lon - dLon), "" + (lon + dLon), "%" + operador + "%"}
                : new String[]{"" + (lat - dLat), "" + (lat + dLat), "" + (lon - dLon), "" + (lon + dLon)};
        float[] d = new float[1];
        try (Cursor c = getReadableDatabase().rawQuery(sql, a)) {
            java.util.Set<Long> rebutjades = excloureNode == null ? new java.util.HashSet<>() : rebutjades(excloureNode);
            while (c.moveToNext()) {
                Torre t = torre(c);
                if (excloureNode != null && (rebutjades.contains(t.id) || t.fora())) continue;
                if ("desmantellada".equals(t.estat)) continue;
                Location.distanceBetween(lat, lon, t.lat, t.lon, d);
                t.dist = d[0];
                out.add(t);
            }
        }
        out.sort((x, y) -> Float.compare(x.dist, y.dist));
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    public List<Torre> totesTorres() {
        List<Torre> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS_T + " FROM torres", null)) {
            while (c.moveToNext()) out.add(torre(c));
        }
        return out;
    }

    public long novaTorre(double lat, double lon, String nom, String operador) {
        ContentValues v = new ContentValues();
        v.put("prov", ""); v.put("municipi", ""); v.put("lat", lat); v.put("lon", lon);
        v.put("operadors", operador); v.put("adreca", ""); v.put("nom", nom); v.put("font", "usuari");
        return getWritableDatabase().insert("torres", null, v);
    }

    /** Esborra una torre (el PC també l'esborrarà en sincronitzar). */
    public void esborraTorre(long id) {
        SQLiteDatabase w = getWritableDatabase();
        w.delete("enllacos", "torre=?", new String[]{String.valueOf(id)});
        w.delete("torres", "id=?", new String[]{String.valueOf(id)});
        ContentValues v = new ContentValues();
        v.put("id", id);
        w.insertWithOnConflict("esborrades", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }

    public static class Sessio { public long id, inici, fi; public int n; }

    public List<Sessio> sessions() {
        List<Sessio> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT s.id, s.inici, COALESCE(s.final, 0), "
                + "(SELECT COUNT(*) FROM lectures l WHERE l.sessio=s.id AND l.registrada=1) FROM sessions s ORDER BY s.inici DESC", null)) {
            while (c.moveToNext()) {
                Sessio x = new Sessio();
                x.id = c.getLong(0); x.inici = c.getLong(1); x.fi = c.getLong(2); x.n = c.getInt(3);
                out.add(x);
            }
        }
        return out;
    }

    /** Una ruta està enviada al PC si totes les seves lectures tenen id <= el darrer enviat. */
    public boolean enviada(long sessio, long darrerEnviat) {
        return compta("SELECT COUNT(*) FROM lectures WHERE sessio=? AND id>?", String.valueOf(sessio), String.valueOf(darrerEnviat)) == 0;
    }

    public void esborraSessio(long id) {
        SQLiteDatabase w = getWritableDatabase();
        w.delete("lectures", "sessio=?", new String[]{String.valueOf(id)});
        w.delete("sessions", "id=?", new String[]{String.valueOf(id)});
    }

    public long maxLectura() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COALESCE(MAX(id),0) FROM lectures", null)) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    // ---------------- canals agrupats per tecnologia i banda (fitxa de torre) ----------------
    public static class Canal { public long id; public int sector, vegades; }
    public static class BandaCanals { public String nom; public int mhz; public final List<Canal> canals = new ArrayList<>(); }
    public static class GrupCanals { public String tec, estacio; public final List<BandaCanals> bandes = new ArrayList<>(); }

    private static int mhzDe(String banda) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{3,4})").matcher(banda == null ? "" : banda);
        return m.find() ? Integer.parseInt(m.group(1)) : 99999;
    }

    private static String bandaNet(String b) {
        if (b == null) return "";
        b = b.replaceAll("^(5G SA|5G NSA|5G|LTE|4g|WCDMA|GSM|3G UMTS|3G|2G)\\s*", "").trim();
        return b;
    }

    public List<GrupCanals> canalsAgrupats(long torre) {
        List<GrupCanals> out = new ArrayList<>();
        String[] lte = {"1800 (B3)", "800 (B20)", "2600 (B7)", "900 (B8)", "2100 (B1)", "700 (B28)"};
        String[] nrb = {"3500 (n78)", "700 (n28)", "2100 (n1)"};
        for (String node : nodesNomes(torre)) {
            String[] p = node.split(":");
            if (p.length < 2) continue;
            long n;
            try { n = Long.parseLong(p[1]); } catch (Exception e) { continue; }
            String t = p[0];
            String sql;
            GrupCanals g = new GrupCanals();
            if (t.equals("E") || t.equals("G")) {
                boolean nr = t.equals("G");
                long lo = nr ? n << 14 : n << 8, hi = nr ? lo + 16383 : lo + 255;
                g.tec = nr ? "5G" : "4G";
                g.estacio = (nr ? "gNB " : "eNB ") + n;
                sql = "SELECT x.id, (SELECT COUNT(*) FROM lectures l WHERE l.cell_id=x.id), "
                        + "(SELECT banda FROM lectures l WHERE l.cell_id=x.id AND banda IS NOT NULL GROUP BY banda ORDER BY COUNT(*) DESC LIMIT 1) "
                        + "FROM (SELECT id FROM celles WHERE id BETWEEN " + lo + " AND " + hi
                        + " UNION SELECT DISTINCT cell_id FROM lectures WHERE cell_id BETWEEN " + lo + " AND " + hi + ") x ORDER BY x.id";
            } else if (t.equals("U") || t.equals("M")) {
                boolean umts = t.equals("U");
                g.tec = umts ? "3G" : "2G";
                g.estacio = (umts ? "Lloc 3G " : "Lloc 2G ") + n;
                String cond = umts ? "((%s & 65535) / 10) = " + n : "(%s / 10) = " + n;
                String tecL = umts ? "l.tec='WCDMA'" : "l.tec='GSM'";
                String tecC = umts ? "(tecnologia LIKE '%3G%' OR tecnologia LIKE 'WCDMA%' OR tecnologia LIKE '%UMTS%')"
                        : "(tecnologia LIKE '%2G%' OR tecnologia LIKE 'GSM%')";
                sql = "SELECT x.id, (SELECT COUNT(*) FROM lectures l WHERE l.cell_id=x.id AND " + tecL + "), "
                        + "(SELECT banda FROM lectures l WHERE l.cell_id=x.id AND " + tecL + " AND banda IS NOT NULL GROUP BY banda ORDER BY COUNT(*) DESC LIMIT 1) "
                        + "FROM (SELECT id FROM celles WHERE " + tecC + " AND " + String.format(cond, "id") + " "
                        + "UNION SELECT DISTINCT cell_id FROM lectures l WHERE " + tecL + " AND " + String.format(cond, "l.cell_id") + ") x ORDER BY x.id";
            } else continue;
            java.util.LinkedHashMap<String, BandaCanals> bs = new java.util.LinkedHashMap<>();
            try (Cursor c = getReadableDatabase().rawQuery(sql, null)) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    String banda = bandaNet(c.getString(2));
                    Canal k = new Canal();
                    k.id = id;
                    k.vegades = c.getInt(1);
                    if (t.equals("E")) {
                        int u = (int) (id & 255) % 10;
                        if (banda.isEmpty() && u < lte.length) banda = lte[u];
                        k.sector = (int) (id & 255) / 10;
                    } else if (t.equals("G")) {
                        int b = (int) ((id & 16383) / 1000);
                        if (banda.isEmpty() && b < nrb.length) banda = nrb[b];
                        k.sector = (int) ((id & 16383) % 1000);
                    } else if (t.equals("U")) {
                        k.sector = (int) ((id & 65535) % 10);
                    } else {
                        k.sector = (int) (id % 10);
                    }
                    if (banda.isEmpty()) banda = "banda desconeguda";
                    BandaCanals bc = bs.get(banda);
                    if (bc == null) { bc = new BandaCanals(); bc.nom = banda; bc.mhz = mhzDe(banda); bs.put(banda, bc); }
                    bc.canals.add(k);
                }
            } catch (Exception ignored) {}
            if (bs.isEmpty()) continue;
            // 3G/2G: si l'estació només té una banda coneguda, els canals sense banda (correlatius) són de la mateixa
            BandaCanals sense = bs.get("banda desconeguda");
            if (sense != null && (t.equals("U") || t.equals("M"))) {
                List<String> conegudes = new ArrayList<>(bs.keySet());
                conegudes.remove("banda desconeguda");
                if (conegudes.size() == 1) {
                    BandaCanals bc = bs.get(conegudes.get(0));
                    bc.canals.addAll(sense.canals);
                    bc.canals.sort((a, b) -> Long.compare(a.id, b.id));
                    bs.remove("banda desconeguda");
                }
            }
            g.bandes.addAll(bs.values());
            g.bandes.sort((a, b) -> Integer.compare(a.mhz, b.mhz));
            out.add(g);
        }
        String ordre = "5G4G3G2G";
        out.sort((a, b) -> Integer.compare(ordre.indexOf(a.tec), ordre.indexOf(b.tec)));
        return out;
    }

    /** Canals (cel·les) coneguts dels llocs enllaçats a una torre, en text curt. */
    public List<String> canalsTorre(long torre) {
        List<String> out = new ArrayList<>();
        for (String node : nodesNomes(torre)) {
            String[] p = node.split(":");
            if (p.length < 2) continue;
            long n = Long.parseLong(p[1]);
            long lo, hi;
            boolean nr = p[0].equals("G");
            if (p[0].equals("U") || p[0].equals("M")) { out.addAll(canals3g2g(p[0].equals("U"), n)); continue; }
            if (p[0].equals("E")) { lo = n << 8; hi = lo + 255; } else if (nr) { lo = n << 14; hi = lo + 16383; } else continue;
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT x.id, (SELECT COUNT(*) FROM lectures l WHERE l.cell_id=x.id), "
                            + "(SELECT MAX(banda) FROM lectures l WHERE l.cell_id=x.id), x.tecnologia, x.origen "
                            + "FROM (SELECT id, tecnologia, origen FROM celles WHERE id BETWEEN ? AND ? "
                            + "UNION SELECT DISTINCT cell_id, NULL, 'detectada' FROM lectures WHERE cell_id BETWEEN ? AND ? "
                            + "AND cell_id NOT IN (SELECT id FROM celles)) x ORDER BY x.id",
                    new String[]{"" + lo, "" + hi, "" + lo, "" + hi})) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    int vegades = c.getInt(1);
                    String banda = c.getString(2) != null ? c.getString(2) : (c.getString(3) != null ? c.getString(3) : "");
                    long part = id - lo;
                    String sector = nr ? "S" + (part % 1000) : "S" + (part / 10);
                    out.add(id + "  " + (nr ? "5G " : "4G ") + banda + "  " + sector + "  " + (vegades > 0 ? vegades + "×" : "no vista"));
                }
            }
        }
        return out;
    }

    /** Cel·les d'un lloc 3G (CID & 65535)/10 o 2G CID/10: les de l'Excel i les captades. */
    private List<String> canals3g2g(boolean umts, long lloc) {
        List<String> out = new ArrayList<>();
        // el número va dins la consulta: si es passa com a paràmetre, Android el lliga com a text i no coincideix mai
        String cond = umts ? "((%s & 65535) / 10) = " + lloc : "(%s / 10) = " + lloc;
        String tecL = umts ? "l.tec='WCDMA'" : "l.tec='GSM'";
        String tecC = umts ? "(tecnologia LIKE '%3G%' OR tecnologia LIKE 'WCDMA%' OR tecnologia LIKE '%UMTS%')"
                : "(tecnologia LIKE '%2G%' OR tecnologia LIKE 'GSM%')";
        String sql = "SELECT x.id, (SELECT COUNT(*) FROM lectures l WHERE l.cell_id=x.id AND " + tecL + "), "
                + "(SELECT MAX(banda) FROM lectures l WHERE l.cell_id=x.id AND " + tecL + ") "
                + "FROM (SELECT id FROM celles WHERE " + tecC + " AND " + String.format(cond, "id") + " "
                + "UNION SELECT DISTINCT cell_id FROM lectures l WHERE " + tecL + " AND " + String.format(cond, "l.cell_id") + ") x ORDER BY x.id";
        try (Cursor c = getReadableDatabase().rawQuery(sql, null)) {
            while (c.moveToNext()) {
                long id = c.getLong(0);
                int vegades = c.getInt(1);
                String banda = c.getString(2) != null ? c.getString(2) : "";
                long sector = umts ? (id & 65535) % 10 : id % 10;
                out.add(id + "  " + (umts ? "3G " : "2G ") + banda + "  S" + sector + "  " + (vegades > 0 ? vegades + "×" : "no vista"));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public void posaEstatTorre(long id, String estat) {
        ContentValues v = new ContentValues();
        v.put("estat", estat);
        getWritableDatabase().update("torres", v, "id=?", new String[]{String.valueOf(id)});
    }

    public java.util.Set<Long> rebutjades(String node) {
        java.util.Set<Long> out = new java.util.HashSet<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT torre FROM rebuigs WHERE node=?", new String[]{node})) {
            while (c.moveToNext()) out.add(c.getLong(0));
        }
        return out;
    }

    /** "No és aquesta torre": treu l'enllaç i recorda que no ho és. */
    public void rebutja(String node, long torre) {
        getWritableDatabase().delete("enllacos", "node=? AND torre=?", new String[]{node, String.valueOf(torre)});
        ContentValues v = new ContentValues();
        v.put("node", node); v.put("torre", torre);
        getWritableDatabase().insertWithOnConflict("rebuigs", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }

    /** Treu l'enllaç sense marcar-lo com a erroni. */
    public void desenllaca(String node) {
        getWritableDatabase().delete("enllacos", "node=?", new String[]{node});
    }

    public void posaNomTorre(long id, String nom) {
        ContentValues v = new ContentValues();
        v.put("nom", nom);
        getWritableDatabase().update("torres", v, "id=?", new String[]{String.valueOf(id)});
    }

    // ---------------- enllaços node -> torre ----------------

    public void enllaca(String node, long torre, String estat) {
        if (node == null || node.isEmpty()) return;
        ContentValues v = new ContentValues();
        v.put("node", node); v.put("torre", torre); v.put("estat", estat); v.put("temps", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("enllacos", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Torre enllaçada a un node: {torre, estat} o null. */
    public Object[] enllac(String node) {
        if (node == null || node.isEmpty()) return null;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT torre, estat FROM enllacos WHERE node=?", new String[]{node})) {
            return c.moveToFirst() ? new Object[]{c.getLong(0), c.getString(1)} : null;
        }
    }

    public List<String> nodesDeTorre(long torre) {
        List<String> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT node, estat FROM enllacos WHERE torre=? ORDER BY node",
                new String[]{String.valueOf(torre)})) {
            while (c.moveToNext()) out.add(c.getString(0) + ("confirmada".equals(c.getString(1)) ? " ✔" : " (suposada)"));
        }
        return out;
    }

    /** Nodes enllaçats a una torre, només l'identificador. */
    public List<String> nodesNomes(long torre) {
        List<String> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT node FROM enllacos WHERE torre=? ORDER BY node",
                new String[]{String.valueOf(torre)})) {
            while (c.moveToNext()) out.add(c.getString(0));
        }
        return out;
    }

    // ---------------- identificació ----------------

    public static class Ident {
        public int nivell = 3;          // 1 = coneguda, 2 = mateix lloc (eNB) conegut, 3 = desconeguda
        public String lloc = "";        // nom a mostrar
        public String detall = "";
        public Torre torre;             // torre física, si se sap
        public String estatTorre = "";  // confirmada / suposada / proposta
        public Torre proposta;          // torre més probable segons el GPS (si no n'hi ha cap d'enllaçada)
    }

    public static String operadorDe(String mnc) {
        if (mnc == null) return null;
        switch (mnc) {
            case "05": case "07": return "Movistar";
            case "01": case "06": return "Vodafone";
            case "03": case "09": return "Orange";
            case "22": return "Digi";
            default: return null;
        }
    }

    public Ident identifica(CellObs o, Location pos) {
        Ident r = new Ident();
        if (!o.teId()) { r.detall = "Sense identificador"; return r; }
        String node = o.node();
        // 1. Nom dels Excel (per ECI exacte o per eNB)
        String llocExcel = null, notes = null;
        if (o.tec.equals("LTE") || o.tec.equals("WCDMA") || o.tec.equals("GSM")) {
            try (Cursor c = getReadableDatabase().rawQuery("SELECT lloc, notes, origen FROM celles WHERE id=?",
                    new String[]{String.valueOf(o.id)})) {
                if (c.moveToFirst() && c.getString(0) != null && !c.getString(0).isEmpty()) {
                    llocExcel = c.getString(0); notes = c.getString(1);
                    r.nivell = 1;
                    r.detall = "excel".equals(c.getString(2)) ? "Cel·la coneguda (Excel)" : "Cel·la coneguda (detectada abans)";
                }
            }
            if (llocExcel == null && o.tec.equals("LTE") && o.enb != CellObs.NA) {
                llocExcel = llocEnb(o.enb);
                if (llocExcel != null) { r.nivell = 2; r.detall = "Cel·la nova d'un repetidor conegut (eNB " + o.enb + ")"; }
            }
        }
        // 2. Torre física enllaçada
        Object[] e = enllac(node);
        if (e != null) {
            r.torre = torre((Long) e[0]);
            r.estatTorre = (String) e[1];
            if (r.nivell == 3) { r.nivell = 1; r.detall = "Torre " + r.estatTorre; }
        }
        if (llocExcel != null) r.lloc = llocExcel;
        else if (r.torre != null) r.lloc = r.torre.titol();
        if (notes != null && !notes.isEmpty()) r.detall += " · " + notes;
        // 3. Proposta per GPS si no hi ha torre
        if (r.torre == null && pos != null) {
            List<Torre> p = properes(pos.getLatitude(), pos.getLongitude(), operadorDe(o.mnc), 1, 15, node);
            if (!p.isEmpty()) { r.proposta = p.get(0); }
        }
        if (r.nivell == 3) r.detall = "Lloc desconegut (" + node + ")";
        return r;
    }

    public String llocEnb(int enb) {
        long lo = ((long) enb) << 8, hi = lo + 255;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT lloc FROM celles WHERE id BETWEEN ? AND ? AND lloc<>'' "
                        + "ORDER BY (notes LIKE 'No localitzat%'), (origen<>'excel') LIMIT 1",
                new String[]{String.valueOf(lo), String.valueOf(hi)})) {
            if (c.moveToFirst()) return c.getString(0);
        }
        return null;
    }

    /** Anota una cel·la vista; torna true si és nova. */
    public boolean anotaVista(CellObs o, Location loc, long ara) {
        if (!o.teId()) return false;
        SQLiteDatabase db = getWritableDatabase();
        boolean nova = false;
        Integer millor = null;
        try (Cursor c = db.rawQuery("SELECT millor_senyal FROM celles WHERE id=?", new String[]{String.valueOf(o.id)})) {
            if (c.moveToFirst()) { if (!c.isNull(0)) millor = c.getInt(0); } else nova = true;
        }
        if (nova) {
            ContentValues v = new ContentValues();
            v.put("id", o.id);
            v.put("tecnologia", (o.tec.equals("NR") ? "5G SA" : o.tec) + (o.banda.isEmpty() ? "" : " " + o.banda));
            String lloc = (o.tec.equals("LTE") && o.enb != CellObs.NA) ? llocEnb(o.enb) : null;
            v.put("lloc", lloc == null ? "" : lloc);
            v.put("provincia", o.provincia());
            v.put("amplada", "");
            v.put("notes", "Detectada per l'app" + (o.tec.equals("NR") ? " · gNB " + o.lloc : ""));
            v.put("origen", "detectada");
            v.put("primer_vist", ara);
            db.insert("celles", null, v);
        }
        ContentValues u = new ContentValues();
        u.put("darrer_vist", ara);
        if (o.pci != CellObs.NA) u.put("pci", o.pci);
        if (o.tac != CellObs.NA) u.put("tac", o.tac);
        if (o.arfcn != CellObs.NA) u.put("arfcn", o.arfcn);
        if (!o.banda.isEmpty()) u.put("banda", o.banda);
        if (o.amplada != CellObs.NA)
            db.execSQL("UPDATE celles SET amplada=? WHERE id=? AND (amplada IS NULL OR amplada='')",
                    new Object[]{o.amplada + " MHz", o.id});
        int s = o.senyal();
        if (s != CellObs.NA && loc != null && (millor == null || s > millor)) {
            u.put("millor_senyal", s); u.put("lat", loc.getLatitude()); u.put("lon", loc.getLongitude());
        }
        db.update("celles", u, "id=?", new String[]{String.valueOf(o.id)});
        db.execSQL("UPDATE celles SET cops=cops+1, primer_vist=COALESCE(primer_vist, ?) WHERE id=?", new Object[]{ara, o.id});
        return nova;
    }

    public long novaSessio(long ara) {
        ContentValues v = new ContentValues();
        v.put("inici", ara);
        return getWritableDatabase().insert("sessions", null, v);
    }

    public void tancaSessio(long id, long ara) {
        getWritableDatabase().execSQL("UPDATE sessions SET final=?, lectures=(SELECT COUNT(*) FROM lectures WHERE sessio=? AND registrada=1) WHERE id=?",
                new Object[]{ara, id, id});
    }

    public void desaLectura(long sessio, long temps, Location loc, CellObs o, String lloc, String xarxa, Ident id) {
        ContentValues v = new ContentValues();
        v.put("sessio", sessio);
        v.put("temps", temps);
        v.put("xarxa", xarxa);
        if (loc != null) {
            v.put("lat", loc.getLatitude()); v.put("lon", loc.getLongitude()); v.put("precisio", loc.getAccuracy());
            if (loc.hasAltitude()) v.put("altitud", loc.getAltitude());
            if (loc.hasSpeed()) v.put("velocitat", loc.getSpeed());
        }
        if (o == null) {
            v.put("registrada", 1);
            v.put("tec", "SENSE SERVEI");
        } else {
            v.put("registrada", o.registrada ? 1 : 0);
            v.put("tec", o.tec); v.put("mcc", o.mcc); v.put("mnc", o.mnc);
            if (o.teId()) v.put("cell_id", o.id);
            if (o.lloc > 0) v.put("enb", o.lloc);
            v.put("node", o.node());
            put(v, "sector", o.sector); put(v, "pci", o.pci);
            put(v, "tac", o.tac); put(v, "arfcn", o.arfcn);
            v.put("banda", o.banda);
            put(v, "rsrp", o.rsrp); put(v, "rsrq", o.rsrq); put(v, "sinr", o.sinr);
            put(v, "ta", o.ta); put(v, "dbm", o.dbm);
            v.put("lloc", lloc);
            if (id != null && id.torre != null) { v.put("torre", id.torre.id); v.put("torre_estat", id.estatTorre); }
            else if (id != null && id.proposta != null) { v.put("torre", id.proposta.id); v.put("torre_estat", "proposta GPS"); }
        }
        getWritableDatabase().insert("lectures", null, v);
    }

    private static void put(ContentValues v, String k, int x) { if (x != CellObs.NA) v.put(k, x); }

    public int compta(String sql, String... args) {
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** Punt d'un recorregut per al mapa. */
    public static class Punt {
        public long id, temps;
        public double lat, lon;
        public String node, tec, xarxa, banda, lloc;
        public int rsrp, ta, pci;
        public long cellId, torre;
    }

    public List<Punt> punts(java.util.Collection<Long> sessions, int max) {
        if (sessions == null || sessions.isEmpty()) return new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        for (Long x : sessions) { if (sb.length() > 0) sb.append(','); sb.append(x); }
        return punts(" AND sessio IN (" + sb + ")", max);
    }

    public List<Punt> punts(long sessio, int max) {
        return punts(sessio > 0 ? " AND sessio=" + sessio : "", max);
    }

    private List<Punt> punts(String w, int max) {
        List<Punt> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, temps, lat, lon, node, tec, xarxa, banda, lloc, "
                + "COALESCE(rsrp, dbm, 0), COALESCE(ta, -1), COALESCE(pci, -1), COALESCE(cell_id, 0), COALESCE(torre, 0) "
                + "FROM lectures WHERE registrada=1 AND lat IS NOT NULL" + w + " ORDER BY id DESC LIMIT " + max, null)) {
            while (c.moveToNext()) {
                Punt p = new Punt();
                p.id = c.getLong(0); p.temps = c.getLong(1); p.lat = c.getDouble(2); p.lon = c.getDouble(3);
                p.node = c.getString(4); p.tec = c.getString(5); p.xarxa = c.getString(6); p.banda = c.getString(7);
                p.lloc = c.getString(8); p.rsrp = c.getInt(9); p.ta = c.getInt(10); p.pci = c.getInt(11);
                p.cellId = c.getLong(12); p.torre = c.getLong(13);
                out.add(p);
            }
        }
        return out;
    }

    /** Veïna sense identificador: busca una cel·la ja vista amb el mateix PCI i canal, la més propera. Torna {id, nom} o null. */
    public String[] identificaVeina(CellObs o, Location pos) {
        if (o.pci == CellObs.NA || o.arfcn == CellObs.NA) return null;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, lat, lon FROM celles WHERE pci=? AND arfcn=? AND lat IS NOT NULL",
                new String[]{String.valueOf(o.pci), String.valueOf(o.arfcn)})) {
            long millor = -1; double dmin = 1e18;
            while (c.moveToNext()) {
                double d = 0;
                if (pos != null) {
                    float[] r = new float[1];
                    Location.distanceBetween(pos.getLatitude(), pos.getLongitude(), c.getDouble(1), c.getDouble(2), r);
                    d = r[0];
                }
                if (d < dmin) { dmin = d; millor = c.getLong(0); }
            }
            if (millor < 0 || dmin > 30000) return null;
            CellObs f = new CellObs();
            f.tec = o.tec; f.id = millor; f.mnc = "07";
            if (o.tec.equals("NR")) { f.lloc = millor >> 14; f.sector = (int) (millor & 16383); }
            else if (o.tec.equals("LTE")) { f.enb = (int) (millor >> 8); f.sector = (int) (millor & 255); f.lloc = f.enb; }
            Ident id = identifica(f, null);
            String nom = id.torre != null ? id.torre.titol() : id.lloc;
            return new String[]{f.node(), nom == null ? "" : nom};
        }
    }

    /** Bandes conegudes (captades o de l'Excel) de les estacions enllaçades a una torre: "n78", "800"... */
    public List<String[]> bandesTorre(long torre) {
        java.util.LinkedHashMap<String, String> out = new java.util.LinkedHashMap<>();
        for (String node : nodesNomes(torre)) {
            long num;
            try { num = Long.parseLong(node.substring(2)); } catch (Exception e) { continue; }
            boolean nr = node.startsWith("G:");
            if (node.startsWith("U:")) { out.put("3G 3G", "3G"); continue; }
            if (node.startsWith("M:")) { out.put("2G 2G", "2G"); continue; }
            if (!nr && !node.startsWith("E:")) continue;
            long lo = nr ? num << 14 : num << 8, hi = nr ? lo + 16383 : lo + 255;
            try (Cursor c = getReadableDatabase().rawQuery("SELECT id FROM celles WHERE id BETWEEN ? AND ?",
                    new String[]{String.valueOf(lo), String.valueOf(hi)})) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    String b = null;
                    if (nr) {
                        int k = (int) ((id & 16383) / 1000);
                        b = k == 0 ? "n78" : k == 1 ? "n28" : k == 2 ? "n1" : null;
                    } else {
                        int u = (int) (id & 255) % 10;
                        String[] m = {"1800", "800", "2600", "900", "2100", "700"};
                        b = u < m.length ? m[u] : null;
                    }
                    if (b != null) out.put((nr ? "5G " : "4G ") + b, nr ? "5G" : "4G");
                }
            }
        }
        List<String[]> l = new ArrayList<>();
        for (java.util.Map.Entry<String, String> e : out.entrySet()) l.add(new String[]{e.getKey().substring(3), e.getValue()});
        String ordre = "5G4G3G2G";
        l.sort((a, b) -> Integer.compare(ordre.indexOf(a[1]), ordre.indexOf(b[1])));
        return l;
    }

    // ---------------- mesures de TA (cercles al mapa) ----------------
    public static class MesuraTa { public long id, temps, cellId; public double lat, lon; public String node; public int ta, dist; }

    public void desaMesuraTa(Location p, CellObs s) {
        ContentValues v = new ContentValues();
        v.put("temps", System.currentTimeMillis());
        v.put("lat", p.getLatitude()); v.put("lon", p.getLongitude()); v.put("precisio", p.getAccuracy());
        v.put("node", s.node()); v.put("cell_id", s.id); v.put("ta", s.ta); v.put("dist", s.distanciaTa());
        getWritableDatabase().insert("mesures_ta", null, v);
    }

    public List<MesuraTa> mesuresTa() {
        List<MesuraTa> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, temps, lat, lon, node, cell_id, ta, dist FROM mesures_ta ORDER BY id DESC LIMIT 200", null)) {
            while (c.moveToNext()) {
                MesuraTa m = new MesuraTa();
                m.id = c.getLong(0); m.temps = c.getLong(1); m.lat = c.getDouble(2); m.lon = c.getDouble(3);
                m.node = c.getString(4); m.cellId = c.getLong(5); m.ta = c.getInt(6); m.dist = c.getInt(7);
                out.add(m);
            }
        }
        return out;
    }

    /** Desa un estudi de repetidor (les estacions ja s'han enllaçat a part). */
    public void desaEstudi(long torre, Location p, String nodes, String resum) {
        ContentValues v = new ContentValues();
        v.put("temps", System.currentTimeMillis());
        v.put("torre", torre);
        if (p != null) { v.put("lat", p.getLatitude()); v.put("lon", p.getLongitude()); }
        v.put("nodes", nodes);
        v.put("resum", resum);
        getWritableDatabase().insert("estudis", null, v);
    }

    public void esborraMesuresTa() { getWritableDatabase().delete("mesures_ta", null, null); }
}
