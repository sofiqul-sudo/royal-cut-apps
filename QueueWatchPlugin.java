package com.royalcut.queuepass;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "QueueWatch")
public class QueueWatchPlugin extends Plugin {

    @PluginMethod
    public void askPermissions(PluginCall call) {
        Activity a = getActivity();
        if (Build.VERSION.SDK_INT >= 33 && a != null
                && ContextCompat.checkSelfPermission(a, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(a, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 77);
        }
        call.resolve();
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
        if (!sp.getBoolean("askedBattery", false)) {
            sp.edit().putBoolean("askedBattery", true).apply();
            try {
                PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
                if (Build.VERSION.SDK_INT >= 23 && !pm.isIgnoringBatteryOptimizations(c.getPackageName())) {
                    Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + c.getPackageName()));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(i);
                }
            } catch (Exception e) {}
        }
        call.resolve();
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
