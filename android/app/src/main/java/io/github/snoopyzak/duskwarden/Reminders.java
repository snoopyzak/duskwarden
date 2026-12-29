package io.github.snoopyzak.duskwarden;

import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.Log;
import java.time.ZoneId;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Sets one alarm per task: its next occurrence. Each alarm sets the following one when it rings. */
final class Reminders {
    static final String RING = "ring", SNOOZED = "snoozed", DONE = "done", SNOOZE = "snooze", PLAIN = "plain", STOP = "stop", FOCUS_END = "focus_end";

    static synchronized void sync(Context c, String json) throws JSONException {
        JSONArray next = new JSONArray(json);
        JSONArray old = schedule(c);
        for (int i = 0; i < old.length(); i++)
            alarms(c).cancel(intent(c, RING, old.getJSONObject(i).getString("id"), "", ""));
        Store.write(c, Store.SCHEDULE, next.toString());
        setAll(c);
    }

    static synchronized void setAll(Context c) throws JSONException {
        JSONArray all = schedule(c);
        for (int i = 0; i < all.length(); i++) setNext(c, all.getJSONObject(i));
    }

    private static JSONArray schedule(Context c) throws JSONException {
        return new JSONArray(Store.read(c, Store.SCHEDULE, "[]"));
    }

    private static JSONObject find(Context c, String id) throws JSONException {
        JSONArray all = schedule(c);
        for (int i = 0; i < all.length(); i++) if (all.getJSONObject(i).getString("id").equals(id)) return all.getJSONObject(i);
        return null;
    }

    private static Set<String> off(JSONObject t) throws JSONException {
        Set<String> s = new HashSet<>();
        JSONArray a = t.getJSONArray("off");
        for (int i = 0; i < a.length(); i++) s.add(a.getString(i));
        return s;
    }

    private static void setNext(Context c, JSONObject t) throws JSONException {
        Set<Integer> days = new HashSet<>();
        JSONArray d = t.getJSONArray("days");
        for (int i = 0; i < d.length(); i++) days.add(d.getInt(i));
        NextAlarm n = NextAlarm.after(System.currentTimeMillis(), ZoneId.systemDefault(), t.getString("date"), t.getString("time"), t.getInt("lead"), days, t.optBoolean("monthly"), off(t));
        if (n != null) setFor(c, t, n.at, intent(c, RING, t.getString("id"), n.date, t.getString("title")));
    }

    private static boolean exact(Context c) { return Build.VERSION.SDK_INT < 31 || alarms(c).canScheduleExactAlarms(); }

    private static void setFor(Context c, JSONObject t, long at, PendingIntent p) {
        if (t != null && t.optInt("pri", 1) >= Alerts.URGENT) setClock(c, at, p); else set(c, at, p);
    }

    /** An alarm clock, which Android rings on time even while the phone saves power. It shows the alarm icon. */
    static void setClock(Context c, long at, PendingIntent p) {
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        if (exact(c)) alarms(c).setAlarmClock(new AlarmManager.AlarmClockInfo(at, open), p); else set(c, at, p);
    }

    static void set(Context c, long at, PendingIntent p) {
        AlarmManager m = alarms(c);
        if (exact(c)) m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
        else m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
    }

    static AlarmManager alarms(Context c) { return c.getSystemService(AlarmManager.class); }

    /** The data URI makes each task and action a distinct PendingIntent. */
    static PendingIntent intent(Context c, String action, String id, String date, String title) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction(action).setData(Uri.fromParts("dusk", id, null)).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("id", id).putExtra("date", date).putExtra("title", title);
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static synchronized void handle(Context c, String action, String id, String date, String title) throws JSONException {
        if (action.startsWith(PLAIN)) { // "plain1" to "plain3": tests
            int pri = action.charAt(PLAIN.length()) - '0';
            String body = pri == Alerts.URGENT ? "Urgent tasks ring like this until you answer." : pri == Alerts.IMPORTANT ? "Important tasks sound like this, even on silent." : "Normal tasks sound like this.";
            Alerts.show(c, id, "", title, body, pri, false);
            return;
        }
        if (action.equals(FOCUS_END)) {
            focusDue(c);
            return;
        }
        if (action.equals(STOP)) {
            if (id.equals(Alerts.FOCUS) && focusLeft(c) < 2000) focus(c, 0, 0); // never a timer started since
            Alerts.cancel(c, id);
            return;
        }
        JSONObject t = find(c, id);
        if (action.equals(RING) || action.equals(SNOOZED)) {
            if (t == null) return;
            if (!off(t).contains(date)) Alerts.show(c, id, date, t.getString("title"), t.optString("body"), Math.max(1, Math.min(3, t.optInt("pri", 1))), !t.optBoolean("plain"));
            if (action.equals(RING)) setNext(c, t);
        } else if (action.equals(SNOOZE)) {
            Alerts.cancel(c, id);
            setFor(c, t, System.currentTimeMillis() + 600_000, intent(c, SNOOZED, id, date, title));
        } else if (action.equals(DONE)) {
            Alerts.cancel(c, id);
            JSONArray pending = new JSONArray(Store.read(c, Store.PENDING, "[]"));
            Store.write(c, Store.PENDING, pending.put(new JSONObject().put("id", id).put("date", date)).toString());
            JSONArray all = schedule(c);
            for (int i = 0; i < all.length(); i++)
                if (all.getJSONObject(i).getString("id").equals(id)) all.getJSONObject(i).getJSONArray("off").put(date);
            Store.write(c, Store.SCHEDULE, all.toString());
        }
    }

