package io.tallygarden.ledger;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongUnaryOperator;

final class LedgerReminders {
    static final int PERMISSION_REQUEST = 6031;
    private static final int ALARM_REQUEST = 6032;
    private static final int OPEN_BILLS_REQUEST = 6033;
    private static final int NOTIFICATION_ID = 6034;
    private static final int TEST_NOTIFICATION_ID = 6035;
    private static final int FALLBACK_ALARM_REQUEST = 6036;
    private static final int DEFAULT_MINUTES = 9 * 60;
    private static final long NO_DAY = Long.MIN_VALUE;
    private static final String ACTION_ALARM = "io.tallygarden.ledger.BILL_REMINDER";
    private static final String ACTION_OPEN_BILLS = "io.tallygarden.ledger.OPEN_BILLS";
    private static final String EXTRA_DAY = "reminder_day";
    private static final String EXTRA_WORKBOOK = "reminder_workbook";
    private static final String WORKBOOK_KEY = "workbook_generation";
    private static final String TIME_KEY = "reminder_minutes";
    private static final String ASKED_KEY = "notification_requested";
    private static final String ENABLED_KEY = "bill_reminder_enabled";
    private static final String DEFAULT_DAYS_KEY = "bill_reminder_default_days";
    private static final String CHANNEL = "recurring_bill_reminders";
    private static final String TAG = "LedgerReminders";
    // Discard work spanning even a quick round trip through the sample ledger.
    private static volatile long modeRevision;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M月d日", Locale.SIMPLIFIED_CHINESE);
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor(action -> {
        Thread thread = new Thread(action, "ledger-reminders");
        thread.setDaemon(true);
        return thread;
    });

    private LedgerReminders() {}

    static int minutes(Context context) {
        int minutes = settings(context).getInt(TIME_KEY, DEFAULT_MINUTES);
        return minutes >= 0 && minutes < 24 * 60 ? minutes : DEFAULT_MINUTES;
    }

    static String timeLabel(Context context) {
        int minutes = minutes(context);
        return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }

    static String statusLabel(Context context) {
        if (DemoMode.enabled(context)) return "使用示例数据时暂停提醒";
        if (!enabled(context)) return "账单提醒已关闭";
        if (!appPermission(context)) return "系统没允许发送通知";
        return notificationsAllowed(context) ? "按账单设置发送通知" : "账单提醒已在系统中关闭";
    }

