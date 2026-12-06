package cat.ebreland.celles;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Icones dibuixades (sense imatges): torre amb operadors, fletxa de direcció i icones de les opcions. */
public final class Icones {
    private Icones() {}

    static final int MOVISTAR = 0xFF0B6FB8, VODAFONE = 0xFFE60000, ORANGE = 0xFFFF7900, DIGI = 0xFF00A3BF, GRIS = 0xFFB4B2A9;

    static int[] colorsOperadors(String ops) {
        java.util.List<Integer> l = new java.util.ArrayList<>();
        String o = ops == null ? "" : ops.toLowerCase();
        if (o.contains("movistar")) l.add(MOVISTAR);
        if (o.contains("vodafone")) l.add(VODAFONE);
        if (o.contains("orange")) l.add(ORANGE);
        if (o.contains("digi")) l.add(DIGI);
        int[] r = new int[l.size()];
        for (int i = 0; i < r.length; i++) r[i] = l.get(i);
        return r;
    }

    /** Pastís amb el color de cada operador i un anell amb l'estat de l'enllaç. */
    static class Torre extends View {
        int[] colors = {MOVISTAR};
        int anell = 0;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Torre(Context c) { super(c); }
        void posa(int[] colors, int anell) { this.colors = colors; this.anell = anell; invalidate(); }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), cx = w / 2f, cy = getHeight() / 2f, r = Math.min(w, getHeight()) / 2f;
            float rp = r * 0.70f;
            if (anell != 0) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.14f); p.setColor(anell);
                cv.drawCircle(cx, cy, r * 0.90f, p);
            }
            p.setStyle(Paint.Style.FILL);
            RectF o = new RectF(cx - rp, cy - rp, cx + rp, cy + rp);
            if (colors.length == 0) { p.setColor(GRIS); cv.drawCircle(cx, cy, rp, p); return; }
            float pas = 360f / colors.length;
            for (int i = 0; i < colors.length; i++) { p.setColor(colors[i]); cv.drawArc(o, -90 + i * pas, pas, true, p); }
        }
    }

    /** Fletxa que apunta cap a un rumb (graus des del nord). */
    static class Fletxa extends View {
        float rumb;
        int color = 0xFFE8EDF2;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Fletxa(Context c) { super(c); }
        void posa(float r) { rumb = r; invalidate(); }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            cv.save();
            cv.rotate(rumb, w / 2f, h / 2f);
            p.setColor(color); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(w * 0.12f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            Path a = new Path();
            a.moveTo(w / 2f, h * 0.85f); a.lineTo(w / 2f, h * 0.15f);
            a.moveTo(w * 0.22f, h * 0.42f); a.lineTo(w / 2f, h * 0.15f); a.lineTo(w * 0.78f, h * 0.42f);
            cv.drawPath(a, p);
            cv.restore();
        }
    }

    static final int GRAVACIO = 0, AVISOS = 1, MAPA = 2, PC = 3, DADES = 4;

    /** Icona de línia per a cada bloc de les opcions. */
    static class Seccio extends View {
        final int tipus;
        int color = 0xFF2DD4BF;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Seccio(Context c, int tipus) { super(c); this.tipus = tipus; }
        @Override protected void onDraw(Canvas cv) {
            float s = Math.min(getWidth(), getHeight()) / 24f;
            cv.save(); cv.translate((getWidth() - 24 * s) / 2f, (getHeight() - 24 * s) / 2f); cv.scale(s, s);
            p.setColor(color); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            Path a = new Path();
            switch (tipus) {
                case GRAVACIO: cv.drawCircle(12, 12, 8, p); p.setStyle(Paint.Style.FILL); cv.drawCircle(12, 12, 3.2f, p); break;
                case AVISOS:
                    a.moveTo(6, 16); a.lineTo(6, 11); a.cubicTo(6, 4, 18, 4, 18, 11); a.lineTo(18, 16); a.lineTo(20, 18); a.lineTo(4, 18); a.close();
                    a.moveTo(10, 21); a.lineTo(14, 21); cv.drawPath(a, p); break;
                case MAPA:
                    a.moveTo(9, 4); a.lineTo(3, 6); a.lineTo(3, 20); a.lineTo(9, 18); a.lineTo(15, 20); a.lineTo(21, 18); a.lineTo(21, 4); a.lineTo(15, 6); a.close();
                    a.moveTo(9, 4); a.lineTo(9, 18); a.moveTo(15, 6); a.lineTo(15, 20); cv.drawPath(a, p); break;
                case PC:
                    a.moveTo(7, 4); a.lineTo(7, 18); a.moveTo(3, 14); a.lineTo(7, 18); a.lineTo(11, 14);
                    a.moveTo(17, 20); a.lineTo(17, 6); a.moveTo(13, 10); a.lineTo(17, 6); a.lineTo(21, 10); cv.drawPath(a, p); break;
                default:
                    cv.drawOval(new RectF(4, 3, 20, 8), p);
                    a.moveTo(4, 5.5f); a.lineTo(4, 18.5f); a.cubicTo(4, 22, 20, 22, 20, 18.5f); a.lineTo(20, 5.5f);
                    a.moveTo(4, 12); a.cubicTo(4, 15.5f, 20, 15.5f, 20, 12); cv.drawPath(a, p);
            }
            cv.restore();
        }
    }
}
