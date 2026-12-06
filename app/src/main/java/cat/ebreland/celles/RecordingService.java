package cat.ebreland.celles;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.telephony.CellInfo;
import android.telephony.TelephonyManager;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Grava lectures amb la pantalla apagada. */
public class RecordingService extends Service {
    public static volatile boolean gravant;
    public static volatile long sessio = -1;
    public static volatile int lectures;
    public static volatile int novesCelles;

    private static final String CANAL = "gravacio";
    private static final Executor EXEC = Executors.newSingleThreadExecutor();
    private Handler h;
    private LocationManager lm;
    private TelephonyManager tm;
    private PowerManager.WakeLock wl;
    private Location darreraPos;
    private Location posDesada;
    private long tempsDesat;
    private long idDesat = -2;
    private String llocActual = "";

    private final LocationListener ll = l -> darreraPos = l;

    private final Runnable tic = new Runnable() {
        @Override public void run() {
            demanaCelles();
            if (gravant) h.postDelayed(this, 1000);
        }
    };

    public static void inicia(Context c) {
        c.startForegroundService(new Intent(c, RecordingService.class));
    }

    public static void atura(Context c) {
        c.stopService(new Intent(c, RecordingService.class));
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @SuppressLint("MissingPermission")
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (gravant) return START_STICKY;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CANAL, "Gravació", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, notificacio("Començant…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        h = new Handler(Looper.getMainLooper());
        lm = getSystemService(LocationManager.class);
        tm = getSystemService(TelephonyManager.class);
        Xarxa.inicia(this);
        Remot.inicia(this);
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, ll, Looper.getMainLooper());
        } catch (Exception ignored) {}
        wl = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "celles:gravacio");
        wl.acquire(12 * 60 * 60 * 1000L);
        lectures = 0;
        novesCelles = 0;
        sessio = Db.get(this).novaSessio(System.currentTimeMillis());
        gravant = true;
        h.post(tic);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        gravant = false;
        if (h != null) h.removeCallbacks(tic);
        try { lm.removeUpdates(ll); } catch (Exception ignored) {}
        if (sessio > 0) Db.get(this).tancaSessio(sessio, System.currentTimeMillis());
        if (wl != null && wl.isHeld()) wl.release();
        super.onDestroy();
    }

    @SuppressLint("MissingPermission")
    private void demanaCelles() {
        try {
            tm.requestCellInfoUpdate(EXEC, new TelephonyManager.CellInfoCallback() {
                @Override public void onCellInfo(List<CellInfo> infos) {
                    h.post(() -> processa(CellObs.llegeix(infos)));
                }
                @Override public void onError(int code, Throwable t) {
                    h.post(() -> processa(CellObs.llegeix(tm.getAllCellInfo())));
                }
            });
        } catch (Exception e) {
            try { processa(CellObs.llegeix(tm.getAllCellInfo())); } catch (Exception ignored) {}
        }
    }

    private void processa(List<CellObs> celles) {
        if (!gravant) return;
        long ara = System.currentTimeMillis();
        CellObs serv = null;
        for (CellObs o : celles) if (o.registrada) { serv = o; break; }
        long idServ = serv != null && serv.teId() ? serv.id : -1;

        boolean desa;
        if (idServ != idDesat) {
            desa = true; // canvi de cel·la: es desa al moment
        } else {
            boolean enMoviment = darreraPos != null && darreraPos.hasSpeed() && darreraPos.getSpeed() > 1f;
            long dt = ara - tempsDesat;
            float dist = (darreraPos != null && posDesada != null) ? darreraPos.distanceTo(posDesada) : 0;
            desa = enMoviment ? (dt >= Config.segMoviment(this) * 1000L || dist >= Config.metresMoviment(this))
                    : dt >= Config.segAturat(this) * 1000L;
        }
        if (!desa) return;

        Db db = Db.get(this);
        String xarxa = Xarxa.etiqueta(serv);
        if (serv == null) {
            db.desaLectura(sessio, ara, darreraPos, null, "", xarxa, null);
            llocActual = "Sense servei";
        } else {
            Db.Ident id = db.identifica(serv, darreraPos);
            Remot.posaCella(this, serv, id, darreraPos);
            llocActual = (id.lloc.isEmpty() ? "Desconeguda" : id.lloc) + " · " + xarxa;
            boolean veines = Config.desaVeines(this);
            for (CellObs o : celles) {
                if (o == serv) db.desaLectura(sessio, ara, darreraPos, o, id.lloc, xarxa, id);
                else if (veines) db.desaLectura(sessio, ara, darreraPos, o, "", "", null);
                else continue;
                if (db.anotaVista(o, darreraPos, ara)) {
                    novesCelles++;
                    if (Config.soCellaNova(this)) {
                        try { new android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 80)
                                .startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 300); } catch (Exception ignored) {}
                    }
                }
            }
        }
        lectures++;
        idDesat = idServ;
        tempsDesat = ara;
        posDesada = darreraPos;
        getSystemService(NotificationManager.class).notify(1,
                notificacio(lectures + " lectures · " + llocActual));
    }

    private Notification notificacio(String text) {
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CANAL)
                .setContentTitle("Netmonitor · gravant")
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_celles)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }
}
