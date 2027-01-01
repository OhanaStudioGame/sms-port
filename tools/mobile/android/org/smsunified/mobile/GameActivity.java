package org.smsunified.mobile;

import android.graphics.Color;
import android.os.Build;
import android.os.Process;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.content.Intent;
import android.view.View;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;

/** A game session owns its process; a subsequent start has a fresh console OS. */
public class GameActivity extends AuroraActivity {
    private TouchControls controls;
    private Gyro gyro;
    private Button menuButton;
    private View tools;
    private final Vibration vibration = new Vibration();
    private PhotoMode photo;
    private static native boolean nativeMenuVisible();
    private static native int nativeFrames();
    static final String COUNTER = "fps_counter";
    private final android.os.Handler menuHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean menuWasVisible;
    private android.widget.TextView counter;
    private boolean counting;
    private int lastFrames;
    private long lastCount;
    private final Runnable count = new Runnable() {
        @Override public void run() {
            if (!counting) return;
            int frames;
            try { frames = nativeFrames(); }
            catch (UnsatisfiedLinkError error) {
                android.util.Log.e("SunshineAurora", "Frame counter unavailable", error);
                counting = false;
                return;
            }
            long now = android.os.SystemClock.elapsedRealtime();
            if (lastCount != 0) {
                int rate = Math.round((frames - lastFrames) * 1000f / Math.max(1, now - lastCount));
                counter.setText(rate + " FPS");
            }
            lastFrames = frames;
            lastCount = now;
            counter.setVisibility(nativeMenuVisible() || photo != null ? View.INVISIBLE : View.VISIBLE);
            menuHandler.postDelayed(this, 1000);
        }
    };
    private void startCounter() {
        menuHandler.removeCallbacks(count);
        counting = MobileSettings.get(this, COUNTER, "off").equals("on");
        lastCount = 0;
        counter.setText("-- FPS");
        counter.setVisibility(View.INVISIBLE);
        if (counting) menuHandler.post(count);
    }
    private void switchCounter() {
        try { MobileSettings.put(this, COUNTER, counting ? "off" : "on"); }
        catch (java.io.IOException error) { android.util.Log.e("SunshineSettings", "Save failed", error); }
        startCounter();
        counterButton.setText(counting ? "Cacher les FPS" : "Afficher les FPS");
    }
    private android.widget.TextView counterButton;
    private final Runnable menuPoll = new Runnable() {
        @Override public void run() {
            boolean visible = nativeMenuVisible();
            if (menuButton != null) menuButton.setVisibility(visible || controls != null && controls.getVisibility() == View.VISIBLE ? View.INVISIBLE : View.VISIBLE);
            if (controls != null) {
                if (visible) {
                    if (!menuWasVisible) controls.releaseInputs();
                    controls.setVisibility(View.INVISIBLE);
                }
                if (!visible && menuWasVisible) {
                    controls.reloadPreferences();
                    vibration.start(GameActivity.this);
                }
                if (photo != null) {
                    controls.setVisibility(View.INVISIBLE);
                    menuButton.setVisibility(View.INVISIBLE);
                }
            }
            if (tools != null) tools.setVisibility(visible ? View.VISIBLE : View.GONE);
            menuWasVisible = visible;
            menuHandler.postDelayed(this, 80);
        }
    };
    @Override public void onCreate(Bundle state) {
        if (state == null) LauncherActivity.archiveLog(getFilesDir(), getIntent().getBooleanExtra("opengles", false) ? "opengles" : "vulkan");
        if (getIntent().getBooleanExtra("opengles", false)) try {
            android.system.Os.setenv("SMS_AURORA_BACKEND", "opengl", true);
        } catch (android.system.ErrnoException error) { android.util.Log.e("SunshineAurora", "Backend selection failed", error); }
        super.onCreate(state);
        controls = TouchControls.install(this, this::openMobileMenu);
        gyro = new Gyro(this);
        Button menu = new Button(this); menuButton = menu; menu.setText("\u2261"); menu.setTextSize(20); menu.setAlpha(.6f);
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        position.leftMargin = 0;
        menu.setOnClickListener(v -> openMobileMenu()); addContentView(menu, position);
        Look look = new Look(this);
        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.addView(look.button("Triches", 15, Look.SUN, Look.CARD, view -> Cheats.show(this, () -> Cheats.apply(this))));
        row.addView(look.button("Niveaux", 15, Look.SUN, Look.CARD, view -> Levels.show(this, this::leaveMenu)));
        row.addView(look.button("Photo", 15, Look.SUN, Look.CARD, view -> startPhoto()));
        counter = look.label("-- FPS", 18, Color.WHITE, true);
        counter.setPadding(look.dp(10), look.dp(3), look.dp(10), look.dp(3));
        counter.setBackground(Look.shape(Color.argb(190, 0, 0, 0), look.dp(8)));
        counter.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        corner.bottomMargin = look.dp(6);
        addContentView(counter, corner);
        startCounter();
        counterButton = look.button(counting ? "Cacher les FPS" : "Afficher les FPS", 15, Look.SUN, Look.CARD, view -> switchCounter());
        row.addView(counterButton);
        tools = row;
        tools.setVisibility(View.GONE);
        addContentView(tools, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        menuHandler.post(menuPoll);
    }
    private void leaveMenu() { if (nativeMenuVisible()) openMobileMenu(); }
    private void startPhoto() {
        if (photo != null) return;
        leaveMenu();
        try {
            photo = new PhotoMode(this, mSurface, () -> {
                photo = null;
                if (controls != null) controls.reloadPreferences();
            });
        } catch (UnsatisfiedLinkError error) { android.util.Log.e("SunshinePhoto", "Unavailable", error); }
    }
    private void openMobileMenu() {
        if (controls != null) controls.releaseInputs();
        // Same in-game PartyBoard menu shortcut as Mario Party 4's F1/Back.
        org.libsdl.app.SDLActivity.onNativeKeyDown(KeyEvent.KEYCODE_F1);
        org.libsdl.app.SDLActivity.onNativeKeyUp(KeyEvent.KEYCODE_F1);
    }
    @Override public void onBackPressed() {
        if (photo != null) photo.close();
        else openMobileMenu();
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra("quit_game", false)) finish();
        else if (intent.getBooleanExtra("open_menu", false) && !nativeMenuVisible()) openMobileMenu();
    }
    @Override protected void onResume() {
        super.onResume();
        if (controls != null) controls.reloadPreferences();
        if (gyro != null) gyro.start();
        if (controls != null) {
            Cheats.apply(this);
            vibration.start(this);
            startCounter();
        }
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (photo != null && photo.key(event)) return true;
        if (nativeMenuVisible()) return super.dispatchKeyEvent(event);
        return controls != null && controls.handleKeyEvent(event) || super.dispatchKeyEvent(event);
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (photo != null && photo.motion(event)) return true;
        if (nativeMenuVisible()) return super.dispatchGenericMotionEvent(event);
        return controls != null && controls.handleGenericMotionEvent(event) || super.dispatchGenericMotionEvent(event);
    }
    @Override protected void onPause() {
        if (controls != null) controls.releaseInputs();
        if (gyro != null) gyro.stop();
        vibration.stop();
        counting = false;
        super.onPause();
    }
    @Override protected String[] getLibraries() {
        return new String[] { "c++_shared", "SDL3", "sms_aurora", "sms" };
    }
    @Override protected String[] getArguments() {
        boolean emulator = Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish");
        java.util.ArrayList<String> arguments = new java.util.ArrayList<>();
        if (emulator) arguments.add("--android-cpu-adapter");
        if (getIntent().getBooleanExtra("capture_frames", false)) arguments.add("--android-capture");
        if (getIntent().getBooleanExtra("stage_diagnostic", false)) {
            arguments.add("--android-stage-tour");
            arguments.add("--android-stage=" + getIntent().getIntExtra("diagnostic_stage", 2));
            arguments.add("--android-scenario=" + getIntent().getIntExtra("diagnostic_scenario", 0));
            arguments.add("--android-stage-frames=" + getIntent().getIntExtra("diagnostic_frames", 1800));
        }
        if (getIntent().getBooleanExtra("performance_profile", false)) arguments.add("--android-performance-profile");
        if (getIntent().getBooleanExtra("fifo_reference", false)) arguments.add("--android-fifo-reference");
        if (getIntent().getBooleanExtra("surface_reference", false)) arguments.add("--android-surface-reference");
        if (getIntent().getBooleanExtra("shader_cold_test", false)) arguments.add("--android-shader-cold-test");
        if (getIntent().getBooleanExtra("open_menu", false)) arguments.add("--android-menu");
        return arguments.toArray(new String[0]);
    }
    @Override protected void onDestroy() {
        menuHandler.removeCallbacksAndMessages(null);
        // SDL sends quit and waits for its main thread. If the native entry
        // returned, no global console runtime is reused in a surviving JVM.
        super.onDestroy();
        Process.killProcess(Process.myPid());
    }
}
