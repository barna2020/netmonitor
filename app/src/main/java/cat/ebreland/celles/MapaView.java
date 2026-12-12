package cat.ebreland.celles;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.Projection;
import org.osmdroid.views.overlay.Overlay;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Mapa OpenStreetMap amb les torres i el recorregut gravat. */
public class MapaView extends FrameLayout {
    private static final int[] PALETA = {0xFF2F80ED, 0xFFE0573A, 0xFF2BB58A, 0xFF9B51E0, 0xFFF2994A,
            0xFF00A3BF, 0xFFD6336C, 0xFF6C8E00, 0xFF8D6E63, 0xFF1D3557, 0xFFC9A227, 0xFF5E60CE};

    private final MapView map;
    private final MyLocationNewOverlay jo;
    private final Db db;
    private List<Db.Torre> torres = new ArrayList<>();
    private List<Db.Punt> punts = new ArrayList<>();
    private java.util.Map<Long, String> estatTorre = new java.util.HashMap<>();
    private static final String[] OPS = {"Movistar", "Vodafone", "Orange", "Digi"};
    private static final int[] COL_OPS = {0xFF0B6FB8, 0xFFE60000, 0xFFFF7900, 0xFF00A3BF};
    private static final String[] INI = {"M", "V", "O", "D"};
    private Db.Punt seleccionat;
    private boolean nomesMovistar;
    private boolean colorPerTecnologia;
    private final float d;

    public MapaView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        db = Db.get(c);
        nomesMovistar = Config.nomesMovistar(c);
        colorPerTecnologia = Config.colorTecnologia(c);
        Configuration.getInstance().setUserAgentValue(c.getPackageName());
        Configuration.getInstance().setOsmdroidBasePath(c.getExternalFilesDir(null));
        Configuration.getInstance().setOsmdroidTileCache(c.getExternalFilesDir("tiles"));
        map = new MapView(c);
        map.setTileSource(TileSourceFactory.MAPNIK);
        map.setMultiTouchControls(true);
        map.getController().setZoom(13.0);
        map.getController().setCenter(new GeoPoint(40.818, 0.505));
        map.getOverlays().add(new CapaTorres());
        map.getOverlays().add(new CapaRecorregut());
        map.getOverlays().add(new CapaMesures());
        jo = new MyLocationNewOverlay(new GpsMyLocationProvider(c), map);
        map.getOverlays().add(jo);
        addView(map, new LayoutParams(-1, -1));

