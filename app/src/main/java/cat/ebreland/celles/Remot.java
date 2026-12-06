package cat.ebreland.celles;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.location.Location;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Envia l'estat del mòbil al PC cada pocs segons (només amb Wi-Fi i si hi ha adreça del PC)
 * i executa les ordres que el PC hagi deixat (canviar opcions, sincronitzar, esborrar rutes, gravar).
 */
public final class Remot {
    private Remot() {}

    static volatile JSONObject cella = new JSONObject();
    static volatile Location pos;
    private static volatile boolean enMarxa;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final JSONArray resultats = new JSONArray();

    /** Desa la cel·la connectada actual (la crida la pantalla Directe i el servei de gravació). */
    static void posaCella(Context c, CellObs s, Db.Ident id, Location p) {
        if (p != null) pos = p;
        JSONObject o = new JSONObject();
        try {
            if (s != null) {
                o.put("id", s.teId() ? s.id : JSONObject.NULL);
                o.put("node", s.node());
                o.put("banda", s.banda);
                o.put("xarxa", Xarxa.etiqueta(s));
                o.put("rsrp", s.senyal() == CellObs.NA ? JSONObject.NULL : s.senyal());
                o.put("sinr", s.sinr == CellObs.NA ? JSONObject.NULL : s.sinr);
                if (id != null && id.torre != null) {
                    o.put("torre_nom", id.torre.titol());
                    o.put("torre_lat", id.torre.lat);
                    o.put("torre_lon", id.torre.lon);
                } else if (id != null && !id.lloc.isEmpty()) o.put("torre_nom", id.lloc);
            } else o.put("xarxa", "Sense servei");
        } catch (Exception ignored) {}
        cella = o;
    }

    static synchronized void inicia(Context ctx) {
        if (enMarxa) return;
        enMarxa = true;
        Context c = ctx.getApplicationContext();
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(5000);
                    String adr = Config.adrecaPc(c);
                    if (adr.isEmpty() || !ambWifi(c)) continue;
                    envia(c, adr);
                } catch (InterruptedException e) {
                    return;
                } catch (Exception ignored) {
                    // el PC no hi és o no respon: es torna a provar més tard
                }
            }
        }, "remot");
        t.setDaemon(true);
        t.start();
    }

    private static boolean ambWifi(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
        } catch (Exception e) { return false; }
    }

    private static String base(String adreca) {
        String b = adreca.startsWith("http") ? adreca : "http://" + adreca;
        if (!b.matches(".*:\\d+/?$")) b = b.replaceAll("/$", "") + ":8765";
        return b.replaceAll("/$", "");
    }

    private static void envia(Context c, String adr) throws Exception {
        JSONObject e = new JSONObject();
        e.put("model", Build.MANUFACTURER + " " + Build.MODEL);
        try { e.put("versio", c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName); } catch (Exception ignored) {}
        e.put("gravant", RecordingService.gravant);
        e.put("lectures_gravacio", RecordingService.lectures);
        Location p = pos;
        if (p != null) { e.put("lat", p.getLatitude()); e.put("lon", p.getLongitude()); }
        try {
            Intent bat = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat != null) e.put("bateria", Math.round(100f * bat.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) / Math.max(1, bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100))));
        } catch (Exception ignored) {}
        e.put("cella", cella);
        e.put("config", Config.perAlPc(c));
        JSONArray rutes = new JSONArray();
        Db db = Db.get(c);
        long env = Config.darrerIdEnviat(c);
        for (Db.Sessio s : db.sessions()) {
            JSONObject r = new JSONObject();
            r.put("id", s.id); r.put("inici", s.inici); r.put("lectures", s.n);
            r.put("enviada", db.enviada(s.id, env));
            r.put("gravant", RecordingService.gravant && s.id == RecordingService.sessio);
            rutes.put(r);
        }
        e.put("rutes", rutes);
        synchronized (resultats) { e.put("resultats", new JSONArray(resultats.toString())); while (resultats.length() > 0) resultats.remove(0); }

        String disp = Build.MODEL + "-" + Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        HttpURLConnection h = (HttpURLConnection) new URL(base(adr) + "/api/mobil/estat").openConnection();
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setConnectTimeout(2500);
        h.setReadTimeout(4000);
        h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        h.setRequestProperty("X-Dispositiu", disp);
        byte[] cos = e.toString().getBytes(StandardCharsets.UTF_8);
        h.setFixedLengthStreamingMode(cos.length);
        try (OutputStream os = h.getOutputStream()) { os.write(cos); }
        if (h.getResponseCode() >= 400) { h.disconnect(); return; }
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        try (java.io.InputStream in = h.getInputStream()) { byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) bo.write(b, 0, n); }
        h.disconnect();
        JSONArray ordres = new JSONObject(bo.toString("UTF-8")).optJSONArray("ordres");
        if (ordres == null) return;
        for (int i = 0; i < ordres.length(); i++) executa(c, adr, ordres.getJSONObject(i));
    }

    private static void resultat(long id, String text) {
        synchronized (resultats) {
            try { resultats.put(new JSONObject().put("id", id).put("resultat", text)); } catch (Exception ignored) {}
        }
    }

    private static void executa(Context c, String adr, JSONObject o) {
        long id = o.optLong("id");
        switch (o.optString("ordre")) {
            case "config":
                resultat(id, Config.posaDesDelPc(c, o.optString("clau"), o.opt("valor")));
                break;
            case "sincronitza":
                try { resultat(id, Sync.sincronitza(c, adr)); } catch (Exception e) { resultat(id, "error: " + e.getMessage()); }
                break;
            case "esborra_ruta": {
                long s = o.optLong("id_ruta", o.optLong("ruta", -1));
                if (s < 0) s = o.optLong("id_sessio", -1);
                if (s < 0) { resultat(id, "falta la ruta"); break; }
                if (RecordingService.gravant && s == RecordingService.sessio) { resultat(id, "s'està gravant, no s'esborra"); break; }
                Db.get(c).esborraSessio(s);
                resultat(id, "ruta esborrada");
                break;
            }
            case "grava":
                H.post(() -> { if (!RecordingService.gravant) RecordingService.inicia(c); });
                resultat(id, "gravació engegada");
                break;
            case "atura":
                H.post(() -> RecordingService.atura(c));
                resultat(id, "gravació aturada");
                break;
            default:
                resultat(id, "ordre desconeguda");
        }
    }
}
