package cat.ebreland.celles;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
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
import android.telephony.TelephonyManager;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    // Colors (tema fosc)
    static final int BG = 0xFF0F1419, CARD = 0xFF1A2028, CARD2 = 0xFF121820, TXT = 0xFFE8EDF2, MUT = 0xFF9AA7B4,
            LINE = 0xFF2C3640, TEAL = 0xFF2DD4BF, TEAL_BG = 0xFF0E3B37, RED = 0xFFE5484D, GREEN = 0xFF30A46C,
            AMBER = 0xFFF5A524, AMBER_BG = 0xFF3A2A0A, BANNER = 0xFF24303C, GRIS_BTN = 0xFF3A4652;
    static final String VERSIO = "0.10.3";
    private static final Executor EXEC = Executors.newSingleThreadExecutor();

    private final Handler h = new Handler(Looper.getMainLooper());
    private TelephonyManager tm;
    private LocationManager lm;
    private Location pos;
    private boolean permisos, autoIniciat;
    private CellObs servActual;
    private Db.Ident identActual;
    private String darrerNode = "";
    private final LinkedList<String> canvis = new LinkedList<>();
    private final Set<String> ignorats = new HashSet<>();

    private FrameLayout cos;
    private View pDirecte, pOpcions;
    private ScrollView pTorres;
    private MapaView pMapa;
    private final TextView[] tabs = new TextView[4];

    // Directe
    private TextView tXarxa, tGrav, tLloc, tSubLloc, tDetall, tIdNom, tId, tNodeNom, tNode, tBanda, tAmplada, tRsrp, tSenyalInfo;
    private TextView tGps, tBd, tCanvis, tNr, tMes;
    private Icones.Torre icoTorre;
    private View barra;
    private LinearLayout graella, veines, cMes, cNr, filaTorre;
    private Button bGrava, bConfirma;
    // Pregunta de torre (barra que marxa sola)
    private LinearLayout banner;
    private TextView tBanner, tCompte;
    private View progres, buitBanner;
    private String nodeBanner;
    private Db.Torre torreBanner;
    private long fiBanner;
    // Mesura del TA (genera trànsit per dades mòbils fins que el mòbil dona el TA)
    private volatile boolean mesurant, traficOk;
    private long fiMesura, iniciTrafic;
    private android.net.ConnectivityManager.NetworkCallback cbMesura;
    private Button bTa;
    private TextView tTa;
    // Torres
    private LinearLayout llistaTorres;
    private int filtreTorres = 0; // 0 Movistar, 1 Totes, 2 Enllaçades

    private final LocationListener ll = l -> { pos = l; Remot.pos = l; pintaGps(); };

    private final Runnable tic = new Runnable() {
        @Override public void run() {
            llegeix();
            pintaEstat();
            h.postDelayed(this, 2000);
        }
    };

    private final Runnable compteBanner = new Runnable() {
        @Override public void run() {
            if (banner.getVisibility() != View.VISIBLE) return;
            long queda = fiBanner - System.currentTimeMillis();
            if (queda <= 0) { amagaBanner(true); return; }
            int total = Config.preguntaSeg(MainActivity.this) * 1000;
            tCompte.setText("Marxa sola en " + (queda / 1000 + 1) + " s · queda pendent de revisar");
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) progres.getLayoutParams();
            float fr = Math.max(0.001f, Math.min(1f, queda / (float) total));
            lp.weight = fr;
            progres.setLayoutParams(lp);
            LinearLayout.LayoutParams lb = (LinearLayout.LayoutParams) buitBanner.getLayoutParams();
            lb.weight = 1f - fr;
            buitBanner.setLayoutParams(lb);
            h.postDelayed(this, 200);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Config.pantallaEncesa(this)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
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
        else tSubLloc.setText("Cal el permís d'ubicació per llegir les cel·les i el GPS.");
    }

    @SuppressLint("MissingPermission")
    private void comenca() {
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, ll, Looper.getMainLooper());
            pos = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            Remot.pos = pos;
        } catch (Exception ignored) {}
        Xarxa.inicia(this);
        Remot.inicia(this);
        if (Config.gravaEnObrir(this) && !RecordingService.gravant && !autoIniciat) { autoIniciat = true; RecordingService.inicia(this); }
        h.removeCallbacks(tic);
        h.post(tic);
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

    // ================= Directe =================

    private void pinta(List<CellObs> celles) {
        CellObs s = null;
        for (CellObs o : celles) if (o.registrada) { s = o; break; }
        servActual = s;
        String et = Xarxa.etiqueta(s);
        tXarxa.setText(et);
        pintaXip(tXarxa, et);
        Db db = Db.get(this);
        boolean missatges = Config.missatgesTorre(this);
        if (s == null) {
            tLloc.setText("Sense cobertura");
            tSubLloc.setText("No hi ha cap cel·la connectada");
            tDetall.setVisibility(View.GONE);
            tId.setText("–"); tNode.setText("–"); tBanda.setText("–"); tAmplada.setText("");
            tRsrp.setText("–"); tSenyalInfo.setText("");
            icoTorre.posa(new int[0], 0);
            graella.removeAllViews();
            filaTorre.setVisibility(View.GONE);
            identActual = null;
            Remot.posaCella(this, null, null, pos);
        } else {
            Db.Ident id = db.identifica(s, pos);
            identActual = id;
            Remot.posaCella(this, s, id, pos);
            boolean nr = s.tec.equals("NR");
            String nom = id.torre != null && (id.lloc.isEmpty() || id.torre.nom != null) ? id.torre.titol() : id.lloc;
            tLloc.setText(nom == null || nom.isEmpty() ? "Torre desconeguda" : nom);
            String estat = id.torre != null ? id.estatTorre : (id.lloc.isEmpty() ? "sense torre" : "sense torre enllaçada");
            tSubLloc.setText(Bands.operador(s.mcc, s.mnc) + (s.provincia().isEmpty() ? "" : " · " + s.provincia()) + " · " + estat);
            int anell = "confirmada".equals(id.estatTorre) ? GREEN : id.torre != null ? AMBER : 0;
            icoTorre.posa(id.torre != null ? Icones.colorsOperadors(id.torre.operadors) : Icones.colorsOperadors(Bands.operador(s.mcc, s.mnc)), anell);
            if (missatges) {
                String det = id.detall;
                if (id.torre != null) det += "\nTorre " + id.estatTorre + ": " + id.torre.titol() + distTxt(id.torre);
                tDetall.setText(det);
                tDetall.setTextColor(id.nivell == 1 ? GREEN : id.nivell == 2 ? AMBER : RED);
                tDetall.setVisibility(View.VISIBLE);
            } else tDetall.setVisibility(View.GONE);
            tIdNom.setText(s.tec.equals("LTE") ? "ECI" : nr ? "NCI" : "Cell ID");
            tId.setText(s.teId() ? String.valueOf(s.id) : "–");
            tNodeNom.setText(nr ? "gNB" : s.tec.equals("LTE") ? "eNB" : s.tec.equals("WCDMA") ? "Lloc 3G" : "Lloc 2G");
            tNode.setText(s.lloc > 0 ? String.valueOf(s.lloc) : "–");
            tBanda.setText(s.banda.isEmpty() ? (nr ? "5G" : "–") : s.banda.replace("(", "· ").replace(")", ""));
            tBanda.setTextColor(nr ? TEAL : s.tec.equals("LTE") ? AMBER : TXT);
            String amp = Xarxa.ampladaTxt(s);
            tAmplada.setText(amp.isEmpty() ? "" : "Amplada " + amp);
            int sen = s.senyal();
            tRsrp.setText(sen == CellObs.NA ? "–" : sen + " dBm");
            tSenyalInfo.setText((s.rsrp != CellObs.NA ? "RSRP" : "Senyal") + " · " + qualitat(sen));
            pintaBarra(sen);
            // Només un TA llegit després d'uns segons de trànsit (no el que el mòbil tenia guardat)
            if (mesurant && traficOk && System.currentTimeMillis() - iniciTrafic > 3000
                    && s.tec.equals("LTE") && s.ta != CellObs.NA && s.ta >= 0) {
                if (pos != null) Db.get(this).desaMesuraTa(pos, s);
                acabaMesura("Torre a uns " + km(s.distanciaTa()) + " (TA " + s.ta + ")\nCel·la " + s.id + " · eNB " + s.enb
                        + (pos != null ? "\nCercle afegit al Mapa" : ""));
            }
            filaTorre.setVisibility(id.torre != null ? View.VISIBLE : View.GONE);
            bConfirma.setVisibility("suposada".equals(id.estatTorre) ? View.VISIBLE : View.GONE);
            graella.removeAllViews();
            int d = s.distanciaTa();
            String[][] kv = {
                    {s.tec.equals("GSM") ? "BSIC" : s.tec.equals("WCDMA") ? "PSC" : "PCI", CellObs.v(s.pci)},
                    {s.tec.equals("LTE") || nr ? "TAC" : "LAC", CellObs.v(s.tac)},
                    {s.tec.equals("LTE") ? "EARFCN" : nr ? "NR-ARFCN" : "ARFCN", CellObs.v(s.arfcn)},
                    {"Sector", s.sector == CellObs.NA ? "–" : nr ? String.valueOf(s.sector % 1000) : s.tec.equals("LTE") ? String.valueOf(s.sector / 10) : String.valueOf(s.sector)},
                    {"Cel·la", CellObs.v(s.sector)},
                    {"TA", CellObs.v(s.ta)},
                    {"Distància TA", d < 0 ? "–" : km(d)},
                    {"RSRQ", s.rsrq == CellObs.NA ? "–" : s.rsrq + " dB"},
                    {"SINR", s.sinr == CellObs.NA ? "–" : s.sinr + " dB"},
                    {"MCC-MNC", s.mcc + "-" + s.mnc},
            };
            omplaGraella(kv);
            String node = s.node();
            if (id.torre == null && id.proposta != null && !node.isEmpty() && !ignorats.contains(node)
                    && banner.getVisibility() != View.VISIBLE) mostraBanner(node, id.proposta);
            if (!node.equals(darrerNode)) {
                String hora = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
                canvis.addFirst(hora + "  " + et + "  " + (node.isEmpty() ? "?" : node) + "  " + nom);
                while (canvis.size() > 12) canvis.removeLast();
                tCanvis.setText(String.join("\n", canvis));
                if (!darrerNode.isEmpty() && Config.vibraCanvi(this)) {
                    try {
                        android.os.Vibrator vb = getSystemService(android.os.Vibrator.class);
                        if (vb != null) vb.vibrate(android.os.VibrationEffect.createOneShot(250, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
                    } catch (Exception ignored) {}
                }
                darrerNode = node;
            }
        }
        if (cMes.getVisibility() == View.VISIBLE) pintaVeines(celles, s, db);
    }

    private void pintaVeines(List<CellObs> celles, CellObs s, Db db) {
        veines.removeAllViews();
        CellObs nrSec = null;
        int n = 0;
        for (CellObs o : celles) {
            if (o.registrada) continue;
            if (o.tec.equals("NR") && s != null && s.tec.equals("LTE") && nrSec == null) { nrSec = o; continue; }
            // Veïnes sense cap dada útil (p. ex. 2G sense identificador ni codi): no s'ensenyen
            if (!o.teId() && o.pci == CellObs.NA && (o.arfcn == CellObs.NA || o.tec.equals("GSM"))) continue;
            n++;
            String txt = (o.tec.equals("NR") ? "5G" : nomTec(o.tec)) + " " + o.banda + " · PCI " + CellObs.v(o.pci);
            String lloc = "";
            if (o.teId()) {
                Db.Ident iv = db.identifica(o, null);
                lloc = iv.lloc.isEmpty() ? o.node() : iv.lloc + " (" + o.node() + ")";
            } else {
                String[] v = db.identificaVeina(o, pos);
                if (v != null) lloc = (v[1].isEmpty() ? "" : v[1] + " ") + "(" + v[0] + ", deduït pel PCI i el canal)";
            }
            LinearLayout fila = new LinearLayout(this);
            fila.setOrientation(LinearLayout.HORIZONTAL);
            fila.setPadding(0, dp(5), 0, dp(5));
            LinearLayout esq = new LinearLayout(this);
            esq.setOrientation(LinearLayout.VERTICAL);
            esq.addView(tv(txt, 14, TXT, false));
            if (!lloc.isEmpty()) esq.addView(tv(lloc, 12, MUT, false));
            fila.addView(esq, new LinearLayout.LayoutParams(0, -2, 1));
            int sen = o.senyal();
            fila.addView(tv(sen == CellObs.NA ? "–" : sen + " dBm", 14, colorSenyal(sen), true));
            veines.addView(fila);
        }
        if (n == 0) veines.addView(tv(s != null && s.tec.equals("NR") ? "En 5G SA el mòbil no informa de veïnes." : "Ara mateix no n'informa de cap.", 13, MUT, false));
        if (nrSec != null) {
            cNr.setVisibility(View.VISIBLE);
            tNr.setText("5G " + nrSec.banda + " · PCI " + CellObs.v(nrSec.pci) + " · NR-ARFCN " + CellObs.v(nrSec.arfcn)
                    + "\nRSRP " + CellObs.v(nrSec.rsrp) + " dBm · SINR " + CellObs.v(nrSec.sinr) + " dB");
        } else cNr.setVisibility(View.GONE);
    }

    // ---- barra de la pregunta de torre ----
    private void mostraBanner(String node, Db.Torre t) {
        nodeBanner = node; torreBanner = t;
        tBanner.setText("Cel·la nova (" + node + "): és de " + t.titol() + distTxt(t) + "?");
        fiBanner = System.currentTimeMillis() + Config.preguntaSeg(this) * 1000L;
        banner.setVisibility(View.VISIBLE);
        h.removeCallbacks(compteBanner);
        h.post(compteBanner);
    }

    private void amagaBanner(boolean pendent) {
        if (nodeBanner != null) ignorats.add(nodeBanner);
        banner.setVisibility(View.GONE);
        h.removeCallbacks(compteBanner);
        nodeBanner = null; torreBanner = null;
    }

    private void respostaBanner(boolean si) {
        if (nodeBanner == null || torreBanner == null) { amagaBanner(false); return; }
        Db db = Db.get(this);
        if (si) {
            db.enllaca(nodeBanner, torreBanner.id, "suposada");
            Toast.makeText(this, nodeBanner + " → " + torreBanner.titol(), Toast.LENGTH_SHORT).show();
        } else db.rebutja(nodeBanner, torreBanner.id);
        amagaBanner(false);
    }

    private String distTxt(Db.Torre t) {
        if (pos == null) return "";
        float[] d = new float[1];
        Location.distanceBetween(pos.getLatitude(), pos.getLongitude(), t.lat, t.lon, d);
        return " (a " + km(Math.round(d[0])) + ")";
    }

    private static String km(int m) {
        return m >= 1000 ? String.format(Locale.ROOT, "%.1f km", m / 1000f).replace('.', ',') : m + " m";
    }

    // ---- mesura de la distància (TA) ----
    private final Runnable ticMesura = new Runnable() {
        @Override public void run() {
            if (!mesurant) return;
            long queda = fiMesura - System.currentTimeMillis();
            if (queda <= 0) {
                acabaMesura(servActual != null && servActual.tec.equals("NR")
                        ? "En 5G SA aquest mòbil no dona el TA. Prova-ho quan estiguis en 4G."
                        : "No s'ha rebut el TA en 30 s. Torna-ho a provar.");
                return;
            }
            bTa.setText((traficOk ? "Mesurant… " : "Connectant a dades mòbils… ") + (queda / 1000 + 1) + " s (toca per aturar)");
            llegeix();
            h.postDelayed(this, 1000);
        }
    };

    private void iniciaMesura() {
        if (mesurant) { acabaMesura("Mesura aturada."); return; }
        android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
        mesurant = true;
        traficOk = false;
        fiMesura = System.currentTimeMillis() + 30000;
        bTa.setText("Connectant a dades mòbils…");
        bTa.setTextColor(Color.WHITE);
        ((GradientDrawable) bTa.getBackground()).setColor(RED);
        tGrav.setText("TA · mesurant");
        tTa.setText("Generant una mica de trànsit per dades mòbils…");
        cbMesura = new android.net.ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(android.net.Network xarxa) {
                new Thread(() -> {
                    while (mesurant) {
                        try {
                            java.net.HttpURLConnection c = (java.net.HttpURLConnection) xarxa.openConnection(
                                    new java.net.URL("http://connectivitycheck.gstatic.com/generate_204"));
                            c.setConnectTimeout(3000);
                            c.setReadTimeout(3000);
                            c.setUseCaches(false);
                            c.getResponseCode();
                            c.disconnect();
                            if (!traficOk) { iniciTrafic = System.currentTimeMillis(); traficOk = true; }
                            Thread.sleep(600);
                        } catch (Exception e) {
                            try { Thread.sleep(1000); } catch (InterruptedException ie) { return; }
                        }
                    }
                }, "mesura-ta").start();
            }
        };
        try {
            cm.requestNetwork(new android.net.NetworkRequest.Builder()
                    .addTransportType(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
                    .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cbMesura);
        } catch (Exception e) {
            acabaMesura("No s'han pogut fer servir les dades mòbils: " + e.getMessage());
            return;
        }
        h.removeCallbacks(ticMesura);
        h.post(ticMesura);
    }

    private void acabaMesura(String text) {
        mesurant = false;
        h.removeCallbacks(ticMesura);
        if (cbMesura != null) {
            try { getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(cbMesura); } catch (Exception ignored) {}
            cbMesura = null;
        }
        traficOk = false;
        bTa.setText("Mesura la distància (TA)");
        bTa.setTextColor(TEAL);
        ((GradientDrawable) bTa.getBackground()).setColor(CARD2);
        tTa.setText(text);
        pintaEstat();
        if (cMes.getVisibility() != View.VISIBLE) Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void rebutjaActual() {
        if (servActual == null || identActual == null || identActual.torre == null) return;
        String node = servActual.node();
        Db.Torre t = identActual.torre;
        new AlertDialog.Builder(this).setTitle("No és aquesta torre")
                .setMessage(node + " deixarà d'estar enllaçat a\n" + t.titol() + "\n\ni l'app no te la tornarà a proposar per a aquest lloc.")
                .setPositiveButton("D'acord", (d, w) -> {
                    Db.get(this).rebutja(node, t.id);
                    ignorats.remove(node);
                    Toast.makeText(this, "Enllaç tret", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("Tria'n una altra", (d, w) -> { Db.get(this).rebutja(node, t.id); triaTorre(); })
                .setNegativeButton("Cancel·la", null).show();
    }

    private void surt() {
        Runnable fi = () -> {
            if (RecordingService.gravant) RecordingService.atura(this);
            h.removeCallbacks(tic);
            finishAndRemoveTask();
        };
        if (RecordingService.gravant) {
            new AlertDialog.Builder(this).setTitle("Surt de l'app")
                    .setMessage("Ara s'està gravant. Vols aturar la gravació i sortir?")
                    .setPositiveButton("Atura i surt", (d, w) -> fi.run())
                    .setNegativeButton("Cancel·la", null).show();
        } else fi.run();
    }

    private void sincronitza() {
        demanaText(this, "Adreça del PC (la que mostra l'app del PC)", Config.adrecaPc(this).isEmpty() ? "192.168.1." : Config.adrecaPc(this), adr -> {
            Config.posa(this, "pc", adr);
            Toast.makeText(this, "Sincronitzant amb " + adr + "…", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                String r;
                try { r = Sync.sincronitza(this, adr); } catch (Exception e) { r = "Error: " + e.getMessage(); }
                String fr = r;
                h.post(() -> new AlertDialog.Builder(this).setTitle("Sincronització").setMessage(fr)
                        .setPositiveButton("D'acord", null).show());
            }).start();
        });
    }

    /** Diàleg per triar a quina torre pertany la cel·la connectada. */
    private void triaTorre() {
        if (servActual == null || servActual.node().isEmpty()) {
            Toast.makeText(this, "No hi ha cap cel·la amb identificador ara mateix", Toast.LENGTH_SHORT).show();
            return;
        }
        if (pos == null) {
            Toast.makeText(this, "Esperant el GPS per saber quines torres tens a prop…", Toast.LENGTH_SHORT).show();
            return;
        }
        String node = servActual.node();
        String op = Db.operadorDe(servActual.mnc);
        List<Db.Torre> t = Db.get(this).properes(pos.getLatitude(), pos.getLongitude(), op, 25, 40, node);
        List<String> noms = new ArrayList<>();
        noms.add("+ Torre nova a la meva posició actual");
        for (Db.Torre x : t) noms.add(x.titol() + "  ·  " + km(Math.round(x.dist)));
        new AlertDialog.Builder(this)
                .setTitle("A quina torre és " + node + "?")
                .setItems(noms.toArray(new String[0]), (d, i) -> {
                    if (i == 0) {
                        demanaText(this, "Nom de la torre nova", "", nom -> {
                            long idT = Db.get(this).novaTorre(pos.getLatitude(), pos.getLongitude(), nom, op == null ? "" : op);
                            Db.get(this).enllaca(node, idT, "suposada");
                            Toast.makeText(this, node + " → " + nom, Toast.LENGTH_SHORT).show();
                        });
                    } else {
                        Db.Torre x = t.get(i - 1);
                        Db.get(this).enllaca(node, x.id, "suposada");
                        Toast.makeText(this, node + " → " + x.titol(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel·la", null)
                .show();
    }

    interface Text { void ok(String s); }

    static void demanaText(Context c, String titol, String inicial, Text cb) {
        EditText e = new EditText(c);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setText(inicial);
        new AlertDialog.Builder(c).setTitle(titol).setView(e)
                .setPositiveButton("Desa", (d, w) -> { String s = e.getText().toString().trim(); if (!s.isEmpty()) cb.ok(s); })
                .setNegativeButton("Cancel·la", null).show();
    }

    static void demanaNom(Context c, Db.Torre t, Runnable despres) {
        demanaText(c, "Nom de la torre", t.nom == null ? "" : t.nom, s -> { Db.get(c).posaNomTorre(t.id, s); despres.run(); });
    }

    private void omplaGraella(String[][] kv) {
        for (int i = 0; i < kv.length; i += 3) {
            LinearLayout fila = new LinearLayout(this);
            fila.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < i + 3; j++) {
                if (j >= kv.length) { fila.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1)); continue; }
                LinearLayout c = caixa();
                c.addView(tv(kv[j][0], 12, MUT, false));
                TextView v = tv(kv[j][1], 15, TXT, true);
                v.setTextIsSelectable(true);
                c.addView(v);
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
        if (tGps == null) return;
        if (pos == null) { tGps.setText("Esperant el GPS…"); return; }
        String t = String.format(Locale.ROOT, "%.6f, %.6f", pos.getLatitude(), pos.getLongitude())
                + "\nPrecisió ±" + Math.round(pos.getAccuracy()) + " m";
        if (pos.hasAltitude()) t += " · Altitud " + Math.round(pos.getAltitude()) + " m";
        if (pos.hasSpeed()) t += " · " + Math.round(pos.getSpeed() * 3.6f) + " km/h";
        tGps.setText(t);
    }

    private void pintaEstat() {
        if (mesurant) {
            tGrav.setText("● Mesurant TA");
            tGrav.setTextColor(0xFFFF8A8D);
        } else if (RecordingService.gravant) {
            tGrav.setText("● Gravant · " + RecordingService.lectures);
            tGrav.setTextColor(0xFFFF8A8D);
            bGrava.setText("Atura la gravació");
            ((GradientDrawable) bGrava.getBackground()).setColor(RED);
        } else {
            tGrav.setText("Aturat");
            tGrav.setTextColor(MUT);
        }
        if (RecordingService.gravant) {
            bGrava.setText("Atura la gravació");
            ((GradientDrawable) bGrava.getBackground()).setColor(RED);
        } else {
            bGrava.setText("Comença a gravar");
            ((GradientDrawable) bGrava.getBackground()).setColor(GREEN);
        }
        if (cMes.getVisibility() == View.VISIBLE) {
            Db db = Db.get(this);
            tBd.setText(db.compta("SELECT COUNT(*) FROM celles") + " cel·les · "
                    + db.compta("SELECT COUNT(*) FROM celles WHERE origen='detectada'") + " detectades per l'app\n"
                    + db.compta("SELECT COUNT(*) FROM torres") + " torres · "
                    + db.compta("SELECT COUNT(*) FROM enllacos") + " estacions enllaçades\n"
                    + db.compta("SELECT COUNT(*) FROM lectures WHERE registrada=1") + " lectures en "
                    + db.compta("SELECT COUNT(*) FROM sessions") + " rutes"
                    + (RecordingService.gravant ? " · " + RecordingService.novesCelles + " cel·les noves en aquesta" : ""));
        }
    }

    // ================= Torres =================

    private void pintaTorres() {
        llistaTorres.removeAllViews();
        LinearLayout cap = new LinearLayout(this);
        cap.setOrientation(LinearLayout.HORIZONTAL);
        String[] fs = {"Movistar", "Totes", "Enllaçades"};
        for (int i = 0; i < fs.length; i++) {
            final int k = i;
            TextView x = tv(fs[i], 14, filtreTorres == i ? TEAL : TXT, true);
            x.setGravity(Gravity.CENTER);
            x.setPadding(dp(14), 0, dp(14), 0);
            x.setBackground(fons(filtreTorres == i ? TEAL_BG : CARD, dp(18), filtreTorres == i ? TEAL : LINE));
            x.setOnClickListener(v -> { filtreTorres = k; pintaTorres(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(38));
            lp.setMargins(0, 0, dp(8), dp(10));
            cap.addView(x, lp);
        }
        llistaTorres.addView(cap);
        if (pos == null) { llistaTorres.addView(tv("Esperant el GPS…", 14, MUT, false)); return; }
        String op = filtreTorres == 0 ? "Movistar" : null;
        Db db = Db.get(this);
        List<Db.Torre> ts = db.properes(pos.getLatitude(), pos.getLongitude(), op, filtreTorres == 2 ? 200 : 40, filtreTorres == 2 ? 80 : 30);
        int n = 0;
        for (Db.Torre t : ts) {
            List<String> nodes = db.nodesNomes(t.id);
            if (filtreTorres == 2 && nodes.isEmpty()) continue;
            if ("desmantellada".equals(t.estat)) continue;
            if (++n > 40) break;
            llistaTorres.addView(targetaTorre(db, t, nodes));
        }
        if (n == 0) llistaTorres.addView(tv("Cap torre a prop amb aquest filtre.", 14, MUT, false));
        TextView peu = tv("Verd: confirmada · Taronja: suposada · Toca una torre per canviar-li el nom", 12, MUT, false);
        peu.setPadding(dp(4), dp(8), 0, 0);
        llistaTorres.addView(peu);
    }

    private View targetaTorre(Db db, Db.Torre t, List<String> nodes) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setPadding(dp(12), dp(12), dp(12), dp(12));
        c.setBackground(fons(CARD, dp(14), 0));
        String estat = "";
        for (String nd : nodes) {
            Object[] e = db.enllac(nd);
            if (e != null && "confirmada".equals(e[1])) { estat = "confirmada"; break; }
            if (e != null) estat = "suposada";
        }
        int anell = t.fora() ? RED : "confirmada".equals(estat) ? GREEN : "suposada".equals(estat) ? AMBER : 0;
        Icones.Torre ico = new Icones.Torre(this);
        ico.posa(t.fora() ? new int[0] : Icones.colorsOperadors(t.operadors), anell);
        LinearLayout.LayoutParams li = new LinearLayout.LayoutParams(dp(44), dp(44));
        li.setMargins(0, 0, dp(12), 0);
        c.addView(ico, li);

        LinearLayout dre = new LinearLayout(this);
        dre.setOrientation(LinearLayout.VERTICAL);
        LinearLayout f1 = new LinearLayout(this);
        f1.setOrientation(LinearLayout.HORIZONTAL);
        f1.setGravity(Gravity.CENTER_VERTICAL);
        TextView nom = tv(t.titol(), 16, TXT, true);
        nom.setMaxLines(2);
        f1.addView(nom, new LinearLayout.LayoutParams(0, -2, 1));
        Icones.Fletxa fl = new Icones.Fletxa(this);
        Location lt = new Location("t");
        lt.setLatitude(t.lat); lt.setLongitude(t.lon);
        float rumb = pos.bearingTo(lt) - (pos.hasBearing() && pos.hasSpeed() && pos.getSpeed() > 2 ? pos.getBearing() : 0);
        fl.posa(rumb);
        f1.addView(fl, new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView dist = tv(" " + km(Math.round(t.dist)), 14, TXT, true);
        f1.addView(dist);
        dre.addView(f1);
        String sub = (t.municipi == null ? "" : t.municipi) + (t.fora() ? " · " + t.estat : estat.isEmpty() ? "" : " · " + estat);
        TextView ts = tv(sub, 12, t.fora() ? RED : "confirmada".equals(estat) ? GREEN : "suposada".equals(estat) ? AMBER : MUT, false);
        dre.addView(ts);
        List<String[]> bandes = db.bandesTorre(t.id);
        if (!bandes.isEmpty()) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout xips = new LinearLayout(this);
            xips.setOrientation(LinearLayout.HORIZONTAL);
            for (String[] b : bandes) {
                boolean g5 = b[1].equals("5G"), g4 = b[1].equals("4G");
                TextView x = tv(b[0], 12, g5 ? TEAL : g4 ? AMBER : MUT, true);
                x.setPadding(dp(8), dp(2), dp(8), dp(2));
                x.setBackground(fons(g5 ? TEAL_BG : g4 ? AMBER_BG : CARD2, dp(10), 0));
                LinearLayout.LayoutParams lx = new LinearLayout.LayoutParams(-2, -2);
                lx.setMargins(0, dp(6), dp(6), 0);
                xips.addView(x, lx);
            }
            hs.addView(xips);
            dre.addView(hs);
        }
        if (!nodes.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String nd : nodes) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(nd.startsWith("G:") ? "gNB " : nd.startsWith("E:") ? "eNB " : nd.startsWith("U:") ? "3G " : nd.startsWith("M:") ? "2G " : "").append(nd.substring(2));
            }
            TextView ids = tv(sb.toString(), 12, MUT, false);
            ids.setTypeface(Typeface.MONOSPACE);
            ids.setPadding(0, dp(6), 0, 0);
            dre.addView(ids);
        }
        c.addView(dre, new LinearLayout.LayoutParams(0, -2, 1));
        c.setOnClickListener(v -> demanaNom(this, t, this::pintaTorres));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(10));
        c.setLayoutParams(lp);
        return c;
    }

    // ================= Opcions =================

    private View construeixOpcions() {
        ScrollView sv = new ScrollView(this);
        LinearLayout cont = new LinearLayout(this);
        cont.setOrientation(LinearLayout.VERTICAL);
        cont.setPadding(dp(14), dp(10), dp(14), dp(24));
        sv.addView(cont);

        LinearLayout g = seccio(cont, Icones.GRAVACIO, "Gravació");
        g.addView(lliscant("Interval en moviment", "seg_mov", Config.segMoviment(this), 1, 60, 1, " s"));
        g.addView(lliscant("…o cada", "m_mov", Config.metresMoviment(this), 5, 200, 5, " m"));
        g.addView(lliscant("Interval aturat", "seg_aturat", Config.segAturat(this), 5, 300, 5, " s"));
        g.addView(interruptor("Desa també les cel·les veïnes", "veines", Config.desaVeines(this)));
        g.addView(interruptor("Comença a gravar en obrir l'app", "grava_obrir", Config.gravaEnObrir(this)));

        LinearLayout a = seccio(cont, Icones.AVISOS, "Avisos");
        a.addView(lliscant("La pregunta de torre marxa sola al cap de", "pregunta_seg", Config.preguntaSeg(this), 3, 60, 1, " s"));
        a.addView(interruptor("Missatges \"aquesta cel·la és d'aquella torre\"", "missatges_torre", Config.missatgesTorre(this)));
        a.addView(interruptor("Vibra quan canvia l'estació (eNB/gNB)", "vibra", Config.vibraCanvi(this)));
        a.addView(interruptor("So quan troba una cel·la nova (gravant)", "so_nova", Config.soCellaNova(this)));

        LinearLayout m = seccio(cont, Icones.MAPA, "Mapa");
        TextView tmv = tv("Mida de les icones", 14, TXT, false);
        TextView vmv = tv(Math.round(Config.midaIcones(this) * 100) + "%", 14, TEAL, true);
        m.addView(filaValor(tmv, vmv));
        SeekBar sb = new SeekBar(this);
        sb.setMax(15);
        sb.setProgress(Math.round((Config.midaIcones(this) - 0.7f) * 10));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                float v = 0.7f + p / 10f;
                Config.posa(MainActivity.this, "mida", v);
                vmv.setText(Math.round(v * 100) + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        m.addView(sb, new LinearLayout.LayoutParams(-1, dp(40)));
        m.addView(interruptor("Mostra només torres de Movistar", "nomes_mov", Config.nomesMovistar(this)));
        m.addView(interruptor("Pinta el recorregut per tecnologia", "color_tec", Config.colorTecnologia(this)));
        m.addView(interruptor("Mantén la pantalla encesa", "pantalla", Config.pantallaEncesa(this)));

        LinearLayout p = seccio(cont, Icones.PC, "Sincronització");
        p.addView(tv("Adreça del PC", 12, MUT, false));
        TextView tPc = tv(Config.adrecaPc(this).isEmpty() ? "Toca per posar-la" : Config.adrecaPc(this), 16, TXT, true);
        tPc.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tPc.setPadding(dp(12), dp(10), dp(12), dp(10));
        tPc.setBackground(fons(CARD2, dp(10), LINE));
        tPc.setOnClickListener(v -> demanaText(this, "Adreça del PC", Config.adrecaPc(this), adr -> { Config.posa(this, "pc", adr); tPc.setText(adr); }));
        LinearLayout.LayoutParams lpc = new LinearLayout.LayoutParams(-1, -2);
        lpc.setMargins(0, dp(4), 0, dp(4));
        p.addView(tPc, lpc);
        p.addView(tv("Amb Wi-Fi, el mòbil envia el seu estat al PC cada pocs segons i el PC hi pot canviar les opcions.", 12, MUT, false));

        LinearLayout d = seccio(cont, Icones.DADES, "Dades");
        java.io.File f = getDatabasePath("celles.db");
        d.addView(tv(String.format(Locale.ROOT, "Base de dades: %.1f MB", f.length() / 1048576f).replace('.', ','), 13, MUT, false));
        Button bEsb = boto("Esborra les rutes ja enviades al PC", CARD2, RED);
        bEsb.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Esborra rutes")
                .setMessage("S'esborraran del mòbil les rutes que ja són al PC. Al PC es mantenen.")
                .setPositiveButton("Esborra", (dl, w) -> {
                    Db db = Db.get(this);
                    long env = Config.darrerIdEnviat(this);
                    int n = 0;
                    for (Db.Sessio x : db.sessions()) {
                        if (RecordingService.gravant && x.id == RecordingService.sessio) continue;
                        if (db.enviada(x.id, env)) { db.esborraSessio(x.id); n++; }
                    }
                    Toast.makeText(this, n + " rutes esborrades", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel·la", null).show());
        LinearLayout.LayoutParams lpe = new LinearLayout.LayoutParams(-1, dp(48));
        lpe.setMargins(0, dp(8), 0, 0);
        d.addView(bEsb, lpe);

        TextView peu = tv("Netmonitor · versió " + VERSIO, 12, MUT, false);
        peu.setGravity(Gravity.CENTER);
        peu.setPadding(0, dp(14), 0, 0);
        cont.addView(peu);
        return sv;
    }

    private LinearLayout seccio(LinearLayout pare, int icona, String titol) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.setBackground(fons(CARD, dp(14), 0));
        LinearLayout cap = new LinearLayout(this);
        cap.setOrientation(LinearLayout.HORIZONTAL);
        cap.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout q = new FrameLayout(this);
        q.setBackground(fons(TEAL_BG, dp(8), 0));
        Icones.Seccio ic = new Icones.Seccio(this, icona);
        q.addView(ic, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        cap.addView(q, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView t = tv(titol, 16, TXT, true);
        t.setPadding(dp(10), 0, 0, 0);
        cap.addView(t);
        cap.setPadding(0, 0, 0, dp(6));
        c.addView(cap);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(10));
        pare.addView(c, lp);
        return c;
    }

    private LinearLayout filaValor(TextView a, TextView b) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.HORIZONTAL);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
        f.addView(b);
        f.setPadding(0, dp(6), 0, 0);
        return f;
    }

    private View lliscant(String text, String clau, int valor, int min, int max, int pas, String unitat) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        TextView tvv = tv(valor + unitat, 14, TEAL, true);
        tvv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        c.addView(filaValor(tv(text, 14, TXT, false), tvv));
        SeekBar sb = new SeekBar(this);
        sb.setMax((max - min) / pas);
        sb.setProgress(Math.max(0, Math.min((max - min) / pas, (valor - min) / pas)));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                int v = min + p * pas;
                Config.posa(MainActivity.this, clau, v);
                tvv.setText(v + unitat);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        c.addView(sb, new LinearLayout.LayoutParams(-1, dp(36)));
        return c;
    }

    private View interruptor(String text, String clau, boolean valor) {
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setText(text);
        sw.setTextSize(14);
        sw.setTextColor(TXT);
        sw.setChecked(valor);
        sw.setMinHeight(dp(46));
        sw.setOnCheckedChangeListener((b, on) -> {
            Config.posa(this, clau, on);
            if (clau.equals("pantalla")) {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        });
        return sw;
    }

    // ================= construir la pantalla =================

    private void construeix() {
        LinearLayout arrel = new LinearLayout(this);
        arrel.setOrientation(LinearLayout.VERTICAL);
        arrel.setBackgroundColor(BG);

        LinearLayout sup = new LinearLayout(this);
        sup.setOrientation(LinearLayout.HORIZONTAL);
        sup.setGravity(Gravity.CENTER_VERTICAL);
        sup.setPadding(dp(16), dp(10), dp(12), dp(10));
        sup.addView(tv("Netmonitor", 19, TXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        tGrav = tv("Aturat", 13, MUT, true);
        tGrav.setPadding(0, 0, dp(10), 0);
        sup.addView(tGrav);
        tXarxa = tv("—", 14, TEAL, true);
        tXarxa.setPadding(dp(12), dp(5), dp(12), dp(5));
        tXarxa.setBackground(fons(TEAL_BG, dp(16), 0));
        sup.addView(tXarxa);
        arrel.addView(sup);
        View sep0 = new View(this);
        sep0.setBackgroundColor(0xFF222A33);
        arrel.addView(sep0, new LinearLayout.LayoutParams(-1, 1));

        cos = new FrameLayout(this);
        arrel.addView(cos, new LinearLayout.LayoutParams(-1, 0, 1));
        pDirecte = construeixDirecte();
        cos.addView(pDirecte);
        pMapa = new MapaView(this);
        pMapa.setVisibility(View.GONE);
        cos.addView(pMapa);
        pTorres = new ScrollView(this);
        llistaTorres = new LinearLayout(this);
        llistaTorres.setOrientation(LinearLayout.VERTICAL);
        llistaTorres.setPadding(dp(14), dp(12), dp(14), dp(24));
        pTorres.addView(llistaTorres);
        pTorres.setVisibility(View.GONE);
        cos.addView(pTorres);
        pOpcions = construeixOpcions();
        pOpcions.setVisibility(View.GONE);
        cos.addView(pOpcions);

        View sep = new View(this);
        sep.setBackgroundColor(0xFF222A33);
        arrel.addView(sep, new LinearLayout.LayoutParams(-1, 1));
        LinearLayout barraTabs = new LinearLayout(this);
        barraTabs.setOrientation(LinearLayout.HORIZONTAL);
        barraTabs.setBackgroundColor(BG);
        String[] noms = {"Directe", "Mapa", "Torres", "Opcions"};
        for (int i = 0; i < 4; i++) {
            final int k = i;
            TextView t = tv(noms[i], 13, MUT, true);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> mostra(k));
            tabs[i] = t;
            barraTabs.addView(t, new LinearLayout.LayoutParams(0, dp(54), 1));
        }
        arrel.addView(barraTabs);
        mostra(0);
        setContentView(arrel);
    }

    private void mostra(int i) {
        pDirecte.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        pMapa.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
        pTorres.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
        pOpcions.setVisibility(i == 3 ? View.VISIBLE : View.GONE);
        for (int k = 0; k < 4; k++) tabs[k].setTextColor(k == i ? TEAL : MUT);
        if (i == 1) pMapa.onResume(); else pMapa.onPause();
        if (i == 2) pintaTorres();
    }

    private View construeixDirecte() {
        FrameLayout marc = new FrameLayout(this);
        ScrollView sv = new ScrollView(this);
        LinearLayout cont = new LinearLayout(this);
        cont.setOrientation(LinearLayout.VERTICAL);
        cont.setPadding(dp(12), dp(10), dp(12), dp(16));
        sv.addView(cont);
        marc.addView(sv);

        // --- Targeta principal: torre + ECI + eNB/gNB + banda ---
        LinearLayout c1 = targeta(cont);
        LinearLayout cap = new LinearLayout(this);
        cap.setOrientation(LinearLayout.HORIZONTAL);
        cap.setGravity(Gravity.CENTER_VERTICAL);
        icoTorre = new Icones.Torre(this);
        icoTorre.posa(new int[0], 0);
        LinearLayout.LayoutParams li = new LinearLayout.LayoutParams(dp(40), dp(40));
        li.setMargins(0, 0, dp(12), 0);
        cap.addView(icoTorre, li);
        LinearLayout noms = new LinearLayout(this);
        noms.setOrientation(LinearLayout.VERTICAL);
        tLloc = tv("—", 20, TXT, true);
        noms.addView(tLloc);
        tSubLloc = tv("Llegint…", 13, MUT, false);
        noms.addView(tSubLloc);
        cap.addView(noms, new LinearLayout.LayoutParams(0, -2, 1));
        c1.addView(cap);
        tDetall = tv("", 13, GREEN, false);
        tDetall.setPadding(0, dp(6), 0, 0);
        tDetall.setVisibility(View.GONE);
        c1.addView(tDetall);

        LinearLayout bId = caixa();
        tIdNom = tv("ECI / NCI", 12, MUT, false);
        bId.addView(tIdNom);
        tId = tv("–", 28, TXT, true);
        tId.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tId.setTextIsSelectable(true);
        bId.addView(tId);
        LinearLayout.LayoutParams lid = new LinearLayout.LayoutParams(-1, -2);
        lid.setMargins(0, dp(10), 0, 0);
        c1.addView(bId, lid);
        LinearLayout fila2 = new LinearLayout(this);
        fila2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout bNode = caixa();
        tNodeNom = tv("eNB / gNB", 12, MUT, false);
        bNode.addView(tNodeNom);
        tNode = tv("–", 22, TXT, true);
        tNode.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tNode.setTextIsSelectable(true);
        bNode.addView(tNode);
        LinearLayout bBanda = caixa();
        bBanda.addView(tv("Banda", 12, MUT, false));
        tBanda = tv("–", 22, TXT, true);
        bBanda.addView(tBanda);
        tAmplada = tv("", 13, MUT, false);
        bBanda.addView(tAmplada);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1);
        l1.setMargins(0, dp(8), dp(4), 0);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, -2, 1);
        l2.setMargins(dp(4), dp(8), 0, 0);
        fila2.addView(bNode, l1);
        fila2.addView(bBanda, l2);
        c1.addView(fila2);

        // --- Senyal (com abans) ---
        LinearLayout c2 = targeta(cont);
        LinearLayout fs = new LinearLayout(this);
        fs.setOrientation(LinearLayout.HORIZONTAL);
        fs.setGravity(Gravity.BOTTOM);
        tRsrp = tv("–", 30, TXT, true);
        fs.addView(tRsrp);
        tSenyalInfo = tv("", 14, MUT, false);
        tSenyalInfo.setPadding(dp(10), 0, 0, dp(5));
        fs.addView(tSenyalInfo);
        c2.addView(fs);
        LinearLayout pista = new LinearLayout(this);
        pista.setOrientation(LinearLayout.HORIZONTAL);
        pista.setBackground(fons(CARD2, dp(5), 0));
        barra = new View(this);
        barra.setBackground(fons(GREEN, dp(5), 0));
        pista.addView(barra, new LinearLayout.LayoutParams(0, dp(10), 0.01f));
        pista.addView(new View(this), new LinearLayout.LayoutParams(0, dp(10), 1f));
        LinearLayout.LayoutParams lpp = new LinearLayout.LayoutParams(-1, dp(10));
        lpp.setMargins(0, dp(8), 0, 0);
        c2.addView(pista, lpp);

        // --- Més dades (desplegable) ---
        tMes = tv("Més dades  ▾", 15, TXT, true);
        tMes.setPadding(dp(16), dp(12), dp(16), dp(12));
        tMes.setBackground(fons(CARD, dp(12), 0));
        LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(-1, -2);
        lm.setMargins(0, 0, 0, dp(8));
        cont.addView(tMes, lm);
        cMes = new LinearLayout(this);
        cMes.setOrientation(LinearLayout.VERTICAL);
        cMes.setVisibility(View.GONE);
        cont.addView(cMes);
        tMes.setOnClickListener(v -> {
            boolean obre = cMes.getVisibility() != View.VISIBLE;
            cMes.setVisibility(obre ? View.VISIBLE : View.GONE);
            tMes.setText(obre ? "Més dades  ▴" : "Més dades  ▾");
            if (obre) { pintaEstat(); pintaGps(); }
        });

        LinearLayout m1 = targetaTitol(cMes, "DADES DE LA CEL·LA");
        graella = new LinearLayout(this);
        graella.setOrientation(LinearLayout.VERTICAL);
        m1.addView(graella);
        filaTorre = new LinearLayout(this);
        filaTorre.setOrientation(LinearLayout.HORIZONTAL);
        filaTorre.setPadding(0, dp(8), 0, 0);
        Button bNo = boto("No és aquesta torre", CARD2, RED);
        bNo.setOnClickListener(v -> rebutjaActual());
        bConfirma = boto("Confirma-la", GREEN, Color.WHITE);
        bConfirma.setOnClickListener(v -> {
            if (servActual != null && identActual != null && identActual.torre != null) {
                Db.get(this).enllaca(servActual.node(), identActual.torre.id, "confirmada");
                Toast.makeText(this, "Torre confirmada", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(0, dp(46), 1);
        lt.setMargins(0, 0, dp(6), 0);
        filaTorre.addView(bNo, lt);
        filaTorre.addView(bConfirma, new LinearLayout.LayoutParams(0, dp(46), 1));
        filaTorre.setVisibility(View.GONE);
        m1.addView(filaTorre);
        Button bAssig = boto("Aquesta cel·la és de la torre…", CARD2, TEAL);
        bAssig.setOnClickListener(v -> triaTorre());
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(-1, dp(46));
        la.setMargins(0, dp(8), 0, 0);
        m1.addView(bAssig, la);
        bTa = boto("Mesura la distància (TA)", CARD2, TEAL);
        bTa.setOnClickListener(v -> iniciaMesura());
        LinearLayout.LayoutParams lta = new LinearLayout.LayoutParams(-1, dp(46));
        lta.setMargins(0, dp(8), 0, 0);
        m1.addView(bTa, lta);
        tTa = tv("Fa servir uns pocs kB de dades mòbils i s'atura sol quan té el valor (màx. 30 s).", 12, MUT, false);
        tTa.setPadding(0, dp(6), 0, 0);
        m1.addView(tTa);

        cNr = targetaTitol(cMes, "PORTADORA 5G (NSA)");
        tNr = tv("", 14, TXT, false);
        cNr.addView(tNr);
        cNr.setVisibility(View.GONE);
        LinearLayout m2 = targetaTitol(cMes, "CEL·LES VEÏNES");
        veines = new LinearLayout(this);
        veines.setOrientation(LinearLayout.VERTICAL);
        m2.addView(veines);
        LinearLayout m3 = targetaTitol(cMes, "CANVIS RECENTS");
        tCanvis = tv("", 12, TXT, false);
        tCanvis.setTypeface(Typeface.MONOSPACE);
        m3.addView(tCanvis);
        LinearLayout m4 = targetaTitol(cMes, "GPS");
        tGps = tv("Esperant el GPS…", 13, TXT, false);
        m4.addView(tGps);
        LinearLayout m5 = targetaTitol(cMes, "DADES DEL MÒBIL");
        tBd = tv("", 13, MUT, false);
        m5.addView(tBd);

        // --- Botons ---
        bGrava = boto("Comença a gravar", GREEN, Color.WHITE);
        bGrava.setTextSize(17);
        bGrava.setOnClickListener(v -> {
            if (!permisos) { demanaPermisos(); return; }
            if (RecordingService.gravant) RecordingService.atura(this); else RecordingService.inicia(this);
            h.postDelayed(this::pintaEstat, 300);
        });
        LinearLayout.LayoutParams lg = new LinearLayout.LayoutParams(-1, dp(56));
        lg.setMargins(0, dp(6), 0, 0);
        cont.addView(bGrava, lg);
        LinearLayout fb = new LinearLayout(this);
        fb.setOrientation(LinearLayout.HORIZONTAL);
        Button bSync = boto("Sincronitza", CARD, TXT);
        bSync.setOnClickListener(v -> sincronitza());
        Button bExp = boto("Exporta", CARD, TXT);
        bExp.setOnClickListener(v -> {
            try { Toast.makeText(this, Exporter.exporta(this), Toast.LENGTH_LONG).show(); }
            catch (Exception e) { Toast.makeText(this, "Error en exportar: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
        });
        LinearLayout.LayoutParams lb1 = new LinearLayout.LayoutParams(0, dp(48), 1);
        lb1.setMargins(0, dp(8), dp(5), 0);
        LinearLayout.LayoutParams lb2 = new LinearLayout.LayoutParams(0, dp(48), 1);
        lb2.setMargins(dp(5), dp(8), 0, 0);
        fb.addView(bSync, lb1);
        fb.addView(bExp, lb2);
        cont.addView(fb);
        Button bEstudi = boto("Estudi de repetidor", CARD, TEAL);
        bEstudi.setOnClickListener(v -> {
            if (!permisos) { demanaPermisos(); return; }
            startActivity(new android.content.Intent(this, EstudiActivity.class));
        });
        LinearLayout.LayoutParams le = new LinearLayout.LayoutParams(-1, dp(48));
        le.setMargins(0, dp(8), 0, 0);
        cont.addView(bEstudi, le);
        Button bSurt = boto("Surt de l'aplicació", BG, MUT);
        bSurt.setOnClickListener(v -> surt());
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-1, dp(44));
        ls.setMargins(0, dp(6), 0, 0);
        cont.addView(bSurt, ls);

        // --- Barra de la pregunta de torre (a sobre de tot, a baix) ---
        banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.VERTICAL);
        banner.setPadding(dp(14), dp(12), dp(14), dp(10));
        banner.setBackground(fons(BANNER, dp(14), 0));
        banner.setElevation(dp(8));
        LinearLayout fBan = new LinearLayout(this);
        fBan.setOrientation(LinearLayout.HORIZONTAL);
        fBan.setGravity(Gravity.CENTER_VERTICAL);
        tBanner = tv("", 15, TXT, false);
        fBan.addView(tBanner, new LinearLayout.LayoutParams(0, -2, 1));
        Button bSi = boto("Sí", GREEN, Color.WHITE);
        bSi.setOnClickListener(v -> respostaBanner(true));
        Button bNoB = boto("No", GRIS_BTN, Color.WHITE);
        bNoB.setOnClickListener(v -> respostaBanner(false));
        LinearLayout.LayoutParams lsi = new LinearLayout.LayoutParams(dp(60), dp(46));
        lsi.setMargins(dp(8), 0, 0, 0);
        fBan.addView(bSi, lsi);
        fBan.addView(bNoB, new LinearLayout.LayoutParams(lsi));
        banner.addView(fBan);
        LinearLayout pist = new LinearLayout(this);
        pist.setOrientation(LinearLayout.HORIZONTAL);
        pist.setBackground(fons(GRIS_BTN, dp(2), 0));
        progres = new View(this);
        progres.setBackground(fons(MUT, dp(2), 0));
        pist.addView(progres, new LinearLayout.LayoutParams(0, dp(4), 1f));
        pist.addView(new View(this), new LinearLayout.LayoutParams(0, dp(4), 0f));
        LinearLayout.LayoutParams lpi = new LinearLayout.LayoutParams(-1, dp(4));
        lpi.setMargins(0, dp(8), 0, dp(4));
        banner.addView(pist, lpi);
        tCompte = tv("", 12, MUT, false);
        banner.addView(tCompte);
        banner.setVisibility(View.GONE);
        FrameLayout.LayoutParams lban = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        lban.setMargins(dp(10), 0, dp(10), dp(10));
        marc.addView(banner, lban);
        buitBanner = pist.getChildAt(1);
        return marc;
    }

    // ================= peces =================

    private GradientDrawable fons(int color, int radi, int vora) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radi);
        if (vora != 0) g.setStroke(dp(1), vora);
        return g;
    }

    private LinearLayout caixa() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(12), dp(8), dp(12), dp(8));
        c.setBackground(fons(CARD2, dp(12), 0));
        return c;
    }

    private LinearLayout targeta(LinearLayout pare) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.setBackground(fons(CARD, dp(16), 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(8));
        pare.addView(c, lp);
        return c;
    }

    private LinearLayout targetaTitol(LinearLayout pare, String titol) {
        LinearLayout c = targeta(pare);
        TextView t = tv(titol, 11, TEAL, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, 0, 0, dp(6));
        c.addView(t);
        return c;
    }

    private void pintaXip(TextView t, String et) {
        int fg, bg;
        if (et.startsWith("5G+")) { fg = TEAL; bg = TEAL_BG; }
        else if (et.startsWith("5G")) { fg = 0xFFB4A5FF; bg = 0xFF2A2350; }
        else if (et.startsWith("4G")) { fg = AMBER; bg = AMBER_BG; }
        else { fg = MUT; bg = CARD; }
        t.setTextColor(fg);
        ((GradientDrawable) t.getBackground()).setColor(bg);
    }

    private Button boto(String text, int fons, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(color);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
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
        if (s == CellObs.NA) return MUT;
        if (s >= -95) return GREEN;
        if (s >= -105) return AMBER;
        return RED;
    }

    @Override protected void onResume() { super.onResume(); if (pMapa.getVisibility() == View.VISIBLE) pMapa.onResume(); }
    @Override protected void onPause() { pMapa.onPause(); super.onPause(); }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(tic);
        h.removeCallbacks(compteBanner);
        if (mesurant) acabaMesura("");
        try { lm.removeUpdates(ll); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
