package replay;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.HashMap;

/** Reduced public layout fragments only. Counts actions on the fixture side, independent of Toolbox. */
public class Page extends Activity {
    private final HashMap<Integer, View> views = new HashMap<>();
    private FrameLayout screen, panel;
    private View target;
    private float sx, sy;
    private long start, shown, showLabel;
    private int hits, wrong, generation;
    private String mode;
    private boolean down;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        screen = new FrameLayout(this);
        setContentView(screen);
        open(getIntent());
    }
    @Override public void onNewIntent(Intent i) { super.onNewIntent(i); open(i); }

    private void open(Intent i) {
        int epoch = ++generation;
        start = SystemClock.uptimeMillis(); hits = wrong = 0; target = null;
        screen.removeAllViews(); views.clear();
        mode = i.getStringExtra("mode");
        if (mode == null) mode = "normal";
        String next = i.getStringExtra("next");
        if (next != null) {
            screen.postDelayed(() -> {
                if (epoch == generation) { Intent j = new Intent(i).setClassName(this, getPackageName()+next); j.removeExtra("next"); startActivity(j); }
            }, 4700);
        }
        if (next != null) return;
        screen.postDelayed(() -> {
            if (epoch != generation) return;
            shown = SystemClock.uptimeMillis();
            showLabel = shown + (mode.equals("silent") ? 4300 : 0);
            panel = new FrameLayout(this);
            screen.addView(panel);
            String sample = i.getStringExtra("sample");
            switch (sample) {
                // SNAPSHOTS
                default:
                    scale(720,1280);
                    add(1,-1,10,140,600,200,"android.widget.FrameLayout",null,null,false,false);
                    add(2,1,30,165,80,60,"android.widget.TextView","广告",null,false,false);
                    add(3,1,300,165,200,60,"android.widget.TextView","跳过 3",null,true,false);
                    add(4,1,520,165,70,70,"android.widget.ImageView",null,"关闭",true,false);
            }
            if (getPackageName().equals("com.tencent.mm")) {
                add(901,-1,Math.round(605/sx),Math.round(58/sy),Math.round(95/sx),Math.round(58/sy),
                    "android.widget.ImageButton",null,"关闭",true,false);
            }
            if (mode.startsWith("guard")) {
                TextView label = new TextView(this); label.setText(mode.substring(5));
                screen.addView(label, new FrameLayout.LayoutParams(600,100));
            }
            if (mode.equals("replace")) screen.postDelayed(() -> {
                if (epoch == generation && target != null) {
                    target.setContentDescription("确认支付");
                    target.setOnClickListener(v -> mistake());
                }
            }, 150);
            if (mode.equals("silent")) panel.postDelayed(panel::invalidate,4300);
            if (mode.equals("switch")) panel.postDelayed(() -> {
                if (epoch == generation) startActivity(new Intent().setClassName(this,"com.tencent.mm.ui.LauncherUI")
                    .putExtra("sample","chat").putExtra("mode","guard登录"));
            },150);
            Log.i("SkipReplay", "shown " + sample + " " + mode);
        }, i.getIntExtra("delay",100));
    }

    private void scale(int w, int h) {
        sx = screen.getWidth()/(float)w;
        sy = screen.getHeight()/(float)h;
    }

    private void add(int id, int pid, int x, int y, int w, int h, String name, String text, String desc,
                     boolean click, boolean isTarget) {
        FrameLayout parent = (FrameLayout)views.getOrDefault(pid, panel);
        int px = parent == panel ? 0 : ((int[])parent.getTag())[0];
        int py = parent == panel ? 0 : ((int[])parent.getTag())[1];
        FrameLayout node = new FrameLayout(this) {
            @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                info.setClassName(name);
                if (!isTarget || SystemClock.uptimeMillis() >= showLabel) {
                    if (text != null) info.setText(text);
                } else info.setContentDescription(null);
            }
        };
        views.put(id,node);
        node.setTag(new int[] {x, y});
        node.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        node.setContentDescription(desc);
        node.setBackgroundColor(isTarget ? 0x8877bb99 : 0x05000000);
        if (isTarget) target=node;
        if (click) node.setOnClickListener(v -> {
            if (isTarget || target != null && target.getParent()==v) accept(); else mistake();
        });
        if (isTarget && mode.equals("hidden")) node.setVisibility(View.INVISIBLE);
        if (isTarget && mode.equals("disabled")) node.setEnabled(false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.max(1,Math.round(w*sx)),Math.max(1,Math.round(h*sy)));
        lp.leftMargin=Math.round((x-px)*sx); lp.topMargin=Math.round((y-py)*sy);
        parent.addView(node,lp);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getAction()==MotionEvent.ACTION_DOWN) down=true;
        if (e.getAction()==MotionEvent.ACTION_UP && down) {
            down=false;
            Rect bounds = new Rect();
            if (target != null && target.getGlobalVisibleRect(bounds) && bounds.contains((int)e.getX(),(int)e.getY())) accept();
            else mistake();
        }
        return true;
    }
    private void mistake() { Log.i("SkipReplay","wrong="+(++wrong)); }
    private void accept() {
        hits++;
        if (mode.startsWith("guard") || mode.matches("switch|hidden|disabled|replace")) { mistake(); return; }
        if (!mode.equals("sticky")) screen.removeView(panel);
        long time=SystemClock.uptimeMillis();
        Log.i("SkipReplay","hits="+hits+" removed="+(!panel.isAttachedToWindow())+" ms="+(time-start)+" visible="+(time-shown));
    }
}
