package cat.ebreland.celles;

/** Bandes i freqüències. */
public final class Bands {
    private Bands() {}

    // banda LTE, MHz, EARFCN mínim, EARFCN màxim
    private static final int[][] LTE = {
            {1, 2100, 0, 599}, {3, 1800, 1200, 1949}, {7, 2600, 2750, 3449},
            {8, 900, 3450, 3799}, {20, 800, 6150, 6449}, {28, 700, 9210, 9659},
            {32, 1500, 9920, 10359}, {38, 2600, 37750, 38249}, {40, 2300, 38650, 39649},
            {42, 3500, 41590, 43589}
    };

    public static int lteNum(int earfcn, int[] bands) {
        if (bands != null && bands.length > 0) return bands[0];
        for (int[] b : LTE) if (earfcn >= b[2] && earfcn <= b[3]) return b[0];
        return -1;
    }

    public static int mhz(int band) {
        for (int[] b : LTE) if (b[0] == band) return b[1];
        return -1;
    }

    public static String lte(int earfcn, int[] bands) {
        int n = lteNum(earfcn, bands);
        if (n < 0) return "";
        int m = mhz(n);
        return (m > 0 ? m + " " : "") + "(B" + n + ")";
    }

    public static String nr(int[] bands) {
        if (bands == null || bands.length == 0) return "";
        int n = bands[0];
        String m;
        switch (n) {
            case 78: m = "3500"; break;
            case 28: m = "700"; break;
            case 1: m = "2100"; break;
            case 3: m = "1800"; break;
            case 7: m = "2600"; break;
            case 20: m = "800"; break;
            case 258: m = "26 GHz"; break;
            default: m = "";
        }
        return (m.isEmpty() ? "" : m + " ") + "(n" + n + ")";
    }

    /** Nom de l'operador a Espanya. */
    public static String operador(String mcc, String mnc) {
        if (!"214".equals(mcc)) return mcc + "-" + mnc;
        switch (mnc) {
            case "01": return "Vodafone";
            case "03": return "Orange";
            case "04": return "Yoigo";
            case "05": case "07": return "Movistar";
            case "06": return "Vodafone (OMV)";
            case "19": return "Simyo";
            case "22": return "Digi";
            default: return "214-" + mnc;
        }
    }
}
