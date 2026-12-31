package org.smsunified.mobile;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

/** Game-only overlay. The host must load libsms before installing it. */
public final class TouchControls extends View implements InputManager.InputDeviceListener {
    private static final int TOUCH = 0, CONTROLLER = 1;
    private static final int L = TouchLayout.L;
    private static native void nativeSubmit(int source, int buttons, float lx, float ly,
                                            float cx, float cy, float lt, float rt);
    private static native void nativeClear(int source);

    private static final class Finger {
        final TouchLayout.Item item;
        final float originX, originY;
        float x, y;
        Finger(TouchLayout.Item item, float originX, float originY, float x, float y) {
            this.item = item; this.originX = originX; this.originY = originY; this.x = x; this.y = y;
        }
    }

    private TouchLayout layout;
    private Runnable menu;
    private final SparseArray<Finger> fingers = new SparseArray<>();
    private final InputManager input;
    private final float density;
    private int controllerId = -1;
    private PadMap pad;
    private final boolean[] keys = new boolean[PadMap.KEYS.length], hats = new boolean[4];
    private boolean menuHeld;
    private float lx, ly, cx, cy, lt, rt;
    private boolean digitalL2, digitalR2;
    private float controlSize = 1f;

    /** Add once after SDL's surface, on the Android UI thread. */
    public static TouchControls install(Activity activity, Runnable menu) {
        TouchControls controls = new TouchControls(activity);
        controls.menu = menu;
        activity.addContentView(controls, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return controls;
    }

    public TouchControls(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        input = (InputManager) context.getSystemService(Context.INPUT_SERVICE);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setContentDescription("Commandes tactiles : joystick, caméra, A, B, X, Y, R eau, R viser, L, Z, Start et menu");
        setWillNotDraw(false);
        reloadPreferences();
    }
    public void reloadPreferences() {
        releaseInputs();
        layout = new TouchLayout(getContext());
        pad = new PadMap(getContext());
        updateVisibility();
        try { setAlpha(Math.max(.15f,Math.min(1f,Float.parseFloat(MobileSettings.get(getContext(), "touch_opacity", "70"))/100f))); }
        catch(NumberFormatException ignored) { setAlpha(.7f); }
        try { controlSize=Math.max(.8f,Math.min(1.2f,Float.parseFloat(MobileSettings.get(getContext(), "touch_size", "100"))/100f)); }
        catch(NumberFormatException ignored) { controlSize=1f; }
        layoutControls();
    }

    private void updateVisibility() {
        String mode=MobileSettings.get(getContext(),"touch_mode","auto");
        boolean controller=false;
        for(int id:InputDevice.getDeviceIds()) if(gamepad(InputDevice.getDevice(id))) {controller=true;break;}
        boolean show=mode.equals("always") || (!mode.equals("never") && !controller);
        if(!show) {fingers.clear();nativeClear(TOUCH);}
        setVisibility(show?VISIBLE:INVISIBLE);
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (input != null) input.registerInputDeviceListener(this, new Handler(Looper.getMainLooper()));
        requestApplyInsets();
    }
    @Override protected void onDetachedFromWindow() {
        releaseInputs();
        if (input != null) input.unregisterInputDeviceListener(this);
        super.onDetachedFromWindow();
    }
    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                   insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
        layoutControls();
        return insets;
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fingers.clear();
        nativeClear(TOUCH);
        layoutControls();
    }
    private void layoutControls() {
        if (layout == null) return;
        layout.place(getPaddingLeft(), getPaddingTop(), Math.max(1, getWidth() - getPaddingLeft() - getPaddingRight()),
                     Math.max(1, getHeight() - getPaddingTop() - getPaddingBottom()), density, controlSize);
        invalidate();
    }
    private Finger holding(TouchLayout.Item item) {
        for (int i = 0; i < fingers.size(); ++i)
            if (fingers.valueAt(i).item == item) return fingers.valueAt(i);
        return null;
    }
    private TouchLayout.Item camera() {
        for (TouchLayout.Item item : layout.items) if (item.kind == TouchLayout.CAMERA) return item;
        return null;
    }
    private static float reach(Finger finger, boolean vertical) {
        float dx = (finger.x - finger.originX) / finger.item.radius;
        float dy = (finger.originY - finger.y) / finger.item.radius;
        float length = Math.max(1, (float) Math.hypot(dx, dy));
        return (vertical ? dy : dx) / length;
    }
    private void press(int pointer, float x, float y) {
        TouchLayout.Item item = layout.hit(x, y, 1.22f, false);
        if (item == null) {
            TouchLayout.Item camera = camera();
            if (layout.freeCamera && x > getWidth() * .5f && holding(camera) == null)
                fingers.put(pointer, new Finger(camera, x, y, x, y));
            return;
        }
        if (item.kind == TouchLayout.MENU) { if (menu != null) post(menu); return; }
        boolean stick = item.kind == TouchLayout.STICK || item.kind == TouchLayout.CAMERA;
        if (stick && holding(item) != null) return;
        fingers.put(pointer, new Finger(item, item.px, item.py, x, y));
    }
    private void publishTouch() {
        int bits = 0;
        float x = 0, y = 0, sx = 0, sy = 0, right = 0;
        for (int i = 0; i < fingers.size(); ++i) {
            Finger finger = fingers.valueAt(i);
            if (finger.item.kind == TouchLayout.STICK) { x = reach(finger, false); y = reach(finger, true); }
            else if (finger.item.kind == TouchLayout.CAMERA) { sx = reach(finger, false); sy = reach(finger, true); }
            else if (finger.item.kind == TouchLayout.CROSS) bits |= TouchLayout.cross(finger.item, finger.x, finger.y);
            else { bits |= finger.item.bits; right = Math.max(right, finger.item.trigger); }
        }
        nativeSubmit(TOUCH, bits, x, y, sx, sy, (bits & L) != 0 ? 1 : 0, right);
        invalidate();
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked(), index = event.getActionIndex();
        if (action == MotionEvent.ACTION_CANCEL) {
            fingers.clear(); nativeClear(TOUCH); invalidate(); return true;
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (fingers.size() < 10) press(event.getPointerId(index), event.getX(index), event.getY(index));
        }
        for (int i = 0; i < event.getPointerCount(); ++i) {
            Finger finger = fingers.get(event.getPointerId(i));
            if (finger != null) { finger.x = event.getX(i); finger.y = event.getY(i); }
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
            fingers.remove(event.getPointerId(index));
        publishTouch();
        return true;
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) releaseInputs();
    }
    /** Call from GameActivity.onPause before SDL pauses the game thread. */
    public void releaseInputs() {
        fingers.clear(); controllerId = -1; clearKeys();
        lx = ly = cx = cy = lt = rt = 0; digitalL2 = digitalR2 = false;
        nativeClear(-1);
        invalidate();
    }