    // ---------- focus timer ----------
    // The file holds the end by the phone's clock, then by its uptime and the number of the boot that belongs to.
    // Uptime ignores clock changes. The end stays there until the alarm is dismissed, so it is never lost on the way.

    private static PendingIntent focusAlarm(Context c) { return intent(c, FOCUS_END, Alerts.FOCUS, "", "Focus complete"); }

    private static String boot(Context c) { return Integer.toString(Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, 0)); }

    private static long[] focusTimes(Context c) {
        String[] p = Store.read(c, Store.FOCUS, "0").trim().split(" ");
        try {
            long end = Long.parseLong(p[0]);
            return new long[]{end, p.length > 2 && p[2].equals(boot(c)) ? Long.parseLong(p[1]) : SystemClock.elapsedRealtime() + end - System.currentTimeMillis()};
        } catch (NumberFormatException e) { return new long[]{0, 0}; }
    }

    /** When the focus timer ends or ended, or 0 without one. */
    static long focusEnd(Context c) { return focusTimes(c)[0]; }

    static long focusLeft(Context c) { return focusTimes(c)[1] - SystemClock.elapsedRealtime(); }

    /** Starts, pauses or ends the focus countdown. Pass 0 for whichever does not apply. */
    static synchronized void focus(Context c, long end, long pausedLeft) {
        if (end > 0) {
            Store.write(c, Store.FOCUS, end + " " + (SystemClock.elapsedRealtime() + end - System.currentTimeMillis()) + " " + boot(c));
            setClock(c, end, focusAlarm(c));
            Alerts.clear(c.getSystemService(NotificationManager.class), Alerts.FOCUS); // from the timer before
        } else focusDone(c);
        if (pausedLeft > 0) Alerts.paused(c, pausedLeft); else Alerts.clearCountdown(c);
        AlarmService.focusChanged(c, end > 0);
    }

    static synchronized void focusDone(Context c) {
        Store.write(c, Store.FOCUS, "0");
        alarms(c).cancel(focusAlarm(c));
    }

    /** The timer is over: from the service, the alarm clock or a restart, whichever notices first. Rings once. */
    static synchronized void focusDue(Context c) {
        long end = focusEnd(c), late = -focusLeft(c);
        if (end <= 0 || late < -1000 || Alerts.FOCUS.equals(AlarmService.current)) return;
        Log.i("Duskwarden", "Focus timer ended, noticed after " + late + " ms");
        // Far too late, or late with someone already looking at the phone: say so instead of a sudden alarm.
        if (late > 900_000 || late > 60_000 && c.getSystemService(PowerManager.class).isInteractive() && !c.getSystemService(KeyguardManager.class).isKeyguardLocked()) {
            focusLate(c, end, "Your phone held Duskwarden back. Open Focus to fix it.");
            return;
        }
        Alerts.clearCountdown(c);
        int alert = focusAlert(c);
        if (alert != Alerts.URGENT) { // one alert and done; the urgent alarm keeps the timer until it is dismissed
            focusDone(c);
            AlarmService.focusChanged(c, false);
        }
        Alerts.show(c, Alerts.FOCUS, "", "Focus complete", "Well done. Take a short break.", alert, false);
    }

    private static void focusLate(Context c, long end, String why) {
        focusDone(c);
        Alerts.clearCountdown(c);
        AlarmService.focusChanged(c, false);
        Alerts.show(c, Alerts.FOCUS, "", "Focus ended at " + DateFormat.getTimeFormat(c).format(new Date(end)), why, MainActivity.showing ? Alerts.INFO : Alerts.NORMAL, false);
    }

    /** How the end of a timer sounds: like a normal, important or urgent task. */
    static int focusAlert(Context c) {
        String s = Store.read(c, Store.FOCUS_ALERT, "").trim();
        return s.equals("1") ? Alerts.NORMAL : s.equals("3") ? Alerts.URGENT : Alerts.IMPORTANT;
    }

    static void testFocus(Context c) { focus(c, System.currentTimeMillis() + 5000, 0); }

    /** After a restart, an update or a clock change, picks a running focus timer up again. */
    static synchronized void restoreFocus(Context c, boolean restarted) {
        long end = focusEnd(c);
        if (end <= 0 || Alerts.FOCUS.equals(AlarmService.current)) return;
        long now = System.currentTimeMillis();
        end = now + focusLeft(c);
        if (end > now) focus(c, end, 0);
        else if (now - end > 60_000) focusLate(c, end, restarted ? "Your phone was off at that time." : "Duskwarden could not run at that time.");
        else focusDue(c);
    }

    /** Returns tasks ticked off from notifications since the last call. */
    static synchronized String drain(Context c) {
        String s = Store.read(c, Store.PENDING, "[]");
        if (!s.equals("[]")) Store.write(c, Store.PENDING, "[]");
        return s;
    }

    static void updated(Context c) {
        Alerts.show(c, "updated", "", "Duskwarden is up to date", "Version " + BuildConfig.VERSION_NAME + " is installed. Tap to open it.", Alerts.INFO, false);
    }
}
