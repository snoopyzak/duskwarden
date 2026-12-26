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
    private static final int[] COLORS = {0xFF1D7A66, 0xFF1D7A66, 0xFFB07A1E, 0xFFD2502A};

    static void createChannels(Context c) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        m.deleteNotificationChannel("reminders"); // the single quiet channel used before 1.2.0
        m.createNotificationChannel(new NotificationChannel(IDS[INFO], "App updates", NotificationManager.IMPORTANCE_DEFAULT));
        add(c, m, NORMAL, "Normal tasks", R.raw.alert_normal, AudioAttributes.USAGE_NOTIFICATION, 0, 350, 200, 350);
        add(c, m, IMPORTANT, "Important tasks", R.raw.alert_important, AudioAttributes.USAGE_ALARM, 0, 700, 250, 700, 250, 700);
        add(c, m, URGENT, "Urgent tasks", R.raw.alert_urgent, AudioAttributes.USAGE_ALARM, 0, 900, 300, 900, 300, 900, 300);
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

    /** @param actions whether to offer Done and Snooze; tests and timers only need Stop. */
    static void show(Context c, String id, String date, String title, String body, int pri, boolean actions) {
        createChannels(c);
        // Android opens the full-screen alarm only for a new notification, never for one that replaces another.
        cancel(c, id);
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(c, IDS[pri]).setSmallIcon(R.drawable.ic_notify).setColor(COLORS[pri])
                .setContentTitle(title).setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body))
                .setCategory(pri >= IMPORTANT ? Notification.CATEGORY_ALARM : Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC).setShowWhen(true).setContentIntent(open).setAutoCancel(true);
        if (pri >= IMPORTANT) b.setSubText(pri == URGENT ? "Urgent" : "Important").setColorized(true);
        if (actions) b.addAction(action("Done", Reminders.intent(c, Reminders.DONE, id, date, title)))
                .addAction(action("Snooze 10 min", Reminders.intent(c, Reminders.SNOOZE, id, date, title)));
        if (pri == URGENT) {
            b.addAction(action("Stop", Reminders.intent(c, Reminders.STOP, id, date, title)));
            Intent full = new Intent(c, AlarmActivity.class).setData(Uri.fromParts("dusk", id, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("id", id).putExtra("date", date).putExtra("title", title).putExtra("body", body).putExtra("actions", actions);
            b.setFullScreenIntent(PendingIntent.getActivity(c, 0, full, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE), true);
        }
        Notification n = b.build();
        if (pri == URGENT) {
            n.flags |= Notification.FLAG_INSISTENT; // repeat the sound until it is answered
            Reminders.set(c, System.currentTimeMillis() + RING_FOR, Reminders.intent(c, Reminders.QUIET, id, date, title));
        }
        c.getSystemService(NotificationManager.class).notify(id, (int) (System.currentTimeMillis() / 100), n);
    }

    /** Clears a task's alert and its pending "missed" note. */
    static void cancel(Context c, String id) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        for (var s : m.getActiveNotifications()) if (id.equals(s.getTag())) m.cancel(id, s.getId());
        Reminders.alarms(c).cancel(Reminders.intent(c, Reminders.QUIET, id, "", ""));
    }

    /** After two minutes of ringing, leave a silent note instead so the task is not lost. */
    static void quiet(Context c, String id, String date, String title, boolean actions) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        for (var s : m.getActiveNotifications()) if (id.equals(s.getTag())) {
            show(c, id, date, title, "Missed alarm", INFO, actions);
            return;
        }
    }

    private static Notification.Action action(String label, PendingIntent p) { return new Notification.Action.Builder(null, label, p).build(); }
}
