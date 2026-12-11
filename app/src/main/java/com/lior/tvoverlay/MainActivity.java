package com.lior.tvoverlay;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Simple TV screen: status, address of the control panel, start / stop. */
public class MainActivity extends Activity {

    private TextView status;
    private TextView address;
    private TextView help;
    private Button permBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(48), dp(32), dp(48), dp(32));
        root.setBackgroundColor(Color.rgb(20, 24, 38));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView title = text("TV Overlay – פרסומות מעל כל אפליקציה", 30, Color.WHITE);
        root.addView(title);

        status = text("", 20, Color.rgb(255, 200, 80));
        status.setPadding(0, dp(16), 0, 0);
        root.addView(status);

        address = text("", 26, Color.rgb(120, 220, 255));
        address.setPadding(0, dp(16), 0, dp(16));
        root.addView(address);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.START);

        Button start = button("▶ הפעל");
        start.setOnClickListener(v -> {
            startForegroundService(new Intent(this, OverlayService.class));
            v.postDelayed(this::refresh, 600);
        });
        Button show = button("הצג עכשיו");
        show.setOnClickListener(v -> startForegroundService(
                new Intent(this, OverlayService.class).setAction(OverlayService.ACTION_SHOW)));
        Button stop = button("■ עצור");
        stop.setOnClickListener(v -> {
            startService(new Intent(this, OverlayService.class).setAction(OverlayService.ACTION_STOP));
            v.postDelayed(this::refresh, 600);
        });
        permBtn = button("הפעל הרשאה (בלי מחשב)");
        permBtn.setOnClickListener(v -> selfGrant());

        row.addView(start);
        row.addView(show);
        row.addView(stop);
        row.addView(permBtn);
        root.addView(row);

        help = text("", 17, Color.rgb(200, 205, 220));
        help.setPadding(0, dp(20), 0, 0);
        root.addView(help);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
        start.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Settings.canDrawOverlays(this) && !OverlayService.running) {
            startForegroundService(new Intent(this, OverlayService.class));
        }
        getWindow().getDecorView().postDelayed(this::refresh, 600);
    }

    private void refresh() {
        boolean perm = Settings.canDrawOverlays(this);
        String ip = NetUtil.localIp();
        status.setText((perm ? "✔ הרשאת תצוגה מעל אפליקציות: קיימת" : "✖ חסרה הרשאת תצוגה מעל אפליקציות")
                + "\n" + (OverlayService.running ? "✔ השירות פועל" : "✖ השירות כבוי"));
        address.setText("ניהול מהטלפון / מחשב:\nhttp://" + (ip == null ? "<כתובת IP>" : ip)
                + ":" + OverlayService.PORT);
        permBtn.setVisibility(perm ? View.GONE : View.VISIBLE);
        help.setText(perm
                ? "פתח את הכתובת למעלה בדפדפן בטלפון או במחשב שמחוברים לאותה רשת, "
                + "העלה תמונות / סרטוני MP4, בחר מיקום ותזמון – ואז פשוט פתח את VLC / STINGTV. "
                + "הפרסומות יוצגו מעל האפליקציה. השירות עולה אוטומטית אחרי הפעלה מחדש של הממיר."
                : "צריך להפעיל פעם אחת את ההרשאה 'תצוגה מעל אפליקציות'. בלי מחשב:\n"
                + "1. הגדרות ← העדפות מכשיר ← מידע ← לחיצה 7 פעמים על 'Build' (מצב מפתחים)\n"
                + "2. הגדרות ← העדפות מכשיר ← אפשרויות מפתחים ← הפעל 'USB debugging'\n"
                + "3. חזור לכאן ולחץ 'הפעל הרשאה (בלי מחשב)'\n"
                + "4. כשמופיע 'Allow USB debugging?' – סמן 'Always allow' ולחץ OK\n\n"
                + "אם זה לא עובד – ממחשב באותה רשת:\n"
                + "   adb connect " + (ip == null ? "<IP>" : ip) + "\n"
                + "   adb shell appops set " + getPackageName() + " SYSTEM_ALERT_WINDOW allow"
                + (lastGrant == null ? "" : "\n\nתוצאה אחרונה: " + lastGrant));
    }

    private volatile String lastGrant;

    private void selfGrant() {
        permBtn.setEnabled(false);
        permBtn.setText("מתחבר… אשר את החלון בטלוויזיה");
        new Thread(() -> {
            String r = AdbSelfGrant.run(getApplicationContext());
            runOnUiThread(() -> {
                lastGrant = r;
                permBtn.setEnabled(true);
                permBtn.setText("הפעל הרשאה (בלי מחשב)");
                if (Settings.canDrawOverlays(this)) {
                    startForegroundService(new Intent(this, OverlayService.class));
                } else {
                    askPermission(); // some TVs do have the settings screen
                }
                getWindow().getDecorView().postDelayed(this::refresh, 800);
            });
        }).start();
    }

    private void askPermission() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            } catch (Exception e2) {
                refresh(); // no settings screen on this TV – the adb instructions are shown
            }
        }
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTextIsSelectable(false);
        return t;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        b.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(12));
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
