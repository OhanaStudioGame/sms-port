package org.smsunified.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.Supplier;

public class LauncherActivity extends Activity {
    private static final int IMPORT_DISC = 1, PICK_BACKGROUND = 2, PICK_PACK = 3, PICK_FOLDER = 4, SAVE_COPY = 5, LOAD_COPY = 6;
    private static final String PACK_PAGE = "https://github.com/qashto/Super_Mario_Sunshine_UHD_Texture_Pack/releases";
    private static boolean importing;
    private static String progress = "", problem = "";
    private static LauncherActivity current;
    private static boolean packing;
    private static String packState = "";
    private static int packSize = -1;

    private Look look;
    private boolean settings;
    private ImageView scene;
    private Bitmap wallpaper;
    private Tile textures;
    private TextView play, discMark, discState, discAction, message;

    private final class Tile {
        final LinearLayout view = new LinearLayout(LauncherActivity.this);
        final TextView value = look.label("", 14, Look.SUN, true);
        final Supplier<String> read;

        Tile(String name, Supplier<String> read, Runnable tap) {
            this.read = read;
            view.setOrientation(LinearLayout.VERTICAL);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setPadding(look.dp(16), look.dp(8), look.dp(16), look.dp(8));
            view.setMinimumHeight(look.dp(64));
            view.setBackground(look.card(Look.CARD, 18));
            view.addView(look.label(name, 16, Color.WHITE, true));
            view.addView(value);
            Look.role(view);
            view.setOnClickListener(pressed -> { tap.run(); value.setText(read.get()); });
            value.setText(read.get());
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        look = new Look(this);
        look.edges();
        settings = state != null && state.getBoolean("settings");
        installMenuResources();
        installPipelineSeed();
        if (!packing) new Thread(() -> {
            TexturePack.clean(getFilesDir());
            packSize = TexturePack.count(getFilesDir());
            update();
        }).start();
        if (!importing) new File(getExternalFilesDir(null), "game.importing").delete();
        build();
        loadWallpaper();
        if (state == null && getIntent().getBooleanExtra("launch_game", false) && hasGame()) {
            getIntent().removeExtra("launch_game");
            launch(false);
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("settings", settings);
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        build();
    }

    @Override protected void onResume() {
        super.onResume();
        current = this;
        build();
    }

    @Override protected void onDestroy() {
        if (current == this) current = null;
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (settings) open(false);
        else super.onBackPressed();
    }

    private void open(boolean show) {
        settings = show;
        build();
    }

    private void build() {
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Look.DEEP);
        scene = new ImageView(this);
        scene.setScaleType(ImageView.ScaleType.CENTER_CROP);
        scene.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(scene, new FrameLayout.LayoutParams(-1, -1));
        showWallpaper();

        LinearLayout page = new LinearLayout(this);
        page.setPadding(look.dp(20), look.dp(16), look.dp(20), look.dp(16));
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        if (settings) {
            page.setOrientation(LinearLayout.VERTICAL);
            buildSettings(panel, wide);
            page.addView(panel, look.row(0));
        } else {
            buildHome(panel);
            ImageView logo = new ImageView(this);
            logo.setImageResource(look.drawable("launcher_logo"));
            logo.setAdjustViewBounds(true);
            logo.setContentDescription("Ohana Sunshine");
            if (wide) {
                page.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, -2, 1);
                left.gravity = Gravity.TOP;
                left.setMarginEnd(look.dp(32));
                page.addView(logo, left);
                page.addView(panel, new LinearLayout.LayoutParams(0, -2, 1.05f));
            } else {
                page.setOrientation(LinearLayout.VERTICAL);
                page.addView(logo, look.row(12));
                page.addView(new Space(this), new LinearLayout.LayoutParams(1, 0, 1));
                page.addView(panel, look.row(16));
            }
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(page);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setKeepScreenOn(importing || packing);
        setContentView(root);
    }

