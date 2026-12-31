package org.smsunified.mobile;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Look {
    static final int DEEP = Color.rgb(7, 57, 95);
    static final int CARD = Color.argb(222, 7, 57, 95);
    static final int SUN = Color.rgb(255, 205, 64);
    static final int MINT = Color.rgb(126, 240, 196);
    static final int CORAL = Color.rgb(214, 66, 48);
    static final int PALE = Color.rgb(206, 232, 244);

    private final Activity activity;

    Look(Activity activity) { this.activity = activity; }

    int dp(float value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }

    static GradientDrawable shape(int color, float corner) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(corner);
        return shape;
    }

    Drawable card(int color, float corner) {
        GradientDrawable shape = shape(color, dp(corner));
        shape.setStroke(dp(1), Color.argb(70, 255, 255, 255));
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(80, 255, 255, 255)), shape, null);
    }

    TextView label(String text, float size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    TextView button(String text, float size, int color, int background, View.OnClickListener listener) {
        TextView view = label(text, size, color, true);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(48));
        view.setPadding(dp(14), dp(4), dp(14), dp(4));
        view.setBackground(card(background, 16));
        view.setOnClickListener(listener);
        role(view);
        return view;
    }

    static void role(View view) {
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
            }
        });
    }

    LinearLayout.LayoutParams row(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }

    LinearLayout.LayoutParams share(float weight, int start) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, weight);
        params.setMarginStart(dp(start));
        return params;
    }

    int drawable(String name) { return activity.getResources().getIdentifier(name, "drawable", activity.getPackageName()); }

    void immersive() {
        activity.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    void edges() {
        WindowManager.LayoutParams window = activity.getWindow().getAttributes();
        window.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        activity.getWindow().setAttributes(window);
    }
}
