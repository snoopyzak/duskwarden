package io.github.snoopyzak.duskwarden;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.json.JSONException;

public final class MainActivity extends Activity {
    private static final int PICK = 1, EXPORT = 2;
    static volatile boolean showing;
    private static final String[][] AUTOSTART = {
            {"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"},
            {"com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
            {"com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
            {"com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"},
            {"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"}};
    private FrameLayout root;
    private WebView web;
    private ValueCallback<Uri[]> picked;
    private String exportText, shared, shortcut;

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved == null) readIntent(getIntent());
        else { shared = saved.getString("shared"); shortcut = saved.getString("shortcut"); }
        root = new FrameLayout(this);
        web = new WebView(this);
        root.addView(web);
        // Keep the page clear of the system bars, the camera cutout and the keyboard.
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, in) -> {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        String[] last = Store.read(this, Store.PAINT, "#0B1319 dark").split(" "); // the theme used last time
        paint(Color.parseColor(last[0]), last[1].equals("light"));
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setBlockNetworkLoads(true); // only Updater goes online, never the page
        Updater.listen(o -> runOnUiThread(() -> { if (!isDestroyed()) web.evaluateJavascript("onUpdate(" + o + ")", null); }));
        Alerts.createChannels(this);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (picked != null) picked.onReceiveValue(null);
                picked = cb;
                boolean image = p.getAcceptTypes().length > 0 && p.getAcceptTypes()[0].startsWith("image");
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(image ? "image/*" : "*/*");
                try { startActivityForResult(i, PICK); }
                catch (ActivityNotFoundException e) { picked = null; return false; }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Native");
        web.loadUrl("file:///android_asset/index.html");
        if (Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::back);
    }

    /** Gives the system bars and the space behind the page the colour of the current theme. */
    private void paint(int back, boolean light) {
        root.setBackgroundColor(back);
        web.setBackgroundColor(back);
        getWindow().setStatusBarColor(back);
        getWindow().setNavigationBarColor(back);
        int dark = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR, now = root.getSystemUiVisibility();
        if (Build.VERSION.SDK_INT >= 30) {
            int bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(light ? bars : 0, bars);
        } else root.setSystemUiVisibility(light ? now | dark : now & ~dark);
    }

