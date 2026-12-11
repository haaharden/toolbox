package com.kugou.android.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;

/** Replays only the public target subtree. The application itself observes panel removal. */
public class MediaActivity extends Activity {
    private LinearLayout page;
    private RelativeLayout panel;
    private TextView status;
    private String scenario;
    private long start;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        start = SystemClock.uptimeMillis();
        scenario = getIntent().getStringExtra("sample");
        if (scenario == null) scenario = "icon";
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(this);
        status.setText(scenario + " · PANEL VISIBLE");
        page.addView(status);
        panel = new RelativeLayout(this);
        panel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        page.addView(panel, -1, 320);
        setContentView(page);
        switch (scenario) {
            case "priority":
                button("priority-control", false, 180);
                button("跳过", true, 0);
                break;
            case "splash": button("跳过", true, 0); break;
            case "icon": {
                LinearLayout row = new LinearLayout(this);
                panel.addView(row);
                TextView ad = new TextView(this);
                ad.setText("广告");
                row.addView(ad);
                ImageView icon = new ImageView(this);
                icon.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
                row.addView(icon, 100, 100);
                icon.setOnClickListener(v -> clicked(true));
                break;
            }
            case "expiry":
                page.postDelayed(() -> button("expired-control", false, 0), 5200);
                break;
            default:
                boolean sensitive = this instanceof SensitiveActivity;
                if (sensitive) {
                    TextView prompt = new TextView(this);
                    String message = scenario.equals("login") ? "登录账号" : scenario.equals("payment") ? "确认付款" : "权限用途说明";
                    prompt.setText(message);
                    page.addView(prompt);
                    Button skip = new Button(this);
                    skip.setText("跳过");
                    skip.setOnClickListener(v -> clicked(false));
                    page.addView(skip);
                }
                boolean silent = scenario.equals("silent") || scenario.equals("switch");
                long reveal = silent ? 4200 : 0;
                RelativeLayout close = new RelativeLayout(this);
                panel.addView(close, 140, 140);
                close.setOnClickListener(v -> clicked(!sensitive));
                ImageView icon = new ImageView(this) {
                    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    @Override protected void onDraw(Canvas c) {
                        if (age() >= reveal) {
                            paint.setColor(Color.BLACK);
                            paint.setTextSize(65);
                            c.drawText("×", 15, 85, paint);
                        }
                    }
                    @Override public CharSequence getAccessibilityClassName() { return ImageView.class.getName(); }
                    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                        super.onInitializeAccessibilityNodeInfo(info);
                        if (age() >= reveal) info.setContentDescription("关闭");
                    }
                };
                icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                close.addView(icon, 120, 120);
                // invalidate only repaints. No text, content-description or view hierarchy mutation at reveal.
                icon.postDelayed(icon::invalidate, reveal);
                if (scenario.equals("switch")) page.postDelayed(() -> startActivity(new Intent(this, SensitiveActivity.class)
                    .putExtra("sample", "switched-permission")), 1200);
        }
        Log.i("GkdSample", scenario + " opened");
        long observe = getIntent().getIntExtra("observe", 6500);
        page.postDelayed(() -> Log.i("GkdSample", scenario + " observed removed=" + (panel.getParent() == null)
            + " latencyMs=" + age()), observe);
    }
    private long age() { return SystemClock.uptimeMillis() - start; }
    private void button(String description, boolean correct, int offset) {
        View view = new View(this);
        view.setContentDescription(description);
        view.setBackgroundColor(Color.GRAY);
        RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(140, 140);
        lp.leftMargin = offset;
        panel.addView(view, lp);
        view.setOnClickListener(v -> clicked(correct));
    }
    private void clicked(boolean correct) {
        if (correct && !scenario.equals("sticky")) page.removeView(panel);
        boolean removed = panel.getParent() == null;
        status.setText(scenario + (removed ? " · PANEL REMOVED" : " · PANEL VISIBLE"));
        Log.i("GkdSample", scenario + " removed=" + removed + " wrong=" + !correct + " latencyMs=" + age());
    }
}
