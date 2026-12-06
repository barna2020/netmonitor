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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    static final int NAVY = 0xFF13243D, MINT = 0xFF73E2B9, GREEN = 0xFF0A6B5A,
            BG = 0xFFF3F6FA, GREY = 0xFF55657C, LINE = 0xFFDFE6F0, AMBER = 0xFFB06A00, RED = 0xFFB03A2E;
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
    private final java.util.Set<String> ignorats = new java.util.HashSet<>();

    private FrameLayout cos;
    private View pDirecte, pTorres, pOpcions;
    private MapaView pMapa;
    private Button tabD, tabM, tabT, tabO;

    private TextView tXarxa, tSub, tLloc, tDetall, tTec, tRsrp, tSenyalInfo, tGps, tEstat, tBd, tCanvis, tProposta;
    private View barra;
    private LinearLayout graella, veines, cProposta, cNr, llistaTorres;
    private TextView tNr;
    private Button bGrava, bConfirma;
    private LinearLayout filaTorre;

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
        if (Config.pantallaEncesa(this)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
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
        Xarxa.inicia(this);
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

    // ---------------- Directe ----------------

    private void pinta(List<CellObs> celles) {
        CellObs s = null;
        for (CellObs o : celles) if (o.registrada) { s = o; break; }
        servActual = s;
        String et = Xarxa.etiqueta(s);
        tXarxa.setText(et);
        ((GradientDrawable) tXarxa.getBackground()).setColor(Xarxa.color(et));
        Db db = Db.get(this);
        if (s == null) {
            tSub.setText("Sense servei");
            tLloc.setText("Sense cobertura");
            tDetall.setText("No hi ha cap cel·la connectada");
            tTec.setText("");
            tRsrp.setText("–");
            tSenyalInfo.setText("");
            graella.removeAllViews();
            cProposta.setVisibility(View.GONE);
            filaTorre.setVisibility(View.GONE);
            identActual = null;
        } else {
            tSub.setText(Bands.operador(s.mcc, s.mnc) + (s.provincia().isEmpty() ? "" : " · " + s.provincia()));
            Db.Ident id = db.identifica(s, pos);
            identActual = id;
            tLloc.setText(id.lloc.isEmpty() ? "Lloc desconegut" : id.lloc);
            String det = id.detall;
            if (id.torre != null) det += "\nTorre " + id.estatTorre + ": " + id.torre.titol() + distTxt(id.torre);
            tDetall.setText(det);
            tDetall.setTextColor(id.nivell == 1 ? GREEN : id.nivell == 2 ? AMBER : RED);
            filaTorre.setVisibility(id.torre != null ? View.VISIBLE : View.GONE);
            bConfirma.setVisibility("suposada".equals(id.estatTorre) ? View.VISIBLE : View.GONE);
            String linia = (s.tec.equals("NR") ? "5G SA" : nomTec(s.tec)) + " " + s.banda;
            if (s.tec.equals("LTE") && s.enb != CellObs.NA) linia += " · eNB " + s.enb + " · Sector " + (s.sector / 10);
            if (s.tec.equals("NR") && s.lloc > 0) linia += " · gNB " + s.lloc + (s.nrSector().isEmpty() ? " · Cel·la " + s.sector : " · " + s.nrSector());
            tTec.setText(linia.trim());
            int sen = s.senyal();
            tRsrp.setText(sen == CellObs.NA ? "–" : sen + " dBm");
            tSenyalInfo.setText((s.rsrp != CellObs.NA ? "RSRP" : "Senyal") + " · " + qualitat(sen));
            pintaBarra(sen);
            graella.removeAllViews();
            int d = s.distanciaTa();
            boolean nr = s.tec.equals("NR");
            String[][] kv = {
                    {s.tec.equals("LTE") ? "ECI" : nr ? "NCI" : "Cell ID", s.teId() ? String.valueOf(s.id) : "–"},
                    {nr ? "gNB" : s.tec.equals("LTE") ? "eNB" : "RNC", s.lloc > 0 ? String.valueOf(s.lloc) : "–"},
                    {"Cel·la", CellObs.v(s.sector)},
                    {s.tec.equals("GSM") ? "BSIC" : s.tec.equals("WCDMA") ? "PSC" : "PCI", CellObs.v(s.pci)},
                    {s.tec.equals("LTE") || nr ? "TAC" : "LAC", CellObs.v(s.tac)},
                    {s.tec.equals("LTE") ? "EARFCN" : nr ? "NR-ARFCN" : "ARFCN", CellObs.v(s.arfcn)},
                    {"RSRQ", s.rsrq == CellObs.NA ? "–" : s.rsrq + " dB"},
                    {"SINR", s.sinr == CellObs.NA ? "–" : s.sinr + " dB"},
                    {"TA", CellObs.v(s.ta)},
                    {"Distància TA", d < 0 ? "–" : km(d)},
                    {"MCC-MNC", s.mcc + "-" + s.mnc},
                    {"Banda", s.banda.isEmpty() ? "–" : s.banda},
            };
            omplaGraella(kv);
            // Proposta de torre
            String node = s.node();
            if (id.torre == null && id.proposta != null && !ignorats.contains(node)) {
                tProposta.setText("No sé a quina torre és " + node + ".\nLa més propera de " + Bands.operador(s.mcc, s.mnc)
                        + " és " + id.proposta.titol() + distTxt(id.proposta) + ". És aquesta?");
                cProposta.setVisibility(View.VISIBLE);
            } else cProposta.setVisibility(View.GONE);
            // Canvis de cel·la
            if (!node.equals(darrerNode)) {
                String hora = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
                canvis.addFirst(hora + "  " + et + "  " + (node.isEmpty() ? "?" : node) + "  " + (id.lloc.isEmpty() ? "" : id.lloc));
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
        // Portadora 5G (NSA) i veïnes
        veines.removeAllViews();
        CellObs nrSec = null;
        int n = 0;
        for (CellObs o : celles) {
            if (o.registrada) continue;
            if (o.tec.equals("NR") && s != null && s.tec.equals("LTE") && nrSec == null) { nrSec = o; continue; }
            n++;
            String txt = (o.tec.equals("NR") ? "5G" : nomTec(o.tec)) + " " + o.banda + "  ·  PCI " + CellObs.v(o.pci) + "  ·  ARFCN " + CellObs.v(o.arfcn);
            String lloc = "";
            if (o.teId()) {
                Db.Ident iv = db.identifica(o, null);
                lloc = iv.lloc.isEmpty() ? o.node() : iv.lloc + " (" + o.node() + ")";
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
            fila.addView(tv(sen == CellObs.NA ? "–" : sen + " dBm", 15, colorSenyal(sen), true));
            veines.addView(fila);
        }
        if (n == 0) veines.addView(tv("El mòbil no informa de cel·les veïnes ara mateix.", 13, GREY, false));
        if (nrSec != null) {
            cNr.setVisibility(View.VISIBLE);
            tNr.setText("5G " + nrSec.banda + "\nPCI " + CellObs.v(nrSec.pci) + " · NR-ARFCN " + CellObs.v(nrSec.arfcn)
                    + "\nRSRP " + CellObs.v(nrSec.rsrp) + " dBm · SINR " + CellObs.v(nrSec.sinr) + " dB");
        } else cNr.setVisibility(View.GONE);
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

    private void confirmaProposta() {
        if (servActual == null || identActual == null || identActual.proposta == null) return;
        Db.get(this).enllaca(servActual.node(), identActual.proposta.id, "suposada");
        Toast.makeText(this, servActual.node() + " enllaçat a " + identActual.proposta.titol(), Toast.LENGTH_SHORT).show();
        cProposta.setVisibility(View.GONE);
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

    // ---------------- Opcions ----------------
    private View construeixOpcions() {
        ScrollView sv = new ScrollView(this);
        LinearLayout cont = new LinearLayout(this);
        cont.setOrientation(LinearLayout.VERTICAL);
        cont.setPadding(dp(12), dp(8), dp(12), dp(24));
        sv.addView(cont);

        LinearLayout g = targeta(cont, "GRAVACIÓ");
        g.addView(numero("Desa cada (segons) quan et mous", "seg_mov", Config.segMoviment(this)));
        g.addView(numero("…o cada (metres)", "m_mov", Config.metresMoviment(this)));
        g.addView(numero("Desa cada (segons) quan estàs aturat", "seg_aturat", Config.segAturat(this)));
        g.addView(interruptor("Desa també les cel·les veïnes", "veines", Config.desaVeines(this)));
        g.addView(interruptor("Comença a gravar en obrir l'app", "grava_obrir", Config.gravaEnObrir(this)));

        LinearLayout a = targeta(cont, "AVISOS");
        a.addView(interruptor("Vibra quan canvia el lloc (eNB/gNB)", "vibra", Config.vibraCanvi(this)));
        a.addView(interruptor("So quan troba una cel·la nova (gravant)", "so_nova", Config.soCellaNova(this)));

        LinearLayout m = targeta(cont, "MAPA");
        TextView tm = tv("Mida de les icones: " + Math.round(Config.midaIcones(this) * 100) + "%", 14, NAVY, false);
        m.addView(tm);
        android.widget.SeekBar sb = new android.widget.SeekBar(this);
        sb.setMax(15);
        sb.setProgress(Math.round((Config.midaIcones(this) - 0.7f) * 10));
        sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar s, int p, boolean u) {
                float v = 0.7f + p / 10f;
                Config.posa(MainActivity.this, "mida", v);
                tm.setText("Mida de les icones: " + Math.round(v * 100) + "%");
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar s) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar s) {}
        });
        m.addView(sb, new LinearLayout.LayoutParams(-1, dp(44)));
        m.addView(interruptor("Mostra només torres de Movistar", "nomes_mov", Config.nomesMovistar(this)));
        m.addView(interruptor("Pinta el recorregut per tecnologia", "color_tec", Config.colorTecnologia(this)));
        m.addView(tv("(Els canvis del mapa s'apliquen en tornar a obrir l'app)", 12, GREY, false));

        LinearLayout p = targeta(cont, "PANTALLA I PC");
        p.addView(interruptor("Mantén la pantalla encesa", "pantalla", Config.pantallaEncesa(this)));
        Button bPc = boto("Adreça del PC: " + (Config.adrecaPc(this).isEmpty() ? "no posada" : Config.adrecaPc(this)), Color.WHITE, NAVY);
        bPc.setOnClickListener(v -> demanaText(this, "Adreça del PC", Config.adrecaPc(this), adr -> {
            Config.posa(this, "pc", adr);
            bPc.setText("Adreça del PC: " + adr);
        }));
        LinearLayout.LayoutParams lpc = new LinearLayout.LayoutParams(-1, dp(48));
        lpc.setMargins(0, dp(8), 0, 0);
        p.addView(bPc, lpc);

        LinearLayout d = targeta(cont, "DADES");
        TextView td = tv("", 13, GREY, false);
        java.io.File f = getDatabasePath("celles.db");
        td.setText(String.format(Locale.ROOT, "Base de dades: %.1f MB", f.length() / 1048576f).replace('.', ','));
        d.addView(td);
        Button bEsb = boto("Esborra les rutes ja enviades al PC", Color.WHITE, RED);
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

        Button bSurt = boto("Surt de l'app", RED, Color.WHITE);
        bSurt.setOnClickListener(v -> surt());
        LinearLayout.LayoutParams lps = new LinearLayout.LayoutParams(-1, dp(52));
        lps.setMargins(0, dp(12), 0, 0);
        cont.addView(bSurt, lps);
        TextView peu = tv("EbreLand Cel·les · versió 0.5", 12, GREY, false);
        peu.setGravity(Gravity.CENTER);
        peu.setPadding(0, dp(12), 0, 0);
        cont.addView(peu);
        return sv;
    }

    private View interruptor(String text, String clau, boolean valor) {
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setText(text);
        sw.setTextSize(15);
        sw.setTextColor(NAVY);
        sw.setChecked(valor);
        sw.setMinHeight(dp(48));
        sw.setOnCheckedChangeListener((b, on) -> {
            Config.posa(this, clau, on);
            if (clau.equals("pantalla")) {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        });
        return sw;
    }

    private View numero(String text, String clau, int valor) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.HORIZONTAL);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setMinimumHeight(dp(48));
        f.addView(tv(text, 15, NAVY, false), new LinearLayout.LayoutParams(0, -2, 1));
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(valor));
        e.setGravity(Gravity.CENTER);
        e.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                try { int v = Integer.parseInt(s.toString()); if (v > 0) Config.posa(MainActivity.this, clau, v); } catch (Exception ignored) {}
            }
        });
        f.addView(e, new LinearLayout.LayoutParams(dp(80), -2));
        return f;
    }

    private void sincronitza() {
        android.content.SharedPreferences sp = getSharedPreferences("config", MODE_PRIVATE);
        demanaText(this, "Adreça del PC (la que mostra l'app del PC)", sp.getString("pc", "192.168.1."), adr -> {
            sp.edit().putString("pc", adr).apply();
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
        noms.add("➕ Torre nova a la meva posició actual");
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
            for (int j = i; j < i + 3 && j < kv.length; j++) {
                LinearLayout c = new LinearLayout(this);
                c.setOrientation(LinearLayout.VERTICAL);
                c.setPadding(dp(10), dp(8), dp(10), dp(8));
                GradientDrawable g = new GradientDrawable();
                g.setColor(BG);
                g.setCornerRadius(dp(12));
                c.setBackground(g);
                c.addView(tv(kv[j][0], 12, GREY, false));
                TextView v = tv(kv[j][1], 16, NAVY, true);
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
            tEstat.setText("● Gravant · " + RecordingService.lectures + " lectures · " + RecordingService.novesCelles + " cel·les noves");
            tEstat.setTextColor(RED);
            bGrava.setText("Atura la gravació");
        } else {
            tEstat.setText("Aturat");
            tEstat.setTextColor(GREY);
            bGrava.setText("Comença a gravar");
        }
        tBd.setText(db.compta("SELECT COUNT(*) FROM celles") + " cel·les · "
                + db.compta("SELECT COUNT(*) FROM celles WHERE origen='detectada'") + " detectades per l'app\n"
                + db.compta("SELECT COUNT(*) FROM torres") + " torres · "
                + db.compta("SELECT COUNT(*) FROM enllacos") + " llocs enllaçats a una torre\n"
                + db.compta("SELECT COUNT(*) FROM lectures WHERE registrada=1") + " lectures en "
                + db.compta("SELECT COUNT(*) FROM sessions") + " sessions");
    }

    // ---------------- Torres (llista) ----------------

    private void pintaTorres() {
        llistaTorres.removeAllViews();
        if (pos == null) { llistaTorres.addView(tv("Esperant el GPS…", 14, GREY, false)); return; }
        String op = servActual != null ? Db.operadorDe(servActual.mnc) : "Movistar";
        llistaTorres.addView(tv("Torres de " + (op == null ? "tots els operadors" : op) + " més properes", 13, GREEN, true));
        Db db = Db.get(this);
        for (Db.Torre t : db.properes(pos.getLatitude(), pos.getLongitude(), op, 40, 60)) {
            LinearLayout f = new LinearLayout(this);
            f.setOrientation(LinearLayout.VERTICAL);
            f.setPadding(dp(4), dp(8), dp(4), dp(8));
            f.addView(tv(t.titol() + "  ·  " + km(Math.round(t.dist)), 15, NAVY, true));
            List<String> nodes = db.nodesDeTorre(t.id);
            f.addView(tv(t.operadors + (nodes.isEmpty() ? "" : "\n" + String.join(", ", nodes)), 12, GREY, false));
            f.setOnClickListener(v -> demanaNom(this, t, this::pintaTorres));
            llistaTorres.addView(f);
            View sep = new View(this);
            sep.setBackgroundColor(LINE);
            llistaTorres.addView(sep, new LinearLayout.LayoutParams(-1, 1));
        }
    }

    // ---------------- construir la pantalla ----------------

    private void construeix() {
        LinearLayout arrel = new LinearLayout(this);
        arrel.setOrientation(LinearLayout.VERTICAL);
        arrel.setBackgroundColor(BG);

        LinearLayout sup = new LinearLayout(this);
        sup.setOrientation(LinearLayout.HORIZONTAL);
        sup.setGravity(Gravity.CENTER_VERTICAL);
        sup.setBackgroundColor(NAVY);
        sup.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout tit = new LinearLayout(this);
        tit.setOrientation(LinearLayout.VERTICAL);
        tit.addView(tv("EbreLand Cel·les", 20, Color.WHITE, true));
        tSub = tv("Llegint…", 13, MINT, false);
        tit.addView(tSub);
        sup.addView(tit, new LinearLayout.LayoutParams(0, -2, 1));
        tXarxa = tv("—", 18, Color.WHITE, true);
        tXarxa.setPadding(dp(14), dp(6), dp(14), dp(6));
        GradientDrawable gx = new GradientDrawable();
        gx.setColor(GREY);
        gx.setCornerRadius(dp(16));
        tXarxa.setBackground(gx);
        sup.addView(tXarxa);
        arrel.addView(sup);

        cos = new FrameLayout(this);
        arrel.addView(cos, new LinearLayout.LayoutParams(-1, 0, 1));
        pDirecte = construeixDirecte();
        cos.addView(pDirecte);
        pMapa = new MapaView(this);
        pMapa.setVisibility(View.GONE);
        cos.addView(pMapa);
        ScrollView sT = new ScrollView(this);
        llistaTorres = new LinearLayout(this);
        llistaTorres.setOrientation(LinearLayout.VERTICAL);
        llistaTorres.setPadding(dp(16), dp(12), dp(16), dp(24));
        sT.addView(llistaTorres);
        pTorres = sT;
        pTorres.setVisibility(View.GONE);
        cos.addView(pTorres);
        pOpcions = construeixOpcions();
        pOpcions.setVisibility(View.GONE);
        cos.addView(pOpcions);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackgroundColor(Color.WHITE);
        tabD = tab("Directe"); tabM = tab("Mapa"); tabT = tab("Torres"); tabO = tab("Opcions");
        tabs.addView(tabD, new LinearLayout.LayoutParams(0, dp(56), 1));
        tabs.addView(tabM, new LinearLayout.LayoutParams(0, dp(56), 1));
        tabs.addView(tabT, new LinearLayout.LayoutParams(0, dp(56), 1));
        tabs.addView(tabO, new LinearLayout.LayoutParams(0, dp(56), 1));
        View sep = new View(this);
        sep.setBackgroundColor(LINE);
        arrel.addView(sep, new LinearLayout.LayoutParams(-1, 1));
        arrel.addView(tabs);
        tabD.setOnClickListener(v -> mostra(0));
        tabM.setOnClickListener(v -> mostra(1));
        tabT.setOnClickListener(v -> mostra(2));
        tabO.setOnClickListener(v -> mostra(3));
        mostra(0);
        setContentView(arrel);
    }

    private void mostra(int i) {
        pDirecte.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        pMapa.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
        pTorres.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
        pOpcions.setVisibility(i == 3 ? View.VISIBLE : View.GONE);
        tabO.setTextColor(i == 3 ? GREEN : GREY);
        tabD.setTextColor(i == 0 ? GREEN : GREY);
        tabM.setTextColor(i == 1 ? GREEN : GREY);
        tabT.setTextColor(i == 2 ? GREEN : GREY);
        if (i == 1) pMapa.onResume(); else pMapa.onPause();
        if (i == 2) pintaTorres();
    }

    private Button tab(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackgroundColor(Color.WHITE);
        b.setPadding(0, 0, 0, 0);
        return b;
    }

    private View construeixDirecte() {
        ScrollView sv = new ScrollView(this);
        LinearLayout cont = new LinearLayout(this);
        cont.setOrientation(LinearLayout.VERTICAL);
        cont.setPadding(dp(12), dp(8), dp(12), dp(24));
        sv.addView(cont);

        LinearLayout c1 = targeta(cont, "CONNECTAT A");
        tLloc = tv("—", 24, NAVY, true);
        c1.addView(tLloc);
        tDetall = tv("", 14, GREEN, false);
        c1.addView(tDetall);
        tTec = tv("", 14, GREY, false);
        tTec.setPadding(0, dp(4), 0, dp(8));
        c1.addView(tTec);
        filaTorre = new LinearLayout(this);
        filaTorre.setOrientation(LinearLayout.HORIZONTAL);
        filaTorre.setPadding(0, 0, 0, dp(6));
        Button bNo = boto("No és aquesta torre", Color.WHITE, RED);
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
        c1.addView(filaTorre);
        Button bAssig = boto("Aquesta cel·la és de la torre…", Color.WHITE, GREEN);
        bAssig.setOnClickListener(v -> triaTorre());
        c1.addView(bAssig, new LinearLayout.LayoutParams(-1, dp(48)));

        cProposta = targeta(cont, "QUINA TORRE ÉS?");
        GradientDrawable gp0 = new GradientDrawable();
        gp0.setColor(0xFFFFF6DD);
        gp0.setCornerRadius(dp(18));
        gp0.setStroke(dp(1), 0xFFF0D58A);
        cProposta.setBackground(gp0);
        tProposta = tv("", 14, NAVY, false);
        cProposta.addView(tProposta);
        LinearLayout bp = new LinearLayout(this);
        bp.setOrientation(LinearLayout.HORIZONTAL);
        bp.setPadding(0, dp(8), 0, 0);
        Button bSi = boto("Sí", GREEN, Color.WHITE);
        bSi.setOnClickListener(v -> confirmaProposta());
        Button bAltra = boto("Una altra", Color.WHITE, GREEN);
        bAltra.setOnClickListener(v -> triaTorre());
        Button bAra = boto("Ara no", Color.WHITE, GREY);
        bAra.setOnClickListener(v -> { if (servActual != null) ignorats.add(servActual.node()); cProposta.setVisibility(View.GONE); });
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(0, dp(46), 1);
        lb.setMargins(dp(3), 0, dp(3), 0);
        bp.addView(bSi, lb);
        bp.addView(bAltra, new LinearLayout.LayoutParams(lb));
        bp.addView(bAra, new LinearLayout.LayoutParams(lb));
        cProposta.addView(bp);
        cProposta.setVisibility(View.GONE);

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
        pista.addView(new View(this), new LinearLayout.LayoutParams(0, dp(10), 1f));
        LinearLayout.LayoutParams lpp = new LinearLayout.LayoutParams(-1, dp(10));
        lpp.setMargins(0, dp(8), 0, 0);
        c2.addView(pista, lpp);

        LinearLayout c3 = targeta(cont, "DADES DE LA CEL·LA");
        graella = new LinearLayout(this);
        graella.setOrientation(LinearLayout.VERTICAL);
        c3.addView(graella);

        cNr = targeta(cont, "PORTADORA 5G (NSA)");
        tNr = tv("", 15, NAVY, false);
        cNr.addView(tNr);
        cNr.setVisibility(View.GONE);

        LinearLayout c4 = targeta(cont, "CEL·LES VEÏNES");
        veines = new LinearLayout(this);
        veines.setOrientation(LinearLayout.VERTICAL);
        c4.addView(veines);

        LinearLayout c7 = targeta(cont, "CANVIS DE CEL·LA RECENTS");
        tCanvis = tv("", 13, NAVY, false);
        tCanvis.setTypeface(Typeface.MONOSPACE);
        c7.addView(tCanvis);

        LinearLayout c5 = targeta(cont, "POSICIÓ GPS");
        tGps = tv("Esperant el GPS…", 14, NAVY, false);
        c5.addView(tGps);

        LinearLayout c6 = targeta(cont, "GRAVACIÓ I DADES");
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
        c6.addView(bGrava, new LinearLayout.LayoutParams(-1, dp(52)));
        Button bExp = boto("Exporta a Excel (CSV)", Color.WHITE, GREEN);
        bExp.setOnClickListener(v -> {
            try { Toast.makeText(this, Exporter.exporta(this), Toast.LENGTH_LONG).show(); }
            catch (Exception e) { Toast.makeText(this, "Error en exportar: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
        });
        LinearLayout.LayoutParams lpe = new LinearLayout.LayoutParams(-1, dp(52));
        lpe.setMargins(0, dp(8), 0, 0);
        c6.addView(bExp, lpe);
        Button bSurt0 = boto("Surt de l'app", Color.WHITE, RED);
        bSurt0.setOnClickListener(v -> surt());
        Button bSync = boto("Sincronitza amb el PC", Color.WHITE, NAVY);
        bSync.setOnClickListener(v -> sincronitza());
        LinearLayout.LayoutParams lps = new LinearLayout.LayoutParams(-1, dp(52));
        lps.setMargins(0, dp(8), 0, 0);
        c6.addView(bSync, lps);
        LinearLayout.LayoutParams lpx = new LinearLayout.LayoutParams(-1, dp(52));
        lpx.setMargins(0, dp(8), 0, 0);
        c6.addView(bSurt0, lpx);

        TextView peu = tv("Versió 0.5", 12, GREY, false);
        peu.setGravity(Gravity.CENTER);
        peu.setPadding(0, dp(12), 0, 0);
        cont.addView(peu);
        return sv;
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
        b.setTextSize(15);
        b.setTextColor(color);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable g = new GradientDrawable();
        g.setColor(fons);
        g.setCornerRadius(dp(14));
        if (fons == Color.WHITE) g.setStroke(dp(1), 0xFFC9D3E1);
        b.setBackground(g);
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

    @Override protected void onResume() { super.onResume(); if (pMapa.getVisibility() == View.VISIBLE) pMapa.onResume(); }
    @Override protected void onPause() { pMapa.onPause(); super.onPause(); }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(tic);
        try { lm.removeUpdates(ll); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
