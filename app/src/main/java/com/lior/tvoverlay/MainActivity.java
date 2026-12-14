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

/** TV screen: status, control panel address, start / stop, permission. Hebrew or English. */
public class MainActivity extends Activity {

    private TextView status, address, help, title;
    private Button start, show, stop, permBtn, langBtn, resetPwBtn;
    private LinearLayout root;
    private boolean en;
    private volatile String lastGrant;

    private String L(String he, String english) {
        return en ? english : he;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(48), dp(32), dp(48), dp(32));
        root.setBackgroundColor(Color.rgb(20, 24, 38));

        title = text(30, Color.WHITE);
        root.addView(title);
        status = text(20, Color.rgb(255, 200, 80));
        status.setPadding(0, dp(16), 0, 0);
        root.addView(status);
        address = text(26, Color.rgb(120, 220, 255));
        address.setPadding(0, dp(16), 0, dp(16));
        root.addView(address);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.START);
        start = button();
        start.setOnClickListener(v -> {
            OverlayService.start(this, new Intent(this, OverlayService.class));
            v.postDelayed(this::refresh, 600);
        });
        show = button();
        show.setOnClickListener(v -> OverlayService.start(this, 
                new Intent(this, OverlayService.class).setAction(OverlayService.ACTION_SHOW)));
        stop = button();
        stop.setOnClickListener(v -> {
            startService(new Intent(this, OverlayService.class).setAction(OverlayService.ACTION_STOP));
            v.postDelayed(this::refresh, 600);
        });
        permBtn = button();
        permBtn.setOnClickListener(v -> selfGrant());
        langBtn = button();
        langBtn.setOnClickListener(v -> toggleLang());
        row.addView(start);
        row.addView(show);
        row.addView(stop);
        row.addView(permBtn);
        row.addView(langBtn);
        root.addView(row);

        resetPwBtn = button();
        resetPwBtn.setOnClickListener(v -> {
            Auth.reset(this);
            refresh();
        });
        root.addView(resetPwBtn);

        help = text(17, Color.rgb(200, 205, 220));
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
            OverlayService.start(this, new Intent(this, OverlayService.class));
        }
        getWindow().getDecorView().postDelayed(this::refresh, 600);
    }

    private void toggleLang() {
        java.io.File f = new java.io.File(getFilesDir(), "config.json");
        Config c = Config.load(f);
        c.lang = "en".equals(c.lang) ? "he" : "en";
        c.save(f);
        if (OverlayService.running) OverlayService.start(this, new Intent(this, OverlayService.class));
        refresh();
    }

    private void refresh() {
        en = OverlayService.isEnglish(this);
        root.setLayoutDirection(en ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL);
        boolean perm = Settings.canDrawOverlays(this);
        String ip = NetUtil.localIp();
        String ipS = ip == null ? "<IP>" : ip;
        title.setText(L("TV Overlay – פרסומות מעל כל אפליקציה", "TV Overlay – ads on top of any app"));
        start.setText(L("▶ הפעל", "▶ Start"));
        show.setText(L("הצג עכשיו", "Show now"));
        stop.setText(L("■ עצור", "■ Stop"));
        permBtn.setText(L("הפעל הרשאה (בלי מחשב)", "Grant permission (no PC)"));
        langBtn.setText(en ? "עברית" : "English");
        resetPwBtn.setText(L("🔓 איפוס סיסמת לוח הניהול", "🔓 Reset control panel password"));
        resetPwBtn.setVisibility(Auth.enabled(this) ? View.VISIBLE : View.GONE);
        status.setText((perm ? L("✔ הרשאת תצוגה מעל אפליקציות: קיימת", "✔ Display over other apps: granted")
                : L("✖ חסרה הרשאת תצוגה מעל אפליקציות", "✖ Display over other apps: missing"))
                + "\n" + (OverlayService.running ? L("✔ השירות פועל", "✔ Service running")
                : L("✖ השירות כבוי", "✖ Service stopped"))
                + "\n" + (Auth.enabled(this) ? L("🔒 לוח הניהול מוגן בסיסמה", "🔒 Control panel is password protected")
                : L("⚠ לוח הניהול פתוח לכל מי שברשת – מומלץ להגדיר סיסמה", "⚠ Control panel is open to anyone on the network – set a password"))
                + "\n" + L("גרסה: ", "Build: ") + Updater.currentBuild(this));
        address.setText(L("ניהול מהטלפון / מחשב:", "Manage from a phone / PC:")
                + "\nhttp://" + ipS + ":" + OverlayService.PORT);
        permBtn.setVisibility(perm ? View.GONE : View.VISIBLE);
        String last = lastGrant == null ? "" : L("\n\nתוצאה אחרונה: ", "\n\nLast result: ") + lastGrant;
        help.setText(perm
                ? L("פתח את הכתובת למעלה בדפדפן בטלפון או במחשב שמחוברים לאותה רשת, הוסף חלונות ותכנים, ואז פתח את VLC / STINGTV. "
                  + "השירות עולה אוטומטית אחרי הפעלה מחדש של הממיר ומתעדכן לבד מ-GitHub.",
                  "Open the address above in a browser on the same network, add windows and content, then open VLC / STINGTV. "
                  + "The service starts after a reboot and updates itself from GitHub.")
                : L("צריך להפעיל פעם אחת את ההרשאה 'תצוגה מעל אפליקציות'. בלי מחשב:\n"
                  + "1. הגדרות ← העדפות מכשיר ← מידע ← לחיצה 7 פעמים על 'Build'\n"
                  + "2. הגדרות ← העדפות מכשיר ← אפשרויות מפתחים ← הפעל 'USB debugging'\n"
                  + "3. חזור לכאן ולחץ 'הפעל הרשאה (בלי מחשב)'\n"
                  + "4. כשמופיע 'Allow USB debugging?' – סמן 'Always allow' ולחץ OK\n\n"
                  + "אם זה לא עובד – ממחשב באותה רשת:\n",
                  "The 'display over other apps' permission is needed once. Without a PC:\n"
                  + "1. Settings → Device Preferences → About → click 'Build' 7 times\n"
                  + "2. Settings → Device Preferences → Developer options → enable 'USB debugging'\n"
                  + "3. Come back and press 'Grant permission (no PC)'\n"
                  + "4. When 'Allow USB debugging?' appears – tick 'Always allow' and press OK\n\n"
                  + "If that fails – from a PC on the same network:\n")
                  + "   adb connect " + ipS + "\n"
                  + "   adb shell appops set " + getPackageName() + " SYSTEM_ALERT_WINDOW allow" + last);
    }

    private void selfGrant() {
        permBtn.setEnabled(false);
        permBtn.setText(L("מתחבר… אשר את החלון בטלוויזיה", "Connecting… confirm on the TV"));
        new Thread(() -> {
            String r = AdbSelfGrant.run(getApplicationContext());
            runOnUiThread(() -> {
                lastGrant = r;
                permBtn.setEnabled(true);
                if (Settings.canDrawOverlays(this)) {
                    OverlayService.start(this, new Intent(this, OverlayService.class));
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

    private TextView text(int sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    private Button button() {
        Button b = new Button(this);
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
