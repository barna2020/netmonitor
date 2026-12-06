package cat.ebreland.celles;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Exporta les taules a CSV (obribles amb Excel) a Baixades/EbreLandCelles. */
public final class Exporter {
    private Exporter() {}

    public static String exporta(Context c) throws Exception {
        String marca = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.ROOT).format(new Date());
        int n1 = escriu(c, "lectures_" + marca + ".csv",
                "SELECT l.sessio, datetime(l.temps/1000,'unixepoch','localtime') AS data_hora, l.lat, l.lon, l.precisio, "
                        + "l.altitud, l.velocitat, CASE l.registrada WHEN 1 THEN 'connectada' ELSE 'veïna' END AS tipus, "
                        + "l.xarxa, l.tec, l.mcc, l.mnc, l.cell_id, l.enb, l.sector, l.pci, l.tac, l.arfcn, l.banda, "
                        + "l.rsrp, l.rsrq, l.sinr, l.ta, l.dbm, l.lloc, l.node AS lloc_id, l.torre, l.torre_estat, "
                        + "t.municipi AS torre_municipi, t.adreca AS torre_adreca, t.lat AS torre_lat, t.lon AS torre_lon "
                        + "FROM lectures l LEFT JOIN torres t ON t.id=l.torre ORDER BY l.id");
        int n2 = escriu(c, "celles_" + marca + ".csv",
                "SELECT id, id/256 AS enb, id%256 AS cella, tecnologia, lloc, provincia, amplada, notes, origen, cops, "
                        + "datetime(primer_vist/1000,'unixepoch','localtime') AS primer_vist, "
                        + "datetime(darrer_vist/1000,'unixepoch','localtime') AS darrer_vist, "
                        + "millor_senyal, lat AS lat_millor_senyal, lon AS lon_millor_senyal, pci, tac, arfcn, banda "
                        + "FROM celles ORDER BY id");
        int n3 = escriu(c, "torres_enllacades_" + marca + ".csv",
                "SELECT e.node AS lloc_id, e.estat, t.id AS torre, t.nom, t.municipi, t.adreca, t.lat, t.lon, t.operadors, "
                        + "datetime(e.temps/1000,'unixepoch','localtime') AS data FROM enllacos e LEFT JOIN torres t ON t.id=e.torre ORDER BY e.node");
        return n1 + " lectures, " + n3 + " enllaços de torre i " + n2 + " cel·les exportades a Baixades/EbreLandCelles";
    }

    private static int escriu(Context c, String nom, String sql) throws Exception {
        ContentResolver cr = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, nom);
        v.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/EbreLandCelles");
        Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("No s'ha pogut crear " + nom);
        int files = 0;
        try (OutputStream os = cr.openOutputStream(uri);
             Writer w = new OutputStreamWriter(os, StandardCharsets.UTF_8);
             Cursor cur = Db.get(c).getReadableDatabase().rawQuery(sql, null)) {
            w.write('﻿'); // perquè Excel llegeixi bé els accents
            int n = cur.getColumnCount();
            for (int i = 0; i < n; i++) { if (i > 0) w.write(';'); w.write(cur.getColumnName(i)); }
            w.write("\r\n");
            while (cur.moveToNext()) {
                for (int i = 0; i < n; i++) {
                    if (i > 0) w.write(';');
                    if (cur.isNull(i)) continue;
                    if (cur.getType(i) == Cursor.FIELD_TYPE_FLOAT) {
                        w.write(String.valueOf(cur.getDouble(i)).replace('.', ','));
                    } else {
                        w.write(cur.getString(i).replace(';', ',').replace('\n', ' '));
                    }
                }
                w.write("\r\n");
                files++;
            }
        }
        return files;
    }
}
