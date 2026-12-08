package cat.ebreland.celles;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import rikka.shizuku.Shizuku;

/**
 * Canvi de tecnologia (5G / 4G / 3G / 2G).
 * Amb Shizuku actiu es fa directament (ordre "cmd phone" amb permisos de depuració).
 * Sense Shizuku, s'obre el menú *#*#4636#*#* o la pantalla de xarxa mòbil perquè ho triï l'usuari.
 */
public final class CanviXarxa {
    private CanviXarxa() {}

    // Bits de TelephonyManager.NETWORK_TYPE_BITMASK_* (bit = tipus de xarxa - 1)
    public static final long GSM = (1L << 0) | (1L << 1) | (1L << 15);                              // GPRS, EDGE, GSM
    public static final long WCDMA = (1L << 2) | (1L << 7) | (1L << 8) | (1L << 9) | (1L << 14);     // UMTS, HSDPA, HSUPA, HSPA, HSPA+
    public static final long LTE = (1L << 12) | (1L << 18);                                          // LTE, LTE CA
    public static final long NR = 1L << 19;
    public static final long TOTES = GSM | WCDMA | LTE | NR;

    public static final int CODI_PERMIS = 4636;

    /** Shizuku està engegat al mòbil. */
    public static boolean engegat() {
        try { return Shizuku.pingBinder(); } catch (Throwable t) { return false; }
    }

    /** Shizuku engegat i l'app té permís per fer-lo servir. */
    public static boolean actiu() {
        try {
            return Shizuku.pingBinder() && !Shizuku.isPreV11()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) { return false; }
    }

    public static void demanaPermis() {
        try { Shizuku.requestPermission(CODI_PERMIS); } catch (Throwable ignored) {}
    }

    /** Executa una ordre amb els permisos de Shizuku i retorna el que escriu. */
    private static String executa(String ordre) throws Exception {
        Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
        m.setAccessible(true);
        Process p = (Process) m.invoke(null, new String[]{"sh", "-c", ordre}, null, null);
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
        }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
        }
        p.waitFor();
        return sb.toString().trim();
    }

    private static String binari(long mask) {
        StringBuilder s = new StringBuilder(Long.toBinaryString(mask));
        while (s.length() < 20) s.insert(0, '0');
        return s.toString();
    }

    /** Tipus de xarxa permesos ara mateix (o -1 si no es pot llegir). */
    public static long llegeix() {
        try {
            String r = executa("cmd phone get-allowed-network-types-for-users -s 0");
            Matcher m = Pattern.compile("[01]{10,}").matcher(r);
            String darrer = null;
            while (m.find()) darrer = m.group();
            if (darrer != null) return Long.parseLong(darrer, 2);
        } catch (Throwable ignored) {}
        return -1;
    }

    /** Posa els tipus de xarxa permesos. Retorna null si ha anat bé, o el missatge d'error. */
    public static String posa(long mask) {
        try {
            String r = executa("cmd phone set-allowed-network-types-for-users -s 0 " + binari(mask));
            String low = r.toLowerCase();
            if (low.contains("exception") || low.contains("error") || low.contains("unknown") || low.contains("denial"))
                return r.length() > 200 ? r.substring(0, 200) : r;
            return null;
        } catch (Throwable t) {
            return t.getClass().getSimpleName() + (t.getMessage() != null ? ": " + t.getMessage() : "");
        }
    }

    /** Prova de diagnòstic: fa el canvi i retorna tot el que respon el mòbil. */
    public static String diagnostic(long mask) {
        StringBuilder sb = new StringBuilder();
        String[][] ordres = {
                {"Qui sóc", "id"},
                {"Abans", "cmd phone get-allowed-network-types-for-users -s 0"},
                {"Canvi", "cmd phone set-allowed-network-types-for-users -s 0 " + binari(mask)},
                {"Després", "cmd phone get-allowed-network-types-for-users -s 0"},
                {"Mode preferit (sistema)", "settings get global preferred_network_mode; settings get global preferred_network_mode1"},
        };
        for (String[] o : ordres) {
            sb.append("■ ").append(o[0]).append(":\n$ ").append(o[1]).append('\n');
            try {
                String r = executa(o[1]);
                sb.append(r.isEmpty() ? "(sense resposta)" : r.length() > 600 ? r.substring(0, 600) + "…" : r);
            } catch (Throwable t) {
                sb.append("ERROR ").append(t.getClass().getSimpleName()).append(t.getMessage() != null ? ": " + t.getMessage() : "");
                if (t.getCause() != null) sb.append(" / ").append(t.getCause());
            }
            sb.append("\n\n");
        }
        sb.append("Màscara enviada: ").append(binari(mask));
        return sb.toString();
    }

    /** Sense Shizuku: obre el menú de proves *#*#4636#*#*, o si no es pot, la pantalla de xarxa mòbil. Retorna què ha obert. */
    public static String obreMenu(Context c) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setComponent(new ComponentName("com.android.phone", "com.android.phone.settings.RadioInfo"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return "menu";
        } catch (Throwable ignored) {}
        try {
            Intent i = new Intent(Settings.ACTION_DATA_ROAMING_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return "xarxa";
        } catch (Throwable ignored) {}
        try {
            Intent i = new Intent(Settings.ACTION_WIRELESS_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return "xarxa";
        } catch (Throwable ignored) {}
        return "";
    }
}
