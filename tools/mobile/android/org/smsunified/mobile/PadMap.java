package org.smsunified.mobile;

import android.content.Context;
import android.util.AtomicFile;
import android.view.KeyEvent;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

final class PadMap {
    static final int NONE = 0, A = 1, B = 2, X = 3, Y = 4, WATER = 5, AIM = 6, L = 7, Z = 8, START = 9, MENU = 10,
        UP = 11, DOWN = 12, LEFT = 13, RIGHT = 14;
    static final String[] ACTIONS = {"Rien", "A : sauter", "B : plonger, parler", "X : changer de buse", "Y : regarder autour",
        "R : eau", "R : viser", "L : recentrer la caméra", "Z : carte", "Start : pause", "Menu du port (\u2261)",
        "Croix haut", "Croix bas", "Croix gauche", "Croix droite"};
    private static final int[] BITS = {0, TouchLayout.A, TouchLayout.B, TouchLayout.X, TouchLayout.Y, 0, TouchLayout.R, TouchLayout.L,
        TouchLayout.Z, TouchLayout.START, 0, TouchLayout.UP, TouchLayout.DOWN, TouchLayout.LEFT, TouchLayout.RIGHT};

    static final int[] KEYS = {KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
        KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
        KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_BUTTON_C, KeyEvent.KEYCODE_BUTTON_Z};
    static final String[] NAMES = {"Bouton A", "Bouton B", "Bouton X", "Bouton Y", "L1 (LB)", "R1 (RB)", "L2 (LT)", "R2 (RT)",
        "Clic joystick gauche", "Clic joystick droit", "Select", "Start", "Croix haut", "Croix bas", "Croix gauche", "Croix droite",
        "Bouton C", "Bouton Z"};
    private static final int[] DEFAULTS = {A, B, X, Y, L, Z, L, WATER, NONE, NONE, MENU, START, UP, DOWN, LEFT, RIGHT, AIM, NONE};
    static final int L2 = 6, R2 = 7, HAT = 12;

    final int[] actions = DEFAULTS.clone();

    PadMap(Context context) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file(context).openRead(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.trim().split(" ");
                try {
                    int button = index(Integer.parseInt(parts[0])), action = Integer.parseInt(parts[1]);
                    if (button >= 0 && action >= 0 && action < ACTIONS.length) actions[button] = action;
                } catch (RuntimeException damaged) { android.util.Log.w("SunshineInput", "Ignored pad line " + line); }
            }
        } catch (FileNotFoundException first) {
        } catch (IOException error) { android.util.Log.e("SunshineInput", "Pad read failed", error); }
    }

    private static AtomicFile file(Context context) { return new AtomicFile(new File(context.getFilesDir(), "pad.txt")); }

    static int index(int key) {
        for (int i = 0; i < KEYS.length; ++i) if (KEYS[i] == key) return i;
        return -1;
    }

    static int bits(int action) { return BITS[action]; }

    void reset() { System.arraycopy(DEFAULTS, 0, actions, 0, actions.length); }

    void save(Context context) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < KEYS.length; ++i) text.append(KEYS[i]).append(' ').append(actions[i]).append('\n');
        AtomicFile file = file(context);
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(text.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException error) {
            if (output != null) file.failWrite(output);
            android.util.Log.e("SunshineInput", "Pad save failed", error);
        }
    }
}
