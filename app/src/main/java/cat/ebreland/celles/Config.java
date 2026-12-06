package cat.ebreland.celles;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** Opcions de l'app (pestanya Opcions). */
public final class Config {
    private Config() {}

    private static SharedPreferences sp(Context c) { return c.getApplicationContext().getSharedPreferences("config", Context.MODE_PRIVATE); }

    public static int segMoviment(Context c) { return sp(c).getInt("seg_mov", 5); }
    public static int metresMoviment(Context c) { return sp(c).getInt("m_mov", 20); }
    public static int segAturat(Context c) { return sp(c).getInt("seg_aturat", 30); }
    public static boolean desaVeines(Context c) { return sp(c).getBoolean("veines", true); }
    public static boolean gravaEnObrir(Context c) { return sp(c).getBoolean("grava_obrir", false); }
    public static boolean vibraCanvi(Context c) { return sp(c).getBoolean("vibra", false); }
    public static boolean soCellaNova(Context c) { return sp(c).getBoolean("so_nova", false); }
    public static float midaIcones(Context c) { return sp(c).getFloat("mida", 1.3f); }
    public static boolean nomesMovistar(Context c) { return sp(c).getBoolean("nomes_mov", false); }
    public static boolean colorTecnologia(Context c) { return sp(c).getBoolean("color_tec", false); }
    public static boolean pantallaEncesa(Context c) { return sp(c).getBoolean("pantalla", true); }
    public static String adrecaPc(Context c) { return sp(c).getString("pc", ""); }
    public static long darrerIdEnviat(Context c) { return sp(c).getLong("darrer_enviat", 0); }

    public static Set<String> rutesVisibles(Context c) { return new HashSet<>(sp(c).getStringSet("rutes", new HashSet<>())); }
    public static void posaRutesVisibles(Context c, Set<String> s) { sp(c).edit().putStringSet("rutes", new HashSet<>(s)).apply(); }

    public static void posa(Context c, String k, Object v) {
        SharedPreferences.Editor e = sp(c).edit();
        if (v instanceof Integer) e.putInt(k, (Integer) v);
        else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
        else if (v instanceof Float) e.putFloat(k, (Float) v);
        else if (v instanceof Long) e.putLong(k, (Long) v);
        else e.putString(k, String.valueOf(v));
        e.apply();
    }
}
