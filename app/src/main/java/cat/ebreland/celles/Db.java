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

/** Base de dades de l'app: cel·les conegudes, sessions i lectures. */
public class Db extends SQLiteOpenHelper {
    private static Db inst;

    public static synchronized Db get(Context c) {
        if (inst == null) inst = new Db(c.getApplicationContext());
        return inst;
    }

    private final Context ctx;

    private Db(Context c) {
        super(c, "celles.db", null, 1);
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
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int o, int n) {}

    /** Carrega les cel·les dels Excel (fitxer assets/celles.csv). */
    private void importaExcel(SQLiteDatabase db) {
        db.beginTransaction();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                ctx.getAssets().open("celles.csv"), StandardCharsets.UTF_8))) {
            String line = r.readLine(); // capçalera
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

    /** Resultat d'identificar una cel·la. */
    public static class Ident {
        public int nivell;      // 1 = coneguda, 2 = mateix eNB, 3 = desconeguda
        public String lloc = "";
        public String detall = "";
        public boolean nova;    // detectada per l'app (no era als Excel)
    }

    public Ident identifica(CellObs o) {
        Ident r = new Ident();
        r.nivell = 3;
        if (!o.teId()) { r.detall = "Sense identificador"; return r; }
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT lloc, origen, notes, tecnologia FROM celles WHERE id=?",
                new String[]{String.valueOf(o.id)})) {
            if (c.moveToFirst()) {
                String lloc = c.getString(0);
                if (lloc != null && !lloc.isEmpty()) {
                    r.nivell = 1;
                    r.lloc = lloc;
                    r.nova = "detectada".equals(c.getString(1));
                    r.detall = c.getString(1).equals("excel") ? "Coneguda (Excel)" : "Coneguda (detectada abans)";
                    String notes = c.getString(2);
                    if (notes != null && !notes.isEmpty()) r.detall += " · " + notes;
                    return r;
                }
                r.nova = true;
            }
        }
        if (o.tec.equals("LTE") && o.enb != CellObs.NA) {
            String lloc = llocEnb(o.enb);
            if (lloc != null) {
                r.nivell = 2;
                r.lloc = lloc;
                r.detall = "Cel·la nova d'un repetidor conegut (eNB " + o.enb + ")";
                return r;
            }
        }
        r.detall = "Repetidor desconegut";
        return r;
    }

    /** Nom del lloc d'un eNB a partir de les cel·les conegudes del mateix eNB. */
    public String llocEnb(int enb) {
        SQLiteDatabase db = getReadableDatabase();
        long lo = ((long) enb) << 8, hi = lo + 255;
        try (Cursor c = db.rawQuery("SELECT lloc FROM celles WHERE id BETWEEN ? AND ? AND lloc<>'' "
                        + "ORDER BY (notes LIKE 'No localitzat%'), (origen<>'excel') LIMIT 1",
                new String[]{String.valueOf(lo), String.valueOf(hi)})) {
            if (c.moveToFirst()) return c.getString(0);
        }
        return null;
    }

    /** Anota que s'ha vist una cel·la; si no existia, l'afegeix com a detectada. Torna true si és nova. */
    public boolean anotaVista(CellObs o, Location loc, long ara) {
        if (!o.teId()) return false;
        SQLiteDatabase db = getWritableDatabase();
        boolean nova = false;
        Integer millor = null;
        try (Cursor c = db.rawQuery("SELECT millor_senyal FROM celles WHERE id=?", new String[]{String.valueOf(o.id)})) {
            if (c.moveToFirst()) {
                if (!c.isNull(0)) millor = c.getInt(0);
            } else {
                nova = true;
            }
        }
        if (nova) {
            ContentValues v = new ContentValues();
            v.put("id", o.id);
            v.put("tecnologia", o.tec + (o.banda.isEmpty() ? "" : " " + o.banda));
            String lloc = (o.tec.equals("LTE") && o.enb != CellObs.NA) ? llocEnb(o.enb) : null;
            v.put("lloc", lloc == null ? "" : lloc);
            v.put("provincia", "");
            v.put("amplada", "");
            v.put("notes", lloc == null ? "Detectada per l'app" : "Detectada per l'app (mateix eNB)");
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
        int s = o.senyal();
        if (s != CellObs.NA && loc != null && (millor == null || s > millor)) {
            u.put("millor_senyal", s);
            u.put("lat", loc.getLatitude());
            u.put("lon", loc.getLongitude());
        }
        db.update("celles", u, "id=?", new String[]{String.valueOf(o.id)});
        db.execSQL("UPDATE celles SET cops=cops+1, primer_vist=COALESCE(primer_vist, ?) WHERE id=?",
                new Object[]{ara, o.id});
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

    public void desaLectura(long sessio, long temps, Location loc, CellObs o, String lloc) {
        ContentValues v = new ContentValues();
        v.put("sessio", sessio);
        v.put("temps", temps);
        if (loc != null) {
            v.put("lat", loc.getLatitude());
            v.put("lon", loc.getLongitude());
            v.put("precisio", loc.getAccuracy());
            if (loc.hasAltitude()) v.put("altitud", loc.getAltitude());
            if (loc.hasSpeed()) v.put("velocitat", loc.getSpeed());
        }
        if (o == null) {
            v.put("registrada", 1);
            v.put("tec", "SENSE SERVEI");
        } else {
            v.put("registrada", o.registrada ? 1 : 0);
            v.put("tec", o.tec);
            v.put("mcc", o.mcc);
            v.put("mnc", o.mnc);
            if (o.teId()) v.put("cell_id", o.id);
            put(v, "enb", o.enb); put(v, "sector", o.sector); put(v, "pci", o.pci);
            put(v, "tac", o.tac); put(v, "arfcn", o.arfcn);
            v.put("banda", o.banda);
            put(v, "rsrp", o.rsrp); put(v, "rsrq", o.rsrq); put(v, "sinr", o.sinr);
            put(v, "ta", o.ta); put(v, "dbm", o.dbm);
            v.put("lloc", lloc);
        }
        getWritableDatabase().insert("lectures", null, v);
    }

    private static void put(ContentValues v, String k, int x) {
        if (x != CellObs.NA) v.put(k, x);
    }

    public int compta(String sql, String... args) {
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }
}
