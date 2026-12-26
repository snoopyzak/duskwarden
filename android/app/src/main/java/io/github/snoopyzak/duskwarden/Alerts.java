package io.github.snoopyzak.duskwarden;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.net.Uri;

/**
 * How each priority sounds and looks. Android fixes a channel's sound when it is created,
 * so changing one here needs a new channel id.
 */
final class Alerts {
    static final int INFO = 0, NORMAL = 1, IMPORTANT = 2, URGENT = 3;
    static final long RING_FOR = 120_000;
    private static final String[] IDS = {"info", "alert_normal_1", "alert_important_1", "alert_urgent_1"};
    private static final String RINGING = "alarm_1";
    private static final int[] COLORS = {0xFF1D7A66, 0xFF1D7A66, 0xFFB07A1E, 0xFFD2502A};

    static void createChannels(Context c) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        m.deleteNotificationChannel("reminders"); // the single quiet channel used before 1.2.0
        m.createNotificationChannel(new NotificationChannel(IDS[INFO], "App updates", NotificationManager.IMPORTANCE_DEFAULT));
        add(c, m, NORMAL, "Normal tasks", R.raw.alert_normal, AudioAttributes.USAGE_NOTIFICATION, 0, 350, 200, 350);
        add(c, m, IMPORTANT, "Important tasks", R.raw.alert_important, AudioAttributes.USAGE_ALARM, 0, 700, 250, 700, 250, 700);
        // AlarmService plays the urgent alarm, so its own channel is silent. The second is the backup.
        NotificationChannel ringing = new NotificationChannel(RINGING, "Urgent alarm", NotificationManager.IMPORTANCE_HIGH);
        ringing.setSound(null, null);
        ringing.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        m.createNotificationChannel(ringing);
        add(c, m, URGENT, "Urgent alarm, backup", R.raw.alert_urgent, AudioAttributes.USAGE_ALARM, 0, 900, 300, 900, 300, 900, 300);
    }

    private static void add(Context c, NotificationManager m, int pri, String name, int sound, int usage, long... buzz) {
        NotificationChannel ch = new NotificationChannel(IDS[pri], name, NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(Uri.parse("android.resource://" + c.getPackageName() + "/" + sound),
                new AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        ch.setVibrationPattern(buzz); // also switches vibration on
        ch.enableLights(true);
        ch.setLightColor(COLORS[pri]);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        m.createNotificationChannel(ch);
    }

    /** @param actions whether to offer Done and Snooze; tests and timers have no task to finish. */
    static void show(Context c, String id, String date, String title, String body, int pri, boolean actions) {
        createChannels(c);
        NotificationManager m = c.getSystemService(NotificationManager.class);
        Intent details = new Intent().putExtra("id", id).putExtra("date", date).putExtra("title", title).putExtra("body", body).putExtra("actions", actions);
        // Without notifications there would be no way to stop the alarm, so do not start it.
        if (pri == URGENT && m.areNotificationsEnabled()) {
            clear(m, id);
            if (AlarmService.start(c, details)) return;
        }
        // Android opens the full-screen alarm only for a new notification, never for one that replaces another.
        clear(m, id);
        m.notify(id, (int) (System.currentTimeMillis() / 100), pri == URGENT ? urgent(c, details, false) : builder(c, IDS[pri], pri, details).build());
    }

    private static Notification.Builder builder(Context c, String channel, int pri, Intent d) {
        String id = d.getStringExtra("id"), date = d.getStringExtra("date"), title = d.getStringExtra("title"), body = d.getStringExtra("body");
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(c, channel).setSmallIcon(R.drawable.ic_notify).setColor(COLORS[pri])
                .setContentTitle(title).setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body))
                .setCategory(pri >= IMPORTANT ? Notification.CATEGORY_ALARM : Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC).setShowWhen(true).setContentIntent(open).setAutoCancel(true);
        if (pri >= IMPORTANT) b.setSubText(pri == URGENT ? "Urgent" : "Important").setColorized(true);
        if (d.getBooleanExtra("actions", false)) b.addAction(action("Done", Reminders.intent(c, Reminders.DONE, id, date, title)))
                .addAction(action("Snooze 10 min", Reminders.intent(c, Reminders.SNOOZE, id, date, title)));
        return b;
    }

    /** @param service true when AlarmService makes the sound, false when the notification has to. */
    static Notification urgent(Context c, Intent d, boolean service) {
        String id = d.getStringExtra("id");
        PendingIntent stop = Reminders.intent(c, Reminders.STOP, id, d.getStringExtra("date"), d.getStringExtra("title"));
        Intent full = new Intent(c, AlarmActivity.class).setData(Uri.fromParts("dusk", id, null)).putExtras(d)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        Notification n = builder(c, service ? RINGING : IDS[URGENT], URGENT, d).addAction(action("Stop", stop)).setDeleteIntent(stop)
                .setFullScreenIntent(PendingIntent.getActivity(c, 0, full, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE), true).build();
        if (!service) n.flags |= Notification.FLAG_INSISTENT;
        return n;
    }

    /** Clears a task's alert and stops it ringing. */
    static void cancel(Context c, String id) {
        if (id.equals(AlarmService.current)) c.stopService(new Intent(c, AlarmService.class));
        clear(c.getSystemService(NotificationManager.class), id);
    }

    private static void clear(NotificationManager m, String id) {
        for (var s : m.getActiveNotifications()) if (id.equals(s.getTag())) m.cancel(id, s.getId());
    }

    private static Notification.Action action(String label, PendingIntent p) { return new Notification.Action.Builder(null, label, p).build(); }
}
