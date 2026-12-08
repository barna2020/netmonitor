package cat.ebreland.celles;

import android.os.Build;
import android.telephony.CellIdentityGsm;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellIdentityWcdma;
import android.telephony.CellInfo;
import android.telephony.CellInfoGsm;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellInfoWcdma;
import android.telephony.CellSignalStrengthGsm;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.CellSignalStrengthWcdma;

import java.util.ArrayList;
import java.util.List;

/** Una cel·la observada (la connectada o una veïna), amb els valors ja llegits. */
public class CellObs {
    public static final int NA = Integer.MAX_VALUE;

    public boolean registrada;
    public String tec = "";      // LTE, NR, WCDMA, GSM
    public String mcc = "", mnc = "";
    public long id = -1;         // ECI, NCI o CID
    public int enb = NA, sector = NA;
    public int pci = NA, tac = NA, arfcn = NA;
    public String banda = "";
    public int rsrp = NA, rsrq = NA, sinr = NA, ta = NA, dbm = NA;
    /** Amplada del canal en MHz (NA si el mòbil no la dona). */
    public int amplada = NA;
    /** Número de lloc: eNB en 4G, gNB en 5G SA (NCI / 16384). */
    public long lloc = -1;
    /** Identificador del lloc per a la base de dades: "E:430006" o "G:430073". */
    public String node() {
        if (lloc <= 0) return "";
        return (tec.equals("NR") ? "G:" : tec.equals("LTE") ? "E:" : tec.equals("WCDMA") ? "U:" : tec.equals("GSM") ? "M:" : tec.substring(0, 1) + ":") + lloc;
    }
    public String provincia() {
        String s = String.valueOf(lloc);
        if (lloc <= 0 || s.length() < 5) return "";
        switch (s.substring(0, 2)) {
            case "43": return "Tarragona";
            case "12": return "Castelló";
            case "44": return "Terol";
            case "25": return "Lleida";
            case "50": return "Saragossa";
            case "46": return "València";
            case "08": return "Barcelona";
            default: return "";
        }
    }

    public boolean teId() { return id > 0 && id != NA && id != Long.MAX_VALUE; }

    /** Distància aproximada a partir del Timing Advance, en metres (o -1). */
    public int distanciaTa() {
        if (ta == NA || ta < 0) return -1;
        if (tec.equals("LTE")) return Math.round(ta * 78.12f);
        if (tec.equals("GSM")) return Math.round(ta * 553.5f);
        if (tec.equals("NR")) return Math.round(ta * 149.9f); // ta en microsegons: c·t/2
        return -1;
    }

    /** Senyal principal per comparar (RSRP en 4G/5G, dBm en 2G/3G). */
    public int senyal() {
        if (rsrp != NA) return rsrp;
        return dbm;
    }

    private static int net(int v) { return (v == NA || v < -140 || v > -30) ? NA : v; }

    /** Regla de Movistar per al 5G SA: cel·la = codi de banda × 1000 + sector. */
    public String nrSector() {
        if (!tec.equals("NR") || sector == NA) return "";
        String b;
        switch (sector / 1000) {
            case 0: b = "n78"; break;
            case 1: b = "n28"; break;
            case 2: b = "n1"; break;
            default: return "";
        }
        return "Sector " + (sector % 1000) + " · " + b;
    }

    public static List<CellObs> llegeix(List<CellInfo> infos) {
        List<CellObs> out = new ArrayList<>();
        if (infos == null) return out;
        for (CellInfo ci : infos) {
            CellObs o = converteix(ci);
            if (o != null) { o.rsrp = net(o.rsrp); o.dbm = net(o.dbm); out.add(o); }
        }
        // la registrada primer
        out.sort((a, b) -> Boolean.compare(b.registrada, a.registrada));
        if (!out.isEmpty() && out.get(0).registrada) {
            CellObs s = out.get(0);
            netejaEnganxats(s);
            // Si la cel·la no diu l'amplada, la de la portadora principal de l'estat del servei
            int[] a = Xarxa.amplades;
            if (s.amplada == NA && a.length > 0 && a[0] > 0) s.amplada = Math.round(a[0] / 1000f);
        }
        return out;
    }

    // Valors que el mòbil de vegades deixa "enganxats" de la cel·la anterior
    private static long taId = -2, pciId = -2;
    private static int taVell = NA, pciVell = NA;