    static boolean enabled(Context context) {
        return settings(context).getBoolean(ENABLED_KEY, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        settings(context).edit().putBoolean(ENABLED_KEY, enabled).apply();
        reschedule(context);
    }

    static int defaultDays(Context context) {
        int days = settings(context).getInt(DEFAULT_DAYS_KEY, 1);
        return supportedDefault(days) ? days : 1;
    }

    static String daysLabel(int days) {
        return days < 0 ? "不提醒" : days == 0 ? "当天" : "提前 " + days + " 天";
    }

    static void setDefaultDays(Context context, int days) {
        if (!supportedDefault(days)) throw new IllegalArgumentException("请选择有效的提醒提前天数");
        settings(context).edit().putInt(DEFAULT_DAYS_KEY, days).apply();
    }

    private static boolean supportedDefault(int days) {
        return days == -1 || days == 0 || days == 1 || days == 3 || days == 7;
    }

    static void editTime(Activity activity, Runnable refreshed) {
        ReminderTimeSheet.show(activity, minutes(activity), time -> {
            setMinutes(activity, time);
            if (refreshed != null) refreshed.run();
        });
    }

    static void setMinutes(Context context, int minutes) {
        if (minutes < 0 || minutes >= 24 * 60) throw new IllegalArgumentException("请设置有效的提醒时间");
        settings(context).edit().putInt(TIME_KEY, minutes).apply();
        reschedule(context);
    }

    static void requestPermission(Activity activity) {
        NotificationManager notifications = activity.getSystemService(NotificationManager.class);
        createChannel(notifications);
        if (Build.VERSION.SDK_INT >= 33
                && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && (!settings(activity).getBoolean(ASKED_KEY, false)
                || activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            settings(activity).edit().putBoolean(ASKED_KEY, true).apply();
            activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, PERMISSION_REQUEST);
            return;
        }
        Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName());
        if (appPermission(activity)) {
            intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName())
                    .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL);
        }
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(activity, "请在系统应用设置中允许账单通知", Toast.LENGTH_LONG).show();
        }
    }

    static void requestFirstRunPermission(Activity activity) {
        if (DemoMode.enabled(activity) || Build.VERSION.SDK_INT < 33 || activity.isDestroyed() || activity.isFinishing()
                || settings(activity).getBoolean(ASKED_KEY, false)
                || activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            PackageInfo installed = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            if (installed.firstInstallTime == installed.lastUpdateTime) requestPermission(activity);
        } catch (PackageManager.NameNotFoundException ignored) { }
    }

    static boolean notificationsAllowed(Context context) {
        if (!appPermission(context)) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager == null ? null : manager.getNotificationChannel(CHANNEL);
        return manager != null && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    static boolean exactAlarmsAllowed(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        return alarms != null && (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms());
    }

    static void requestExactAlarms(Activity activity) {
        if (Build.VERSION.SDK_INT < 31 || exactAlarmsAllowed(activity)) return;
        Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.fromParts("package", activity.getPackageName(), null));
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(activity, "请在系统的「闹钟和提醒」设置中允许「" + activity.getString(R.string.app_name)
                    + "」准时提醒", Toast.LENGTH_LONG).show();
        }
    }

    static boolean isReminderIntent(Intent intent) {
        return intent != null && ACTION_OPEN_BILLS.equals(intent.getAction());
    }

    static void reschedule(Context context) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> updateAlarm(app, NO_DAY, 0));
    }

    static synchronized void onDemoModeChanged(Context context) {
        modeRevision++;
        // Cancel visible details immediately, without clearing real delivery history.
        if (DemoMode.enabled(context)) cancelNotifications(context);
        reschedule(context);
    }

    private static void cancelNotifications(Context context) {
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        if (notifications != null) {
            notifications.cancel(NOTIFICATION_ID);
            notifications.cancel(TEST_NOTIFICATION_ID);
        }
    }

    static synchronized void resetForWorkbook(Context context) {
        if (DemoMode.enabled(context)) return;
        Context app = context.getApplicationContext();
        SharedPreferences state = deliveryState(app);
        long generation = state.getLong(WORKBOOK_KEY, 0) + 1;
        state.edit().clear().putLong(WORKBOOK_KEY, generation).apply();
        WORK.execute(() -> {
            AlarmManager alarms = app.getSystemService(AlarmManager.class);
            if (alarms != null) cancelAlarm(app, alarms);
            cancelNotifications(app);
            updateAlarm(app, NO_DAY, generation);
        });
    }

    static void sendTest(Activity activity) {
        if (DemoMode.enabled(activity)) {
            Toast.makeText(activity, "使用示例数据时暂停提醒", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!notificationsAllowed(activity)) {
            Toast.makeText(activity, "请先在系统设置中允许发送通知", Toast.LENGTH_LONG).show();
            return;
        }
        Context app = activity.getApplicationContext();
        long revision = modeRevision;
        WORK.execute(() -> {
            if (revision != modeRevision || DemoMode.enabled(app)) return;
            boolean sent;
            try (Ledger ledger = new Ledger(app, false)) {
                List<Ledger.Rule> rules = ledger.rules();
                List<Ledger.Entry> entries = ledger.entries();
                LocalDate today = LocalDate.now();
                LocalDate next = nextReminderDay(rules, entries, today, rule -> NO_DAY);
                List<Ledger.Occurrence> example = next == null ? Collections.emptyList()
                        : occurrencesToNotify(rules, entries, next, today, rule -> NO_DAY);
                sent = notify(app, example, true, revision);
            } catch (RuntimeException error) {
                Log.w(TAG, "Unable to send a test reminder", error);
                sent = false;
            }
            boolean delivered = sent;
            activity.runOnUiThread(() -> {
                if (revision == modeRevision && !activity.isDestroyed()) {
                    Toast.makeText(activity, delivered ? "已发送测试提醒" : "未能发送，请检查系统通知设置", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private static boolean appPermission(Context context) {
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        return manager != null && manager.areNotificationsEnabled();
    }

    private static void createChannel(NotificationManager manager) {
        if (manager == null || manager.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL, "周期账单提醒", NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("按每笔周期账单的设置，在到期当天或提前提醒");
        channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        manager.createNotificationChannel(channel);
    }

    private static void updateAlarm(Context context, long scheduledDay, long scheduledWorkbook) {
        long revision = modeRevision;
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms == null) return;
        if (DemoMode.enabled(context) || !enabled(context) || !notificationsAllowed(context)) {
            cancelAlarm(context, alarms);
            return;
        }
        // Only the user's workbook can schedule reminders, including during a mode change.
        try (Ledger ledger = new Ledger(context, false)) {
            List<Ledger.Rule> rules = ledger.rules();
            List<Ledger.Entry> entries = ledger.entries();
            SharedPreferences delivered = deliveryState(context);
            long workbook = delivered.getLong(WORKBOOK_KEY, 0);
            LongUnaryOperator lastSent = rule -> delivered.getLong(deliveryKey(workbook, rule), NO_DAY);
            ZoneId zone = ZoneId.systemDefault();
            Instant now = Instant.now();
            LocalDate today = now.atZone(zone).toLocalDate();
            LocalTime time = LocalTime.ofSecondOfDay(minutes(context) * 60L);
            if (scheduledDay != NO_DAY && scheduledWorkbook == workbook) {
                LocalDate announced = LocalDate.ofEpochDay(scheduledDay);
                if (!announced.atTime(time).atZone(zone).toInstant().isAfter(now)) {
                    List<Ledger.Occurrence> due = occurrencesToNotify(rules, entries, announced, today, lastSent);
                    if (!due.isEmpty() && workbook == delivered.getLong(WORKBOOK_KEY, 0)
                            && notify(context, due, false, revision)) {
                        SharedPreferences.Editor recorded = delivered.edit();
                        for (Ledger.Occurrence item : due) {
                            recorded.putLong(deliveryKey(workbook, item.rule.id), item.date.toEpochDay());
                        }
                        recorded.apply();
                    }
                }
            }
            LocalDate next = nextReminderDay(rules, entries, today, lastSent);
            if (revision != modeRevision || DemoMode.enabled(context)) return;
            if (next == null || !enabled(context) || !notificationsAllowed(context)) {
                cancelAlarm(context, alarms);
            } else {
                long trigger = next.atTime(time).atZone(zone).toInstant().toEpochMilli();
                scheduleAlarm(context, alarms, Math.max(trigger, now.toEpochMilli() + 1000), next, workbook);
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Unable to update recurring bill reminders", error);
        }
    }

    static LocalDate nextReminderDay(List<Ledger.Rule> rules, List<Ledger.Entry> entries, LocalDate today,
            LongUnaryOperator lastSent) {
        Map<Long, List<Ledger.Entry>> posted = new HashMap<>();
        for (Ledger.Entry item : entries) {
            if (manuallySettled(item)) posted.computeIfAbsent(item.rule, key -> new ArrayList<>()).add(item);
        }
        LocalDate earliest = null;
        for (Ledger.Rule rule : rules) {
            if (!rule.active || rule.reminderDays < 0) continue;
            LocalDate firstDue = today.plusDays(rule.reminderDays);
            long delivered = lastSent.applyAsLong(rule.id);
            if (delivered >= firstDue.toEpochDay()) firstDue = LocalDate.ofEpochDay(delivered).plusDays(1);
            if (rule.start.isAfter(firstDue)) firstDue = rule.start;
            List<Ledger.Entry> payments = posted.getOrDefault(rule.id, Collections.emptyList());
            List<Ledger.Rule> candidate = Collections.singletonList(rule);
            while (earliest == null || firstDue.minusDays(rule.reminderDays).isBefore(earliest)) {
                LocalDate end = firstDue.plusYears(1).plusDays(1);
                List<Ledger.Occurrence> upcoming = Ledger.upcoming(candidate, payments, firstDue, end);
                if (upcoming.isEmpty()) {
                    // A year's cycle contains at least one due date. Existing entries covered this window.
                    firstDue = end.plusDays(1);
                    continue;
                }
                LocalDate day = upcoming.get(0).date.minusDays(rule.reminderDays);
                if (earliest == null || day.isBefore(earliest)) earliest = day;
                break;
            }
        }
        return earliest;
    }

    static List<Ledger.Occurrence> occurrencesToNotify(List<Ledger.Rule> rules, List<Ledger.Entry> entries,
            LocalDate scheduled, LocalDate today, LongUnaryOperator lastSent) {
        int maxLead = 0;
        for (Ledger.Rule rule : rules) maxLead = Math.max(maxLead, rule.reminderDays);
        List<Ledger.Entry> manual = new ArrayList<>();
        for (Ledger.Entry entry : entries) {
            if (manuallySettled(entry)) manual.add(entry);
        }
        List<Ledger.Occurrence> due = new ArrayList<>();
        for (Ledger.Occurrence item : Ledger.upcoming(rules, manual, scheduled, scheduled.plusDays(maxLead))) {
            if (item.rule.reminderDays >= 0 && !item.date.isBefore(today)
                    && item.date.minusDays(item.rule.reminderDays).equals(scheduled)
                    && item.date.toEpochDay() > lastSent.applyAsLong(item.rule.id)) {
                due.add(item);
            }
        }
        return due;
    }

    private static boolean manuallySettled(Ledger.Entry entry) {
        // Ledger.postDue books at midnight; explicit posting records the actual local time.
        return entry.rule != 0 && !LocalTime.MIDNIGHT.equals(entry.time);
    }

    private static SharedPreferences deliveryState(Context context) {
        return context.getSharedPreferences("bill_reminder_delivery", Context.MODE_PRIVATE);
    }

    private static String deliveryKey(long workbook, long rule) {
        return workbook == 0 ? Long.toString(rule) : workbook + "/" + rule;
    }

    private static PendingIntent alarmIntent(Context context, LocalDate day, long workbook, int request, int flags) {
        Intent alarm = new Intent(context, Receiver.class).setAction(ACTION_ALARM);
        if (day != null) alarm.putExtra(EXTRA_DAY, day.toEpochDay()).putExtra(EXTRA_WORKBOOK, workbook);
        return PendingIntent.getBroadcast(context, request, alarm, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void scheduleAlarm(Context context, AlarmManager alarms, long when, LocalDate day, long workbook) {
        // Android removes exact alarms on permission revocation. Keep an independent ordinary alarm.
        boolean revocable = Build.VERSION.SDK_INT >= 31;
        if (revocable) scheduleInexact(context, alarms, when, day, workbook);
        if (!revocable || alarms.canScheduleExactAlarms()) {
            try {
                PendingIntent delivery = alarmIntent(context, day, workbook, ALARM_REQUEST, PendingIntent.FLAG_UPDATE_CURRENT);
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, delivery);
                return;
            } catch (SecurityException accessChanged) {
                Log.i(TAG, "Exact timing unavailable; using an inexact reminder");
            }
        }
        if (!revocable) scheduleInexact(context, alarms, when, day, workbook);
        cancelAlarm(context, alarms, ALARM_REQUEST);
    }

    private static void scheduleInexact(Context context, AlarmManager alarms, long when, LocalDate day, long workbook) {
        PendingIntent fallback = alarmIntent(context, day, workbook, FALLBACK_ALARM_REQUEST, PendingIntent.FLAG_UPDATE_CURRENT);
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, fallback);
    }

    private static void cancelAlarm(Context context, AlarmManager alarms) {
        cancelAlarm(context, alarms, ALARM_REQUEST);
        cancelAlarm(context, alarms, FALLBACK_ALARM_REQUEST);
    }

    private static void cancelAlarm(Context context, AlarmManager alarms, int request) {
        PendingIntent existing = alarmIntent(context, null, 0, request, PendingIntent.FLAG_NO_CREATE);
        if (existing != null) {
            alarms.cancel(existing);
            existing.cancel();
        }
    }

    private static synchronized boolean notify(Context context, List<Ledger.Occurrence> due, boolean test, long revision) {
        if (revision != modeRevision || DemoMode.enabled(context)) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!notificationsAllowed(context) || manager == null) return false;
        createChannel(manager);
        Intent open = new Intent(context, MainActivity.class).setAction(ACTION_OPEN_BILLS)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, OPEN_BILLS_REQUEST, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = test ? "周期账单提醒 · 测试"
                : due.size() == 1 ? "周期账单提醒" : due.size() + " 笔周期账单提醒";
        Notification.Builder builder = baseNotification(context)
                .setContentTitle(title)
                .setContentText(due.isEmpty() ? "这里会显示即将到期的账单" : line(due.get(0))).setContentIntent(tap)
                .setPublicVersion(baseNotification(context).setContentTitle("周期账单提醒").build());
        if (due.size() > 1) {
            Notification.InboxStyle lines = new Notification.InboxStyle();
            for (int index = 0; index < Math.min(5, due.size()); index++) lines.addLine(line(due.get(index)));
            if (due.size() > 5) lines.setSummaryText("点开查看周期账单");
            builder.setStyle(lines);
        }
        try {
            manager.notify(test ? TEST_NOTIFICATION_ID : NOTIFICATION_ID, builder.build());
            return true;
        } catch (SecurityException permissionChanged) {
            return false;
        }
    }

    private static Notification.Builder baseNotification(Context context) {
        return new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true);
    }

    private static String line(Ledger.Occurrence occurrence) {
        Ledger.Rule rule = occurrence.rule;
        String name = rule.alias.isEmpty() ? rule.name : rule.alias;
        String amount = String.format(Locale.ROOT, "%,.2f", BigDecimal.valueOf(rule.nativeCents, 2).abs());
        String currency = "CNY".equals(rule.currency) ? "¥" : rule.currency + " ";
        return name + " · " + occurrence.date.format(DATE) + " · " + (rule.cents > 0 ? "+" : "−") + currency + amount;
    }

    private static SharedPreferences settings(Context context) {
        return ThemeColors.settings(context);
    }

    public static final class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(intent.getAction())
                    && !exactAlarmsAllowed(context)) return;
            long day = ACTION_ALARM.equals(intent.getAction()) ? intent.getLongExtra(EXTRA_DAY, NO_DAY) : NO_DAY;
            long workbook = intent.getLongExtra(EXTRA_WORKBOOK, 0);
            Context app = context.getApplicationContext();
            PendingResult result = goAsync();
            WORK.execute(() -> {
                try {
                    updateAlarm(app, day, workbook);
                } finally {
                    result.finish();
                }
            });
        }
    }
}
