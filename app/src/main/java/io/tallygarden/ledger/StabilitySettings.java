package io.tallygarden.ledger;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.TextView;
import android.widget.Toast;

/** User-initiated links only. The vendor manages these settings and their actual values. */
final class StabilitySettings {
    private static final String MIUI = "com.miui.securitycenter";

    private StabilitySettings() {}

    static boolean isXiaomi() {
        return "Xiaomi".equalsIgnoreCase(Build.MANUFACTURER) || "Redmi".equalsIgnoreCase(Build.BRAND)
                || "POCO".equalsIgnoreCase(Build.BRAND);
    }

    static void background(Activity host) {
        Uri app = Uri.fromParts("package", host.getPackageName(), null);
        // HyperOS exposes its per-app policy independently of Android's Doze exemption.
        if (isXiaomi() && launch(host, new Intent(Intent.ACTION_VIEW, app)
                .setClassName(MIUI, "com.miui.powercenter.legacypowerrank.PowerDetailActivity"))) return;
        String appName = host.getString(R.string.app_name);
        appInfo(host, isXiaomi() ? "请在「" + appName + "」的「省电策略」中选择「无限制」"
                : "请在「" + appName + "」的电池设置中允许后台运行");
    }

    static void autostart(Activity host) {
        if (isXiaomi() && launch(host, new Intent("miui.intent.action.OP_AUTO_START").setPackage(MIUI))) return;
        appInfo(host, "请为「" + host.getString(R.string.app_name) + "」开启「自启动」。若找不到开关，可在系统设置中搜索「启动管理」");
    }

    static void batterySaver(Activity host) {
        // HyperOS puts the mode selector on the battery overview.
        if (isXiaomi() && launch(host, new Intent(Intent.ACTION_POWER_USAGE_SUMMARY).setPackage(MIUI))) return;
        if (launch(host, new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                || launch(host, new Intent(Intent.ACTION_POWER_USAGE_SUMMARY))) return;
        guide(host, "关闭省电模式", "打开手机的「设置」→「电池」，关闭省电模式。");
    }

    static void lockTask(Activity host) {
        String steps = "1. 从屏幕底部上滑并停顿，或按最近任务键。\n\n"
                + "2. 长按「" + host.getString(R.string.app_name) + "」卡片"
                + (isXiaomi() ? "，点锁形图标。再次点击可解锁。"
                : "或点卡片上的应用图标，选择「锁定」或「保持打开」。部分系统不提供此功能。");
        LedgerModal modal = instructions(host, "应用后台锁定", steps);
        if (AutoBooking.anyEnabled(host) && AutoBooking.serviceEnabled(host)) {
            modal.actions("知道了", "打开最近任务", false, () -> {
                modal.dismiss();
                if (!AutoBookingService.openRecents()) {
                    Toast.makeText(host, "请从屏幕底部上滑并停顿，或按最近任务键", Toast.LENGTH_LONG).show();
                }
            });
        } else {
            modal.cancelAction("知道了");
        }
        modal.show();
    }

    private static void appInfo(Activity host, String steps) {
        if (launch(host, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", host.getPackageName(), null)))) {
            Toast.makeText(host, steps, Toast.LENGTH_LONG).show();
        } else {
            String appName = host.getString(R.string.app_name);
            guide(host, appName + "应用信息", "在手机设置中打开「应用管理」→「" + appName + "」。" + steps + "。");
        }
    }

    private static boolean launch(Activity host, Intent intent) {
        try {
            host.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }

    private static LedgerModal instructions(Activity host, String title, String message) {
        LedgerModal modal = new LedgerModal(host, title);
        TextView text = modal.text(message, 15, modal.muted, false);
        text.setLineSpacing(modal.dp(4), 1);
        modal.body.addView(text);
        return modal;
    }

    private static void guide(Activity host, String title, String message) {
        LedgerModal modal = instructions(host, title, message);
        modal.cancelAction("知道了");
        modal.show();
    }
}
