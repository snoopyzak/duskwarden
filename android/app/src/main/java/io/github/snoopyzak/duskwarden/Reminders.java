package io.github.snoopyzak.duskwarden;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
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
    static final String RING = "ring", SNOOZED = "snoozed", DONE = "done", SNOOZE = "snooze", PLAIN = "plain";
    private static final String CHANNEL = "reminders";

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
        NotificationManager m = c.getSystemService(NotificationManager.class);
        if (action.equals(PLAIN)) { show(c, id, "", title, "Duskwarden", false); return; }
        JSONObject t = find(c, id);
        if (action.equals(RING) || action.equals(SNOOZED)) {
            if (t == null) return;
            if (!off(t).contains(date)) show(c, id, date, t.getString("title"), t.optString("body"), !t.optBoolean("plain"));
            if (action.equals(RING)) setNext(c, t);
        } else if (action.equals(SNOOZE)) {
            m.cancel(id, 1);
            set(c, System.currentTimeMillis() + 600_000, intent(c, SNOOZED, id, date, title));
        } else if (action.equals(DONE)) {
            m.cancel(id, 1);
            JSONArray pending = new JSONArray(Store.read(c, Store.PENDING, "[]"));
            Store.write(c, Store.PENDING, pending.put(new JSONObject().put("id", id).put("date", date)).toString());
            JSONArray all = schedule(c);
            for (int i = 0; i < all.length(); i++)
                if (all.getJSONObject(i).getString("id").equals(id)) all.getJSONObject(i).getJSONArray("off").put(date);
            Store.write(c, Store.SCHEDULE, all.toString());
        }
    }

    /** Returns tasks ticked off from notifications since the last call. */
    static synchronized String drain(Context c) {
        String s = Store.read(c, Store.PENDING, "[]");
        if (!s.equals("[]")) Store.write(c, Store.PENDING, "[]");
        return s;
    }

    static void updated(Context c) {
        show(c, "updated", "", "Duskwarden is up to date", "Version " + BuildConfig.VERSION_NAME + " is installed. Tap to open it.", false);
    }

    private static void show(Context c, String id, String date, String title, String body, boolean actions) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Task reminders", NotificationManager.IMPORTANCE_HIGH);
        ch.enableVibration(true);
        m.createNotificationChannel(ch);
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notify).setColor(0xFF1D7A66)
                .setContentTitle(title).setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body))
                .setCategory(Notification.CATEGORY_REMINDER).setContentIntent(open).setAutoCancel(true);
        if (actions) b.addAction(new Notification.Action.Builder(null, "Done", intent(c, DONE, id, date, title)).build())
                .addAction(new Notification.Action.Builder(null, "Snooze 10 min", intent(c, SNOOZE, id, date, title)).build());
        m.notify(id, 1, b.build());
    }
}
