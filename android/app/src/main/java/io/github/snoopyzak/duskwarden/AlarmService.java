package io.github.snoopyzak.duskwarden;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Rings for an urgent task until it is answered. A notification's own sound stops as soon as
 * any other app notifies, so the app plays this one itself. A finished focus timer rings here
 * too, in rounds, until it is dismissed.
 */
public final class AlarmService extends Service {
    private static final AudioAttributes ALARM = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    /** The task that is ringing now, or null. */
    static volatile String current;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private Intent task;
    private int round;
    private PowerManager.WakeLock awake;

    static boolean start(Context c, Intent details) {
        try {
            c.startForegroundService(details.setClass(c, AlarmService.class));
            return true;
        } catch (IllegalStateException e) { return false; } // Android refused a background start
    }

    /** Stops the ringing but leaves a silent note, for when the app itself is opened. */
    static void silence(Context c) {
        // The focus alarm is only stopped by Dismiss, which the app itself also shows.
        if (current != null && !Alerts.FOCUS.equals(current)) c.startService(new Intent(c, AlarmService.class).setAction("silence"));
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (i != null && "silence".equals(i.getAction())) {
            if (task != null) leaveNote("Due now");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (i == null) { stopSelf(); return START_NOT_STICKY; }
        if (task != null && !i.getStringExtra("id").equals(current)) leaveNote("Also due");
        task = i;
        current = i.getStringExtra("id");
        timer.removeCallbacksAndMessages(null);
        hush(); // another task may have been ringing with a different sound
        round = 0;
        if (Alerts.FOCUS.equals(current)) {
            if (awake == null) awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "duskwarden:focus");
            awake.acquire((Alerts.FOCUS_RING + Alerts.FOCUS_PAUSE) * Alerts.FOCUS_ROUNDS); // or the phone would sleep through the pauses
            focusRound();
        } else {
            alert();
            timer.postDelayed(() -> { leaveNote("Missed alarm"); stopSelf(); }, Alerts.RING_FOR);
        }
        return START_NOT_STICKY;
    }

    /** A new notification each time, so Android shows it on top again. */
    private void alert() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        startForeground((int) (System.currentTimeMillis() / 100), Alerts.urgent(this, task, true));
        ring();
    }

    private void focusRound() {
        round++;
        alert();
        timer.postDelayed(() -> {
            hush();
            if (round < Alerts.FOCUS_ROUNDS) timer.postDelayed(this::focusRound, Alerts.FOCUS_PAUSE);
            else { leaveNote("Your focus timer finished"); stopSelf(); }
        }, Alerts.FOCUS_RING);
    }

    private void ring() {
        boolean focus = Alerts.FOCUS.equals(current);
        if (player == null) {
            player = MediaPlayer.create(this, focus ? R.raw.alert_focus : R.raw.alert_urgent, ALARM, getSystemService(AudioManager.class).generateAudioSessionId());
            if (player != null) {
                player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
                player.setLooping(true);
                player.start();
            }
        }
        getSystemService(Vibrator.class).vibrate(VibrationEffect.createWaveform(focus ? new long[]{0, 1000, 150, 250, 100, 250, 250} : new long[]{0, 900, 400}, 0), ALARM);
    }

    private void hush() {
        if (player != null) player.release();
        player = null;
        getSystemService(Vibrator.class).cancel();
    }

    private void leaveNote(String why) {
        Alerts.show(this, task.getStringExtra("id"), task.getStringExtra("date"), task.getStringExtra("title"), why, Alerts.INFO, task.getBooleanExtra("actions", false));
    }

    @Override public void onDestroy() {
        timer.removeCallbacksAndMessages(null);
        hush();
        if (awake != null && awake.isHeld()) awake.release();
        current = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