        LinearLayout botons = new LinearLayout(c);
        botons.setOrientation(LinearLayout.VERTICAL);
        LayoutParams lp = new LayoutParams(-2, -2, Gravity.END | Gravity.TOP);
        lp.setMargins(0, dp(10), dp(10), 0);
        addView(botons, lp);
        Button bCentra = boto("◎ On sóc");
        bCentra.setOnClickListener(v -> { if (jo.getMyLocation() != null) map.getController().animateTo(jo.getMyLocation()); });
        botons.addView(bCentra);
        Button bRutes = boto("Rutes…");
        bRutes.setOnClickListener(v -> dialegRutes());
        botons.addView(bRutes);
        Button bOp = boto(nomesMovistar ? "Torres: Movistar" : "Torres: totes");
        bOp.setOnClickListener(v -> { nomesMovistar = !nomesMovistar; bOp.setText(nomesMovistar ? "Torres: Movistar" : "Torres: totes"); map.invalidate(); });
        botons.addView(bOp);
        Button bCol = boto(colorPerTecnologia ? "Color: tecnologia" : "Color: per lloc");
        bCol.setOnClickListener(v -> { colorPerTecnologia = !colorPerTecnologia; bCol.setText(colorPerTecnologia ? "Color: tecnologia" : "Color: per lloc"); map.invalidate(); });
        botons.addView(bCol);
        Button bTa = boto(veureMesures ? "Cercles TA: sí" : "Cercles TA: no");
        bTa.setOnClickListener(v -> { veureMesures = !veureMesures; bTa.setText(veureMesures ? "Cercles TA: sí" : "Cercles TA: no"); map.invalidate(); });
        bTa.setOnLongClickListener(v -> {
            new android.app.AlertDialog.Builder(getContext()).setTitle("Cercles de distància (TA)")
                    .setMessage("Vols esborrar tots els cercles del mapa? (" + mesures.size() + ")")
                    .setPositiveButton("Esborra'ls", (dl, w) -> { db.esborraMesuresTa(); refresca(); })
                    .setNegativeButton("Cancel·la", null).show();
            return true;
        });
        botons.addView(bTa);
    }

    private boolean veureMesures = true;
    private List<Db.MesuraTa> mesures = new ArrayList<>();

    /** Cercles de distància de les mesures de TA: la torre és dins de l'anell (TA×78 m fins a (TA+1)×78 m). */
    private class CapaMesures extends org.osmdroid.views.overlay.Overlay {
        private final android.graphics.Paint pf = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint pl = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        @Override public void draw(android.graphics.Canvas c, MapView mv, boolean shadow) {
            if (shadow || !veureMesures || mesures.isEmpty()) return;
            org.osmdroid.views.Projection pr = mv.getProjection();
            android.graphics.Point pt0 = new android.graphics.Point();
            pt.setTextSize(12 * d); pt.setFakeBoldText(true);
            for (Db.MesuraTa m : mesures) {
                pr.toPixels(new GeoPoint(m.lat, m.lon), pt0);
                float r1 = pr.metersToPixels(m.ta * 78.12f, m.lat, mv.getZoomLevelDouble());
                float r2 = pr.metersToPixels((m.ta + 1) * 78.12f, m.lat, mv.getZoomLevelDouble());
                int col = colorNode(m.node);
                android.graphics.Path anell = new android.graphics.Path();
                anell.setFillType(android.graphics.Path.FillType.EVEN_ODD);
                anell.addCircle(pt0.x, pt0.y, r2, android.graphics.Path.Direction.CW);
                anell.addCircle(pt0.x, pt0.y, r1, android.graphics.Path.Direction.CW);
                pf.setStyle(android.graphics.Paint.Style.FILL);
                pf.setColor((col & 0x00FFFFFF) | 0x33000000);
                c.drawPath(anell, pf);
                pl.setStyle(android.graphics.Paint.Style.STROKE); pl.setStrokeWidth(2 * d); pl.setColor(col);
                c.drawCircle(pt0.x, pt0.y, r1, pl);
                c.drawCircle(pt0.x, pt0.y, r2, pl);
                pf.setColor(col);
                c.drawCircle(pt0.x, pt0.y, 4 * d, pf);
                String et = (m.node == null ? "" : m.node) + " · " + m.dist + " m";
                pt.setColor(0xFFFFFFFF); pt.setStyle(android.graphics.Paint.Style.STROKE); pt.setStrokeWidth(3 * d);
                c.drawText(et, pt0.x + 6 * d, pt0.y - r2 - 4 * d, pt);
                pt.setColor(col); pt.setStyle(android.graphics.Paint.Style.FILL);
                c.drawText(et, pt0.x + 6 * d, pt0.y - r2 - 4 * d, pt);
            }
        }
    }

    private Button boto(String t) {
        Button b = new Button(getContext());
        b.setText(t);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(0xFF13243D);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setCornerRadius(dp(12));
        g.setStroke(1, 0xFFC9D3E1);
        b.setBackground(g);
        b.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, dp(44));
        l.setMargins(0, 0, 0, dp(6));
        b.setLayoutParams(l);
        return b;
    }

    private int dp(int x) { return Math.round(x * d); }

    /** Torna a carregar torres i recorregut de la base de dades. */
    public void refresca() {
        torres = db.totesTorres();
        estatTorre = new java.util.HashMap<>();
        try (android.database.Cursor c = db.getReadableDatabase().rawQuery("SELECT torre, MIN(estat) FROM enllacos GROUP BY torre", null)) {
            while (c.moveToNext()) estatTorre.put(c.getLong(0), c.getString(1));
        }
        java.util.Set<Long> ses = new java.util.HashSet<>();
        for (String x : Config.rutesVisibles(getContext())) { try { ses.add(Long.parseLong(x)); } catch (Exception ignored) {} }
        if (RecordingService.gravant && RecordingService.sessio > 0) ses.add(RecordingService.sessio);
        punts = db.punts(ses, 20000);
        mesures = db.mesuresTa();
        map.invalidate();
    }

    public void onResume() { map.onResume(); try { jo.enableMyLocation(); } catch (Exception ignored) {} refresca(); }
    public void onPause() { map.onPause(); try { jo.disableMyLocation(); } catch (Exception ignored) {} }

    private static int colorNode(String node) {
        if (node == null) return 0xFF888888;
        return PALETA[Math.abs(node.hashCode()) % PALETA.length];
    }

    // ---------- capa de torres ----------
    private class CapaTorres extends Overlay {
        final Paint ple = new Paint(Paint.ANTI_ALIAS_FLAG), vora = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Point p = new Point();
        CapaTorres() {
            vora.setStyle(Paint.Style.STROKE);
            vora.setStrokeWidth(2.5f * d);
            text.setTextSize(11 * d);
            text.setColor(0xFF13243D);
            text.setFakeBoldText(true);
            text.setShadowLayer(3 * d, 0, 0, Color.WHITE);
        }

        @Override public void draw(Canvas c, MapView mv, boolean shadow) {
            if (shadow) return;
            Projection pr = mv.getProjection();
            double z = mv.getZoomLevelDouble();
            float r = (z >= 14 ? 11 : z >= 11 ? 7 : 4) * d * Config.midaIcones(getContext());
            android.graphics.RectF ov = new android.graphics.RectF();
            Paint lletra = new Paint(Paint.ANTI_ALIAS_FLAG);
            lletra.setColor(Color.WHITE);
            lletra.setFakeBoldText(true);
            lletra.setTextAlign(Paint.Align.CENTER);
            Paint anell = new Paint(Paint.ANTI_ALIAS_FLAG);
            anell.setStyle(Paint.Style.STROKE);
            anell.setStrokeWidth(3.5f * d);
            for (Db.Torre t : torres) {
                if ("desmantellada".equals(t.estat)) continue;
                boolean mov = t.te("Movistar");
                if (nomesMovistar && !mov) continue;
                pr.toPixels(new GeoPoint(t.lat, t.lon), p);
                if (p.x < -50 || p.y < -50 || p.x > c.getWidth() + 50 || p.y > c.getHeight() + 50) continue;
                List<Integer> ops = new ArrayList<>();
                String o = t.operadors == null ? "" : t.operadors.toLowerCase();
                for (int i = 0; i < OPS.length; i++) if (o.contains(OPS[i].toLowerCase())) ops.add(i);
                ov.set(p.x - r, p.y - r, p.x + r, p.y + r);
                if (t.fora() || ops.isEmpty()) {
                    ple.setColor(0xFFB4B2A9);
                    c.drawCircle(p.x, p.y, r, ple);
                } else {
                    float pas = 360f / ops.size();
                    for (int i = 0; i < ops.size(); i++) {
                        ple.setColor(COL_OPS[ops.get(i)]);
                        c.drawArc(ov, -90 + i * pas, pas, true, ple);
                    }
                }
                vora.setColor(Color.WHITE);
                vora.setStrokeWidth(2 * d);
                c.drawCircle(p.x, p.y, r, vora);
                if (z >= 13 && ops.size() == 1 && !t.fora()) {
                    lletra.setTextSize(r * 1.1f);
                    c.drawText(INI[ops.get(0)], p.x, p.y + r * 0.38f, lletra);
                }
                String e = estatTorre.get(t.id);
                int colAnell = 0;
                if (t.fora()) colAnell = 0xFFE24B4A;
                else if ("confirmada".equals(e)) colAnell = 0xFF1D9E75;
                else if (e != null) colAnell = 0xFFEF9F27;
                if (colAnell != 0) {
                    anell.setColor(colAnell);
                    c.drawCircle(p.x, p.y, r + 3 * d, anell);
                }
                if (z >= 15) c.drawText(t.titol(), p.x + r + 5 * d, p.y + 4 * d, text);
            }
        }

        @Override public boolean onSingleTapConfirmed(MotionEvent e, MapView mv) {
            Db.Torre t = torreA(e, mv);
            if (t == null) return false;
            mostraTorre(t);
            return true;
        }
    }

    private Db.Torre torreA(MotionEvent e, MapView mv) {
        Projection pr = mv.getProjection();
        Point p = new Point();
        Db.Torre millor = null;
        float best = 24 * d * 24 * d;
        for (Db.Torre t : torres) {
            if (nomesMovistar && !t.te("Movistar")) continue;
            pr.toPixels(new GeoPoint(t.lat, t.lon), p);
            float dx = p.x - e.getX(), dy = p.y - e.getY(), dd = dx * dx + dy * dy;
            if (dd < best) { best = dd; millor = t; }
        }
        return millor;
    }

    private void mostraTorre(Db.Torre t) {
        StringBuilder sb = new StringBuilder();
        sb.append(t.municipi).append("\n").append(t.adreca).append("\n\nOperadors: ").append(t.operadors)
                .append(String.format(Locale.ROOT, "\n%.6f, %.6f", t.lat, t.lon));
        if (t.sectors != null) sb.append("\nSectors: ").append(t.sectors);
        if (t.antenes != null && !t.antenes.isEmpty()) sb.append("\nAntenes: ").append(t.antenes);
        if (t.suport != null && !t.suport.isEmpty()) sb.append("\nSuport: ").append(t.suport);
        if (t.alcada != null) sb.append("\nAlçada: ").append(Math.round(t.alcada)).append(" m");
        if (t.estat != null) sb.append("\nEstat: ").append(t.estat);
        List<String> nodes = db.nodesDeTorre(t.id);
        sb.append("\n\nLlocs (eNB/gNB) enllaçats: ").append(nodes.isEmpty() ? "cap encara" : String.join(", ", nodes));
        int lect = db.compta("SELECT COUNT(*) FROM lectures WHERE registrada=1 AND torre=?", String.valueOf(t.id));
        sb.append("\nLectures amb aquesta torre: ").append(lect);
        new AlertDialog.Builder(getContext())
                .setTitle(t.nom != null && !t.nom.isEmpty() ? t.nom : "Torre")
                .setView(vistaTorre(sb.toString(), db.canalsAgrupats(t.id)))
                .setPositiveButton("D'acord", null)
                .setNeutralButton("Posa-li nom", (dl, w) -> MainActivity.demanaNom(getContext(), t, this::refresca))
                .setNegativeButton("Més…", (dl, w) -> mesOpcions(t))
                .show();
    }

    /** Fitxa de la torre: dades i canals agrupats per tecnologia i banda. */
    private android.view.View vistaTorre(String dades, List<Db.GrupCanals> grups) {
        Context cx = getContext();
        float dens = getResources().getDisplayMetrics().density;
        int pad = Math.round(22 * dens);
        android.widget.ScrollView sv = new android.widget.ScrollView(cx);
        LinearLayout ll = new LinearLayout(cx);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(pad, Math.round(8 * dens), pad, Math.round(8 * dens));
        sv.addView(ll);
        android.widget.TextView td = new android.widget.TextView(cx);
        td.setText(dades);
        td.setTextSize(15);
        td.setTextColor(MainActivity.TXT);
        ll.addView(td);
        if (!grups.isEmpty()) {
            android.widget.TextView tc = new android.widget.TextView(cx);
            tc.setText("Canals");
            tc.setTextSize(16);
            tc.setTypeface(Typeface.DEFAULT_BOLD);
            tc.setTextColor(MainActivity.TXT);
            tc.setPadding(0, Math.round(14 * dens), 0, 0);
            ll.addView(tc);
        }
        for (Db.GrupCanals g : grups) {
            int col = g.tec.equals("5G") ? MainActivity.TEAL : g.tec.equals("4G") ? MainActivity.AMBER : MainActivity.MUT;
            android.widget.TextView th = new android.widget.TextView(cx);
            th.setText(g.tec + "  ·  " + g.estacio);
            th.setTextSize(15);
            th.setTypeface(Typeface.DEFAULT_BOLD);
            th.setTextColor(col);
            th.setPadding(0, Math.round(12 * dens), 0, Math.round(2 * dens));
            ll.addView(th);
            for (Db.BandaCanals b : g.bandes) {
                android.widget.TextView tb = new android.widget.TextView(cx);
                tb.setText(b.nom);
                tb.setTextSize(14);
                tb.setTypeface(Typeface.DEFAULT_BOLD);
                tb.setTextColor(MainActivity.TXT);
                tb.setPadding(Math.round(12 * dens), Math.round(4 * dens), 0, 0);
                ll.addView(tb);
                for (Db.Canal k : b.canals) {
                    android.widget.TextView tk = new android.widget.TextView(cx);
                    tk.setText(String.format(Locale.ROOT, "%-11d  S%-2d  %s", k.id, k.sector, k.vegades > 0 ? k.vegades + "×" : "no vista"));
                    tk.setTextSize(13);
                    tk.setTypeface(Typeface.MONOSPACE);
                    tk.setTextColor(k.vegades > 0 ? MainActivity.TXT : MainActivity.MUT);
                    tk.setPadding(Math.round(24 * dens), 0, 0, 0);
                    ll.addView(tk);
                }
            }
        }
        return sv;
    }

    private void dialegRutes() {
        List<Db.Sessio> ss = db.sessions();
        if (ss.isEmpty()) {
            new AlertDialog.Builder(getContext()).setMessage("Encara no hi ha cap ruta gravada.").setPositiveButton("D'acord", null).show();
            return;
        }
        long env = Config.darrerIdEnviat(getContext());
        java.util.Set<String> vis = Config.rutesVisibles(getContext());
        String[] noms = new String[ss.size()];
        boolean[] marc = new boolean[ss.size()];
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yy HH:mm", Locale.ROOT);
        for (int i = 0; i < ss.size(); i++) {
            Db.Sessio x = ss.get(i);
            long min = x.fi > x.inici ? (x.fi - x.inici) / 60000 : 0;
            noms[i] = f.format(new Date(x.inici)) + " · " + x.n + " lect." + (min > 0 ? " · " + min + " min" : "")
                    + (db.enviada(x.id, env) ? "  ✔ al PC" : "  ✗ no enviada");
            marc[i] = vis.contains(String.valueOf(x.id));
        }
        new AlertDialog.Builder(getContext()).setTitle("Rutes a mostrar al mapa")
                .setMultiChoiceItems(noms, marc, (dl, i, on) -> marc[i] = on)
                .setPositiveButton("Mostra", (dl, w) -> {
                    java.util.Set<String> nou = new java.util.HashSet<>();
                    for (int i = 0; i < ss.size(); i++) if (marc[i]) nou.add(String.valueOf(ss.get(i).id));
                    Config.posaRutesVisibles(getContext(), nou);
                    refresca();
                })
                .setNeutralButton("Esborra…", (dl, w) -> dialegEsborraRutes(ss, noms, env))
                .setNegativeButton("Cancel·la", null).show();
    }

    private void dialegEsborraRutes(List<Db.Sessio> ss, String[] noms, long env) {
        boolean[] marc = new boolean[ss.size()];
        new AlertDialog.Builder(getContext()).setTitle("Rutes a esborrar del mòbil")
                .setMultiChoiceItems(noms, marc, (dl, i, on) -> marc[i] = on)
                .setPositiveButton("Esborra", (dl, w) -> {
                    int noEnv = 0;
                    for (int i = 0; i < ss.size(); i++) if (marc[i] && !db.enviada(ss.get(i).id, env)) noEnv++;
                    Runnable fes = () -> {
                        for (int i = 0; i < ss.size(); i++) {
                            if (!marc[i]) continue;
                            if (RecordingService.gravant && ss.get(i).id == RecordingService.sessio) continue;
                            db.esborraSessio(ss.get(i).id);
                        }
                        refresca();
                    };
                    if (noEnv > 0) {
                        new AlertDialog.Builder(getContext()).setTitle("Atenció")
                                .setMessage(noEnv + " de les rutes triades encara no s'han enviat al PC i es perdran. Les esborro igualment?")
                                .setPositiveButton("Esborra", (a, b) -> fes.run()).setNegativeButton("No", null).show();
                    } else fes.run();
                })
                .setNeutralButton("Totes les ja enviades", (dl, w) -> {
                    for (Db.Sessio x : ss) {
                        if (RecordingService.gravant && x.id == RecordingService.sessio) continue;
                        if (db.enviada(x.id, env)) db.esborraSessio(x.id);
                    }
                    refresca();
                })
                .setNegativeButton("Cancel·la", null).show();
    }

    private void mesOpcions(Db.Torre t) {
        List<String> nodes = db.nodesNomes(t.id);
        List<String> op = new ArrayList<>();
        op.add(t.fora() ? "Marca-la com a activa" : "Marca-la com a apagada");
        for (String n : nodes) op.add("Treu " + n + " (no és d'aquesta torre)");
        for (String n : nodes) op.add("Confirma " + n);
        boolean propia = t.id > 1972;
        if (propia) op.add("Esborra aquesta torre");
        new AlertDialog.Builder(getContext()).setTitle(t.titol())
                .setItems(op.toArray(new String[0]), (d, i) -> {
                    if (i == 0) db.posaEstatTorre(t.id, t.fora() ? null : "apagada");
                    else if (i <= nodes.size()) db.rebutja(nodes.get(i - 1), t.id);
                    else if (i <= 2 * nodes.size()) db.enllaca(nodes.get(i - 1 - nodes.size()), t.id, "confirmada");
                    else {
                        new AlertDialog.Builder(getContext()).setTitle("Esborra la torre")
                                .setMessage("S'esborrarà \"" + t.titol() + "\" i els seus enllaços. En sincronitzar, també s'esborrarà al PC.")
                                .setPositiveButton("Esborra", (a, b) -> { db.esborraTorre(t.id); refresca(); })
                                .setNegativeButton("Cancel·la", null).show();
                    }
                    refresca();
                })
                .setNegativeButton("Tanca", null).show();
    }

    // ---------- capa del recorregut ----------
    private class CapaRecorregut extends Overlay {
        final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG), linia = new Paint(Paint.ANTI_ALIAS_FLAG), blanc = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Point p = new Point(), q = new Point();
        CapaRecorregut() {
            linia.setStyle(Paint.Style.STROKE);
            linia.setStrokeWidth(3 * d);
            linia.setColor(0xFF0A6B5A);
            linia.setPathEffect(new DashPathEffect(new float[]{10 * d, 8 * d}, 0));
            blanc.setColor(Color.WHITE);
        }

        @Override public void draw(Canvas c, MapView mv, boolean shadow) {
            if (shadow) return;
            Projection pr = mv.getProjection();
            float r = 4.5f * d;
            for (int i = punts.size() - 1; i >= 0; i--) {
                Db.Punt x = punts.get(i);
                pr.toPixels(new GeoPoint(x.lat, x.lon), p);
                if (p.x < -20 || p.y < -20 || p.x > c.getWidth() + 20 || p.y > c.getHeight() + 20) continue;
                pt.setColor(colorPerTecnologia ? Xarxa.color(x.xarxa == null ? "" : x.xarxa) : colorNode(x.node));
                c.drawCircle(p.x, p.y, r + d, blanc);
                c.drawCircle(p.x, p.y, r, pt);
            }
            if (seleccionat != null && seleccionat.torre > 0) {
                Db.Torre t = db.torre(seleccionat.torre);
                if (t != null) {
                    pr.toPixels(new GeoPoint(seleccionat.lat, seleccionat.lon), p);
                    pr.toPixels(new GeoPoint(t.lat, t.lon), q);
                    c.drawLine(p.x, p.y, q.x, q.y, linia);
                }
            }
        }

        @Override public boolean onSingleTapConfirmed(MotionEvent e, MapView mv) {
            Projection pr = mv.getProjection();
            Db.Punt millor = null;
            float best = 16 * d * 16 * d;
            for (Db.Punt x : punts) {
                pr.toPixels(new GeoPoint(x.lat, x.lon), p);
                float dx = p.x - e.getX(), dy = p.y - e.getY(), dd = dx * dx + dy * dy;
                if (dd < best) { best = dd; millor = x; }
            }
            if (millor == null) { if (seleccionat != null) { seleccionat = null; mv.invalidate(); } return false; }
            seleccionat = millor;
            mv.invalidate();
            mostraPunt(millor);
            return true;
        }
    }

    private void mostraPunt(Db.Punt x) {
        String hora = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT).format(new Date(x.temps));
        StringBuilder sb = new StringBuilder();
        sb.append(hora).append("\n").append(x.xarxa == null ? x.tec : x.xarxa).append(" ").append(x.banda == null ? "" : x.banda)
                .append("\nLloc: ").append(x.node == null ? "–" : x.node)
                .append("\nCell ID: ").append(x.cellId)
                .append("\nPCI: ").append(x.pci >= 0 ? String.valueOf(x.pci) : "–")
                .append("\nSenyal: ").append(x.rsrp).append(" dBm")
                .append("\nTA: ").append(x.ta >= 0 ? String.valueOf(x.ta) : "–");
        if (x.lloc != null && !x.lloc.isEmpty()) sb.append("\n\n").append(x.lloc);
        if (x.torre > 0) {
            Db.Torre t = db.torre(x.torre);
            if (t != null) {
                float[] dd = new float[1];
                android.location.Location.distanceBetween(x.lat, x.lon, t.lat, t.lon, dd);
                sb.append("\nTorre: ").append(t.titol()).append(String.format(Locale.ROOT, " (a %.2f km)", dd[0] / 1000f).replace('.', ','));
                sb.append("\n(línia discontínua fins a la torre al mapa)");
            }
        }
        new AlertDialog.Builder(getContext()).setTitle("Punt del recorregut").setMessage(sb.toString())
                .setPositiveButton("D'acord", null).show();
    }
}
