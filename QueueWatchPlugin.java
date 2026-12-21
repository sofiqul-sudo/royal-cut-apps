package com.royalcut.queuepass;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import androidx.core.content.ContextCompat;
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
