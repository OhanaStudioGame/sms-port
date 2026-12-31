package org.smsunified.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.io.IOException;
import java.util.function.IntConsumer;

public final class ControlsActivity extends Activity {
    private Look look;
    private TouchLayout layout;
    private TouchLayout.Item selected;
    private Pad pad;
    private LinearLayout panel;
    private TextView title, sizeLabel, opacityLabel, visibility, style, free;
    private SeekBar size, opacity;
    private int alpha, firstAlpha;

    private final class Pad extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density = getResources().getDisplayMetrics().density;
        private int finger = -1;
        private float offsetX, offsetY;

        Pad(Context context) { super(context); }

        private void place() {
            layout.place(0, 0, Math.max(1, getWidth()), Math.max(1, getHeight()), density,
                TouchLayout.number(getContext(), "touch_size", 100, 80, 120) / 100f);
        }

        @Override protected void onDraw(Canvas canvas) {
            place();
            for (TouchLayout.Item item : layout.items) {
                int layer = canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), item.shown ? Math.round(alpha * 2.55f) : 55);
                layout.draw(canvas, item, false, 0, 0, density);
                canvas.restoreToCount(layer);
                if (!item.shown) {
                    paint.setColor(Look.CORAL);
                    paint.setStrokeWidth(3 * density);
                    paint.setStyle(Paint.Style.STROKE);
                    float r = item.radius * .7f;
                    canvas.drawLine(item.px - r, item.py + r, item.px + r, item.py - r, paint);
                }
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3 * density);
            paint.setColor(Look.SUN);
            canvas.drawCircle(selected.px, selected.py, selected.radius + 5 * density, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                place();
                TouchLayout.Item item = layout.hit(event.getX(), event.getY(), 1.3f, true);
                if (item == null) return false;
                selected = item;
                finger = event.getPointerId(0);
                offsetX = event.getX() - item.px;
                offsetY = event.getY() - item.py;
                panel.animate().alpha(.25f).setDuration(120);
                show();
            } else if (action == MotionEvent.ACTION_MOVE && finger >= 0) {
                int index = event.findPointerIndex(finger);
                if (index < 0) return true;
                selected.x = TouchLayout.clamp((event.getX(index) - offsetX) / getWidth(), selected.radius / getWidth(), 1 - selected.radius / getWidth());
                selected.y = TouchLayout.clamp((event.getY(index) - offsetY) / getHeight(), selected.radius / getHeight(), 1 - selected.radius / getHeight());
                invalidate();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                finger = -1;
                panel.animate().alpha(1).setDuration(120);
            }
            return true;
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        look = new Look(this);
        look.edges();
        layout = new TouchLayout(this);
        selected = layout.items[0];
        alpha = firstAlpha = TouchLayout.number(this, "touch_opacity", 70, 15, 100);

        FrameLayout root = new FrameLayout(this);
        ImageView scene = new ImageView(this);
        scene.setScaleType(ImageView.ScaleType.CENTER_CROP);
        scene.setImageResource(look.drawable("launcher_scene"));
        root.addView(scene, new FrameLayout.LayoutParams(-1, -1));
        pad = new Pad(this);
        pad.setContentDescription("Aperçu des boutons tactiles : fais glisser un bouton pour le déplacer");
        root.addView(pad, new FrameLayout.LayoutParams(-1, -1));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(look.dp(14), look.dp(8), look.dp(14), look.dp(10));
        panel.setClickable(true);
        panel.setBackground(Look.shape(Look.CARD, look.dp(20)));
        title = look.label("", 14, Look.PALE, false);
        title.setGravity(Gravity.CENTER);
        panel.addView(title, look.row(0));
        sizeLabel = look.label("", 14, Color.WHITE, true);
        size = slider(150, value -> { selected.scale = (value + 50) / 100f; show(); });
        panel.addView(setting(sizeLabel, size), look.row(2));
        opacityLabel = look.label("", 14, Color.WHITE, true);
        opacity = slider(85, value -> { alpha = value + 15; show(); });
        panel.addView(setting(opacityLabel, opacity), look.row(0));
        visibility = look.button("", 13, Color.WHITE, Color.rgb(20, 104, 150), view -> { selected.shown = !selected.shown; show(); });
        style = look.button("", 13, Color.WHITE, Color.rgb(20, 104, 150), view -> { layout.style = (layout.style + 1) % TouchLayout.STYLES; show(); });
        free = look.button("", 13, Color.WHITE, Color.rgb(20, 104, 150), view -> { layout.freeCamera = !layout.freeCamera; show(); });
        TextView reset = look.button("Tout remettre", 13, Color.WHITE, Color.rgb(20, 104, 150), view -> confirmReset());
        TextView done = look.button("Terminé", 14, Look.DEEP, Look.SUN, view -> finish());
        panel.addView(line(visibility, style), look.row(4));
        panel.addView(line(free, reset, done), look.row(6));
        FrameLayout.LayoutParams middle = new FrameLayout.LayoutParams(look.dp(380), -2, Gravity.CENTER);
        middle.bottomMargin = look.dp(8);
        root.addView(panel, middle);
        setContentView(root);
        show();
    }

    private void confirmReset() {
        new AlertDialog.Builder(this).setTitle("Tout remettre comme au début ?")
            .setMessage("La place, la taille et le style de tous les boutons reviendront à l'origine.")
            .setPositiveButton("Remettre", (dialog, which) -> { layout.reset(); alpha = 70; show(); })
            .setNegativeButton("Annuler", null).show();
    }

    private LinearLayout line(View... views) {
        LinearLayout line = new LinearLayout(this);
        for (int i = 0; i < views.length; ++i) {
            views[i].setPadding(look.dp(6), look.dp(4), look.dp(6), look.dp(4));
            line.addView(views[i], look.share(1, i == 0 ? 0 : 6));
        }
        return line;
    }

    private LinearLayout setting(TextView name, SeekBar bar) {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(name, new LinearLayout.LayoutParams(look.dp(128), -2));
        line.addView(bar, new LinearLayout.LayoutParams(0, look.dp(40), 1));
        return line;
    }

    private SeekBar slider(int maximum, IntConsumer changed) {
        SeekBar bar = new SeekBar(this);
        bar.setMax(maximum);
        bar.setProgressTintList(ColorStateList.valueOf(Look.SUN));
        bar.setThumbTintList(ColorStateList.valueOf(Look.SUN));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar view, int value, boolean user) { if (user) changed.accept(value); }
            @Override public void onStartTrackingTouch(SeekBar view) { }
            @Override public void onStopTrackingTouch(SeekBar view) { }
        });
        return bar;
    }

    private void show() {
        title.setText("Fais glisser un bouton pour le déplacer. Choisi : " + selected.name);
        int percent = Math.round(selected.scale * 100);
        sizeLabel.setText("Taille : " + percent + " %");
        size.setProgress(percent - 50);
        size.setContentDescription("Taille de " + selected.name);
        opacityLabel.setText("Opacité : " + alpha + " %");
        opacity.setProgress(alpha - 15);
        opacity.setContentDescription("Opacité de tous les boutons");
        boolean menu = selected.kind == TouchLayout.MENU;
        visibility.setText(menu ? "Toujours visible" : selected.shown ? "Cacher ce bouton" : "Afficher ce bouton");
        visibility.setEnabled(!menu);
        visibility.setAlpha(menu ? .5f : 1);
        style.setText(layout.style == 0 ? "Style : Soleil" : "Style : Discret");
        free.setText(layout.freeCamera ? "Caméra au doigt : oui" : "Caméra au doigt : non");
        pad.invalidate();
    }

    @Override protected void onPause() {
        layout.save(this);
        if (alpha != firstAlpha) try {
            MobileSettings.put(this, "touch_opacity", "" + alpha);
            firstAlpha = alpha;
        } catch (IOException error) { android.util.Log.e("SunshineInput", "Opacity save failed", error); }
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) look.immersive();
    }
}
