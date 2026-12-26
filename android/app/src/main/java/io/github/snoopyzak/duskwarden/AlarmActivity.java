package io.github.snoopyzak.duskwarden;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Date;

/** The full-screen alarm for urgent tasks. The notification makes the sound; this answers it. */
public final class AlarmActivity extends Activity {
    private final Handler timer = new Handler(Looper.getMainLooper());

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        fill();
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); fill(); }

    private void fill() {
        timer.removeCallbacksAndMessages(null);
        boolean focus = Alerts.FOCUS.equals(getIntent().getStringExtra("id"));
        timer.postDelayed(this::finish, focus ? (Alerts.FOCUS_RING + Alerts.FOCUS_PAUSE) * Alerts.FOCUS_ROUNDS : Alerts.RING_FOR);
        if (AlarmService.current != null) closeWhenAnswered();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(dp(28), dp(56), dp(28), dp(40));
        ImageView art = new ImageView(this);
        art.setImageResource(R.drawable.ic_fg);
        GradientDrawable moon = new GradientDrawable();
        moon.setShape(GradientDrawable.OVAL);
        moon.setColor(0xFFDCEBE0);
        art.setBackground(moon);
        art.setClipToOutline(true);
        col.addView(art, new LinearLayout.LayoutParams(dp(170), dp(170)));
        text(col, DateFormat.getTimeFormat(this).format(new Date()), 60, 0xFFEAF4F1, true);
        text(col, focus ? "Focus timer" : "Urgent", 18, 0xFFFF8259, true);
        text(col, getIntent().getStringExtra("title"), 30, 0xFFEAF4F1, true);
        text(col, getIntent().getStringExtra("body"), 17, 0xFFA9BDC1, false);
        View gap = new View(this);
        col.addView(gap, new LinearLayout.LayoutParams(1, dp(28)));
        if (getIntent().getBooleanExtra("actions", false)) {
            button(col, "Done", 0xFF6CF2CB, 0xFF06211A, Reminders.DONE);
            button(col, "Snooze 10 min", 0xFF1C303B, 0xFFEAF4F1, Reminders.SNOOZE);
        }
        button(col, focus ? "Dismiss" : "Stop", 0xFFFF8259, 0xFF2A0D02, Reminders.STOP);
        ScrollView root = new ScrollView(this);
        root.setFillViewport(true);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(getColor(R.color.night));
        root.addView(col);
        setContentView(root);
    }

    /** Closes this screen when the alarm is answered from the notification instead. */
    private void closeWhenAnswered() {
        timer.postDelayed(() -> { if (AlarmService.current == null) finish(); else closeWhenAnswered(); }, 500);
    }

    private void text(LinearLayout to, String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(8), 0, 0);
        to.addView(t);
    }

    private void button(LinearLayout to, String label, int back, int ink, String action) {
        Button b = new Button(this);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(16));
        g.setColor(back);
        b.setBackground(g);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setTextColor(ink);
        b.setOnClickListener(v -> {
            Intent i = getIntent();
            try { Reminders.intent(this, action, i.getStringExtra("id"), i.getStringExtra("date"), i.getStringExtra("title")).send(); }
            catch (PendingIntent.CanceledException e) { Log.w("Duskwarden", "Alarm action failed", e); }
            finish();
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(60));
        p.topMargin = dp(12);
        to.addView(b, p);
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    @Override protected void onDestroy() { timer.removeCallbacksAndMessages(null); super.onDestroy(); }
}
