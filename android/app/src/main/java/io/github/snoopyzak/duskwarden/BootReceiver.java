package io.github.snoopyzak.duskwarden;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import org.json.JSONException;

/** Android drops alarms on reboot, update and clock changes, so set them again. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) Reminders.updated(c);
        Reminders.restoreFocus(c, Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()));
        try { Reminders.setAll(c); } catch (JSONException e) { Log.e("Duskwarden", "Could not restore reminders", e); }
    }
}
