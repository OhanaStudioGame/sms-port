package org.smsunified.mobile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class SaveFiles {
    static final class NotSaveException extends IOException { }
    private static final int LIMIT = 8 * 1024 * 1024;

    static File card(File files) { return new File(files, "card-a"); }
    private static File backup(File files) { return new File(files, "card-a-avant"); }

    private static boolean valid(String name) { return name.matches("[A-Za-z0-9_.-]+\\.(dat|stat)") && !name.startsWith("."); }

    static int count(File files) {
        File[] saves = card(files).listFiles((folder, name) -> name.endsWith(".dat"));
        return saves == null ? 0 : saves.length;
    }

    private static byte[] read(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[65536];
        for (int length; (length = input.read(buffer)) > 0;) {
            output.write(buffer, 0, length);
            if (output.size() > LIMIT) throw new NotSaveException();
        }
        return output.toByteArray();
    }

    static void export(File files, OutputStream target) throws IOException {
        File[] saves = card(files).listFiles((folder, name) -> valid(name));
        if (saves == null || saves.length == 0) throw new IOException("empty");
        try (ZipOutputStream zip = new ZipOutputStream(target)) {
            for (File save : saves) {
                byte[] data;
                try (InputStream input = new FileInputStream(save)) { data = read(input); }
                zip.putNextEntry(new ZipEntry("sunshine/" + save.getName()));
                zip.write(data);
                zip.closeEntry();
            }
        }
    }

    static void restore(File files, InputStream source) throws IOException {
        Map<String, byte[]> saves = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(source)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                String name = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
                if (!entry.isDirectory() && valid(name) && saves.size() < 64) saves.put(name, read(zip));
            }
        }
        boolean found = false;
        for (String name : saves.keySet()) {
            if (!name.endsWith(".dat")) continue;
            if (!saves.containsKey(name.substring(0, name.length() - 4) + ".stat") || saves.get(name).length == 0) throw new NotSaveException();
            found = true;
        }
        if (!found) throw new NotSaveException();
        File fresh = new File(files, "card-a-nouveau");
        TexturePack.delete(fresh);
        if (!fresh.mkdirs()) throw new IOException("folder");
        for (Map.Entry<String, byte[]> save : saves.entrySet())
            try (FileOutputStream output = new FileOutputStream(new File(fresh, save.getKey()))) {
                output.write(save.getValue());
                output.getFD().sync();
            }
        swap(files, fresh);
    }

    private static void swap(File files, File fresh) throws IOException {
        File card = card(files), old = new File(files, "card-a-ancien");
        TexturePack.delete(old);
        if (card.exists() && !card.renameTo(old)) throw new IOException("rename");
        if (!fresh.renameTo(card)) {
            old.renameTo(card);
            throw new IOException("rename");
        }
        if (count(old, true) > 0) {
            TexturePack.delete(backup(files));
            old.renameTo(backup(files));
        } else TexturePack.delete(old);
    }

    private static int count(File folder, boolean direct) {
        File[] saves = folder.listFiles((parent, name) -> name.endsWith(".dat"));
        return saves == null ? 0 : saves.length;
    }

    static boolean undoable(File files) { return count(backup(files), true) > 0; }

    static void undo(File files) throws IOException {
        File fresh = new File(files, "card-a-nouveau");
        TexturePack.delete(fresh);
        if (!backup(files).renameTo(fresh)) throw new IOException("rename");
        swap(files, fresh);
    }
}
