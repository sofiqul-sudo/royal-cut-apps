package com.royalcut.queuepass;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import androidx.core.content.ContextCompat;
import java.util.ArrayList;
import java.util.List;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

@CapacitorPlugin(
    name = "QueueWatch",
    permissions = { @Permission(strings = { Manifest.permission.POST_NOTIFICATIONS }, alias = "notifications") }
)
public class QueueWatchPlugin extends Plugin {

    @PluginMethod
    public void askPermissions(PluginCall call) {
        if (Build.VERSION.SDK_INT >= 33 && getPermissionState("notifications") != PermissionState.GRANTED) {
            requestPermissionForAlias("notifications", call, "permsDone");
        } else {
            askBattery();
            call.resolve();
        }
    }

    @PermissionCallback
    private void permsDone(PluginCall call) {
        askBattery();
        call.resolve();
    }

    private void askBattery() {
        try {
            Context c = getContext();
            Activity a = getActivity();
            SharedPreferences sp = c.getSharedPreferences("qw", Context.MODE_PRIVATE);
            if (sp.getBoolean("askedBattery", false) || a == null) return;
            sp.edit().putBoolean("askedBattery", true).apply();
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (Build.VERSION.SDK_INT >= 23 && !pm.isIgnoringBatteryOptimizations(c.getPackageName())) {
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + c.getPackageName()));
                a.startActivity(i);
            }
        } catch (Exception e) {}
    }

    @PluginMethod
    public void start(PluginCall call) {
        Context c = getContext();
        SharedPreferences sp = c.getSharedPreferences("qw", Context.MODE_PRIVATE);
        Double ep = call.getDouble("epoch", 0.0);
        sp.edit()
            .putString("apiKey", call.getString("apiKey", ""))
            .putString("appId", call.getString("appId", ""))
            .putString("dbUrl", call.getString("dbUrl", ""))
            .putString("salon", call.getString("salon", ""))
            .putInt("ticket", call.getInt("ticket", 0))
            .putLong("epoch", ep == null ? 0L : ep.longValue())
            .apply();
        try { ContextCompat.startForegroundService(c, new Intent(c, QueueWatchService.class)); } catch (Exception e) {}
        call.resolve();
    }

    private static MediaPlayer testPlayer;

    @PluginMethod
    public void testRing(PluginCall call) {
        Context c = getContext();
        JSObject out = new JSObject();
        int res = c.getResources().getIdentifier("alert_ringtone", "raw", c.getPackageName());
        out.put("rawFound", res != 0);
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
            int cur = am.getStreamVolume(AudioManager.STREAM_ALARM);
            out.put("alarmVol", cur + "/" + max);
            if (cur < max * 0.6) am.setStreamVolume(AudioManager.STREAM_ALARM, (int) (max * 0.8), 0);
        } catch (Exception e) { out.put("alarmVol", "unknown"); }
        List<Uri> uris = new ArrayList<>();
        List<String> names = new ArrayList<>();
        if (res != 0) { uris.add(Uri.parse("android.resource://" + c.getPackageName() + "/" + res)); names.add("custom"); }
        uris.add(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)); names.add("default-alarm");
        uris.add(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)); names.add("default-notification");
        StringBuilder errs = new StringBuilder();
        for (int i = 0; i < uris.size(); i++) {
            MediaPlayer mp = new MediaPlayer();
            try {
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                mp.setDataSource(c, uris.get(i));
                mp.prepare();
                mp.start();
                if (testPlayer != null) { try { testPlayer.release(); } catch (Exception x) {} }
                testPlayer = mp;
                final MediaPlayer fp = mp;
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    try { fp.stop(); fp.release(); } catch (Exception x) {}
                }, 6000);
                out.put("played", names.get(i));
                break;
            } catch (Exception e) {
                errs.append(names.get(i)).append(": ").append(e.getClass().getSimpleName()).append(" ").append(e.getMessage()).append("; ");
                try { mp.release(); } catch (Exception x) {}
            }
        }
        out.put("errors", errs.toString());
        call.resolve(out);
    }

    @PluginMethod
    public void stop(PluginCall call) {
        Context c = getContext();
        c.getSharedPreferences("qw", Context.MODE_PRIVATE).edit().putInt("ticket", 0).apply();
        c.stopService(new Intent(c, QueueWatchService.class));
        call.resolve();
    }

    @PluginMethod
    public void stopRing(PluginCall call) {
        QueueWatchService s = QueueWatchService.instance;
        if (s != null) s.postStopRing();
        call.resolve();
    }
}
