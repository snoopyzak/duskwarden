package io.github.snoopyzak.duskwarden;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import org.json.JSONException;

public final class AlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        try { Reminders.handle(c, i.getAction(), i.getStringExtra("id"), i.getStringExtra("date"), i.getStringExtra("title")); }
        catch (JSONException e) { Log.e("Duskwarden", "Reminder failed", e); }
    }
}
