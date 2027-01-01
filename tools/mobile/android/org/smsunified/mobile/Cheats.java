package org.smsunified.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.util.AtomicFile;
import android.util.Log;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class Cheats {
    private static final String[] NAMES = {"Eau infinie", "Vie infinie", "Vies infinies", "Super saut", "Mario rapide", "Tout débloquer"};
    private static final String[] SWITCH = {"Non", "Oui"}, JUMPS = {"Non", "Haut (x2)", "Très haut (x4)"}, SPEEDS = {"Non", "Rapide", "Très rapide"};
    private static final int JUMP = 3, SPEED = 4, UNLOCK = 5;
    private static final float[] BOOSTS = {1, 1.42f, 2}, RUNS = {1, 1.4f, 1.8f};

    private static native boolean nativeSet(int cheats, float jump, float speed);

    private static String[] choices(int cheat) { return cheat == JUMP ? JUMPS : cheat == SPEED ? SPEEDS : SWITCH; }
    private static AtomicFile file(Context context) { return new AtomicFile(new File(context.getFilesDir(), "cheats.txt")); }

    private static int[] read(Context context) {
        int[] values = new int[NAMES.length];
        try {
            String[] words = new String(file(context).readFully(), StandardCharsets.UTF_8).trim().split(" ");
            for (int i = 0; i < Math.min(words.length, values.length); ++i)
                values[i] = Math.max(0, Math.min(choices(i).length - 1, Integer.parseInt(words[i])));
        } catch (FileNotFoundException none) {
            return values;
        } catch (IOException | NumberFormatException error) {
            Log.e("SunshineCheats", "Read failed", error);
        }
        return values;
    }

    private static void write(Context context, int[] values) {
        StringBuilder text = new StringBuilder();
        for (int value : values) text.append(value).append(' ');
        AtomicFile file = file(context);
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(text.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException error) {
            if (output != null) file.failWrite(output);
            Log.e("SunshineCheats", "Save failed", error);
        }
    }

    static String summary(Context context) {
        int count = 0;
        for (int value : read(context)) if (value != 0) ++count;
        return count == 0 ? "Aucune" : count == 1 ? "1 activée" : count + " activées";
    }

    static void apply(Context context) {
        int[] values = read(context);
        int flags = 0;
        for (int i = 0; i < JUMP; ++i) flags |= values[i] << i;
        if (values[UNLOCK] != 0) flags |= 8;
        try {
            System.loadLibrary("ohana");
            boolean ready = nativeSet(flags, BOOSTS[values[JUMP]], RUNS[values[SPEED]]);
            Log.i("SunshineCheats", ready ? "Cheats " + flags + ", jump " + values[JUMP] + ", speed " + values[SPEED] : "Game hooks not found");
        } catch (UnsatisfiedLinkError error) { Log.e("SunshineCheats", "Cheats unavailable", error); }
    }

    static void show(Activity activity, Runnable changed) {
        Look look = new Look(activity);
        int[] values = read(activity);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(look.dp(20), look.dp(4), look.dp(20), look.dp(4));
        TextView[] states = new TextView[NAMES.length];
        Runnable refresh = () -> {
            for (int i = 0; i < states.length; ++i) {
                states[i].setText(choices(i)[values[i]]);
                states[i].setTextColor(values[i] == 0 ? Look.PALE : Look.SUN);
            }
        };
        for (int i = 0; i < NAMES.length; ++i) {
            final int cheat = i;
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(look.dp(52));
            row.setPadding(look.dp(16), look.dp(6), look.dp(16), look.dp(6));
            row.setBackground(look.card(Look.DEEP, 16));
            row.addView(look.label(NAMES[i], 16, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(states[i] = look.label("", 15, Look.SUN, true));
            Look.role(row);
            row.setOnClickListener(view -> {
                values[cheat] = (values[cheat] + 1) % choices(cheat).length;
                write(activity, values);
                refresh.run();
                changed.run();
            });
            list.addView(row, look.row(8));
        }
        refresh.run();
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Triches").setView(scroll)
            .setPositiveButton("Fermer", null).setNeutralButton("Tout désactiver", null).show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
            java.util.Arrays.fill(values, 0);
            write(activity, values);
            refresh.run();
            changed.run();
        });
    }
}
