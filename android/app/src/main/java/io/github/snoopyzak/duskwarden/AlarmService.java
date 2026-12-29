package io.github.snoopyzak.duskwarden;

import android.app.NotificationManager;
import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

/**
 * Runs from the start of a focus timer until its alarm is dismissed, so the phone keeps the app awake
 * and the end is never late. An alarm clock set in Reminders is the second, independent way to ring.
 * It also rings for urgent tasks: a notification's own sound stops as soon as any other app notifies,
 * so the app plays this one itself. The important focus alert plays here too, once, for the same reason.
 *
 * Everything here runs on the main thread. The service stays in the foreground without a break,
 * because Android may refuse to let it back in while the app is closed.
 */
public final class AlarmService extends Service {
    private static final AudioAttributes ALARM = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    private static final String RING = "ring", COUNT = "count", ONCE = "focus_once";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** The task that is ringing now, or null. */
    static volatile String current;
    private static AlarmService live;
    private final Handler rounds = new Handler(Looper.getMainLooper()), clock = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private Ringtone spare;
    private Intent task;
    private Notification shown;
    private int shownId, round, lastStart;
    private boolean foreground;
    private PowerManager.WakeLock awake;

    /** Rings. Call on the main thread. */
    static boolean start(Context c, Intent details) {
        if (live != null && live.foreground) { live.ring(details); return true; }
        if (launch(c, details.setAction(RING))) return true;
        if (live == null) return false;
        live.ring(details); // refused, but the app is running, so it can still make the sound
        return true;
    }

    /** Follows a focus timer that was started, paused or stopped. Reminders holds the end time. */
    static void focusChanged(Context c, boolean running) {
        if (running && launch(c, new Intent().setAction(COUNT))) return;
        MAIN.post(() -> { if (live != null && current == null) live.rest(false); });
    }

    private static boolean launch(Context c, Intent i) {
        try {
            c.startForegroundService(i.setClass(c, AlarmService.class));
            return true;
        } catch (IllegalStateException | SecurityException e) { // Android refused a background start
            Log.w("Duskwarden", "Alarm service did not start", e);
            return false;
        }
    }

    static void answered(String id) {
        MAIN.post(() -> { if (live != null && (id.equals(current) || Alerts.FOCUS.equals(id) && ONCE.equals(current))) live.rest(false); });
    }

    /** Stops the ringing but leaves a silent note, for when the app itself is opened. */
    static void silence() {
        // The focus alarm is only stopped by Dismiss, which the app itself also shows.
        MAIN.post(() -> { if (live != null && current != null && !Alerts.FOCUS.equals(current) && !ONCE.equals(current)) { live.leaveNote("Due now"); live.rest(false); } });
    }