    /** Android may restart this screen before the page has taken what was shared with it. */
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("shared", shared);
        out.putString("shortcut", shortcut);
    }

    private void readIntent(Intent i) {
        if ("task".equals(i.getAction()) || "note".equals(i.getAction())) shortcut = i.getAction();
        if (Intent.ACTION_SEND.equals(i.getAction())) shared = i.getStringExtra(Intent.EXTRA_TEXT);
    }

    private void back() {
        web.evaluateJavascript("window.goBack ? goBack() : false", r -> { if (!"true".equals(r)) moveTaskToBack(true); });
    }

    @Override public void onBackPressed() { back(); }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); readIntent(i); }

    /** Also runs when the notification shade closes, so "Done" shows at once. */
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) web.evaluateJavascript("window.appResume && appResume()", null);
    }

    @Override protected void onResume() { super.onResume(); showing = true; AlarmService.silence(); }

    @Override protected void onPause() { showing = false; super.onPause(); }

    private void settings(Intent i) {
        runOnUiThread(() -> {
            try { startActivity(i); }
            catch (ActivityNotFoundException e) { Toast.makeText(this, "Open your phone's settings for Duskwarden", Toast.LENGTH_LONG).show(); }
        });
    }

    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (code == PICK && picked != null) {
            picked.onReceiveValue(uri == null ? null : new Uri[]{uri});
            picked = null;
        } else if (code == EXPORT && uri != null && exportText != null) {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                out.write(exportText.getBytes(StandardCharsets.UTF_8));
                Toast.makeText(this, "Backup saved", Toast.LENGTH_SHORT).show();
            } catch (IOException e) { Toast.makeText(this, "Backup failed", Toast.LENGTH_LONG).show(); }
            exportText = null;
        }
    }

    /** Called from app.js. The page is bundled with the app and no other page can load. */
    private final class Bridge {
        @JavascriptInterface public String load() { return Store.read(MainActivity.this, Store.STATE, ""); }
        @JavascriptInterface public void save(String s) { Store.write(MainActivity.this, Store.STATE, s); }
        @JavascriptInterface public void sync(String s) throws JSONException { Reminders.sync(MainActivity.this, s); }
        @JavascriptInterface public void paint(String back, boolean light) {
            int color = Color.parseColor(back);
            Store.write(MainActivity.this, Store.PAINT, back + (light ? " light" : " dark"));
            runOnUiThread(() -> MainActivity.this.paint(color, light));
        }
        @JavascriptInterface public String drain() { return Reminders.drain(MainActivity.this); }
        @JavascriptInterface public String takeShare() { String s = shared; shared = null; return s == null ? "" : s; }
        @JavascriptInterface public String takeShortcut() { String s = shortcut; shortcut = null; return s == null ? "" : s; }
        @JavascriptInterface public String version() { return BuildConfig.VERSION_NAME; }
        @JavascriptInterface public void checkUpdate() { Updater.check(); }
        @JavascriptInterface public void installUpdate() { Updater.install(MainActivity.this); }
        @JavascriptInterface public boolean canInstall() { return getPackageManager().canRequestPackageInstalls(); }
        @JavascriptInterface public void openInstallSettings() {
            settings(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", getPackageName(), null)));
        }
        @JavascriptInterface public boolean canNotify() { return getSystemService(NotificationManager.class).areNotificationsEnabled(); }
        @JavascriptInterface public void openNotifySettings() {
            settings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
        /** What would stop alerts from being noticed: "silent", "notify" or "alarm" volume at zero, "screen" for no full-screen alarms,
         * "dnd" for total silence, "exact" for no alarms on time, "battery" when the phone may stop the app. */
        @JavascriptInterface public String alertProblems() {
            AudioManager a = getSystemService(AudioManager.class);
            StringBuilder s = new StringBuilder();
            if (a.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) s.append("silent ");
            else if (a.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0) s.append("notify ");
            if (a.getStreamVolume(AudioManager.STREAM_ALARM) <= a.getStreamMaxVolume(AudioManager.STREAM_ALARM) / 4) s.append("alarm ");
            if (Build.VERSION.SDK_INT >= 34 && !getSystemService(NotificationManager.class).canUseFullScreenIntent()) s.append("screen ");
            if (getSystemService(NotificationManager.class).getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_NONE) s.append("dnd ");
            if (Build.VERSION.SDK_INT >= 31 && !Reminders.alarms(MainActivity.this).canScheduleExactAlarms()) s.append("exact ");
            if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())
                    || Build.VERSION.SDK_INT >= 28 && getSystemService(ActivityManager.class).isBackgroundRestricted()) s.append("battery ");
            return s.toString();
        }
        @JavascriptInterface public void openSoundSettings() { settings(new Intent(Settings.ACTION_SOUND_SETTINGS)); }
        @JavascriptInterface public void openFullScreenSettings() {
            if (Build.VERSION.SDK_INT >= 34) settings(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.fromParts("package", getPackageName(), null)));
        }
        @JavascriptInterface public void openExactSettings() {
            if (Build.VERSION.SDK_INT >= 31) settings(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", getPackageName(), null)));
        }
        /** Asks to run without battery limits, or opens the app's page when it was restricted by hand. */
        @SuppressLint("BatteryLife")
        @JavascriptInterface public void askBattery() {
            boolean free = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
            settings(new Intent(free ? Settings.ACTION_APPLICATION_DETAILS_SETTINGS : Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", getPackageName(), null)));
        }
        @JavascriptInterface public String maker() { return Build.MANUFACTURER.toLowerCase(Locale.ROOT); }
        /** Opens the maker's own list of apps that may run, or the app's page if this phone keeps it elsewhere. */
        @JavascriptInterface public void openAutostart() {
            runOnUiThread(() -> {
                for (String[] p : AUTOSTART) {
                    try { startActivity(new Intent().setClassName(p[0], p[1])); return; }
                    catch (ActivityNotFoundException | SecurityException e) { /* not this maker */ }
                }
                settings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            });
        }
        @JavascriptInterface public void vibrate(int ms) {
            getSystemService(Vibrator.class).vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        }
        @JavascriptInterface public void askNotify() {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0));
        }
        @JavascriptInterface public void test(int pri) {
            Reminders.set(MainActivity.this, System.currentTimeMillis() + 5000, Reminders.intent(MainActivity.this, Reminders.PLAIN + Math.max(1, Math.min(3, pri)), "test", "", "Test alert"));
        }
        @JavascriptInterface public void focus(double end) { Reminders.focus(MainActivity.this, (long) end, 0); }
        @JavascriptInterface public void pauseFocus(double left) { Reminders.focus(MainActivity.this, 0, (long) left); }
        /** When the running timer ends by the phone's clock now, which may have been changed since it started. */
        @JavascriptInterface public double focusEnd() {
            return Reminders.focusEnd(MainActivity.this) > 0 ? System.currentTimeMillis() + Reminders.focusLeft(MainActivity.this) : 0;
        }
        @JavascriptInterface public void focusAlert(int pri) { Store.write(MainActivity.this, Store.FOCUS_ALERT, Integer.toString(pri)); }
        @JavascriptInterface public void testFocus() { Reminders.testFocus(MainActivity.this); }
        @JavascriptInterface public boolean focusRinging() { return Alerts.FOCUS.equals(AlarmService.current); }
        @JavascriptInterface public void dismissFocus() {
            Reminders.focus(MainActivity.this, 0, 0);
            Alerts.cancel(MainActivity.this, Alerts.FOCUS);
        }
        @JavascriptInterface public void exportFile(String name, String text) {
            runOnUiThread(() -> {
                exportText = text;
                try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, name), EXPORT); }
                catch (ActivityNotFoundException e) { Toast.makeText(MainActivity.this, "No file app found", Toast.LENGTH_LONG).show(); }
            });
        }
    }
}
