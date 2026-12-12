package io.tallygarden.ledger;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.util.function.Consumer;

final class WeatherLocation {
    private static final int REQUEST_LOCATION = 7362;
    private static final long TIMEOUT = 9_000L;
    private static WeakReference<WeatherLocation> pending = new WeakReference<>(null);

    private final Activity host;
    private final Consumer<WeatherStore.City> selected;
    private final Consumer<String> unavailable;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> finish(null);
    private LocationManager manager;
    private CancellationSignal cancelSignal;
    private LocationListener legacyListener;
    private boolean running;
    private boolean closed;

    WeatherLocation(Activity host, Consumer<WeatherStore.City> selected, Consumer<String> unavailable) {
        this.host = host;
        this.selected = selected;
        this.unavailable = unavailable;
    }

    void confirm() {
        if (closed || running || pending.get() == this) return;
        new AlertDialog.Builder(host).setTitle("使用系统定位")
                .setMessage("本次查询将把系统提供的近似位置发送给 Open-Meteo。应用只会在你主动操作时获取位置。")
                .setNegativeButton("取消", null).setPositiveButton("继续", (dialog, which) -> request()).show();
    }

    private void request() {
        if (closed) return;
        if (host.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            locate();
        } else {
            pending = new WeakReference<>(this);
            host.requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_LOCATION);
        }
    }

    static boolean permissionResult(int requestCode, int[] grantResults) {
        if (requestCode != REQUEST_LOCATION) return false;
        WeatherLocation picker = pending.get();
        pending.clear();
        if (picker != null && !picker.closed) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) picker.locate();
            else picker.unavailable.accept("未获得位置权限。你可以手动选择城市。");
        }
        return true;
    }

    private void locate() {
        if (closed || running) return;
        manager = (LocationManager) host.getSystemService(Context.LOCATION_SERVICE);
        if (manager == null || !isLocationOn()) {
            unavailable.accept("系统位置服务未开启。你可以手动选择城市。");
            return;
        }
        running = true;
        Location recent = lastKnown(LocationManager.NETWORK_PROVIDER);
        if (recent == null && Build.VERSION.SDK_INT >= 31) recent = lastKnown(LocationManager.FUSED_PROVIDER);
        if (recent != null && SystemClock.elapsedRealtimeNanos() - recent.getElapsedRealtimeNanos() < 10L * 60 * 1_000_000_000) {
            finish(recent);
            return;
        }
        String provider = bestProvider();
        if (provider == null) {
            finish(null);
            return;
        }
        main.postDelayed(timeout, TIMEOUT);
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                cancelSignal = new CancellationSignal();
                manager.getCurrentLocation(provider, cancelSignal, host.getMainExecutor(), this::finish);
            } else {
                legacyListener = new LocationListener() {
                    @Override public void onLocationChanged(Location location) { finish(location); }
                    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
                    @Override public void onProviderEnabled(String provider) {}
                    @Override public void onProviderDisabled(String provider) { finish(null); }
                };
                manager.requestSingleUpdate(provider, legacyListener, Looper.getMainLooper());
            }
        } catch (SecurityException | IllegalArgumentException error) {
            finish(null);
        }
    }

    private boolean isLocationOn() {
        if (Build.VERSION.SDK_INT >= 28) return manager.isLocationEnabled();
        return bestProvider() != null;
    }

    private String bestProvider() {
        if (Build.VERSION.SDK_INT >= 31 && manager.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {
            return LocationManager.FUSED_PROVIDER;
        }
        if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return LocationManager.NETWORK_PROVIDER;
        return null;
    }

    private Location lastKnown(String provider) {
        try {
            return manager.getLastKnownLocation(provider);
        } catch (SecurityException | IllegalArgumentException error) {
            return null;
        }
    }

    private void finish(Location location) {
        if (!running) return;
        running = false;
        clean();
        if (closed) return;
        if (location == null) unavailable.accept("暂时无法获取近似位置。请手动选择城市。");
        else selected.accept(WeatherStore.City.nearby(location.getLatitude(), location.getLongitude()));
    }

    void close() {
        closed = true;
        if (pending.get() == this) pending.clear();
        running = false;
        clean();
    }

    private void clean() {
        main.removeCallbacks(timeout);
        if (cancelSignal != null) {
            cancelSignal.cancel();
            cancelSignal = null;
        }
        if (legacyListener != null && manager != null) {
            manager.removeUpdates(legacyListener);
            legacyListener = null;
        }
    }
}
