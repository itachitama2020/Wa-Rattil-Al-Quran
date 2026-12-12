package org.mushaf.app;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import java.time.ZonedDateTime;

public final class ReadingReminder extends BroadcastReceiver {
    private static final String CHANNEL = "reading_reminders";

    @Override public void onReceive(Context context, Intent intent) {
        var prefs = context.getSharedPreferences("reading", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("reminder_enabled", false)) return;
        if (intent.getAction() == null && notificationsAllowed(context)) {
            Intent open = new Intent(context, MainActivity.class).putExtra("resume_reading", true)
                .putExtra("reminder_surah", prefs.getInt("reminder_surah", 0));
            PendingIntent content = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            var manager = context.getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, "تنبيهات القراءة", NotificationManager.IMPORTANCE_DEFAULT));
            manager.notify(1, new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_agenda)
                .setContentTitle(prefs.getString("reminder_title", "وقت قراءة المصحف"))
                .setContentText("افتح المصحف لمتابعة القراءة.").setContentIntent(content).setAutoCancel(true).build());
        }
        schedule(context);
    }

    static boolean notificationsAllowed(Context context) {
        return Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    static void schedule(Context context) {
        var prefs = context.getSharedPreferences("reading", Context.MODE_PRIVATE);
        var alarms = context.getSystemService(AlarmManager.class);
        PendingIntent alarm = PendingIntent.getBroadcast(context, 1, new Intent(context, ReadingReminder.class),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        alarms.cancel(alarm);
        if (!prefs.getBoolean("reminder_enabled", false)) return;
        var now = ZonedDateTime.now();
        var next = now.withHour(prefs.getInt("reminder_hour", 20)).withMinute(prefs.getInt("reminder_minute", 0))
            .withSecond(0).withNano(0);
        if (!next.isAfter(now)) next = next.plusDays(1);
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), alarm);
    }
}