    @Override public void onCreate() {
        super.onCreate();
        live = this;
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "duskwarden:alarm");
        awake.setReferenceCounted(false);
    }

    /** A null intent means Android ended the app and is bringing the timer back. */
    @Override public int onStartCommand(Intent i, int flags, int startId) {
        lastStart = startId;
        if (i != null && RING.equals(i.getAction())) ring(i);
        else if (current != null) { show(shownId, shown); Alerts.showCountdown(this); tick(); }
        else rest(true);
        return START_STICKY;
    }

    /**
     * Nothing is ringing: go back to the countdown if there is one, or end.
     * @param started Android ends an app whose service starts without showing a notification, even one that has nothing to do.
     */
    private void rest(boolean started) {
        rounds.removeCallbacksAndMessages(null);
        hush();
        task = null;
        current = null;
        long end = Reminders.focusEnd(this);
        if (started || end > 0) show(Alerts.COUNTDOWN_ID, Alerts.running(this, end));
        if (end > 0) { Alerts.clearCountdown(this); tick(); return; }
        clock.removeCallbacksAndMessages(null);
        if (awake.isHeld()) awake.release();
        foreground = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf(lastStart); // stays if another start is already on its way
    }

    /** Keeps the processor awake and looks at the time left. Measured, not counted, so it cannot drift. */
    private void tick() {
        clock.removeCallbacksAndMessages(null);
        if (Reminders.focusEnd(this) <= 0 || Alerts.FOCUS.equals(current)) return;
        long left = Reminders.focusLeft(this);
        if (left <= 0) { Reminders.focusDue(this); return; }
        awake.acquire(left + 60_000);
        clock.postDelayed(this::tick, Math.min(left, 20_000));
    }

    private void show(int id, Notification n) {
        shownId = id;
        shown = n;
        try { startForeground(id, n); foreground = true; }
        catch (IllegalStateException | SecurityException e) {
            Log.w("Duskwarden", "Alarm service is not in the foreground", e);
            foreground = false;
            if (current != null) getSystemService(NotificationManager.class).notify(ONCE.equals(current) ? null : current, id, n);
        }
    }

    private void ring(Intent details) {
        String id = details.getStringExtra("id");
        if (Alerts.FOCUS.equals(id) && id.equals(current)) { show(shownId, shown); return; }
        if (task != null && !id.equals(current)) {
            leaveNote("Also due");
            if (Alerts.FOCUS.equals(current)) Reminders.focusDone(this);
        }
        task = details;
        current = id;
        rounds.removeCallbacksAndMessages(null);
        hush(); // another task may have been ringing with a different sound
        round = 0;
        if (details.getBooleanExtra("once", false)) {
            current = ONCE;
            awake.acquire(30_000);
            show(Alerts.FOCUS_NOTE_ID, Alerts.focusNote(this, details));
            sound();
            long began = SystemClock.elapsedRealtime();
            if (player != null) player.setOnCompletionListener(p -> onceDone(began));
            rounds.postDelayed(() -> onceDone(began), 8000); // whatever happens to the sound
        } else if (Alerts.FOCUS.equals(id)) {
            clock.removeCallbacksAndMessages(null);
            awake.acquire((Alerts.FOCUS_RING + Alerts.FOCUS_PAUSE) * Alerts.FOCUS_ROUNDS); // or the phone would sleep through the pauses
            focusRound();
        } else {
            alert();
            Alerts.showCountdown(this); // the service's own notification is the alarm for now
            tick();
            rounds.postDelayed(() -> { leaveNote("Missed alarm"); rest(false); }, Alerts.RING_FOR);
        }
    }

    /** The alert has sounded. Its notification stays until it is seen. */
    private void onceDone(long began) {
        Log.i("Duskwarden", "Focus alert played for " + (SystemClock.elapsedRealtime() - began) + " ms");
        if (Reminders.focusEnd(this) <= 0) stopForeground(STOP_FOREGROUND_DETACH); // or a new timer takes over without a break
        rest(false);
    }

    /** A new notification each time, so Android shows it on top again. */
    private void alert() {
        show((int) (System.currentTimeMillis() / 100), Alerts.urgent(this, task, true));
        sound();
    }

    private void focusRound() {
        round++;
        alert();
        rounds.postDelayed(() -> {
            hush();
            if (round < Alerts.FOCUS_ROUNDS) rounds.postDelayed(this::focusRound, Alerts.FOCUS_PAUSE);
            else { leaveNote("Your focus timer finished"); Reminders.focusDone(this); rest(false); }
        }, Alerts.FOCUS_RING);
    }

    private void sound() {
        boolean focus = Alerts.FOCUS.equals(current), once = ONCE.equals(current);
        if (player == null && spare == null) {
            try {
                player = MediaPlayer.create(this, once ? R.raw.alert_important : focus ? R.raw.alert_focus : R.raw.alert_urgent, ALARM, getSystemService(AudioManager.class).generateAudioSessionId());
                if (player != null) {
                    player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
                    player.setOnErrorListener((p, what, extra) -> { hush(); spareSound(); return true; });
                    player.setLooping(!once);
                    player.start();
                }
            } catch (RuntimeException e) { Log.w("Duskwarden", "Alarm sound failed", e); player = null; }
            if (player == null) spareSound();
        }
        getSystemService(Vibrator.class).vibrate(once ? VibrationEffect.createWaveform(new long[]{0, 700, 250, 700, 250, 700}, -1) : VibrationEffect.createWaveform(focus ? new long[]{0, 1000, 150, 250, 100, 250, 250} : new long[]{0, 900, 400}, 0), ALARM);
    }

    /** The phone's own alarm sound, in case the app's cannot play. */
    private void spareSound() {
        spare = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
        if (spare == null) return;
        spare.setAudioAttributes(ALARM);
        spare.play();
    }

    private void hush() {
        if (player != null) player.release();
        if (spare != null) spare.stop();
        player = null;
        spare = null;
        getSystemService(Vibrator.class).cancel();
    }

    private void leaveNote(String why) {
        if (ONCE.equals(current)) return; // the app itself still shows that the timer ended
        Alerts.show(this, task.getStringExtra("id"), task.getStringExtra("date"), task.getStringExtra("title"), why, Alerts.INFO, task.getBooleanExtra("actions", false));
    }

    @Override public void onDestroy() {
        rounds.removeCallbacksAndMessages(null);
        clock.removeCallbacksAndMessages(null);
        hush();
        if (awake.isHeld()) awake.release();
        current = null;
        if (live == this) live = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
