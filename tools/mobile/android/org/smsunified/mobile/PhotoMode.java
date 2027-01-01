package org.smsunified.mobile;

import android.app.Activity;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class PhotoMode {
    private static final int FROZEN = 2;

    private final Activity activity;
    private final SurfaceView surface;
    private final Runnable closed;
    private final Look look;
    private final Handler main = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private View flash;
    private boolean live, over, saving;
    private float keyRise;

    private static native void nativeSet(boolean on);
    private static native int nativeState();
    private static native void nativeDrag(float right, float up);
    private static native void nativeMove(float side, float rise, float ahead);
    private static native void nativeSticks(float side, float ahead, float right, float up, float rise);
    private static native void nativeReset();

    PhotoMode(Activity activity, SurfaceView surface, Runnable closed) {
        this.activity = activity;
        this.surface = surface;
        this.closed = closed;
        look = new Look(activity);
        nativeSet(true);
        wait(0);
    }

    private void wait(int tries) {
        if (over) return;
        int state = nativeState();
        if (state == FROZEN) { open(); return; }
        if (state == 0 || tries > 40) {
            say("Le mode photo ne marche pas pendant une cinématique ou un menu");
            close();
            return;
        }
        main.postDelayed(() -> wait(tries + 1), 50);
    }

    private void say(String text) { Toast.makeText(activity, text, Toast.LENGTH_SHORT).show(); }

    private void open() {
        live = true;
        root = new FrameLayout(activity);
        root.setOnTouchListener((view, event) -> touch(event));
        LinearLayout bar = new LinearLayout(activity);
        bar.addView(look.button("Quitter", 15, Color.WHITE, Look.CARD, view -> close()));
        bar.addView(look.button("Replacer", 15, Color.WHITE, Look.CARD, view -> nativeReset()), gap());
        bar.addView(look.button("Prendre la photo", 15, Look.DEEP, Look.SUN, view -> capture()), gap());
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        place.topMargin = look.dp(10);
        root.addView(bar, place);
        TextView help = look.label("1 doigt : regarder    2 doigts : glisser    Pincer : avancer ou reculer", 13, Color.WHITE, true);
        help.setShadowLayer(look.dp(3), 0, 0, Color.BLACK);
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = look.dp(12);
        root.addView(help, bottom);
        help.animate().alpha(0).setStartDelay(5000).setDuration(600).start();
        flash = new View(activity);
        flash.setBackgroundColor(Color.WHITE);
        flash.setAlpha(0);
        root.addView(flash, new FrameLayout.LayoutParams(-1, -1));
        activity.addContentView(root, new ViewGroup.LayoutParams(-1, -1));
        watch();
    }

    private LinearLayout.LayoutParams gap() {
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-2, -2);
        place.leftMargin = look.dp(10);
        return place;
    }

    private void watch() {
        if (over) return;
        if (nativeState() != FROZEN) close();
        else main.postDelayed(this::watch, 200);
    }

    void close() {
        if (over) return;
        over = true;
        live = false;
        nativeSet(false);
        if (root != null) ((ViewGroup) root.getParent()).removeView(root);
        closed.run();
    }

    private float lastX, lastY, lastSpan;
    private int lastCount;

    private boolean touch(MotionEvent event) {
        if (!live) return true;
        int lifted = event.getActionMasked() == MotionEvent.ACTION_POINTER_UP ? event.getActionIndex() : -1, count = 0;
        float x = 0, y = 0, span = 0;
        for (int i = 0; i < event.getPointerCount(); ++i) if (i != lifted) {
            x += event.getX(i);
            y += event.getY(i);
            ++count;
        }
        x /= Math.max(1, count);
        y /= Math.max(1, count);
        for (int i = 0; i < event.getPointerCount(); ++i) if (i != lifted) span += Math.hypot(event.getX(i) - x, event.getY(i) - y);
        span /= Math.max(1, count);
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE && count == lastCount) {
            float size = Math.max(1, root.getHeight()), dx = (x - lastX) / size, dy = (y - lastY) / size;
            if (count == 1) nativeDrag(-dx * 1.1f, dy * 1.1f);
            else nativeMove(-dx * 700, dy * 700, span > 1 && lastSpan > 1 ? (float) Math.log(span / lastSpan) * 900 : 0);
        }
        lastX = x;
        lastY = y;
        lastSpan = span;
        lastCount = event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL ? 0 : count;
        return true;
    }

    private static float axis(MotionEvent event, int axis) {
        float value = event.getAxisValue(axis), size = Math.abs(value);
        return size < .15f ? 0 : Math.copySign((size - .15f) / .85f, value);
    }

    boolean motion(MotionEvent event) {
        if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return false;
        if (!live || event.getActionMasked() != MotionEvent.ACTION_MOVE) return true;
        boolean standard = event.getDevice() != null && event.getDevice().getMotionRange(MotionEvent.AXIS_Z) != null;
        float rise = TouchControls.triggerAxis(event, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS)
            - TouchControls.triggerAxis(event, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE);
        nativeSticks(axis(event, MotionEvent.AXIS_X), -axis(event, MotionEvent.AXIS_Y),
            axis(event, standard ? MotionEvent.AXIS_Z : MotionEvent.AXIS_RX), -axis(event, standard ? MotionEvent.AXIS_RZ : MotionEvent.AXIS_RY),
            Math.abs(rise) > .1f ? rise : keyRise);
        return true;
    }

    boolean key(KeyEvent event) {
        int code = event.getKeyCode();
        boolean pad = KeyEvent.isGamepadButton(code), first = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
        if (!pad && code != KeyEvent.KEYCODE_BACK) return false;
        if (code == KeyEvent.KEYCODE_BUTTON_A && first) capture();
        else if (code == KeyEvent.KEYCODE_BUTTON_Y && first && live) nativeReset();
        else if ((code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BACK) && event.getAction() == KeyEvent.ACTION_UP) close();
        else if (code == KeyEvent.KEYCODE_BUTTON_R1) keyRise = event.getAction() == KeyEvent.ACTION_DOWN ? 1 : 0;
        else if (code == KeyEvent.KEYCODE_BUTTON_L1) keyRise = event.getAction() == KeyEvent.ACTION_DOWN ? -1 : 0;
        return true;
    }

    private void capture() {
        if (!live || saving || surface.getWidth() == 0) return;
        saving = true;
        Bitmap picture = Bitmap.createBitmap(surface.getWidth(), surface.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(surface, picture, result -> {
                if (result != PixelCopy.SUCCESS) {
                    saving = false;
                    say("La photo n'a pas marché, réessaie");
                    return;
                }
                flash.setAlpha(.8f);
                flash.animate().alpha(0).setDuration(300).start();
                new Thread(() -> {
                    boolean saved = true;
                    try { save(picture); }
                    catch (Exception error) {
                        saved = false;
                        Log.e("SunshinePhoto", "Save failed", error);
                    }
                    boolean done = saved;
                    main.post(() -> {
                        saving = false;
                        if (!activity.isDestroyed()) say(done ? "Photo enregistrée dans ta galerie" : "Impossible d'enregistrer la photo");
                    });
                }).start();
            }, main);
        } catch (IllegalArgumentException error) {
            saving = false;
            say("La photo n'a pas marché, réessaie");
        }
    }

    private void save(Bitmap picture) throws IOException {
        picture.setHasAlpha(false);
        String name = "Sunshine " + new SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.ROOT).format(new Date()) + ".png";
        if (Build.VERSION.SDK_INT < 29) {
            try (OutputStream output = new FileOutputStream(new File(activity.getExternalFilesDir(null), name))) { write(picture, output); }
            return;
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/png");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Ohana Sunshine");
        Uri uri = activity.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("insert");
        try (OutputStream output = activity.getContentResolver().openOutputStream(uri)) {
            if (output == null) throw new IOException("open");
            write(picture, output);
        } catch (IOException error) {
            activity.getContentResolver().delete(uri, null, null);
            throw error;
        }
    }

    private static void write(Bitmap picture, OutputStream output) throws IOException {
        if (!picture.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException("compress");
    }
}
