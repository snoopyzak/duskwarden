package io.github.snoopyzak.duskwarden;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.text.format.DateFormat;
import java.util.Date;

/**
 * How each priority sounds and looks. Android fixes a channel's sound when it is created,
 * so changing one here needs a new channel id. Name the file, never its resource number: those move between versions.
 */
final class Alerts {
    static final int INFO = 0, NORMAL = 1, IMPORTANT = 2, URGENT = 3;
    static final long RING_FOR = 120_000;
    /** The focus alarm rings, pauses and rings again until it is dismissed, or for this many rounds. */
    static final String FOCUS = "focus";
    static final long FOCUS_RING = 30_000, FOCUS_PAUSE = 30_000;
    static final int FOCUS_ROUNDS = 15;
    private static final String COUNTDOWN = "focus_1";
    static final int COUNTDOWN_ID = 1;
    private static final String[] IDS = {"info", "alert_normal_2", "alert_important_2", "alert_urgent_2"};
    private static final String RINGING = "alarm_1", NOTE = "alert_note_1", TASK = "duskwarden.task";
    private static final int[] COLORS = {0xFF1D7A66, 0xFF1D7A66, 0xFFB07A1E, 0xFFD2502A};

    static void createChannels(Context c) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        m.deleteNotificationChannel("reminders"); // the single quiet channel used before 1.2.0
        m.createNotificationChannel(new NotificationChannel(IDS[INFO], "App updates", NotificationManager.IMPORTANCE_DEFAULT));
        add(c, m, NORMAL, "Normal tasks", "alert_normal", AudioAttributes.USAGE_NOTIFICATION, 0, 350, 200, 350);
        add(c, m, IMPORTANT, "Important tasks", "alert_important", AudioAttributes.USAGE_ALARM, 0, 700, 250, 700, 250, 700);
        // AlarmService plays the urgent alarm, so its own channel is silent. The second is the backup.
        NotificationChannel ringing = new NotificationChannel(RINGING, "Urgent alarm", NotificationManager.IMPORTANCE_HIGH);
        ringing.setSound(null, null);
        ringing.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        m.createNotificationChannel(ringing);
        NotificationChannel note = new NotificationChannel(NOTE, "Important alerts on screen", NotificationManager.IMPORTANCE_HIGH);
        note.setSound(null, null); // AlarmService plays it
        note.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        m.createNotificationChannel(note);
        // Default importance keeps the countdown on the lock screen; it makes no sound of its own.
        NotificationChannel countdown = new NotificationChannel(COUNTDOWN, "Focus countdown", NotificationManager.IMPORTANCE_DEFAULT);
        countdown.setSound(null, null);
        countdown.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        m.createNotificationChannel(countdown);
        add(c, m, URGENT, "Urgent alarm, backup", "alert_urgent", AudioAttributes.USAGE_ALARM, 0, 900, 300, 900, 300, 900, 300);
    }

    private static void add(Context c, NotificationManager m, int pri, String name, String sound, int usage, long... buzz) {
        // Until 1.5.3 the sound was a resource number, and a sound added in 1.3.0 gave those numbers to other files.
        // What was changed by hand in the phone's settings moves to the new channel.
        NotificationChannel old = m.getNotificationChannel(sound + "_1");
        boolean own = old != null && (old.getSound() == null || !c.getPackageName().equals(old.getSound().getAuthority()));
        NotificationChannel ch = new NotificationChannel(IDS[pri], name, old == null ? NotificationManager.IMPORTANCE_HIGH : old.getImportance());
        ch.setSound(own ? old.getSound() : Uri.parse("android.resource://" + c.getPackageName() + "/raw/" + sound),
                new AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        ch.setVibrationPattern(buzz); // also switches vibration on
        if (old != null && !old.shouldVibrate()) ch.enableVibration(false);
        ch.enableLights(true);
        ch.setLightColor(COLORS[pri]);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        m.createNotificationChannel(ch);
        if (old != null) m.deleteNotificationChannel(old.getId());
    }

    /** @param actions whether to offer Done and Snooze; tests and timers have no task to finish. */
    static void show(Context c, String id, String date, String title, String body, int pri, boolean actions) {
        createChannels(c);
        NotificationManager m = c.getSystemService(NotificationManager.class);
        Intent details = new Intent().putExtra("id", id).putExtra("date", date).putExtra("title", title).putExtra("body", body).putExtra("actions", actions);
        // Without notifications only the app could stop the alarm, so ring just for a timer that was started there.
        if (pri == URGENT && (FOCUS.equals(id) || m.areNotificationsEnabled())) {
            clear(m, id);
            if (AlarmService.start(c, details)) return;
        }
        if (pri == IMPORTANT && (FOCUS.equals(id) || m.areNotificationsEnabled() && importantSound(c) != null) && AlarmService.start(c, details.putExtra("once", true))) return;
        post(c, details, pri);
    }

    /** A notification that makes its own sound. */
    static void post(Context c, Intent details, int pri) {
        String id = details.getStringExtra("id");
        NotificationManager m = c.getSystemService(NotificationManager.class);
        // Android opens the full-screen alarm only for a new notification, never for one that replaces another.
        clear(m, id);
        m.notify(id, nextId(), pri == URGENT ? urgent(c, details, false) : builder(c, IDS[pri], pri, details).build());
    }

    /** The countdown. Android counts down by itself, and AlarmService shows it while the timer runs. */
    static Notification running(Context c, long end) {
        createChannels(c);
        Notification.Builder b = countdown(c).setContentTitle("Focus timer").setContentText("Rings at " + DateFormat.getTimeFormat(c).format(new Date(end)))
                .setWhen(end).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    static void paused(Context c, long left) {
        createChannels(c);
        long s = (left + 999) / 1000;
        post(c, countdown(c).setContentTitle("Focus paused").setContentText(s / 60 + (s % 60 < 10 ? ":0" : ":") + s % 60 + " left").setShowWhen(false).build());
    }

    /** Keeps the countdown visible while the service's own notification is another alarm. */
    static void showCountdown(Context c) {
        if (Reminders.focusEnd(c) > System.currentTimeMillis()) post(c, running(c, Reminders.focusEnd(c)));
    }

    private static Notification.Builder countdown(Context c) {
        return new Notification.Builder(c, COUNTDOWN).setSmallIcon(R.drawable.ic_notify).setColor(COLORS[NORMAL])
                .setCategory(Notification.CATEGORY_PROGRESS).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true).setOnlyAlertOnce(true)
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setGroup(FOCUS); // its own group, or Android bundles it with the task alerts
    }

    private static void post(Context c, Notification n) { c.getSystemService(NotificationManager.class).notify(COUNTDOWN, COUNTDOWN_ID, n); }

    static void clearCountdown(Context c) { c.getSystemService(NotificationManager.class).cancel(COUNTDOWN, COUNTDOWN_ID); }

    private static Notification.Builder builder(Context c, String channel, int pri, Intent d) {
        String id = d.getStringExtra("id"), date = d.getStringExtra("date"), title = d.getStringExtra("title"), body = d.getStringExtra("body");
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(c, channel).setSmallIcon(R.drawable.ic_notify).setColor(COLORS[pri])
                .setContentTitle(title).setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body))
                .setCategory(pri >= IMPORTANT ? Notification.CATEGORY_ALARM : Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC).setShowWhen(true).setContentIntent(open).setAutoCancel(true);
        b.getExtras().putString(TASK, id);
        if (pri >= IMPORTANT) b.setSubText(FOCUS.equals(id) ? "Focus timer" : pri == URGENT ? "Urgent" : "Important").setColorized(true);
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
        Notification n = builder(c, service ? RINGING : IDS[URGENT], URGENT, d).addAction(action(FOCUS.equals(id) ? "Dismiss" : "Stop", stop)).setDeleteIntent(stop)
                .setFullScreenIntent(PendingIntent.getActivity(c, 0, full, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE), true).build();
        if (!service) n.flags |= Notification.FLAG_INSISTENT;
        return n;
    }

    private static int last;

    /** Android opens and shows an alert on top only when its number is new. */
    static synchronized int nextId() { return last = Math.max(last + 1, (int) (System.currentTimeMillis() / 100 & 0x7fffffff)); }

    /** The sound chosen for important tasks, or null when they were muted in the phone's settings. */
    static Uri importantSound(Context c) {
        NotificationChannel ch = c.getSystemService(NotificationManager.class).getNotificationChannel(IDS[IMPORTANT]);
        return ch == null || ch.getImportance() < NotificationManager.IMPORTANCE_DEFAULT ? null : ch.getSound();
    }

    /** An important alert. Silent, because AlarmService makes the sound. */
    static Notification note(Context c, Intent d) {
        createChannels(c);
        String id = d.getStringExtra("id");
        Notification.Builder b = builder(c, NOTE, IMPORTANT, d).setDeleteIntent(Reminders.intent(c, Reminders.STOP, id, d.getStringExtra("date"), d.getStringExtra("title")));
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    /** Clears a task's alert and stops it ringing. */
    static void cancel(Context c, String id) {
        AlarmService.answered(id);
        clear(c.getSystemService(NotificationManager.class), id);
    }

    static void clear(NotificationManager m, String id) {
        for (var s : m.getActiveNotifications()) // one that AlarmService left behind has no tag
            if (id.equals(s.getTag()) || id.equals(s.getNotification().extras.getString(TASK))) m.cancel(s.getTag(), s.getId());
    }

    private static Notification.Action action(String label, PendingIntent p) { return new Notification.Action.Builder(null, label, p).build(); }
}
