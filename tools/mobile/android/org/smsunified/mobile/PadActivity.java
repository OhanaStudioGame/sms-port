package org.smsunified.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class PadActivity extends Activity implements InputManager.InputDeviceListener {
    private Look look;
    private PadMap pad;
    private TextView status;
    private final TextView[] values = new TextView[PadMap.KEYS.length];
    private final View[] rows = new View[PadMap.KEYS.length];
    private final boolean[] axes = new boolean[PadMap.KEYS.length];
    private ScrollView scroll;
    private AlertDialog dialog;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        look = new Look(this);
        look.edges();
        pad = new PadMap(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Look.DEEP);
        ImageView scene = new ImageView(this);
        scene.setScaleType(ImageView.ScaleType.CENTER_CROP);
        scene.setImageResource(look.drawable("launcher_scene"));
        scene.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(scene, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(look.dp(20), look.dp(16), look.dp(20), look.dp(16));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(look.button("\u2039  Retour", 15, Look.SUN, Look.CARD, view -> finish()));
        TextView title = look.label("Manette", 24, Color.WHITE, true);
        title.setShadowLayer(look.dp(4), 0, look.dp(1), Color.argb(200, 0, 0, 0));
        title.setPadding(look.dp(16), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(look.button("Tout remettre", 14, Color.WHITE, Look.CARD, view -> { pad.reset(); pad.save(this); show(); }));
        page.addView(head, look.row(0));
        status = look.label("", 15, Color.WHITE, false);
        status.setPadding(look.dp(16), look.dp(10), look.dp(16), look.dp(10));
        status.setBackground(Look.shape(Look.CARD, look.dp(16)));
        page.addView(status, look.row(10));

        boolean wide = getResources().getConfiguration().screenWidthDp >= 600;
        LinearLayout line = null;
        for (int i = 0; i < PadMap.KEYS.length; ++i) {
            final int button = i;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(look.dp(16), look.dp(8), look.dp(16), look.dp(8));
            row.setMinimumHeight(look.dp(54));
            row.setBackground(look.card(Look.CARD, 16));
            row.addView(look.label(PadMap.NAMES[i], 15, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1));
            values[i] = look.label("", 14, Look.SUN, true);
            values[i].setGravity(Gravity.END);
            row.addView(values[i], new LinearLayout.LayoutParams(0, -2, 1.2f));
            Look.role(row);
            row.setFocusable(false);
            row.setOnClickListener(view -> choose(button));
            rows[i] = row;
            if (!wide) page.addView(row, look.row(8));
            else {
                if (i % 2 == 0) page.addView(line = new LinearLayout(this), look.row(8));
                line.addView(row, look.share(1, i % 2 == 0 ? 0 : 10));
            }
        }
        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(page);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        setContentView(root);
        show();
        ((InputManager) getSystemService(INPUT_SERVICE)).registerInputDeviceListener(this, null);
    }

    @Override protected void onDestroy() {
        ((InputManager) getSystemService(INPUT_SERVICE)).unregisterInputDeviceListener(this);
        if (dialog != null) dialog.dismiss();
        super.onDestroy();
    }

    private void show() {
        String name = null;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (TouchControls.gamepad(device)) { name = device.getName(); break; }
        }
        status.setText(name == null ? "Aucune manette connectée. Tu peux quand même toucher une ligne pour la changer."
            : name + " connectée. Appuie sur un bouton de la manette, ou touche une ligne, pour choisir son action.");
        for (int i = 0; i < values.length; ++i) values[i].setText(PadMap.ACTIONS[pad.actions[i]]);
    }

    private void choose(int button) {
        if (dialog != null && dialog.isShowing()) return;
        scroll.requestChildRectangleOnScreen((View) rows[button].getParent(), new android.graphics.Rect(0, rows[button].getTop(),
            rows[button].getWidth(), rows[button].getBottom()), false);
        dialog = new AlertDialog.Builder(this).setTitle(PadMap.NAMES[button])
            .setSingleChoiceItems(PadMap.ACTIONS, pad.actions[button], (view, action) -> {
                pad.actions[button] = action;
                pad.save(this);
                show();
                view.dismiss();
            }).setNegativeButton("Annuler", null).show();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int button = TouchControls.gamepad(event.getDevice()) ? PadMap.index(event.getKeyCode()) : -1;
        if (button < 0) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) choose(button);
        return true;
    }

    private void axis(int button, boolean held) {
        if (axes[button] && !held) choose(button);
        axes[button] = held;
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (event.getActionMasked() != MotionEvent.ACTION_MOVE || !TouchControls.gamepad(event.getDevice())) return super.dispatchGenericMotionEvent(event);
        axis(PadMap.L2, TouchControls.triggerAxis(event, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE) > .5f);
        axis(PadMap.R2, TouchControls.triggerAxis(event, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS) > .5f);
        float x = event.getAxisValue(MotionEvent.AXIS_HAT_X), y = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
        axis(PadMap.HAT, y < -.5f);
        axis(PadMap.HAT + 1, y > .5f);
        axis(PadMap.HAT + 2, x < -.5f);
        axis(PadMap.HAT + 3, x > .5f);
        return true;
    }

    @Override public void onInputDeviceAdded(int id) { show(); }
    @Override public void onInputDeviceRemoved(int id) { show(); }
    @Override public void onInputDeviceChanged(int id) { show(); }
}
