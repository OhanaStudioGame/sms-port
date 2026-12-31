package org.smsunified.mobile;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.util.AtomicFile;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

final class TouchLayout {
    static final int LEFT = 1, RIGHT = 2, DOWN = 4, UP = 8, Z = 16, R = 32, L = 64;
    static final int A = 256, B = 512, X = 1024, Y = 2048, START = 4096;
    static final int BUTTON = 0, STICK = 1, CAMERA = 2, CROSS = 3, MENU = 4;
    static final int STYLES = 2;
    static final float LIGHT = 160f / 255f;

    static final class Item {
        final String id, name, label, caption;
        final int kind, bits, color;
        final float trigger, baseX, baseY, baseSize;
        final boolean baseShown;
        float x, y, scale;
        boolean shown;
        float px, py, radius;

        Item(String id, String name, String label, String caption, int kind, float x, float y, float size,
             int bits, float trigger, int color, boolean shown) {
            this.id = id; this.name = name; this.label = label; this.caption = caption; this.kind = kind;
            baseX = x; baseY = y; baseSize = size; this.bits = bits; this.trigger = trigger;
            this.color = color; baseShown = shown;
            reset();
        }

        void reset() { x = baseX; y = baseY; scale = 1; shown = baseShown; }
    }

    private static final int WHITE = Color.rgb(226, 240, 246), AQUA = Color.rgb(38, 186, 222);

    final Item[] items = {
        new Item("stick", "Joystick", "", "", STICK, .125f, .73f, 2.27f, 0, 0, WHITE, true),
        new Item("camera", "Caméra", "", "", CAMERA, .605f, .77f, 1.65f, 0, 0, WHITE, true),
        new Item("a", "A", "A", "", BUTTON, .925f, .80f, 1.3f, A, 0, Color.rgb(46, 190, 128), true),
        new Item("b", "B", "B", "", BUTTON, .838f, .885f, 1f, B, 0, Color.rgb(240, 84, 76), true),
        new Item("x", "X", "X", "", BUTTON, .950f, .575f, .9f, X, 0, WHITE, true),
        new Item("y", "Y", "Y", "", BUTTON, .765f, .660f, .85f, Y, 0, WHITE, true),
        new Item("r", "R (eau)", "R", "EAU", BUTTON, .855f, .635f, 1.25f, 0, LIGHT, AQUA, true),
        new Item("aim", "R (viser)", "R", "VISER", BUTTON, .875f, .400f, 1f, R, 1, Color.rgb(30, 120, 200), true),
        new Item("l", "L", "L", "", BUTTON, .055f, .33f, .9f, L, 0, WHITE, true),
        new Item("z", "Z", "Z", "CARTE", BUTTON, .945f, .20f, .9f, Z, 0, Color.rgb(134, 104, 214), true),
        new Item("start", "Start", "START", "", BUTTON, .500f, .09f, .8f, START, 0, WHITE, true),
        new Item("menu", "Menu", "\u2261", "", MENU, .435f, .09f, .7f, 0, 0, Color.rgb(255, 200, 60), true),
        new Item("cross", "Croix", "", "", CROSS, .255f, .40f, 1.5f, 0, 0, WHITE, false)
    };
    int style;
    boolean freeCamera = true;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    TouchLayout(Context context) { load(context); }

    void reset() {
        for (Item item : items) item.reset();
        style = 0;
        freeCamera = true;
    }

    private static AtomicFile file(Context context) { return new AtomicFile(new File(context.getFilesDir(), "touch.txt")); }

    static float clamp(float value, float low, float high) { return Math.max(low, Math.min(high, value)); }