    private void buildHome(LinearLayout panel) {
        LinearLayout disc = new LinearLayout(this);
        disc.setGravity(Gravity.CENTER_VERTICAL);
        disc.setPadding(look.dp(14), look.dp(10), look.dp(16), look.dp(10));
        disc.setMinimumHeight(look.dp(66));
        disc.setBackground(look.card(Look.CARD, 20));
        Look.role(disc);
        disc.setOnClickListener(view -> chooseDisc());
        discMark = look.label("", 20, Look.DEEP, true);
        discMark.setGravity(Gravity.CENTER);
        disc.addView(discMark, new LinearLayout.LayoutParams(look.dp(38), look.dp(38)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(look.label("Disque PAL", 17, Color.WHITE, true));
        discState = look.label("", 14, Look.PALE, false);
        texts.addView(discState);
        LinearLayout.LayoutParams middle = new LinearLayout.LayoutParams(0, -2, 1);
        middle.setMarginStart(look.dp(12));
        middle.setMarginEnd(look.dp(10));
        disc.addView(texts, middle);
        discAction = look.label("", 14, Look.SUN, true);
        disc.addView(discAction);
        panel.addView(disc, look.row(0));

        message = look.label("", 14, Color.WHITE, false);
        message.setPadding(look.dp(14), look.dp(10), look.dp(14), look.dp(10));
        message.setBackground(Look.shape(Look.CORAL, look.dp(14)));
        panel.addView(message, look.row(10));

        play = look.button("JOUER", 25, Look.DEEP, Look.SUN, view -> launch(false));
        play.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        play.setLetterSpacing(.08f);
        play.setMinHeight(look.dp(70));
        panel.addView(play, look.row(12));

        LinearLayout line = new LinearLayout(this);
        line.addView(look.button("Réglages", 15, Color.WHITE, Look.CARD, view -> open(true)), look.share(1, 0));
        line.addView(look.button("Boutons tactiles", 15, Color.WHITE, Look.CARD, view -> openControls()), look.share(1.25f, 10));
        panel.addView(line, look.row(12));
        refresh();
    }

    private void refresh() {
        getWindow().getDecorView().setKeepScreenOn(importing || packing);
        if (settings) {
            if (textures != null) textures.value.setText(textures.read.get());
            return;
        }
        if (play == null) return;
        boolean ready = hasGame() && !importing;
        discMark.setText(ready ? "\u2713" : "1");
        android.graphics.drawable.GradientDrawable circle = Look.shape(ready ? Look.MINT : Look.SUN, look.dp(19));
        discMark.setBackground(circle);
        discState.setText(importing ? progress : ready ? "Prêt à jouer" : "Choisis ton jeu au format ISO ou GCM");
        discAction.setText(importing ? "" : ready ? "Changer" : "Choisir");
        play.setEnabled(ready && !packing);
        play.setAlpha(ready && !packing ? 1 : .55f);
        play.setText(packing ? "TEXTURES : " + packState : "JOUER");
        play.setTextSize(packing ? 17 : 25);
        message.setText(problem);
        message.setVisibility(problem.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void buildSettings(LinearLayout panel, boolean wide) {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(look.button("\u2039  Retour", 15, Look.SUN, Look.CARD, view -> open(false)));
        TextView title = look.label("Réglages", 24, Color.WHITE, true);
        title.setShadowLayer(look.dp(4), 0, look.dp(1), Color.argb(200, 0, 0, 0));
        title.setPadding(look.dp(16), 0, 0, 0);
        head.addView(title);
        panel.addView(head, look.row(0));

        Tile engine = new Tile("Moteur d'affichage", () -> openGles() ? "OpenGL ES" : "Vulkan (conseillé)",
            () -> preferences().edit().putBoolean("opengles", !openGles()).commit());
        Tile format = choice("Format de l'écran", "widescreen", "auto",
            new String[] {"auto", "16:9", "off"}, new String[] {"Plein écran", "16:9", "4:3 d'origine"});
        Tile picture = choice("Netteté de l'image", "resolution", "0",
            new String[] {"0", "1", "2", "3"}, new String[] {"Maximum (écran)", "Origine GameCube", "Nette (x2)", "Très nette (x3)"});
        Tile rate = choice("Images par seconde", "frame_rate", "30",
            new String[] {"30", "60"}, new String[] {"30 (d'origine)", "60 (à essayer)"});
        Tile fps = choice("Compteur FPS", GameActivity.COUNTER, "off", new String[] {"off", "on"}, new String[] {"Caché", "Affiché"});
        Tile counters = choice("Vie, pièces et eau", "widescreen_hud", "centre",
            new String[] {"centre", "edges"}, new String[] {"Vers le centre", "Sur les bords"});
        Tile smooth = choice("Contours lissés", "msaa", "0", new String[] {"0", "4"}, new String[] {"Non", "Oui (x4)"});
        Tile horizontal = choice("Caméra gauche / droite", "camera_invert_x", "off",
            new String[] {"off", "on"}, new String[] {"Normale", "Inversée"});
        Tile vertical = choice("Caméra haut / bas", "camera_invert_y", "off",
            new String[] {"off", "on"}, new String[] {"Normale", "Inversée"});
        Tile touch = choice("Afficher les boutons tactiles", "touch_mode", "auto",
            new String[] {"auto", "always", "never"}, new String[] {"Auto (cachés avec une manette)", "Toujours", "Jamais"});
        Tile editor = new Tile("Boutons tactiles", () -> "Place, taille et style", this::openControls);
        Tile background = new Tile("Fond d'écran", () -> "Choisir une image", this::chooseBackground);
        Tile restore = new Tile("Fond d'origine", () -> "Le remettre", () -> {
            new File(getFilesDir(), "wallpaper.jpg").delete();
            wallpaper = null;
            showWallpaper();
        });
        textures = new Tile("Textures HD", this::packText, this::choosePack);
        Tile controller = new Tile("Manette", () -> "Choisir l'action de chaque bouton", () -> startActivity(new Intent(this, PadActivity.class)));
        Tile keep = new Tile("Copier ma sauvegarde", () -> "Dans un fichier à garder", this::saveCopy);
        Tile bring = new Tile("Remettre une sauvegarde", () -> "Depuis une copie", this::chooseCopy);
        Tile menu = new Tile("Menu du jeu", () -> "Son, mods et plus", () -> {
            if (hasGame()) launch(true);
            else new AlertDialog.Builder(this).setMessage("Choisis d'abord ton disque PAL.").setPositiveButton("Fermer", null).show();
        });
        Tile log = new Tile("Journal", () -> "Voir, copier ou partager", this::showLog);
        Tile[] cheats = new Tile[1];
        cheats[0] = new Tile("Triches", () -> Cheats.summary(this), () -> Cheats.show(this, () -> cheats[0].value.setText(cheats[0].read.get())));
        Tile rumble = new Tile("Vibrations", () -> Vibration.LEVELS[Vibration.level(this)], () -> Vibration.next(this));
        boolean sensor = Gyro.present(this);
        Tile gyro = new Tile("Viser avec le gyroscope", () -> sensor ? Gyro.SPEEDS[Gyro.speed(this)] : "Absent sur ce téléphone",
            () -> { if (sensor) Gyro.nextSpeed(this); });
        Tile flip = new Tile("Gyroscope haut / bas", () -> Gyro.inverted(this) ? "Inversé" : "Normal", () -> Gyro.flip(this));
        Tile[][] pairs = {{textures, cheats[0]}, {gyro, flip}, {keep, bring}, {controller, editor}, {touch, format}, {picture, engine},
            {rate, fps}, {smooth, counters}, {rumble, menu}, {horizontal, vertical}, {background, restore}, {log}};
        for (Tile[] pair : pairs) {
            if (!wide) {
                for (Tile tile : pair) panel.addView(tile.view, look.row(10));
                continue;
            }
            LinearLayout line = new LinearLayout(this);
            line.addView(pair[0].view, look.share(1, 0));
            if (pair.length > 1) line.addView(pair[1].view, look.share(1, 10));
            panel.addView(line, look.row(10));
        }
    }

    private Tile choice(String name, String key, String initial, String[] values, String[] labels) {
        return new Tile(name, () -> {
            int index = java.util.Arrays.asList(values).indexOf(MobileSettings.get(this, key, initial));
            return index < 0 ? MobileSettings.get(this, key, initial) : labels[index];
        }, () -> {
            int index = java.util.Arrays.asList(values).indexOf(MobileSettings.get(this, key, initial));
            try { MobileSettings.put(this, key, values[(index + 1) % values.length]); }
            catch (IOException error) { android.util.Log.e("SunshineSettings", "Save failed", error); }
        });
    }

    private SharedPreferences preferences() { return getSharedPreferences("launcher", MODE_PRIVATE); }
    private boolean openGles() { return preferences().getBoolean("opengles", false); }
    private void openControls() { startActivity(new Intent(this, ControlsActivity.class)); }

    private void pick(String type, int request) {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type), request);
    }
    private void chooseBackground() { pick("image/*", PICK_BACKGROUND); }
    private void chooseDisc() { if (!importing) pick("*/*", IMPORT_DISC); }

    private void installMenuResources() {
        File destination = new File(getFilesDir(), "res/partyboard"); destination.mkdirs();
        try {
            String[] resources = getAssets().list("partyboard");
            if (resources != null) for (String name : resources) {
                android.util.AtomicFile file = new android.util.AtomicFile(new File(destination,name));
                FileOutputStream output = file.startWrite();
                try (InputStream input = getAssets().open("partyboard/"+name)) {
                    byte[] buffer=new byte[65536];int n;while((n=input.read(buffer))!=-1)output.write(buffer,0,n);
                    file.finishWrite(output);
                } catch(Exception error) { file.failWrite(output); throw error; }
            }
        } catch(Exception error) { android.util.Log.e("SunshineMenu","Resource installation failed",error); }
    }
    private void installPipelineSeed() {
        android.util.AtomicFile file = new android.util.AtomicFile(new File(getFilesDir(), "initial_pipeline_cache.db"));
        FileOutputStream output = null;
        try (InputStream input = getAssets().open("initial_pipeline_cache.db")) {
            output = file.startWrite();
            byte[] buffer = new byte[65536]; int n;
            while ((n = input.read(buffer)) != -1) output.write(buffer, 0, n);
            file.finishWrite(output);
        } catch (java.io.FileNotFoundException optional) {
            if (output != null) file.failWrite(output);
        } catch (Exception error) {
            if (output != null) file.failWrite(output);
            android.util.Log.e("SunshineShaders", "Pipeline seed installation failed", error);
        }
    }
    private boolean hasGame() {
        File base = getExternalFilesDir(null);
        return base != null && (new File(base, "game.iso").isFile() || new File(base, "game/files").isDirectory());
    }

    private void launch(boolean menu) {
        Intent game = new Intent(this, GameActivity.class);
        if (getIntent().getExtras() != null) game.putExtras(getIntent().getExtras());
        game.putExtra("open_menu", menu);
        game.putExtra("opengles", openGles());
        startActivity(game);
    }

    @Override protected void onActivityResult(int request, int result, Intent selection) {
        super.onActivityResult(request, result, selection);
        if (result != RESULT_OK || selection == null || selection.getData() == null) return;
        if (request == IMPORT_DISC) importDisc(selection.getData());
        else if (request == PICK_BACKGROUND) importBackground(selection.getData());
        else if (request == PICK_PACK) importPack(selection.getData(), false);
        else if (request == PICK_FOLDER) importPack(selection.getData(), true);
        else if (request == SAVE_COPY) writeCopy(selection.getData());
        else if (request == LOAD_COPY) readCopy(selection.getData());
    }

    private static void update() {
        LauncherActivity activity = current;
        if (activity != null) activity.runOnUiThread(activity::refresh);
    }

    private long sizeOf(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(uri, new String[] {OpenableColumns.SIZE}, null, null, null)) {
            return cursor != null && cursor.moveToFirst() && !cursor.isNull(0) ? cursor.getLong(0) : 0;
        } catch (RuntimeException unknown) { return 0; }
    }

    private void importDisc(Uri uri) {
        if (importing) return;
        importing = true;
        problem = "";
        progress = "Copie du disque\u2026";
        refresh();
        final android.content.ContentResolver resolver = getContentResolver();
        final File folder = getExternalFilesDir(null);
        final long total = sizeOf(uri);
        new Thread(() -> {
            File temporary = new File(folder, "game.importing");
            try (InputStream input = resolver.openInputStream(uri)) {
                if (input == null) throw new IOException("Je n'arrive pas à lire ce fichier.");
                byte[] header = new byte[32];
                int length = 0;
                while (length < header.length) {
                    int got = input.read(header, length, header.length - length);
                    if (got < 0) break;
                    length += got;
                }
                if (length != 32 || !new String(header, 0, 6, java.nio.charset.StandardCharsets.ISO_8859_1).equals("GMSP01")
                    || (header[28] & 255) != 0xC2 || (header[29] & 255) != 0x33 || (header[30] & 255) != 0x9F || (header[31] & 255) != 0x3D)
                    throw new IOException("Ce fichier n'est pas le bon disque. Il faut la version européenne (PAL, GMSP01) au format ISO ou GCM.");
                try (FileOutputStream output = new FileOutputStream(temporary)) {
                    output.write(header);
                    byte[] buffer = new byte[1024 * 1024];
                    long done = header.length;
                    int got, shown = -1;
                    while ((got = input.read(buffer)) != -1) {
                        output.write(buffer, 0, got);
                        done += got;
                        int percent = total > 0 ? (int) Math.min(100, done * 100 / total) : 0;
                        if (total > 0 && percent != shown) {
                            shown = percent;
                            progress = "Copie du disque : " + percent + " %";
                            update();
                        }
                    }
                    output.getFD().sync();
                    if (total > 0 && done < total) throw new IOException("La copie est incomplète. Réessaie.");
                }
                if (!temporary.renameTo(new File(folder, "game.iso"))) throw new IOException("Je n'arrive pas à terminer la copie.");
            } catch (Exception error) {
                temporary.delete();
                problem = error.getMessage() == null ? "La copie a échoué." : error.getMessage();
            }
            importing = false;
            update();
        }, "DiscImport").start();
    }

    private void tell(String title, String text) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("D'accord", null).show();
    }

