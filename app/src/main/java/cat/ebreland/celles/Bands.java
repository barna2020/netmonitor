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
        // El canal mana: la llista de bandes que dona el mòbil de vegades és d'una altra cel·la
        for (int[] b : LTE) if (earfcn >= b[2] && earfcn <= b[3]) return b[0];
        if (bands != null && bands.length > 0) return bands[0];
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

    // banda NR, NR-ARFCN mínim, màxim
    private static final int[][] NR = {
            {78, 620000, 653333}, {28, 151600, 160600}, {1, 422000, 434000}, {3, 361000, 376000},
            {7, 524000, 538000}, {20, 158200, 164200}, {258, 2016667, 2070832}
    };

    /** Banda 5G a partir del canal (NR-ARFCN); si no es pot, la que diu el mòbil. */
    public static String nr(int arfcn, int[] bands) {
        for (int[] b : NR) if (arfcn >= b[1] && arfcn <= b[2]) {
            // n28 i n20 se solapen: a Espanya el 156510 és n28
            return nr(new int[]{b[0] == 20 && arfcn < 160600 ? 28 : b[0]});
        }
        return nr(bands);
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

    /** Banda 3G pel canal (UARFCN). */
    public static String umts(int uarfcn) {
        if (uarfcn >= 2937 && uarfcn <= 3088) return "900 (B8)";
        if (uarfcn >= 10562 && uarfcn <= 10838) return "2100 (B1)";
        return "3G";
    }

    /** Banda 2G pel canal (ARFCN). */
    public static String gsm(int arfcn) {
        if ((arfcn >= 1 && arfcn <= 124) || (arfcn >= 975 && arfcn <= 1023)) return "900";
        if (arfcn >= 512 && arfcn <= 885) return "1800";
        return "2G";
    }
}
