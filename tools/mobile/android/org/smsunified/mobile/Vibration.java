package org.smsunified.mobile;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.view.InputDevice;

@SuppressWarnings("deprecation")
final class Vibration {
    static final String[] LEVELS = {"Désactivées", "Légères", "Normales", "Fortes"};
    private static final float[] GAIN = {0, .4f, .7f, 1};
    private static final long TICK = 16, LENGTH = 1000;
    private static final AudioAttributes GAME = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();

    private HandlerThread thread;
    private Handler handler;
    private Vibrator vibrator;
    private MotorFeel feel;
    private int level;
    private long lastTime, lastTick;

    private static native long nativeMotorTime();

    static int level(Context context) {
        return Math.max(0, Math.min(LEVELS.length - 1, context.getSharedPreferences("vibration", Context.MODE_PRIVATE).getInt("level", 2)));
    }
    static void next(Context context) {
        int level = (level(context) + 1) % LEVELS.length;
        context.getSharedPreferences("vibration", Context.MODE_PRIVATE).edit().putInt("level", level).commit();
        Vibrator phone = phone(context);
        if (phone == null || !phone.hasVibrator()) return;
        phone.cancel();
        if (level > 0) play(phone, 250, 255, level);
    }
    private static Vibrator phone(Context context) { return (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE); }

    private static Vibrator motor(Context context) {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (TouchControls.gamepad(device) && device.getVibrator().hasVibrator()) return device.getVibrator();
        }
        return phone(context);
    }

    private static void play(Vibrator vibrator, long length, int amplitude, int level) {
        int scaled = vibrator.hasAmplitudeControl() ? Math.max(1, Math.min(255, Math.round(amplitude * GAIN[level])))
            : VibrationEffect.DEFAULT_AMPLITUDE;
        vibrator.vibrate(VibrationEffect.createOneShot(length, scaled), GAME);
    }

    void start(Context context) {
        stop();
        level = level(context);
        vibrator = level == 0 ? null : motor(context);
        if (vibrator == null || !vibrator.hasVibrator()) return;
        feel = new MotorFeel(vibrator.hasAmplitudeControl());
        try { lastTime = nativeMotorTime(); }
        catch (UnsatisfiedLinkError error) { return; }
        lastTick = SystemClock.elapsedRealtimeNanos();
        Log.i("SunshineRumble", "Level " + level + ", amplitude control " + vibrator.hasAmplitudeControl());
        thread = new HandlerThread("ohana-vibration");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(tick);
    }

    void stop() {
        if (thread == null) return;
        handler.removeCallbacks(tick);
        thread.quit();
        try { thread.join(200); } catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        thread = null;
        vibrator.cancel();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = SystemClock.uptimeMillis();
            handler.postAtTime(this, now + TICK);
            long time = nativeMotorTime(), clock = SystemClock.elapsedRealtimeNanos();
            float share = clock > lastTick ? Math.max(0, time - lastTime) / (float) (clock - lastTick) : 0;
            lastTime = time;
            lastTick = clock;
            int amplitude = feel.step(share, now);
            if (amplitude == 0) vibrator.cancel();
            else if (amplitude > 0) play(vibrator, LENGTH, amplitude, level);
        }
    };
}
