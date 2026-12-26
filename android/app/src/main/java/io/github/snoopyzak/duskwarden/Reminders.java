package io.github.snoopyzak.duskwarden;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import java.time.ZoneId;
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
        if (n != null) set(c, n.at, intent(c, RING, t.getString("id"), n.date, t.getString("title")));
    }

    static void set(Context c, long at, PendingIntent p) {
        AlarmManager m = alarms(c);
        if (Build.VERSION.SDK_INT < 31 || m.canScheduleExactAlarms()) m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
        else m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
    }

    static AlarmManager alarms(Context c) { return c.getSystemService(AlarmManager.class); }

    /** The data URI makes each task and action a distinct PendingIntent. */
    static PendingIntent intent(Context c, String action, String id, String date, String title) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction(action).setData(Uri.fromParts("dusk", id, null))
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
            Store.write(c, Store.FOCUS, "0");
            Alerts.clearCountdown(c);
            Alerts.show(c, id, "", title, "Well done. Take a short break.", Alerts.URGENT, false);
            return;
        }
        if (action.equals(STOP)) { Alerts.cancel(c, id); return; }
        JSONObject t = find(c, id);
        if (action.equals(RING) || action.equals(SNOOZED)) {
            if (t == null) return;
            if (!off(t).contains(date)) Alerts.show(c, id, date, t.getString("title"), t.optString("body"), Math.max(1, Math.min(3, t.optInt("pri", 1))), !t.optBoolean("plain"));
            if (action.equals(RING)) setNext(c, t);
        } else if (action.equals(SNOOZE)) {
            Alerts.cancel(c, id);
            set(c, System.currentTimeMillis() + 600_000, intent(c, SNOOZED, id, date, title));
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

    private static PendingIntent focusEnd(Context c) { return intent(c, FOCUS_END, Alerts.FOCUS, "", "Focus complete"); }

    /** Starts, pauses or ends the focus countdown. Pass 0 for whichever does not apply. */
    static synchronized void focus(Context c, long end, long pausedLeft) {
        Store.write(c, Store.FOCUS, Long.toString(end));
        if (end > 0) set(c, end, focusEnd(c)); else alarms(c).cancel(focusEnd(c));
        if (end > System.currentTimeMillis() || pausedLeft > 0) Alerts.countdown(c, end, pausedLeft); else Alerts.clearCountdown(c);
    }

    static void testFocus(Context c) { set(c, System.currentTimeMillis() + 5000, focusEnd(c)); }

    /** After a reboot or an update, picks a running focus timer up again. */
    static void restoreFocus(Context c) {
        long end = Long.parseLong(Store.read(c, Store.FOCUS, "0"));
        if (end > System.currentTimeMillis()) focus(c, end, 0);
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