    private boolean gameRunning() {
        java.util.List<android.app.ActivityManager.RunningAppProcessInfo> list =
            ((android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE)).getRunningAppProcesses();
        if (list != null) for (android.app.ActivityManager.RunningAppProcessInfo process : list)
            if (process.processName.endsWith(":game")) return true;
        return false;
    }

    private boolean stopIfRunning() {
        if (!gameRunning()) return false;
        tell("Le jeu est encore ouvert", "Sauvegarde ta partie, quitte le jeu depuis son menu, puis réessaie.");
        return true;
    }

    private void saveCopy() {
        if (SaveFiles.count(getFilesDir()) == 0) {
            tell("Aucune sauvegarde", "Joue et sauvegarde une première fois dans le jeu.");
            return;
        }
        String day = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(new java.util.Date());
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
            .putExtra(Intent.EXTRA_TITLE, "sunshine-sauvegarde-" + day + ".zip"), SAVE_COPY);
    }

    private void writeCopy(Uri uri) {
        try (java.io.OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
            if (output == null) throw new IOException("open");
            SaveFiles.export(getFilesDir(), output);
            tell("Sauvegarde copiée", "Garde bien ce fichier. Tu pourras la remettre avec « Remettre une sauvegarde ».");
        } catch (Exception error) {
            android.util.Log.e("SunshineSaves", "Export failed", error);
            tell("La copie a échoué", "Essaie dans un autre dossier.");
        }
    }