    private static synchronized void netejaEnganxats(CellObs s) {
        int ta = s.ta, pci = s.pci;
        // Mateix TA que la cel·la anterior just després de canviar de cel·la: no és fiable
        if (ta != NA && ta == taVell && s.id != taId) s.ta = NA;
        taVell = ta; taId = s.id;
        // En 5G, mateix PCI que la cel·la anterior amb un NCI diferent: tampoc
        if (s.tec.equals("NR") && pci != NA && pci == pciVell && s.id != pciId) s.pci = NA;
        pciVell = pci; pciId = s.id;
    }

    private static CellObs converteix(CellInfo ci) {
        CellObs o = new CellObs();
        o.registrada = ci.isRegistered();
        if (ci instanceof CellInfoLte) {
            CellIdentityLte id = ((CellInfoLte) ci).getCellIdentity();
            CellSignalStrengthLte s = ((CellInfoLte) ci).getCellSignalStrength();
            o.tec = "LTE";
            o.mcc = nn(id.getMccString()); o.mnc = nn(id.getMncString());
            int eci = id.getCi();
            if (eci != NA && eci > 0) { o.id = eci; o.enb = eci >> 8; o.sector = eci & 0xFF; o.lloc = o.enb; }
            o.pci = id.getPci(); o.tac = id.getTac(); o.arfcn = id.getEarfcn();
            int bw = id.getBandwidth();
            if (bw != NA && bw > 0) o.amplada = Math.round(bw / 1000f);
            o.banda = Bands.lte(o.arfcn, Build.VERSION.SDK_INT >= 30 ? id.getBands() : null);
            o.rsrp = s.getRsrp(); o.rsrq = s.getRsrq(); o.sinr = s.getRssnr();
            o.ta = s.getTimingAdvance(); o.dbm = s.getDbm();
        } else if (ci instanceof CellInfoNr) {
            CellIdentityNr id = (CellIdentityNr) ((CellInfoNr) ci).getCellIdentity();
            CellSignalStrengthNr s = (CellSignalStrengthNr) ((CellInfoNr) ci).getCellSignalStrength();
            o.tec = "NR";
            o.mcc = nn(id.getMccString()); o.mnc = nn(id.getMncString());
            long nci = id.getNci();
            if (nci != Long.MAX_VALUE && nci > 0) { o.id = nci; o.lloc = nci >> 14; o.sector = (int) (nci & 16383); }
            o.pci = id.getPci(); o.tac = id.getTac(); o.arfcn = id.getNrarfcn();
            o.banda = Bands.nr(o.arfcn, Build.VERSION.SDK_INT >= 30 ? id.getBands() : null);
            o.rsrp = s.getSsRsrp(); o.rsrq = s.getSsRsrq(); o.sinr = s.getSsSinr();
            if (Build.VERSION.SDK_INT >= 34) o.ta = s.getTimingAdvanceMicros();
            o.dbm = s.getDbm();
        } else if (ci instanceof CellInfoWcdma) {
            CellIdentityWcdma id = ((CellInfoWcdma) ci).getCellIdentity();
            CellSignalStrengthWcdma s = ((CellInfoWcdma) ci).getCellSignalStrength();
            o.tec = "WCDMA";
            o.mcc = nn(id.getMccString()); o.mnc = nn(id.getMncString());
            int cid = id.getCid();
            // 3G: la cel·la és RNC×65536 + CID; el lloc és el CID sense l'última xifra (que és el sector)
            if (cid != NA && cid > 0) { o.id = cid; o.lloc = (cid & 65535) / 10; o.sector = (cid & 65535) % 10; }
            o.pci = id.getPsc(); o.tac = id.getLac(); o.arfcn = id.getUarfcn();
            o.banda = Bands.umts(o.arfcn);
            o.dbm = s.getDbm();
        } else if (ci instanceof CellInfoGsm) {
            CellIdentityGsm id = ((CellInfoGsm) ci).getCellIdentity();
            CellSignalStrengthGsm s = ((CellInfoGsm) ci).getCellSignalStrength();
            o.tec = "GSM";
            o.mcc = nn(id.getMccString()); o.mnc = nn(id.getMncString());
            int cid = id.getCid();
            // 2G: el lloc és el CID sense l'última xifra (que és el sector)
            if (cid != NA && cid > 0) { o.id = cid; o.lloc = cid / 10; o.sector = cid % 10; }
            o.pci = id.getBsic(); o.tac = id.getLac(); o.arfcn = id.getArfcn();
            o.banda = Bands.gsm(o.arfcn);
            o.dbm = s.getDbm(); o.ta = s.getTimingAdvance();
        } else {
            return null;
        }
        return o;
    }

    private static String nn(String s) { return s == null ? "" : s; }

    public static String v(int x) { return x == NA ? "–" : String.valueOf(x); }
}
