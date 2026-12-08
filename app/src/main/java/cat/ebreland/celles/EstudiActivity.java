package cat.ebreland.celles;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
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
import android.telephony.TelephonyDisplayInfo;
import android.telephony.TelephonyManager;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

import static cat.ebreland.celles.MainActivity.*;

/**
 * Mode estudi de repetidor: aturat sota una torre, es van passant les tecnologies (5G, 4G, 3G, 2G)
 * i l'app apunta totes les estacions captades. En acabar, s'enllacen a la torre les que es marquin.
 */
public class EstudiActivity extends Activity {
    private static final Executor EXEC = Executors.newSingleThreadExecutor();
    private static final int SENYAL_MIN = -105;   // per sota, segurament és d'una altra torre
    private static final int DIST_MAX = 1500;     // metres pel TA

    private final Handler h = new Handler(Looper.getMainLooper());
    private TelephonyManager tm;
    private LocationManager lm;
    private Location pos;
    private Db db;
    private Db.Torre torre;
    private boolean actiu = true;

    /** Estació captada (eNB, gNB, lloc 3G o 2G). */
    private static class Estacio {
        String node, tec;
        long lloc;
        final TreeMap<String, TreeSet<Integer>> bandes = new TreeMap<>();
        final Set<Long> ids = new TreeSet<>();
        int millor = CellObs.NA, ta = CellObs.NA, dist = -1;
        String amplada = "";
        boolean connectada;
    }
    private final Map<String, Estacio> estacions = new LinkedHashMap<>();
    private final Set<String> nsa = new LinkedHashSet<>();
    private final Set<String> fets = new HashSet<>();      // "5G SA", "4G", "5G NSA", "3G", "2G"
    private final Map<String, Boolean> triades = new LinkedHashMap<>();   // tria manual de l'usuari
    private final Set<String> tocades = new HashSet<>();

    private long original = -1;      // tipus de xarxa abans de l'estudi (amb Shizuku)
    private boolean canviada;

    private TextView tTorre, tDistTorre, tShizuku, tActual;
    private LinearLayout llista, llistaEstacions;
    private Button bActiva;
    private final Button[] bXarxa = new Button[4];
    private String actualTxt = "";

    private final LocationListener ll = l -> {
        boolean primer = pos == null;
        pos = l;
        if (primer && torre == null) triaPropera();
        pintaTorre();
    };

    private final Runnable tic = new Runnable() {
        @Override public void run() {
            if (!actiu) return;
            llegeix();
            pintaShizuku();
            h.postDelayed(this, 1000);
        }
    };

    private final Shizuku.OnRequestPermissionResultListener permisCb = (codi, res) -> h.post(this::pintaShizuku);

