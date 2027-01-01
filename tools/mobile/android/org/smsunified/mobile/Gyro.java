package org.smsunified.mobile;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.util.Log;
import android.view.Surface;

final class Gyro implements SensorEventListener {
    static final String[] SPEEDS = {"Désactivé", "Activé : lent", "Activé : normal", "Activé : rapide", "Activé : très rapide"};
    private static final float[] GAINS = {0, 1, 1.6f, 2.4f, 3.4f};
    private static final float STILL = .01f;

    private final Activity activity;
    private final SensorManager manager;
    private final Sensor sensor;
    private float gain, vertical;
    private long last;

    private static native boolean nativeEnable(boolean enabled);
    private static native void nativeMove(float right, float up);

    Gyro(Activity activity) {
        this.activity = activity;
        manager = (SensorManager) activity.getSystemService(Context.SENSOR_SERVICE);
        sensor = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("gyro", Context.MODE_PRIVATE);
    }
    static boolean present(Context context) {
        SensorManager manager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        return manager != null && manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null;
    }
    static int speed(Context context) {
        return Math.max(0, Math.min(GAINS.length - 1, preferences(context).getInt("speed", 2)));
    }
    static void nextSpeed(Context context) {
        preferences(context).edit().putInt("speed", (speed(context) + 1) % GAINS.length).commit();
    }
    static boolean inverted(Context context) { return preferences(context).getBoolean("inverted", false); }
    static void flip(Context context) { preferences(context).edit().putBoolean("inverted", !inverted(context)).commit(); }

    void start() {
        gain = GAINS[speed(activity)];
        vertical = inverted(activity) ? -1 : 1;
        last = 0;
        if (sensor == null || gain == 0) return;
        try {
            System.loadLibrary("ohana");
            if (!nativeEnable(true)) {
                Log.w("SunshineGyro", "Game hooks not found");
                return;
            }
        } catch (UnsatisfiedLinkError error) {
            Log.e("SunshineGyro", "Gyro unavailable", error);
            return;
        }
        boolean listening = manager.registerListener(this, sensor, 5000);
        Log.i("SunshineGyro", "Gyro " + (listening ? "on" : "refused") + ", speed " + gain);
    }

    void stop() {
        if (manager != null) manager.unregisterListener(this);
        last = 0;
    }

    private static float moving(float rate) { return Math.abs(rate) < STILL ? 0 : rate; }

    @Override public void onSensorChanged(SensorEvent event) {
        long before = last;
        last = event.timestamp;
        if (before == 0) return;
        float seconds = Math.min(.05f, Math.max(0, (event.timestamp - before) * 1e-9f));
        float x = event.values[0], y = event.values[1], tilt, turn;
        switch (activity.getWindowManager().getDefaultDisplay().getRotation()) {
            case Surface.ROTATION_90: tilt = -y; turn = x; break;
            case Surface.ROTATION_180: tilt = -x; turn = -y; break;
            case Surface.ROTATION_270: tilt = y; turn = -x; break;
            default: tilt = x; turn = y; break;
        }
        nativeMove(-moving(turn) * seconds * gain, moving(tilt) * seconds * gain * vertical);
    }
    @Override public void onAccuracyChanged(Sensor changed, int accuracy) { }
}
