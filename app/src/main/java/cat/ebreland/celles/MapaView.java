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
    private Db.Punt seleccionat;
    private boolean nomesMovistar = true;
    private boolean colorPerTecnologia = false;
    private final float d;

    public MapaView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        db = Db.get(c);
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
        Button bOp = boto("Torres: Movistar");
        bOp.setOnClickListener(v -> { nomesMovistar = !nomesMovistar; bOp.setText(nomesMovistar ? "Torres: Movistar" : "Torres: totes"); map.invalidate(); });
        botons.addView(bOp);
        Button bCol = boto("Color: per lloc");
        bCol.setOnClickListener(v -> { colorPerTecnologia = !colorPerTecnologia; bCol.setText(colorPerTecnologia ? "Color: tecnologia" : "Color: per lloc"); map.invalidate(); });
        botons.addView(bCol);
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
        punts = db.punts(0, 20000);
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
            float r = (z >= 14 ? 9 : z >= 11 ? 6 : 3) * d;
            for (Db.Torre t : torres) {
                boolean mov = t.te("Movistar");
                if (nomesMovistar && !mov) continue;
                pr.toPixels(new GeoPoint(t.lat, t.lon), p);
                if (p.x < -50 || p.y < -50 || p.x > c.getWidth() + 50 || p.y > c.getHeight() + 50) continue;
                ple.setColor("apagada".equals(t.estat) ? 0xFFD64545 : mov ? 0xFF13243D : 0xFF9AA6B8);
                vora.setColor(mov ? 0xFF73E2B9 : Color.WHITE);
                c.drawCircle(p.x, p.y, r, ple);
                c.drawCircle(p.x, p.y, r, vora);
                if (z >= 15) c.drawText(t.titol(), p.x + r + 4 * d, p.y + 4 * d, text);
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
        List<String> nodes = db.nodesDeTorre(t.id);
        sb.append("\n\nLlocs (eNB/gNB) enllaçats: ").append(nodes.isEmpty() ? "cap encara" : String.join(", ", nodes));
        int lect = db.compta("SELECT COUNT(*) FROM lectures WHERE registrada=1 AND torre=?", String.valueOf(t.id));
        sb.append("\nLectures amb aquesta torre: ").append(lect);
        new AlertDialog.Builder(getContext())
                .setTitle(t.nom != null && !t.nom.isEmpty() ? t.nom : "Torre")
                .setMessage(sb.toString())
                .setPositiveButton("D'acord", null)
                .setNeutralButton("Posa-li nom", (dl, w) -> MainActivity.demanaNom(getContext(), t, this::refresca))
                .setNegativeButton("Més…", (dl, w) -> mesOpcions(t))
                .show();
    }

    private void mesOpcions(Db.Torre t) {
        List<String> nodes = db.nodesNomes(t.id);
        List<String> op = new ArrayList<>();
        op.add("apagada".equals(t.estat) ? "Marca-la com a activa" : "Marca-la com a apagada");
        for (String n : nodes) op.add("Treu " + n + " (no és d'aquesta torre)");
        for (String n : nodes) op.add("Confirma " + n);
        new AlertDialog.Builder(getContext()).setTitle(t.titol())
                .setItems(op.toArray(new String[0]), (d, i) -> {
                    if (i == 0) db.posaEstatTorre(t.id, "apagada".equals(t.estat) ? null : "apagada");
                    else if (i <= nodes.size()) db.rebutja(nodes.get(i - 1), t.id);
                    else db.enllaca(nodes.get(i - 1 - nodes.size()), t.id, "confirmada");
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
