package io.github.snoopyzak.duskwarden;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Small text files in private storage, written atomically so a crash cannot corrupt them. */
final class Store {
    static final String STATE = "state.json", SCHEDULE = "schedule.json", PENDING = "pending.json", FOCUS = "focus.txt", FOCUS_ALERT = "focus_alert.txt", PAINT = "paint.txt";

    static synchronized String read(Context c, String name, String fallback) {
        try { return new String(new AtomicFile(new File(c.getFilesDir(), name)).readFully(), StandardCharsets.UTF_8); }
        catch (IOException e) { return fallback; }
    }

    static synchronized void write(Context c, String name, String text) {
        AtomicFile f = new AtomicFile(new File(c.getFilesDir(), name));
        FileOutputStream out = null;
        try {
            out = f.startWrite();
            out.write(text.getBytes(StandardCharsets.UTF_8));
            f.finishWrite(out);
        } catch (IOException e) {
            if (out != null) f.failWrite(out);
            throw new IllegalStateException("Could not save " + name, e);
        }
    }
}
