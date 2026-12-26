package io.github.snoopyzak.duskwarden;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Finds the newest GitHub release, downloads its APK and hands it to Android's installer.
 * Android only accepts it when it is signed with the same key as the installed app.
 */
final class Updater {
    private static final long MAX_BYTES = 100L << 20;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static volatile Consumer<JSONObject> listener = o -> { };

    private record Release(String version, String notes, String url, long size, String sha256) { }

    static void listen(Consumer<JSONObject> l) { listener = l; }

    static void check() {
        WORK.execute(() -> {
            try {
                Release r = latest();
                if (r == null) tell("none");
                else listener.accept(state("ready").put("v", r.version).put("notes", r.notes).put("size", r.size));
            } catch (IOException | JSONException | RuntimeException e) { fail("Could not look for updates. Check your connection.", false, e); }
        });
    }

    static void install(Context c) {
        if (!c.getPackageManager().canRequestPackageInstalls()) { tell("permit"); return; }
        WORK.execute(() -> {
            File apk = new File(c.getCacheDir(), "update.apk");
            try {
                tell("downloading");
                Release r = latest();
                if (r == null) { tell("none"); return; }
                download(r, apk);
                tell("installing");
                hand(c, apk);
            } catch (IOException | JSONException | NoSuchAlgorithmException | RuntimeException e) {
                fail("The download failed. Check your connection and try again.", true, e);
            } finally { apk.delete(); }
        });
    }

    /** Returns null when the installed version is already the newest. */
    private static Release latest() throws IOException, JSONException {
        HttpURLConnection h = open(BuildConfig.UPDATE_URL);
        JSONObject o;
        try (InputStream in = h.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0 && b.size() < 1 << 20; ) b.write(buf, 0, n);
            o = new JSONObject(b.toString("UTF-8"));
        } finally { h.disconnect(); }
        String v = o.getString("tag_name").replaceFirst("^v", "");
        if (!Versions.newer(v, BuildConfig.VERSION_NAME)) return null;
        JSONArray a = o.getJSONArray("assets");
        for (int i = 0; i < a.length(); i++) {
            JSONObject f = a.getJSONObject(i);
            String url = f.getString("browser_download_url");
            if (f.getString("name").endsWith(".apk") && url.startsWith(BuildConfig.DOWNLOAD_PREFIX))
                return new Release(v, o.optString("body").trim(), url, f.getLong("size"), f.optString("digest").replaceFirst("^sha256:", ""));
        }
        return null; // a release whose APK is still uploading
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15_000);
        h.setReadTimeout(30_000);
        h.setRequestProperty("User-Agent", "Duskwarden");
        h.setRequestProperty("Accept", "application/vnd.github+json, */*");
        if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
        return h;
    }

    private static void download(Release r, File to) throws IOException, JSONException, NoSuchAlgorithmException {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        HttpURLConnection h = open(r.url);
        long total = 0;
        int shown = 0;
        try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                sha.update(buf, 0, n);
                total += n;
                if (total > MAX_BYTES) throw new IOException("Update is too large");
                int pct = (int) (total * 100 / Math.max(1, r.size));
                if (pct >= shown + 5) listener.accept(state("downloading").put("pct", shown = pct));
            }
        } finally { h.disconnect(); }
        StringBuilder hex = new StringBuilder();
        for (byte b : sha.digest()) hex.append(String.format("%02x", b));
        if (total != r.size || !(r.sha256.isEmpty() || r.sha256.equals(hex.toString()))) throw new IOException("Download does not match the release");
    }

    private static void hand(Context c, File apk) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        p.setSize(apk.length());
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("app", 0, apk.length())) {
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                s.fsync(out);
            }
            // The installer fills in the result, so this explicit intent has to be mutable.
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Result.class), flags).getIntentSender());
        } catch (IOException | RuntimeException e) { pi.abandonSession(id); throw e; }
    }

    private static JSONObject state(String s) {
        try { return new JSONObject().put("state", s); } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    private static void tell(String s) { listener.accept(state(s)); }

    private static void fail(String msg, boolean asked, Exception e) {
        Log.w("Duskwarden", msg, e);
        try { listener.accept(state("error").put("msg", msg).put("asked", asked)); } catch (JSONException x) { throw new IllegalStateException(x); }
    }

    /** Hears from Android's installer: first a request to confirm, then the outcome. */
    public static final class Result extends BroadcastReceiver {
        @SuppressWarnings("deprecation")
        @Override public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                fail("You cancelled it. Nothing changed.", true, null);
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                fail(status == PackageInstaller.STATUS_FAILURE_STORAGE ? "Your phone is low on space." : "Android could not install it. Your current version still works.", true,
                        new IOException(i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)));
            }
        }
    }
}
