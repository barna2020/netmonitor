package cat.ebreland.celles;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Sincronització amb l'app del PC per Wi-Fi.
 * 1) Envia una còpia de la base de dades del mòbil (el PC hi afegeix el que és nou).
 * 2) Rep del PC la llista de torres i enllaços ja revisada i la desa al mòbil.
 */
public final class Sync {
    private Sync() {}

    public static String sincronitza(Context c, String adreca) throws Exception {
        String base = adreca.startsWith("http") ? adreca : "http://" + adreca;
        if (!base.matches(".*:\\d+/?$")) base = base.replaceAll("/$", "") + ":8765";
        base = base.replaceAll("/$", "");

        // 1. Còpia neta de la base de dades
        Db db = Db.get(c);
        long maxEnviat = db.maxLectura();
        File copia = new File(c.getCacheDir(), "envia.db");
        if (copia.exists()) copia.delete();
        db.getWritableDatabase().execSQL("VACUUM INTO '" + copia.getAbsolutePath() + "'");

        String disp = Build.MODEL + "-" + Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        HttpURLConnection h = (HttpURLConnection) new URL(base + "/api/pujada").openConnection();
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setConnectTimeout(8000);
        h.setReadTimeout(120000);
        h.setRequestProperty("Content-Type", "application/octet-stream");
        h.setRequestProperty("X-Dispositiu", disp);
        h.setFixedLengthStreamingMode(copia.length());
        try (OutputStream os = h.getOutputStream(); InputStream in = new FileInputStream(copia)) {
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) os.write(b, 0, n);
        }
        int codi = h.getResponseCode();
        String resp = llegeix(codi < 400 ? h.getInputStream() : h.getErrorStream());
        h.disconnect();
        copia.delete();
        if (codi >= 400) throw new Exception("El PC ha respost " + codi + ": " + resp);
        JSONObject r1 = new JSONObject(resp);

        // 2. Torres i enllaços revisats del PC
        HttpURLConnection g = (HttpURLConnection) new URL(base + "/api/descarrega").openConnection();
        g.setConnectTimeout(8000);
        g.setReadTimeout(120000);
        if (g.getResponseCode() >= 400) throw new Exception("No s'han pogut baixar les torres del PC");
        JSONObject d = new JSONObject(llegeix(g.getInputStream()));
        g.disconnect();
        int nt = aplica(db.getWritableDatabase(), d);
        Config.posa(c, "darrer_enviat", maxEnviat);
        db.getWritableDatabase().delete("esborrades", null, null);

        return r1.optInt("lectures_noves") + " lectures noves al PC · " + nt + " torres actualitzades al mòbil";
    }

    private static int aplica(SQLiteDatabase w, JSONObject d) throws Exception {
        JSONArray torres = d.getJSONArray("torres");
        JSONArray enll = d.getJSONArray("enllacos");
        JSONArray reb = d.getJSONArray("rebuigs");
        w.beginTransaction();
        try {
            w.delete("torres", null, null);
            for (int i = 0; i < torres.length(); i++) {
                JSONObject t = torres.getJSONObject(i);
                ContentValues v = new ContentValues();
                v.put("id", t.getLong("id"));
                v.put("prov", t.optString("prov"));
                v.put("municipi", t.optString("municipi"));
                v.put("lat", t.getDouble("lat"));
                v.put("lon", t.getDouble("lon"));
                v.put("operadors", t.optString("operadors"));
                v.put("adreca", t.optString("adreca"));
                v.put("nom", t.isNull("nom") ? null : t.optString("nom"));
                v.put("font", t.optString("font"));
                v.put("estat", t.isNull("estat") ? null : t.optString("estat"));
                if (t.has("sectors") && !t.isNull("sectors")) v.put("sectors", t.getInt("sectors"));
                if (t.has("antenes") && !t.isNull("antenes")) v.put("antenes", t.getString("antenes"));
                if (t.has("suport") && !t.isNull("suport")) v.put("suport", t.getString("suport"));
                if (t.has("alcada") && !t.isNull("alcada")) v.put("alcada", t.getDouble("alcada"));
                w.insert("torres", null, v);
            }
            w.delete("enllacos", null, null);
            for (int i = 0; i < enll.length(); i++) {
                JSONObject e = enll.getJSONObject(i);
                ContentValues v = new ContentValues();
                v.put("node", e.getString("node"));
                v.put("torre", e.getLong("torre"));
                v.put("estat", e.getString("estat"));
                v.put("temps", e.optLong("temps"));
                w.insert("enllacos", null, v);
            }
            w.delete("rebuigs", null, null);
            for (int i = 0; i < reb.length(); i++) {
                JSONObject e = reb.getJSONObject(i);
                ContentValues v = new ContentValues();
                v.put("node", e.getString("node"));
                v.put("torre", e.getLong("torre"));
                w.insertWithOnConflict("rebuigs", null, v, SQLiteDatabase.CONFLICT_IGNORE);
            }
            w.setTransactionSuccessful();
        } finally {
            w.endTransaction();
        }
        return torres.length();
    }

    private static String llegeix(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[65536];
        int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        in.close();
        return bo.toString(StandardCharsets.UTF_8.name());
    }
}