    static boolean gamepad(InputDevice device) {
        if (device == null) return false;
        int sources = device.getSources();
        return (sources & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
               (sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }
    private boolean selectDevice(int id) {
        if (controllerId == -1) controllerId = id;
        return controllerId == id;
    }
    private static boolean hasAxis(InputDevice device, int axis) {
        return device != null && device.getMotionRange(axis) != null;
    }
    private static float stickAxis(MotionEvent event, int axis) {
        InputDevice device = event.getDevice();
        InputDevice.MotionRange range = device == null ? null : device.getMotionRange(axis, event.getSource());
        if (range == null && device != null) range = device.getMotionRange(axis);
        if (range == null) return 0;
        float value = event.getAxisValue(axis);
        if (Math.abs(value) <= range.getFlat()) return 0;
        float scale = value < 0 ? -range.getMin() : range.getMax();
        return scale > 0 ? Math.max(-1, Math.min(1, value / scale)) : 0;
    }
    static float triggerAxis(MotionEvent event, int axis, int fallback) {
        InputDevice device = event.getDevice();
        if (!hasAxis(device, axis)) axis = fallback;
        if (!hasAxis(device, axis)) return 0;
        InputDevice.MotionRange range = device.getMotionRange(axis);
        float span = range.getMax() - range.getMin();
        return span > 0 ? Math.max(0, Math.min(1, (event.getAxisValue(axis) - range.getMin()) / span)) : 0;
    }
    private void clearKeys() {
        java.util.Arrays.fill(keys, false);
        java.util.Arrays.fill(hats, false);
        menuHeld = false;
    }
    private void publishController() {
        int bits = 0;
        float left = 0, right = 0;
        boolean open = false;
        for (int i = 0; i < keys.length; ++i) {
            boolean trigger = i == PadMap.L2 || i == PadMap.R2;
            float level = i == PadMap.L2 ? (digitalL2 ? 1 : lt) : i == PadMap.R2 ? (digitalR2 ? 1 : rt)
                : keys[i] || i >= PadMap.HAT && i < PadMap.HAT + 4 && hats[i - PadMap.HAT] ? 1 : 0;
            if (level <= 0) continue;
            boolean analog = i == PadMap.L2 && !digitalL2 || i == PadMap.R2 && !digitalR2;
            int action = pad.actions[i];
            if (action == PadMap.WATER) right = Math.max(right, analog ? level : TouchLayout.LIGHT);
            else if (action == PadMap.L && analog) left = Math.max(left, level);
            else if (!trigger || level > .5f) {
                bits |= PadMap.bits(action);
                if (action == PadMap.AIM) right = 1;
                if (action == PadMap.L) left = 1;
                open |= action == PadMap.MENU;
            }
        }
        if (open && !menuHeld && menu != null) post(menu);
        menuHeld = open;
        nativeSubmit(CONTROLLER, bits, lx, ly, cx, cy, left, right);
    }
    /** Delegate Activity.dispatchGenericMotionEvent here before SDL. */
    public boolean handleGenericMotionEvent(MotionEvent event) {
        if (event.getActionMasked() != MotionEvent.ACTION_MOVE || !gamepad(event.getDevice())) return false;
        if (!selectDevice(event.getDeviceId())) return true;
        lx = stickAxis(event, MotionEvent.AXIS_X); ly = -stickAxis(event, MotionEvent.AXIS_Y);
        InputDevice device = event.getDevice();
        boolean zr = hasAxis(device, MotionEvent.AXIS_Z) && hasAxis(device, MotionEvent.AXIS_RZ);
        cx = stickAxis(event, zr ? MotionEvent.AXIS_Z : MotionEvent.AXIS_RX);
        cy = -stickAxis(event, zr ? MotionEvent.AXIS_RZ : MotionEvent.AXIS_RY);
        lt = triggerAxis(event, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE);
        rt = triggerAxis(event, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS);
        float hx = event.getAxisValue(MotionEvent.AXIS_HAT_X), hy = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
        hats[0] = hy < -.5f; hats[1] = hy > .5f; hats[2] = hx < -.5f; hats[3] = hx > .5f;
        publishController(); return true;
    }
    /** Delegate Activity.dispatchKeyEvent here before SDL. */
    public boolean handleKeyEvent(KeyEvent event) {
        InputDevice device = event.getDevice();
        if (!gamepad(device)) return false;
        int button = PadMap.index(event.getKeyCode());
        if (button < 0) return false;
        if (!selectDevice(event.getDeviceId())) return true;
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN && !event.isCanceled();
        if (event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_L2) {
            // Android may emit an L2/R2 key at half travel as well as its
            // analog axis. Only use the digital fallback without that axis.
            if (!hasAxis(device, MotionEvent.AXIS_LTRIGGER) && !hasAxis(device, MotionEvent.AXIS_BRAKE)) digitalL2 = down;
        } else if (event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_R2) {
            if (!hasAxis(device, MotionEvent.AXIS_RTRIGGER) && !hasAxis(device, MotionEvent.AXIS_GAS)) digitalR2 = down;
        } else keys[button] = down;
        publishController(); return true;
    }
    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        return handleGenericMotionEvent(event) || super.onGenericMotionEvent(event);
    }
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        return handleKeyEvent(event) || super.onKeyDown(keyCode, event);
    }
    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        return handleKeyEvent(event) || super.onKeyUp(keyCode, event);
    }
    @Override public void onInputDeviceAdded(int id) { updateVisibility(); }
    @Override public void onInputDeviceChanged(int id) { onInputDeviceRemoved(id); }
    @Override public void onInputDeviceRemoved(int id) {
        updateVisibility();
        if (controllerId != id) return;
        controllerId = -1; clearKeys();
        lx = ly = cx = cy = lt = rt = 0; digitalL2 = digitalR2 = false;
        nativeClear(CONTROLLER);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        for (TouchLayout.Item item : layout.items) {
            Finger finger = holding(item);
            boolean stick = item.kind == TouchLayout.STICK || item.kind == TouchLayout.CAMERA;
            if (item.shown) layout.draw(canvas, item, finger != null, stick && finger != null ? reach(finger, false) : 0,
                                        stick && finger != null ? reach(finger, true) : 0, density);
        }
    }
}