    @SuppressLint("MissingPermission")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        db = Db.get(this);
        tm = getSystemService(TelephonyManager.class);
        lm = getSystemService(LocationManager.class);
        Xarxa.inicia(this);
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, ll, Looper.getMainLooper());
            pos = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        } catch (Exception ignored) {}
        try { Shizuku.addRequestPermissionResultListener(permisCb); } catch (Throwable ignored) {}
        setContentView(construeix());
        if (pos != null) triaPropera();
        pintaTorre();
        pintaLlista();
        h.post(tic);
    }

    @Override
    protected void onDestroy() {
        actiu = false;
        h.removeCallbacksAndMessages(null);
        try { lm.removeUpdates(ll); } catch (Exception ignored) {}
        try { Shizuku.removeRequestPermissionResultListener(permisCb); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    @Override
    public void onBackPressed() { surt(); }

    // ================= dades =================

    @SuppressLint("MissingPermission")
    private void llegeix() {
        try {
            tm.requestCellInfoUpdate(EXEC, new TelephonyManager.CellInfoCallback() {
                @Override public void onCellInfo(List<CellInfo> infos) { h.post(() -> processa(CellObs.llegeix(infos))); }
                @Override public void onError(int code, Throwable t) { }
            });
        } catch (Exception e) {
            try { processa(CellObs.llegeix(tm.getAllCellInfo())); } catch (Exception ignored) {}
        }
    }

    private static String tecCurta(String t) {
        switch (t) {
            case "NR": return "5G SA";
            case "LTE": return "4G";
            case "WCDMA": return "3G";
            case "GSM": return "2G";
            default: return t;
        }
    }

    private static String nomNode(String tec) {
        switch (tec) {
            case "NR": return "gNB";
            case "LTE": return "eNB";
            case "WCDMA": return "Lloc 3G";
            default: return "Lloc 2G";
        }
    }

    /** Sector tal com el fa servir Movistar a cada tecnologia. */
    private static int sector(CellObs o) {
        if (o.sector == CellObs.NA) return CellObs.NA;
        if (o.tec.equals("NR")) return o.sector % 1000;
        if (o.tec.equals("LTE")) return o.sector / 10;
        return o.sector;
    }

    private void processa(List<CellObs> celles) {
        if (!actiu) return;
        long ara = System.currentTimeMillis();
        CellObs serv = null;
        for (CellObs o : celles) if (o.registrada) { serv = o; break; }
        actualTxt = serv == null ? "Sense cobertura"
                : Xarxa.etiqueta(serv) + " · " + (serv.lloc > 0 ? nomNode(serv.tec) + " " + serv.lloc : "?")
                + (serv.banda.isEmpty() ? "" : " · " + serv.banda)
                + (Xarxa.ampladaTxt(serv).isEmpty() ? "" : " · " + Xarxa.ampladaTxt(serv))
                + (serv.senyal() == CellObs.NA ? "" : " · " + serv.senyal() + " dBm");
        if (serv != null) fets.add(tecCurta(serv.tec));
        if (serv != null && serv.tec.equals("LTE")
                && (Xarxa.override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA
                || Xarxa.override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED)) fets.add("5G NSA");

        for (CellObs o : celles) {
            if (o.teId()) db.anotaVista(o, pos, ara);
            // Pota 5G del NSA: només PCI i canal (no té número propi)
            if (serv != null && serv.tec.equals("LTE") && o.tec.equals("NR") && !o.teId() && o.pci != CellObs.NA) {
                nsa.add("PCI " + o.pci + (o.banda.isEmpty() ? "" : " · " + o.banda)
                        + (o.arfcn == CellObs.NA ? "" : " (canal " + o.arfcn + ")"));
                fets.add("5G NSA");
            }
            if (!o.teId() || o.lloc <= 0) continue;
            String node = o.node();
            Estacio e = estacions.get(node);
            if (e == null) {
                e = new Estacio();
                e.node = node; e.tec = o.tec; e.lloc = o.lloc;
                estacions.put(node, e);
            }
            e.ids.add(o.id);
            if (o.registrada) e.connectada = true;
            String banda = o.banda.isEmpty() ? "?" : o.banda.replaceAll(" ?\\(.*\\)", "");
            TreeSet<Integer> secs = e.bandes.get(banda);
            if (secs == null) { secs = new TreeSet<>(); e.bandes.put(banda, secs); }
            int sc = sector(o);
            if (sc != CellObs.NA) secs.add(sc);
            int s = o.senyal();
            if (s != CellObs.NA && (e.millor == CellObs.NA || s > e.millor)) e.millor = s;
            if (o.registrada) {
                String a = Xarxa.ampladaTxt(o);
                if (!a.isEmpty()) e.amplada = a;
            }
            int d = o.registrada ? o.distanciaTa() : -1;
            if (d >= 0 && (e.dist < 0 || d < e.dist)) { e.dist = d; e.ta = o.ta; }
        }
        tActual.setText(actualTxt);
        pintaLlista();
    }

    /** L'estació sembla de la torre estudiada? */
    private boolean probable(Estacio e) {
        if (!e.connectada) return false;
        if (e.millor != CellObs.NA && e.millor < SENYAL_MIN) return false;
        if (e.dist >= 0 && e.dist > DIST_MAX) return false;
        Object[] en = db.enllac(e.node);
        return en == null || torre == null || ((Number) en[0]).longValue() == torre.id;
    }

    private boolean marcada(Estacio e) {
        Boolean t = triades.get(e.node);
        return t != null ? t : probable(e);
    }

    // ================= torre =================

    private void triaPropera() {
        if (pos == null) return;
        List<Db.Torre> t = db.properes(pos.getLatitude(), pos.getLongitude(), "Movistar", 1, 3);
        if (!t.isEmpty()) torre = t.get(0);
    }

    private void triaTorre() {
        List<Db.Torre> ts;
        if (pos != null) ts = db.properes(pos.getLatitude(), pos.getLongitude(), "Movistar", 15, 30);
        else {
            ts = new ArrayList<>();
            for (Db.Torre t : db.totesTorres()) if (t.te("Movistar") && !"desmantellada".equals(t.estat)) ts.add(t);
            ts.sort((a, b) -> a.titol().compareToIgnoreCase(b.titol()));
        }
        if (ts.isEmpty()) { Toast.makeText(this, "No hi ha torres properes", Toast.LENGTH_SHORT).show(); return; }
        String[] noms = new String[ts.size()];
        for (int i = 0; i < ts.size(); i++) {
            Db.Torre t = ts.get(i);
            noms[i] = t.titol() + (t.dist >= 0 ? "  ·  " + dist(Math.round(t.dist)) : "");
        }
        final List<Db.Torre> fl = ts;
        new AlertDialog.Builder(this).setTitle("Quina torre estàs estudiant?")
                .setItems(noms, (d, w) -> { torre = fl.get(w); pintaTorre(); pintaLlista(); })
                .setNegativeButton("Cancel·la", null).show();
    }

    private static String dist(int m) {
        return m < 1000 ? m + " m" : String.format(java.util.Locale.ROOT, "%.1f km", m / 1000f);
    }

    private void pintaTorre() {
        if (tTorre == null) return;
        if (torre == null) {
            tTorre.setText(pos == null ? "Esperant el GPS…" : "Tria la torre");
            tDistTorre.setText("");
            return;
        }
        tTorre.setText(torre.titol());
        String d = "";
        if (pos != null) {
            float[] r = new float[1];
            Location.distanceBetween(pos.getLatitude(), pos.getLongitude(), torre.lat, torre.lon, r);
            d = "A " + dist(Math.round(r[0])) + " de tu";
        }
        tDistTorre.setText(d + (torre.municipi != null ? (d.isEmpty() ? "" : " · ") + torre.municipi : ""));
    }

    // ================= canvi de xarxa =================

    private void pintaShizuku() {
        if (tShizuku == null) return;
        boolean ok = CanviXarxa.actiu();
        if (ok) {
            tShizuku.setText("Shizuku actiu: els botons canvien la xarxa directament.");
            tShizuku.setTextColor(GREEN);
            bActiva.setVisibility(View.GONE);
        } else if (CanviXarxa.engegat()) {
            tShizuku.setText("Shizuku està engegat però falta donar-li permís.");
            tShizuku.setTextColor(AMBER);
            bActiva.setVisibility(View.VISIBLE);
        } else {
            tShizuku.setText("Sense Shizuku: el botó obrirà el menú de proves i hi hauràs de triar l'opció indicada.");
            tShizuku.setTextColor(MUT);
            bActiva.setVisibility(View.GONE);
        }
    }

    private void canvia(String nom, long mask, String opcioMenu) {
        if (CanviXarxa.actiu()) {
            for (Button b : bXarxa) b.setEnabled(false);
            Toast.makeText(this, "Canviant a " + nom + "…", Toast.LENGTH_SHORT).show();
            EXEC.execute(() -> {
                if (original < 0) original = CanviXarxa.llegeix();
                String diag = CanviXarxa.diagnostic(mask);   // versió de prova: mostra la resposta del mòbil
                h.post(() -> {
                    for (Button b : bXarxa) b.setEnabled(true);
                    canviada = !nom.equals("normal");
                    TextView t = new TextView(this);
                    t.setText(diag);
                    t.setTextIsSelectable(true);
                    t.setTypeface(Typeface.MONOSPACE);
                    t.setTextSize(12);
                    t.setPadding(dp(16), dp(8), dp(16), dp(8));
                    ScrollView sv = new ScrollView(this);
                    sv.addView(t);
                    new AlertDialog.Builder(this).setTitle("Prova: canvi a " + nom).setView(sv)
                            .setPositiveButton("Copia", (d, w) -> {
                                android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
                                cm.setPrimaryClip(android.content.ClipData.newPlainText("diagnostic", diag));
                                Toast.makeText(this, "Copiat", Toast.LENGTH_SHORT).show();
                            })
                            .setNeutralButton("Obre el menú", (d, w) -> obreMenu(opcioMenu))
                            .setNegativeButton("Tanca", null).show();
                });
            });
        } else obreMenu(opcioMenu);
    }

    private void obreMenu(String opcio) {
        String r = CanviXarxa.obreMenu(this);
        String on = r.equals("menu") ? "Al desplegable \"Tipus de xarxa preferit\" tria:\n"
                : r.equals("xarxa") ? "No s'ha pogut obrir el menú de proves. Marca *#*#4636#*#* i al desplegable tria:\n"
                : "Marca *#*#4636#*#* al telèfon i al desplegable tria:\n";
        Toast.makeText(this, on + opcio, Toast.LENGTH_LONG).show();
    }

    private void restaura(Runnable despres) {
        if (!canviada || !CanviXarxa.actiu()) { despres.run(); return; }
        long m = original > 0 ? original : CanviXarxa.TOTES;
        EXEC.execute(() -> {
            CanviXarxa.posa(m);
            h.post(despres);
        });
    }

    // ================= acabar =================

    private void acaba() {
        if (torre == null) { triaTorre(); return; }
        List<String> sel = new ArrayList<>();
        for (Estacio e : estacions.values()) if (marcada(e)) sel.add(e.node);
        if (sel.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Cap estació marcada")
                    .setMessage("No hi ha cap estació marcada per enllaçar. Vols sortir igualment?")
                    .setPositiveButton("Surt", (d, w) -> restaura(this::finish))
                    .setNegativeButton("Continua", null).show();
            return;
        }
        StringBuilder msg = new StringBuilder("S'enllaçaran com a confirmades a:\n" + torre.titol() + "\n\n");
        for (String n : sel) msg.append("• ").append(descriu(estacions.get(n))).append('\n');
        new AlertDialog.Builder(this).setTitle("Acaba l'estudi").setMessage(msg.toString().trim())
                .setPositiveButton("Enllaça-les", (d, w) -> {
                    StringBuilder resum = new StringBuilder();
                    for (Estacio e : estacions.values()) resum.append(marcada(e) ? "[x] " : "[ ] ").append(descriu(e)).append('\n');
                    if (!nsa.isEmpty()) resum.append("5G NSA: ").append(String.join("; ", nsa)).append('\n');
                    for (String n : sel) db.enllaca(n, torre.id, "confirmada");
                    db.desaEstudi(torre.id, pos, String.join(",", sel), resum.toString().trim());
                    Toast.makeText(this, sel.size() + " estacions enllaçades a " + torre.titol(), Toast.LENGTH_LONG).show();
                    restaura(this::finish);
                })
                .setNegativeButton("Encara no", null).show();
    }

    private void surt() {
        if (estacions.isEmpty()) { restaura(this::finish); return; }
        new AlertDialog.Builder(this).setTitle("Surt de l'estudi")
                .setMessage("Vols sortir sense enllaçar res? Les cel·les captades queden igualment desades.")
                .setPositiveButton("Surt", (d, w) -> restaura(this::finish))
                .setNegativeButton("Continua", null).show();
    }

    private String descriu(Estacio e) {
        StringBuilder s = new StringBuilder(nomNode(e.tec) + " " + e.lloc);
        for (Map.Entry<String, TreeSet<Integer>> b : e.bandes.entrySet()) {
            s.append(" · ").append(b.getKey());
            if (!b.getValue().isEmpty()) {
                s.append(" s");
                boolean pr = true;
                for (int x : b.getValue()) { s.append(pr ? "" : ",").append(x); pr = false; }
            }
        }
        return s.toString();
    }

    // ================= pantalla =================

    private String darreraFirma = null;

    private void pintaLlista() {
        if (llista == null) return;
        // Només es refà si ha canviat alguna cosa (si no, costa marcar les caselles)
        StringBuilder firma = new StringBuilder(String.valueOf(torre == null ? -1 : torre.id));
        firma.append(fets).append(nsa);
        for (Estacio e : estacions.values())
            firma.append(descriu(e)).append(e.amplada).append(e.millor).append(e.dist).append(e.connectada);
        if (firma.toString().equals(darreraFirma)) return;
        darreraFirma = firma.toString();
        llista.removeAllViews();
        String[][] files = {{"5G SA", "NR"}, {"5G NSA", ""}, {"4G", "LTE"}, {"3G", "WCDMA"}, {"2G", "GSM"}};
        for (String[] f : files) {
            boolean fet = fets.contains(f[0]);
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setPadding(0, dp(5), 0, dp(5));
            TextView ic = tv(fet ? "✓" : "○", 18, fet ? GREEN : MUT, true);
            ic.setMinWidth(dp(28));
            r.addView(ic);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(tv(f[0], 15, TXT, true));
            StringBuilder det = new StringBuilder();
            if (f[1].isEmpty()) {
                if (!nsa.isEmpty()) det.append(String.join("\n", nsa));
            } else {
                for (Estacio e : estacions.values()) {
                    if (!e.tec.equals(f[1]) || !e.connectada) continue;
                    if (det.length() > 0) det.append('\n');
                    det.append(descriu(e));
                }
            }
            if (det.length() == 0) det.append(fet ? "Connectat, sense número" : "Encara no");
            col.addView(tv(det.toString(), 13, MUT, false));
            r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            llista.addView(r);
        }

        llistaEstacions.removeAllViews();
        if (estacions.isEmpty()) {
            llistaEstacions.addView(tv("Encara no s'ha captat cap estació.", 13, MUT, false));
            return;
        }
        for (Estacio e : estacions.values()) {
            CheckBox cb = new CheckBox(this);
            cb.setChecked(marcada(e));
            cb.setButtonTintList(ColorStateList.valueOf(TEAL));
            StringBuilder t = new StringBuilder(descriu(e));
            t.append("\n").append(tecCurta(e.tec));
            if (!e.amplada.isEmpty()) t.append(" · ").append(e.amplada);
            if (e.millor != CellObs.NA) t.append(" · ").append(e.millor).append(" dBm");
            if (e.dist >= 0) t.append(" · TA ").append(e.ta).append(" (").append(dist(e.dist)).append(")");
            if (!e.connectada) t.append(" · només veïna");
            Object[] en = db.enllac(e.node);
            if (en != null && torre != null && ((Number) en[0]).longValue() != torre.id) {
                Db.Torre altra = db.torre(((Number) en[0]).longValue());
                t.append("\nJa està enllaçada a ").append(altra != null ? altra.titol() : "una altra torre");
            } else if (!probable(e)) t.append("\nProbablement d'una altra torre");
            cb.setText(t.toString());
            cb.setTextColor(marcada(e) ? TXT : MUT);
            cb.setTextSize(14);
            cb.setPadding(dp(6), dp(6), 0, dp(6));
            final String node = e.node;
            cb.setOnCheckedChangeListener((v, si) -> { triades.put(node, si); tocades.add(node); v.setTextColor(si ? TXT : MUT); });
            llistaEstacions.addView(cb);
        }
    }

    private View construeix() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout cont = new LinearLayout(this);
        cont.setOrientation(LinearLayout.VERTICAL);
        cont.setPadding(dp(14), dp(14), dp(14), dp(20));
        sv.addView(cont);

        TextView titol = tv("ESTUDI DE REPETIDOR", 12, TEAL, true);
        titol.setLetterSpacing(0.08f);
        cont.addView(titol);

        // --- Torre ---
        LinearLayout c1 = targeta(cont);
        tTorre = tv("", 20, TXT, true);
        c1.addView(tTorre);
        tDistTorre = tv("", 13, MUT, false);
        c1.addView(tDistTorre);
        Button bTorre = boto("Canvia la torre", CARD2, TEAL);
        bTorre.setOnClickListener(v -> triaTorre());
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-1, dp(44));
        lt.setMargins(0, dp(8), 0, 0);
        c1.addView(bTorre, lt);

        // --- Connexió actual ---
        LinearLayout c0 = targeta(cont);
        c0.addView(tv("Ara connectat a", 12, MUT, false));
        tActual = tv("…", 15, TXT, true);
        c0.addView(tActual);

        // --- Canvi de xarxa ---
        LinearLayout c2 = targeta(cont);
        c2.addView(tv("Canvia la xarxa", 15, TXT, true));
        tShizuku = tv("", 13, MUT, false);
        tShizuku.setPadding(0, dp(4), 0, dp(4));
        c2.addView(tShizuku);
        bActiva = boto("Dona permís a Shizuku", AMBER, Color.BLACK);
        bActiva.setOnClickListener(v -> CanviXarxa.demanaPermis());
        c2.addView(bActiva, new LinearLayout.LayoutParams(-1, dp(44)));
        LinearLayout fx = new LinearLayout(this);
        fx.setOrientation(LinearLayout.HORIZONTAL);
        String[] noms = {"5G", "4G", "3G", "2G"};
        long[] masks = {CanviXarxa.NR, CanviXarxa.LTE, CanviXarxa.WCDMA, CanviXarxa.GSM};
        String[] menu = {"NR only", "LTE only", "WCDMA only", "GSM only"};
        for (int i = 0; i < 4; i++) {
            Button b = boto(noms[i], CARD2, TXT);
            b.setTextSize(17);
            final int k = i;
            b.setOnClickListener(v -> canvia(noms[k], masks[k], menu[k]));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1);
            lp.setMargins(i == 0 ? 0 : dp(4), dp(8), i == 3 ? 0 : dp(4), 0);
            fx.addView(b, lp);
            bXarxa[i] = b;
        }
        c2.addView(fx);
        Button bNormal = boto("Torna a la xarxa normal", CARD2, TEAL);
        bNormal.setOnClickListener(v -> canvia("normal", original > 0 ? original : CanviXarxa.TOTES, "NR/LTE/GSM/WCDMA"));
        LinearLayout.LayoutParams ln = new LinearLayout.LayoutParams(-1, dp(44));
        ln.setMargins(0, dp(8), 0, 0);
        c2.addView(bNormal, ln);

        // --- Llista de control ---
        LinearLayout c3 = targeta(cont);
        c3.addView(tv("Llista de control", 15, TXT, true));
        llista = new LinearLayout(this);
        llista.setOrientation(LinearLayout.VERTICAL);
        c3.addView(llista);

        // --- Estacions ---
        LinearLayout c4 = targeta(cont);
        c4.addView(tv("Estacions captades", 15, TXT, true));
        c4.addView(tv("Marca les que són d'aquesta torre", 12, MUT, false));
        llistaEstacions = new LinearLayout(this);
        llistaEstacions.setOrientation(LinearLayout.VERTICAL);
        c4.addView(llistaEstacions);

        // --- Botons ---
        Button bAcaba = boto("Acaba i enllaça", GREEN, Color.WHITE);
        bAcaba.setTextSize(17);
        bAcaba.setOnClickListener(v -> acaba());
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(-1, dp(56));
        la.setMargins(0, dp(6), 0, 0);
        cont.addView(bAcaba, la);
        Button bSurt = boto("Surt sense enllaçar", BG, MUT);
        bSurt.setOnClickListener(v -> surt());
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-1, dp(44));
        ls.setMargins(0, dp(6), 0, 0);
        cont.addView(bSurt, ls);
        pintaShizuku();
        return sv;
    }

    // ================= peces =================

    private GradientDrawable fons(int color, int radi, int vora) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radi);
        if (vora != 0) g.setStroke(dp(1), vora);
        return g;
    }

    private LinearLayout targeta(LinearLayout pare) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.setBackground(fons(CARD, dp(16), 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(8), 0, 0);
        pare.addView(c, lp);
        return c;
    }

    private Button boto(String text, int fons, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(color);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
        b.setGravity(Gravity.CENTER);
        b.setBackground(fons(fons, dp(12), fons == CARD || fons == CARD2 ? LINE : 0));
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
}