    private void chooseCopy() {
        if (stopIfRunning()) return;
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Remettre une sauvegarde")
            .setMessage("Ta partie actuelle sera remplacée. Je la garde de côté, au cas où.")
            .setPositiveButton("Choisir le fichier", (view, which) -> pick("*/*", LOAD_COPY)).setNegativeButton("Annuler", null);
        if (SaveFiles.undoable(getFilesDir())) dialog.setNeutralButton("Reprendre celle d'avant", (view, which) -> {
            if (stopIfRunning()) return;
            try {
                SaveFiles.undo(getFilesDir());
                tell("C'est fait", "La sauvegarde d'avant est de retour.");
            } catch (IOException error) {
                android.util.Log.e("SunshineSaves", "Undo failed", error);
                tell("Ça n'a pas marché", "Ta partie actuelle n'a pas changé.");
            }
        });
        dialog.show();
    }

    private void readCopy(Uri uri) {
        if (stopIfRunning()) return;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("open");
            SaveFiles.restore(getFilesDir(), input);
            tell("Sauvegarde remise", "Tu peux jouer.");
        } catch (SaveFiles.NotSaveException error) {
            tell("Ce n'est pas une copie de sauvegarde", "Choisis un fichier créé avec « Copier ma sauvegarde ». Ta partie actuelle n'a pas changé.");
        } catch (Exception error) {
            android.util.Log.e("SunshineSaves", "Restore failed", error);
            tell("Je n'arrive pas à lire ce fichier", "Ta partie actuelle n'a pas changé.");
        }
    }

    private boolean packOn() {
        String value = MobileSettings.get(this, "texture_packs", "on");
        return !value.equals("off") && !value.equals("0");
    }

    private String packText() {
        if (packing) return "Import : " + packState;
        if (packSize < 0) return "\u2026";
        if (packSize == 0) return "Aucun pack";
        return (packOn() ? "Activées" : "Désactivées") + " (" + packSize + ")";
    }

    private void choosePack() {
        if (packing || packSize < 0) return;
        java.util.List<String> names = new java.util.ArrayList<>(java.util.Arrays.asList("Où trouver un pack ?", "Importer un fichier (.7z ou .zip)", "Importer un dossier"));
        if (packSize > 0) {
            names.add(packOn() ? "Désactiver" : "Activer");
            names.add("Supprimer le pack");
        }
        new AlertDialog.Builder(this).setTitle("Textures HD").setItems(names.toArray(new String[0]), (dialog, choice) -> {
            if (choice == 0) explainPack();
            else if (choice == 1) { if (!stopIfRunning()) pick("*/*", PICK_PACK); }
            else if (choice == 2) { if (!stopIfRunning()) startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER); }
            else if (choice == 3) {
                try { MobileSettings.put(this, "texture_packs", packOn() ? "off" : "on"); }
                catch (IOException error) { android.util.Log.e("SunshineSettings", "Save failed", error); }
                refresh();
            } else removePack();
        }).setNegativeButton("Annuler", null).show();
    }

    private void explainPack() {
        new AlertDialog.Builder(this).setTitle("Pack HD de qashto et razius")
            .setMessage("1. Ouvre la page et télécharge GMS.7z (environ 1 Go).\n\n2. Reviens ici et choisis « Importer un fichier ».\n\n"
                + "L'import prend plusieurs minutes. Les textures géantes sont réduites pour ton téléphone. Garde l'appli ouverte et environ 2 Go libres en plus du fichier.")
            .setPositiveButton("Ouvrir la page", (dialog, which) -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(PACK_PAGE))); }
                catch (android.content.ActivityNotFoundException none) { tell("Aucun navigateur", PACK_PAGE); }
            }).setNegativeButton("Fermer", null).show();
    }

    private void removePack() {
        if (stopIfRunning()) return;
        packSize = -1;
        refresh();
        new Thread(() -> {
            TexturePack.remove(getFilesDir());
            packSize = TexturePack.count(getFilesDir());
            update();
        }).start();
    }

    private static void walk(android.content.ContentResolver resolver, Uri tree, String folder, java.util.List<String[]> files) {
        Uri children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder);
        java.util.List<String> folders = new java.util.ArrayList<>();
        try (android.database.Cursor cursor = resolver.query(children, new String[] {"document_id", "_display_name", "mime_type"}, null, null, null)) {
            while (cursor != null && cursor.moveToNext()) {
                if ("vnd.android.document/directory".equals(cursor.getString(2))) folders.add(cursor.getString(0));
                else if (TexturePack.clean(cursor.getString(1)) != null) files.add(new String[] {cursor.getString(0), cursor.getString(1)});
            }
        }
        for (String next : folders) walk(resolver, tree, next, files);
    }

    private static java.nio.channels.FileChannel seekable(android.content.Context context, android.os.ParcelFileDescriptor descriptor, Uri uri, File temporary) throws IOException {
        java.nio.channels.FileChannel channel = new FileInputStream(descriptor.getFileDescriptor()).getChannel();
        try {
            if (channel.size() > 0) {
                channel.position(0);
                return channel;
            }
        } catch (IOException pipe) { android.util.Log.i("SunshineTextures", "Copying a stream"); }
        try (InputStream input = context.getContentResolver().openInputStream(uri); FileOutputStream output = new FileOutputStream(temporary)) {
            if (input == null) throw new IOException("open");
            TexturePack.copy(input, output);
        }
        return new FileInputStream(temporary).getChannel();
    }

    private void importPack(Uri uri, boolean folder) {
        if (packing) return;
        packing = true;
        packState = "préparation\u2026";
        refresh();
        final android.content.Context context = getApplicationContext();
        final File files = getFilesDir();
        new Thread(() -> {
            String title = "Textures HD prêtes", text;
            File temporary = new File(files, "pack.tmp");
            try {
                long[] last = {0};
                TexturePack pack = new TexturePack(files, (count, percent) -> {
                    packState = percent + " % (" + count + ")";
                    long now = android.os.SystemClock.uptimeMillis();
                    synchronized (last) {
                        if (now - last[0] < 250) return;
                        last[0] = now;
                    }
                    update();
                }, TexturePack.nativeShrinker());
                int count;
                if (folder) count = pack.installFolder(target -> {
                    java.util.List<String[]> list = new java.util.ArrayList<>();
                    walk(context.getContentResolver(), uri, android.provider.DocumentsContract.getTreeDocumentId(uri), list);
                    for (int i = 0; i < list.size(); ++i) {
                        Uri document = android.provider.DocumentsContract.buildDocumentUriUsingTree(uri, list.get(i)[0]);
                        target.add(list.get(i)[1], output -> {
                            try (InputStream input = context.getContentResolver().openInputStream(document)) {
                                if (input == null) throw new IOException("open");
                                TexturePack.copy(input, output);
                            }
                        });
                        target.percent(i + 1, list.size());
                    }
                });
                else try (android.os.ParcelFileDescriptor descriptor = context.getContentResolver().openFileDescriptor(uri, "r")) {
                    if (descriptor == null) throw new IOException("open");
                    try (java.nio.channels.FileChannel channel = seekable(context, descriptor, uri, temporary)) { count = pack.installArchive(channel); }
                }
                MobileSettings.put(context, "texture_packs", "on");
                text = count + " textures importées. Elles apparaissent petit à petit pendant le jeu.";
            } catch (TexturePack.NoSpaceException error) {
                title = "Pas assez de place";
                text = "Libère environ 2 Go sur ton téléphone, puis réessaie.";
            } catch (TexturePack.EmptyException error) {
                title = "Aucune texture trouvée";
                text = "Ce pack ne contient pas de textures au format Dolphin (fichiers tex1_\u2026 en .dds ou .png).";
            } catch (Archive.NotZipException error) {
                title = "Fichier non reconnu";
                text = "Choisis un pack en .7z ou .zip. Pour un autre format, extrais-le d'abord, puis choisis « Importer un dossier ».";
            } catch (Throwable error) {
                android.util.Log.e("SunshineTextures", "Import failed", error);
                title = "L'import a échoué";
                text = error instanceof OutOfMemoryError ? "Il manque de la mémoire. Extrais le fichier avec une appli comme ZArchiver, puis choisis « Importer un dossier »."
                    : "Le fichier est peut-être incomplet : télécharge-le à nouveau.\n\nDétail : " + error;
            }
            temporary.delete();
            packing = false;
            packSize = TexturePack.count(files);
            final String heading = title, message = text;
            LauncherActivity activity = current;
            if (activity != null) activity.runOnUiThread(() -> {
                activity.refresh();
                if (!activity.isFinishing() && !activity.isDestroyed()) activity.tell(heading, message);
            });
        }, "PackImport").start();
    }

    private void importBackground(Uri uri) {
        new Thread(() -> {
            File target = new File(getFilesDir(), "wallpaper.jpg"), temporary = new File(getFilesDir(), "wallpaper.tmp");
            try {
                Bitmap picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri), (decoder, info, source) -> {
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int side = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                    if (side > 3200) decoder.setTargetSize(Math.max(1, (int) (info.getSize().getWidth() * 3200L / side)),
                        Math.max(1, (int) (info.getSize().getHeight() * 3200L / side)));
                });
                try (FileOutputStream output = new FileOutputStream(temporary)) {
                    if (!picture.compress(Bitmap.CompressFormat.JPEG, 92, output)) throw new IOException("compress");
                }
                if (!temporary.renameTo(target)) throw new IOException("rename");
                runOnUiThread(() -> { wallpaper = picture; showWallpaper(); });
            } catch (Exception error) {
                temporary.delete();
                android.util.Log.e("SunshineLauncher", "Wallpaper import failed", error);
                runOnUiThread(() -> android.widget.Toast.makeText(this, "Je n'arrive pas à ouvrir cette image.", android.widget.Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void loadWallpaper() {
        File file = new File(getFilesDir(), "wallpaper.jpg");
        if (!file.isFile()) return;
        new Thread(() -> {
            Bitmap picture = BitmapFactory.decodeFile(file.getPath());
            runOnUiThread(() -> { wallpaper = picture; showWallpaper(); });
        }).start();
    }

    private void showWallpaper() {
        if (wallpaper != null) scene.setImageBitmap(wallpaper);
        else scene.setImageResource(look.drawable("launcher_scene"));
    }

    static void archiveLog(File folder, String engine) {
        String before = readLog(folder, "engine.txt");
        if (!before.isEmpty()) new File(folder, "game-runtime.log").renameTo(new File(folder, "game-" + before + ".log"));
        else new File(folder, "game-runtime.log").delete();
        try (FileOutputStream output = new FileOutputStream(new File(folder, "engine.txt"))) {
            output.write(engine.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception error) { android.util.Log.e("SunshineAurora", "Log rotation failed", error); }
    }
    private String readLog(String name) { return readLog(getFilesDir(), name); }
    private static String readLog(File folder, String name) {
        File path = new File(folder, name);
        try (FileInputStream input = new FileInputStream(path)) {
            input.getChannel().position(Math.max(0, path.length() - 30000));
            byte[] bytes = new byte[30000]; int got = input.read(bytes);
            return got > 0 ? new String(bytes, 0, got, java.nio.charset.StandardCharsets.UTF_8) : "";
        } catch (Exception absent) { return ""; }
    }
    private void showLog() {
        String engine = readLog("engine.txt"), other = engine.equals("opengles") ? "vulkan" : "opengles";
        String last = readLog("game-runtime.log"), previous = readLog("game-" + other + ".log");
        boolean found = last.length() + previous.length() > 0;
        String message = found ? "=== DERNIER LANCEMENT : " + engine + " ===\n" + last + "\n=== DERNIER ESSAI : " + other + " ===\n"
            + (previous.isEmpty() ? "(aucun)" : previous) : "Aucun lancement enregistré.";
        String text = "Sunshine " + Build.MODEL + " Android " + Build.VERSION.RELEASE + "\n" + message;
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Journal").setMessage(message).setPositiveButton("Fermer", null);
        if (found) {
            dialog.setNegativeButton("Copier", (view, which) -> ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("journal", text)));
            dialog.setNeutralButton("Partager", (view, which) -> startActivity(Intent.createChooser(
                new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Journal")));
        }
        dialog.show();
    }
}
