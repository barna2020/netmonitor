package cat.ebreland.celles;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyDisplayInfo;
import android.telephony.TelephonyManager;

/** Tipus de xarxa (4G, 4G+, 5G NSA, 5G+ SA...) tal com el mostra el mòbil. */
public final class Xarxa {
    private Xarxa() {}

    public static volatile int tipus = TelephonyManager.NETWORK_TYPE_UNKNOWN;
    public static volatile int override = TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE;
    /** Amplada de cada portadora connectada, en kHz (la primera és la principal). */
    public static volatile int[] amplades = new int[0];
    private static boolean registrat;

    private static class Cb extends TelephonyCallback implements TelephonyCallback.DisplayInfoListener,
            TelephonyCallback.ServiceStateListener {
        @Override public void onDisplayInfoChanged(TelephonyDisplayInfo d) {
            tipus = d.getNetworkType();
            override = d.getOverrideNetworkType();
        }
        @Override public void onServiceStateChanged(android.telephony.ServiceState ss) {
            try { int[] a = ss.getCellBandwidths(); amplades = a == null ? new int[0] : a; } catch (Exception ignored) {}
        }
    }

    public static synchronized void inicia(Context c) {
        if (registrat) return;
        if (c.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return;
        try {
            TelephonyManager tm = c.getApplicationContext().getSystemService(TelephonyManager.class);
            tm.registerTelephonyCallback(c.getApplicationContext().getMainExecutor(), new Cb());
            registrat = true;
        } catch (Exception ignored) {}
    }

    /** Etiqueta curta: 2G, 3G, 4G, 4G+, 5G NSA, 5G+ SA. */
    public static String etiqueta(CellObs serv) {
        if (serv != null && serv.tec.equals("NR") && serv.registrada) return "5G+ SA";
        int t = tipus;
        // Si la cel·la connectada és 4G, mai és SA (el tipus pot venir endarrerit)
        if (serv == null && t == TelephonyManager.NETWORK_TYPE_NR) return "5G+ SA";
        if (override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED) return "5G NSA+";
        if (override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA) return "5G NSA";
        if (override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA
                || override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO) return "4G+";
        if (serv != null) {
            switch (serv.tec) {
                case "LTE": return "4G";
                case "WCDMA": return "3G";
                case "GSM": return "2G";
                case "NR": return "5G";
            }
        }
        switch (t) {
            case TelephonyManager.NETWORK_TYPE_LTE: return "4G";
            case TelephonyManager.NETWORK_TYPE_UMTS: case TelephonyManager.NETWORK_TYPE_HSDPA:
            case TelephonyManager.NETWORK_TYPE_HSUPA: case TelephonyManager.NETWORK_TYPE_HSPA:
            case TelephonyManager.NETWORK_TYPE_HSPAP: return "3G";
            case TelephonyManager.NETWORK_TYPE_GSM: case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_GPRS: return "2G";
        }
        return "—";
    }

    /** Amplada del canal connectat, p. ex. "20 MHz" o "20 + 100 MHz" (agregació o 5G NSA). Buit si no se sap. */
    public static String ampladaTxt(CellObs s) {
        if (s == null) return "";
        int[] a = amplades;
        if (s.registrada && a.length > 0) {
            StringBuilder b = new StringBuilder();
            for (int k : a) {
                if (k <= 0) continue;
                if (b.length() > 0) b.append(" + ");
                b.append(mhz(k));
            }
            if (b.length() > 0) return b + " MHz";
        }
        return s.amplada == CellObs.NA ? "" : s.amplada + " MHz";
    }

    private static String mhz(int khz) {
        return khz % 1000 == 0 ? String.valueOf(khz / 1000) : String.valueOf(khz / 1000.0);
    }

    public static int color(String et) {
        if (et.startsWith("5G+")) return 0xFF7B3FE4;
        if (et.startsWith("5G")) return 0xFF2F80ED;
        if (et.startsWith("4G+")) return 0xFF0A6B5A;
        if (et.startsWith("4G")) return 0xFF2BB58A;
        if (et.startsWith("3G")) return 0xFFE0A100;
        if (et.startsWith("2G")) return 0xFFD64545;
        return 0xFF55657C;
    }
}