    void load(Context context) {
        reset();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file(context).openRead(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.trim().split(" ");
                try {
                    if (parts[0].equals("style")) style = Integer.parseInt(parts[1]) % STYLES;
                    else if (parts[0].equals("freecamera")) freeCamera = parts[1].equals("1");
                    else for (Item item : items) if (item.id.equals(parts[0])) {
                        item.x = clamp(Float.parseFloat(parts[1]), 0, 1);
                        item.y = clamp(Float.parseFloat(parts[2]), 0, 1);
                        item.scale = clamp(Float.parseFloat(parts[3]), .5f, 2);
                        item.shown = parts[4].equals("1");
                    }
                } catch (RuntimeException damaged) { android.util.Log.w("SunshineInput", "Ignored layout line " + line); }
            }
        } catch (FileNotFoundException first) {
        } catch (IOException error) { android.util.Log.e("SunshineInput", "Layout read failed", error); }
    }

    void save(Context context) {
        StringBuilder text = new StringBuilder("style " + style + "\nfreecamera " + (freeCamera ? 1 : 0) + "\n");
        for (Item item : items)
            text.append(String.format(Locale.ROOT, "%s %.4f %.4f %.2f %d\n", item.id, item.x, item.y, item.scale, item.shown ? 1 : 0));
        AtomicFile file = file(context);
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(text.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException error) {
            if (output != null) file.failWrite(output);
            android.util.Log.e("SunshineInput", "Layout save failed", error);
        }
    }

    static int number(Context context, String key, int fallback, int low, int high) {
        try { return Math.max(low, Math.min(high, Math.round(Float.parseFloat(MobileSettings.get(context, key, "" + fallback))))); }
        catch (NumberFormatException damaged) { return fallback; }
    }

    void place(float left, float top, float width, float height, float density, float size) {
        float unit = Math.min(30 * density, height * .075f) * size;
        for (Item item : items) {
            item.radius = Math.max(1, unit * item.baseSize * item.scale);
            item.px = left + clamp(item.x * width, Math.min(item.radius, width / 2), Math.max(width / 2, width - item.radius));
            item.py = top + clamp(item.y * height, Math.min(item.radius, height / 2), Math.max(height / 2, height - item.radius));
        }
    }

    Item hit(float x, float y, float reach, boolean hidden) {
        Item best = null;
        float nearest = 1;
        for (Item item : items) {
            if (!item.shown && !hidden) continue;
            float distance = (float) Math.hypot(x - item.px, y - item.py) / (item.radius * reach);
            if (distance <= nearest) { nearest = distance; best = item; }
        }
        return best;
    }

    static int cross(Item item, float x, float y) {
        float dx = (x - item.px) / item.radius, dy = (y - item.py) / item.radius;
        if (Math.hypot(dx, dy) < .22) return 0;
        int bits = 0;
        if (Math.abs(dx) > Math.abs(dy) * .45f) bits |= dx < 0 ? LEFT : RIGHT;
        if (Math.abs(dy) > Math.abs(dx) * .45f) bits |= dy < 0 ? UP : DOWN;
        return bits;
    }

    private void write(Canvas canvas, String text, float x, float y, float size, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size);
        paint.setColor(color);
        canvas.drawText(text, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }

    void draw(Canvas canvas, Item item, boolean held, float knobX, float knobY, float density) {
        float x = item.px, y = item.py, r = item.radius;
        boolean plain = style == 1;
        boolean light = Color.luminance(item.color) > .55f;
        int ink = plain ? Color.WHITE : light ? Color.rgb(10, 58, 92) : Color.WHITE;
        if (item.kind == STICK || item.kind == CAMERA) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(plain ? Color.argb(50, 8, 30, 50) : Color.argb(110, 10, 70, 110));
            canvas.drawCircle(x, y, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * density);
            paint.setColor(Color.argb(200, 255, 255, 255));
            canvas.drawCircle(x, y, r - density, paint);
            float knob = r * .43f, kx = x + knobX * (r - knob * .55f), ky = y - knobY * (r - knob * .55f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(plain ? Color.argb(held ? 200 : 110, 255, 255, 255)
                    : item.kind == STICK ? Color.argb(235, 255, 204, 64) : Color.argb(235, 120, 226, 232));
            canvas.drawCircle(kx, ky, knob, paint);
            if (item.kind == CAMERA) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(knob * .13f);
                paint.setColor(plain ? Color.argb(220, 10, 40, 60) : Color.rgb(10, 58, 92));
                canvas.drawRoundRect(kx - knob * .5f, ky - knob * .3f, kx + knob * .5f, ky + knob * .4f, knob * .14f, knob * .14f, paint);
                canvas.drawCircle(kx, ky + knob * .05f, knob * .2f, paint);
            }
            return;
        }
        if (item.kind == CROSS) {
            float arm = r * .34f;
            path.reset();
            path.addRoundRect(x - arm, y - r, x + arm, y + r, arm * .4f, arm * .4f, Path.Direction.CW);
            Path side = new Path();
            side.addRoundRect(x - r, y - arm, x + r, y + arm, arm * .4f, arm * .4f, Path.Direction.CW);
            path.op(side, Path.Op.UNION);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(plain ? Color.argb(60, 8, 30, 50) : held ? Color.rgb(255, 230, 140) : item.color);
            canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * density);
            paint.setColor(Color.argb(210, 255, 255, 255));
            canvas.drawPath(path, paint);
            return;
        }
        paint.setStyle(Paint.Style.FILL);
        if (plain) paint.setColor(held ? Color.argb(150, 90, 200, 230) : Color.argb(70, 8, 30, 50));
        else {
            paint.setColor(Color.argb(120, 4, 34, 58));
            canvas.drawCircle(x, y + r * .08f, r, paint);
            paint.setColor(held ? Color.rgb((Color.red(item.color) + 255) / 2, (Color.green(item.color) + 255) / 2,
                    (Color.blue(item.color) + 255) / 2) : item.color);
        }
        canvas.drawCircle(x, y, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(plain ? 1.5f * density : 2 * density);
        paint.setColor(Color.argb(230, 255, 255, 255));
        canvas.drawCircle(x, y, r - density, paint);
        float size = item.label.length() > 2 ? r * .5f : r * .92f;
        boolean caption = !item.caption.isEmpty();
        write(canvas, item.label, x, caption ? y - r * .17f : y, caption ? r * .78f : size, ink);
        if (caption) write(canvas, item.caption, x, y + r * .47f, r * .32f, ink);
    }
}
