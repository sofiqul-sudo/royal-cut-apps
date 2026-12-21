package com.royalcut.queuepass;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;
import androidx.core.app.NotificationCompat;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import java.util.ArrayList;
import java.util.List;

public class QueueWatchService extends Service {
    static volatile QueueWatchService instance;
    private static final String CH_WATCH = "qwatch";
    private static final String CH_ALERT = "qalert";
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable stopRunnable = this::stopRing;
    private DatabaseReference ref;
    private ValueEventListener listener;
    private MediaPlayer player;
    private int ticket;
    private boolean sentNext = false;
    private boolean rang = false;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        instance = this;
        if (intent != null && "STOP_RING".equals(intent.getAction())) { stopRing(); return START_STICKY; }
        SharedPreferences p = getSharedPreferences("qw", MODE_PRIVATE);
        ticket = p.getInt("ticket", 0);
        if (ticket == 0) { stopSelf(); return START_NOT_STICKY; }
        channels();
        try {
            startForeground(1, watchNotif("Waiting in queue: token #" + ticket));
        } catch (Exception e) { stopSelf(); return START_NOT_STICKY; }
        if (listener == null) attach(p);
        return START_STICKY;
    }

    private void attach(SharedPreferences p) {
        try {
            FirebaseApp app;
            try {
                app = FirebaseApp.getInstance("qw");
            } catch (IllegalStateException e) {
                app = FirebaseApp.initializeApp(this, new FirebaseOptions.Builder()
                        .setApiKey(p.getString("apiKey", ""))
                        .setApplicationId(p.getString("appId", ""))
                        .setDatabaseUrl(p.getString("dbUrl", ""))
                        .build(), "qw");
            }
            ref = FirebaseDatabase.getInstance(app).getReference("salons/" + p.getString("salon", ""));
            listener = new ValueEventListener() {
                @Override public void onDataChange(DataSnapshot s) { handle(s); }
                @Override public void onCancelled(DatabaseError e) {}
            };
            ref.addValueEventListener(listener);
        } catch (Exception e) { stopSelf(); }
    }

    private void handle(DataSnapshot s) {
        SharedPreferences p = getSharedPreferences("qw", MODE_PRIVATE);
        if (!s.exists()) { finish("The queue was reset by the salon."); return; }
        Long ep = s.child("epoch").getValue(Long.class);
        if ((ep == null ? 0L : ep) != p.getLong("epoch", 0L)) { finish("The queue was reset by the salon."); return; }
        Long cur = s.child("currentToken").getValue(Long.class);
        long c = cur == null ? 0L : cur;
        int idx = -1, n = 0;
        for (DataSnapshot d : s.child("waitingTokens").getChildren()) {
            Long v = d.getValue(Long.class);
            if (v != null && v.longValue() == ticket) idx = n;
            n++;
        }
        if (c == ticket) {
            if (!rang) {
                rang = true;
                ring();
                alert("It's your turn!", "Token #" + ticket + ": please come to the counter.");
            }
            return;
        }
        if (idx < 0) { finish(c > ticket ? null : "Your token was skipped. Please see the staff."); return; }
        if (idx == 0 && !sentNext) {
            sentNext = true;
            alert("You're up next", "Token #" + ticket + ": please be ready.");
        }
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                .notify(1, watchNotif("Token #" + ticket + ": " + idx + " ahead of you"));
    }

    private void finish(String msg) {
        getSharedPreferences("qw", MODE_PRIVATE).edit().putInt("ticket", 0).apply();
        if (msg != null) alert("Queue update", msg);
        stopForeground(true);
        stopSelf();
    }

    private void ring() {
        stopRing();
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) < max * 0.6) {
                am.setStreamVolume(AudioManager.STREAM_ALARM, (int) (max * 0.8), 0);
            }
        } catch (Exception e) {}
        List<Uri> list = new ArrayList<>();
        int res = getResources().getIdentifier("alert_ringtone", "raw", getPackageName());
        if (res != 0) list.add(Uri.parse("android.resource://" + getPackageName() + "/" + res));
        list.add(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
        list.add(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
        list.add(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION));
        for (Uri u : list) {
            MediaPlayer mp = new MediaPlayer();
            try {
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                mp.setDataSource(this, u);
                mp.setLooping(true);
                mp.prepare();
                mp.start();
                player = mp;
                h.postDelayed(stopRunnable, 30000);
                return;
            } catch (Exception e) {
                try { mp.release(); } catch (Exception x) {}
            }
        }
        Toast.makeText(this, "Ringtone could not play", Toast.LENGTH_LONG).show();
    }

    void postStopRing() { h.post(stopRunnable); }

    private void stopRing() {
        h.removeCallbacks(stopRunnable);
        if (player != null) {
            try { player.stop(); } catch (Exception e) {}
            player.release();
            player = null;
        }
    }

    private void channels() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CH_WATCH, "Queue status", NotificationManager.IMPORTANCE_LOW));
        NotificationChannel a = new NotificationChannel(CH_ALERT, "Queue alerts", NotificationManager.IMPORTANCE_HIGH);
        a.setSound(null, null);
        a.enableVibration(true);
        nm.createNotificationChannel(a);
    }

    private PendingIntent openApp() {
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        return PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification watchNotif(String text) {
        return new NotificationCompat.Builder(this, CH_WATCH)
                .setSmallIcon(getApplicationInfo().icon)
                .setContentTitle("QueuePass")
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(openApp())
                .build();
    }

    private void alert(String title, String body) {
        Intent stop = new Intent(this, QueueWatchService.class).setAction("STOP_RING");
        PendingIntent sp = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_IMMUTABLE);
        Notification n = new NotificationCompat.Builder(this, CH_ALERT)
                .setSmallIcon(getApplicationInfo().icon)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .addAction(0, "Stop", sp)
                .build();
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(2, n);
    }

    @Override
    public void onDestroy() {
        if (ref != null && listener != null) ref.removeEventListener(listener);
        stopRing();
        instance = null;
        super.onDestroy();
    }
}
