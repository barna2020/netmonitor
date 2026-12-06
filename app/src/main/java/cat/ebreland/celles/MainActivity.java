package cat.ebreland.celles;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telephony.CellInfo;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyDisplayInfo;
import android.telephony.TelephonyManager;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int NAVY = 0xFF13243D, MINT = 0xFF73E2B9, GREEN = 0xFF0A6B5A,
            BG = 0xFFF3F6FA, GREY = 0xFF55657C, LINE = 0xFFDFE6F0;
    private static final Executor EXEC = Executors.newSingleThreadExecutor();

    private final Handler h = new Handler(Looper.getMainLooper());
    private TelephonyManager tm;
    private LocationManager lm;
    private Location pos;
    private int override = TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE;
    private boolean permisos;

    private TextView tSub, tLloc, tDetall, tTec, tRsrp, tSenyalInfo, tGps, tEstat, tBd;
    private View barra;
    private LinearLayout graella, veines;
    private Button bGrava;

    private final LocationListener ll = l -> { pos = l; pintaGps(); };

    private final Runnable tic = new Runnable() {
        @Override public void run() {
            llegeix();
            pintaEstat();
            h.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(NAVY);
        tm = getSystemService(TelephonyManager.class);
        lm = getSystemService(LocationManager.class);
        construeix();
        demanaPermisos();
    }

    private void demanaPermisos() {
        String[] p = {Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.READ_PHONE_STATE, Manifest.permission.POST_NOTIFICATIONS};
        boolean tots = true;
        for (String x : p) if (checkSelfPermission(x) != PackageManager.PERMISSION_GRANTED) tots = false;
        if (tots) { permisos = true; comenca(); } else requestPermissions(p, 1);
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] p, int[] r) {
        permisos = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (permisos) comenca();
        else tDetall.setText("Cal el permís d'ubicació per llegir les cel·les i el GPS.");
    }

    @SuppressLint("MissingPermission")
    private void comenca() {
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, ll, Looper.getMainLooper());
            pos = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        } catch (Exception ignored) {}
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            try { tm.registerTelephonyCallback(getMainExecutor(), new Display()); } catch (Exception ignored) {}
        }
        h.removeCallbacks(tic);
        h.post(tic);
    }

    private class Display extends TelephonyCallback implements TelephonyCallback.DisplayInfoListener {
        @Override public void onDisplayInfoChanged(TelephonyDisplayInfo d) { override = d.getOverrideNetworkType(); }
    }

    @SuppressLint("MissingPermission")
    private void llegeix() {
        if (!permisos) return;
        try {
            tm.requestCellInfoUpdate(EXEC, new TelephonyManager.CellInfoCallback() {
                @Override public void onCellInfo(List<CellInfo> infos) { h.post(() -> pinta(CellObs.llegeix(infos))); }
                @Override public void onError(int code, Throwable t) { }
            });
        } catch (Exception e) {
            try { pinta(CellObs.llegeix(tm.getAllCellInfo())); } catch (Exception ignored) {}
        }
    }

    // ---------- pintar les dades ----------

    private void pinta(List<CellObs> celles) {
        CellObs s = null;
        for (CellObs o : celles) if (o.registrada) { s = o; break; }
        String xarxa = override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ? " · 5G NSA"
                : override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED ? " · 5G+"
                : override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA ? " · 4G+" : "";
        if (s == null) {
            tSub.setText("Sense servei" + xarxa);
            tLloc.setText("Sense cobertura");
            tDetall.setText("No hi ha cap cel·la connectada");
            tTec.setText("");
            tRsrp.setText("–");
            tSenyalInfo.setText("");
            graella.removeAllViews();
        } else {
            tSub.setText(Bands.operador(s.mcc, s.mnc) + " · " + nomTec(s.tec) + xarxa);
            Db.Ident id = Db.get(this).identifica(s);
            tLloc.setText(id.nivell < 3 ? id.lloc : "Repetidor desconegut");
            tDetall.setText(id.detall);
            tDetall.setTextColor(id.nivell == 1 ? GREEN : id.nivell == 2 ? 0xFFB06A00 : 0xFFB03A2E);
            String linia = nomTec(s.tec) + " " + s.banda;
            if (s.enb != CellObs.NA) linia += " · eNB " + s.enb + " · Sector " + (s.sector / 10);
            tTec.setText(linia.trim());
            int sen = s.senyal();
            tRsrp.setText(sen == CellObs.NA ? "–" : sen + " dBm");
            tSenyalInfo.setText((s.rsrp != CellObs.NA ? "RSRP" : "Senyal") + " · " + qualitat(sen));
            pintaBarra(sen);
            graella.removeAllViews();
            int d = s.distanciaTa();
            String[][] kv = {
                    {s.tec.equals("LTE") ? "ECI" : "Cell ID", s.teId() ? String.valueOf(s.id) : "–"},
                    {"eNB", CellObs.v(s.enb)},
                    {"Cel·la", CellObs.v(s.sector)},
                    {s.tec.equals("GSM") ? "BSIC" : s.tec.equals("WCDMA") ? "PSC" : "PCI", CellObs.v(s.pci)},
                    {s.tec.equals("LTE") || s.tec.equals("NR") ? "TAC" : "LAC", CellObs.v(s.tac)},
                    {s.tec.equals("LTE") ? "EARFCN" : "ARFCN", CellObs.v(s.arfcn)},
                    {"RSRQ", s.rsrq == CellObs.NA ? "–" : s.rsrq + " dB"},
                    {"SINR", s.sinr == CellObs.NA ? "–" : s.sinr + " dB"},
                    {"TA", CellObs.v(s.ta)},
                    {"Distància TA", d < 0 ? "–" : (d >= 1000 ? String.format(Locale.ROOT, "%.1f km", d / 1000f).replace('.', ',') : d + " m")},
                    {"MCC-MNC", s.mcc + "-" + s.mnc},
                    {"Banda", s.banda.isEmpty() ? "–" : s.banda},
            };
            omplaGraella(kv);
        }
        veines.removeAllViews();
        int n = 0;
        for (CellObs o : celles) {
            if (o.registrada) continue;
            n++;
            String txt = nomTec(o.tec) + " " + o.banda + "  ·  PCI " + CellObs.v(o.pci) + "  ·  ARFCN " + CellObs.v(o.arfcn);
            String lloc = "";
            if (o.teId()) {
                Db.Ident id = Db.get(this).identifica(o);
                lloc = id.nivell < 3 ? id.lloc : "ID " + o.id;
            }
            LinearLayout fila = new LinearLayout(this);
            fila.setOrientation(LinearLayout.HORIZONTAL);
            fila.setPadding(0, dp(6), 0, dp(6));
            LinearLayout esq = new LinearLayout(this);
            esq.setOrientation(LinearLayout.VERTICAL);
            esq.addView(tv(txt, 14, NAVY, false));
            if (!lloc.isEmpty()) esq.addView(tv(lloc, 12, GREY, false));
            fila.addView(esq, new LinearLayout.LayoutParams(0, -2, 1));
            int sen = o.senyal();
            TextView ts = tv(sen == CellObs.NA ? "–" : sen + " dBm", 15, colorSenyal(sen), true);
            fila.addView(ts);
            veines.addView(fila);
        }
        if (n == 0) veines.addView(tv("El mòbil no informa de cel·les veïnes ara mateix.", 13, GREY, false));
    }

    private void omplaGraella(String[][] kv) {
        for (int i = 0; i < kv.length; i += 3) {
            LinearLayout fila = new LinearLayout(this);
            fila.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < i + 3 && j < kv.length; j++) {
                LinearLayout c = new LinearLayout(this);
                c.setOrientation(LinearLayout.VERTICAL);
                c.setPadding(dp(10), dp(8), dp(10), dp(8));
                GradientDrawable g = new GradientDrawable();
                g.setColor(BG);
                g.setCornerRadius(dp(12));
                c.setBackground(g);
                c.addView(tv(kv[j][0], 12, GREY, false));
                c.addView(tv(kv[j][1], 16, NAVY, true));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                fila.addView(c, lp);
            }
            graella.addView(fila);
        }
    }

    private void pintaBarra(int sen) {
        float f = sen == CellObs.NA ? 0 : Math.max(0, Math.min(1, (sen + 125) / 50f));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) barra.getLayoutParams();
        lp.weight = Math.max(0.01f, f);
        barra.setLayoutParams(lp);
        ((GradientDrawable) barra.getBackground()).setColor(colorSenyal(sen));
    }

    private void pintaGps() {
        if (pos == null) { tGps.setText("Esperant el GPS…"); return; }
        String t = String.format(Locale.ROOT, "%.6f, %.6f", pos.getLatitude(), pos.getLongitude())
                + "\nPrecisió ±" + Math.round(pos.getAccuracy()) + " m";
        if (pos.hasAltitude()) t += " · Altitud " + Math.round(pos.getAltitude()) + " m";
        if (pos.hasSpeed()) t += " · " + Math.round(pos.getSpeed() * 3.6f) + " km/h";
        tGps.setText(t);
    }

    private void pintaEstat() {
        Db db = Db.get(this);
        if (RecordingService.gravant) {
            tEstat.setText("● Gravant · " + RecordingService.lectures + " lectures · "
                    + RecordingService.novesCelles + " cel·les noves");
            tEstat.setTextColor(0xFFB03A2E);
            bGrava.setText("Atura la gravació");
        } else {
            tEstat.setText("Aturat");
            tEstat.setTextColor(GREY);
            bGrava.setText("Comença a gravar");
        }
        tBd.setText(db.compta("SELECT COUNT(*) FROM celles") + " cel·les a la base de dades · "
                + db.compta("SELECT COUNT(*) FROM celles WHERE origen='detectada'") + " detectades per l'app\n"
                + db.compta("SELECT COUNT(*) FROM lectures WHERE registrada=1") + " lectures desades en "
                + db.compta("SELECT COUNT(*) FROM sessions") + " sessions");
    }

    // ---------- construir la pantalla ----------

    private void construeix() {
        LinearLayout arrel = new LinearLayout(this);
        arrel.setOrientation(LinearLayout.VERTICAL);
        arrel.setBackgroundColor(BG);

        LinearLayout barraSup = new LinearLayout(this);
        barraSup.setOrientation(LinearLayout.VERTICAL);
        barraSup.setBackgroundColor(NAVY);
        barraSup.setPadding(dp(18), dp(14), dp(18), dp(14));
        barraSup.addView(tv("EbreLand Cel·les", 22, Color.WHITE, true));
        tSub = tv("Llegint…", 14, MINT, false);
        barraSup.addView(tSub);
        arrel.addView(barraSup);

        ScrollView sv = new ScrollView(this);
        LinearLayout cont = new LinearLayout(this);
        cont.setOrientation(LinearLayout.VERTICAL);
        cont.setPadding(dp(12), dp(8), dp(12), dp(24));
        sv.addView(cont);
        arrel.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        // Connectat a
        LinearLayout c1 = targeta(cont, "CONNECTAT A");
        tLloc = tv("—", 24, NAVY, true);
        c1.addView(tLloc);
        tDetall = tv("", 14, GREEN, false);
        c1.addView(tDetall);
        tTec = tv("", 14, GREY, false);
        tTec.setPadding(0, dp(4), 0, 0);
        c1.addView(tTec);

        // Senyal
        LinearLayout c2 = targeta(cont, "SENYAL");
        LinearLayout fs = new LinearLayout(this);
        fs.setOrientation(LinearLayout.HORIZONTAL);
        fs.setGravity(Gravity.BOTTOM);
        tRsrp = tv("–", 34, NAVY, true);
        fs.addView(tRsrp);
        tSenyalInfo = tv("", 14, GREY, false);
        tSenyalInfo.setPadding(dp(10), 0, 0, dp(6));
        fs.addView(tSenyalInfo);
        c2.addView(fs);
        LinearLayout pista = new LinearLayout(this);
        pista.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable gp = new GradientDrawable();
        gp.setColor(LINE);
        gp.setCornerRadius(dp(5));
        pista.setBackground(gp);
        barra = new View(this);
        GradientDrawable gb = new GradientDrawable();
        gb.setColor(MINT);
        gb.setCornerRadius(dp(5));
        barra.setBackground(gb);
        pista.addView(barra, new LinearLayout.LayoutParams(0, dp(10), 0.01f));
        View resta = new View(this);
        pista.addView(resta, new LinearLayout.LayoutParams(0, dp(10), 1f));
        LinearLayout.LayoutParams lpp = new LinearLayout.LayoutParams(-1, dp(10));
        lpp.setMargins(0, dp(8), 0, 0);
        c2.addView(pista, lpp);

        // Dades
        LinearLayout c3 = targeta(cont, "DADES DE LA CEL·LA");
        graella = new LinearLayout(this);
        graella.setOrientation(LinearLayout.VERTICAL);
        c3.addView(graella);

        // Veïnes
        LinearLayout c4 = targeta(cont, "CEL·LES VEÏNES");
        veines = new LinearLayout(this);
        veines.setOrientation(LinearLayout.VERTICAL);
        c4.addView(veines);

        // GPS
        LinearLayout c5 = targeta(cont, "POSICIÓ GPS");
        tGps = tv("Esperant el GPS…", 14, NAVY, false);
        c5.addView(tGps);

        // Gravació
        LinearLayout c6 = targeta(cont, "GRAVACIÓ");
        tEstat = tv("Aturat", 15, GREY, true);
        c6.addView(tEstat);
        tBd = tv("", 13, GREY, false);
        tBd.setPadding(0, dp(4), 0, dp(8));
        c6.addView(tBd);
        bGrava = boto("Comença a gravar", GREEN, Color.WHITE);
        bGrava.setOnClickListener(v -> {
            if (!permisos) { demanaPermisos(); return; }
            if (RecordingService.gravant) RecordingService.atura(this); else RecordingService.inicia(this);
            h.postDelayed(this::pintaEstat, 300);
        });
        c6.addView(bGrava);
        Button bExp = boto("Exporta a Excel (CSV)", Color.WHITE, GREEN);
        bExp.setOnClickListener(v -> {
            try {
                Toast.makeText(this, Exporter.exporta(this), Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "Error en exportar: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
        LinearLayout.LayoutParams lpe = new LinearLayout.LayoutParams(-1, dp(52));
        lpe.setMargins(0, dp(8), 0, 0);
        c6.addView(bExp, lpe);

        TextView peu = tv("Versió 0.1", 12, GREY, false);
        peu.setGravity(Gravity.CENTER);
        peu.setPadding(0, dp(12), 0, 0);
        cont.addView(peu);

        setContentView(arrel);
    }

    private LinearLayout targeta(LinearLayout pare, String titol) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setCornerRadius(dp(18));
        g.setStroke(dp(1), LINE);
        c.setBackground(g);
        TextView t = tv(titol, 12, GREEN, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, 0, 0, dp(6));
        c.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(6), 0, dp(6));
        pare.addView(c, lp);
        return c;
    }

    private Button boto(String text, int fons, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(color);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable g = new GradientDrawable();
        g.setColor(fons);
        g.setCornerRadius(dp(14));
        if (fons == Color.WHITE) g.setStroke(dp(1), 0xFFC9D3E1);
        b.setBackground(g);
        b.setMinHeight(dp(52));
        return b;
    }

    private TextView tv(String text, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(int x) { return Math.round(x * getResources().getDisplayMetrics().density); }

    private static String nomTec(String t) {
        switch (t) {
            case "LTE": return "4G";
            case "NR": return "5G";
            case "WCDMA": return "3G";
            case "GSM": return "2G";
            default: return t;
        }
    }

    private static String qualitat(int s) {
        if (s == CellObs.NA) return "";
        if (s >= -85) return "Excel·lent";
        if (s >= -95) return "Bo";
        if (s >= -105) return "Regular";
        if (s >= -115) return "Feble";
        return "Molt feble";
    }

    private static int colorSenyal(int s) {
        if (s == CellObs.NA) return GREY;
        if (s >= -95) return 0xFF2BB58A;
        if (s >= -105) return 0xFFE0A100;
        return 0xFFD64545;
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(tic);
        try { lm.removeUpdates(ll); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
