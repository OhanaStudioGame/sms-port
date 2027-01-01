package org.smsunified.mobile;

import android.app.Activity;
import android.app.AlertDialog;

final class Levels {
    private static final String[] NAMES = {"Place Delfino", "Colline Bianco", "Port Ricco", "Plage Gelato", "Parc Pinna", "Plage Sirena",
        "Village Pianta", "Baie Noki", "Mont Corona", "Bowser (combat final)"};
    private static final int[] STAGES = {1, 2, 3, 4, 5, 6, 8, 9, 0x34, 0x3c};
    private static final int AUTOMATIC = 0xff;

    private static native boolean nativeWarp(int stage, int episode);

    static void show(Activity activity, Runnable leave) {
        new AlertDialog.Builder(activity).setTitle("Choisir un niveau").setItems(NAMES, (dialog, index) -> {
            int stage = STAGES[index];
            if (index == 0) go(activity, stage, AUTOMATIC, leave);
            else if (stage > 9) go(activity, stage, 0, leave);
            else episodes(activity, index, leave);
        }).setNegativeButton("Annuler", null).show();
    }

    private static void episodes(Activity activity, int index, Runnable leave) {
        String[] names = new String[8];
        for (int i = 0; i < names.length; ++i) names[i] = "Épisode " + (i + 1);
        new AlertDialog.Builder(activity).setTitle(NAMES[index])
            .setItems(names, (dialog, episode) -> go(activity, STAGES[index], episode, leave))
            .setNegativeButton("Retour", (dialog, which) -> show(activity, leave)).show();
    }

    private static void go(Activity activity, int stage, int episode, Runnable leave) {
        boolean ready = false;
        try { ready = nativeWarp(stage, episode); }
        catch (UnsatisfiedLinkError error) { android.util.Log.e("SunshineWarp", "Unavailable", error); }
        if (ready) leave.run();
        else new AlertDialog.Builder(activity).setMessage("Charge d'abord ta partie, puis reviens ici.").setPositiveButton("D'accord", null).show();
    }
}
