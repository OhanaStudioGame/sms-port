package org.smsunified.mobile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;

final class TexturePack {
    interface Progress { void update(int count, int percent); }
    interface Source { void write(OutputStream output) throws IOException; }
    interface Shrinker { int shrink(String input, String output, int limit); }

    static final class NoSpaceException extends IOException { }
    static final class EmptyException extends IOException { }

    private static final Pattern NAME = Pattern.compile("(tex1_(\\d+)x(\\d+)_[0-9a-z_$]+)(?: \\(\\d+\\))?\\.(png|dds)", Pattern.CASE_INSENSITIVE);
    private static final long RESERVE = 700L * 1024 * 1024, LARGE = 512 * 1024;
    private static final int WORKERS = 3;

    private static native int shrink(String input, String output, int limit);

    static Shrinker nativeShrinker() {
        System.loadLibrary("texpack");
        return TexturePack::shrink;
    }

    static File root(File files) { return new File(files, "mods/textures"); }
    private static File pending(File files) { return new File(files, "mods/.incoming"); }

    static int count(File files) {
        String[] names = root(files).list();
        return names == null ? 0 : names.length;
    }

    static boolean remove(File files) { return delete(root(files)); }
    static void clean(File files) { delete(pending(files)); }

    private final File files, work, large;
    private final Progress progress;
    private final Shrinker shrinker;
    private final Set<String> names = new HashSet<>();
    private final AtomicInteger finished = new AtomicInteger();
    private final AtomicBoolean failed = new AtomicBoolean();
    private final ExecutorService workers = Executors.newFixedThreadPool(WORKERS);
    private final Semaphore room = new Semaphore(WORKERS * 2);
    private volatile int percent;

    TexturePack(File files, Progress progress, Shrinker shrinker) {
        this.files = files;
        this.progress = progress;
        this.shrinker = shrinker;
        work = pending(files);
        large = new File(work, "large");
    }

    static String clean(String path) {
        String name = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
        Matcher matcher = NAME.matcher(name);
        return matcher.matches() ? (matcher.group(1) + "." + matcher.group(4)).toLowerCase(Locale.ROOT) : null;
    }

    static int limit(String name) {
        Matcher matcher = NAME.matcher(name);
        if (!matcher.matches()) return 1024;
        try { return Math.min(2048, Math.max(1024, 2 * Math.max(Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3))))); }
        catch (NumberFormatException huge) { return 2048; }
    }

    void percent(long done, long total) { percent = total > 0 ? (int) Math.min(100, done * 100 / total) : 0; }

    void add(String path, Source source) throws IOException {
        String name = clean(path);
        if (name == null || !names.add(name)) return;
        if (work.getUsableSpace() < RESERVE) throw new NoSpaceException();
        File target = new File(work, name), raw = new File(large, name);
        try (OutputStream output = new FileOutputStream(raw)) {
            source.write(output);
        } catch (Archive.DamagedException | Archive.MethodException damaged) {
            raw.delete();
            names.remove(name);
            return;
        }
        if (!name.endsWith(".dds") || raw.length() < LARGE) {
            if (!raw.renameTo(target)) throw new IOException("rename");
            done();
            return;
        }
        try { room.acquire(); }
        catch (InterruptedException stop) { throw new IOException(stop); }
        workers.execute(() -> {
            try {
                int result = shrinker.shrink(raw.getPath(), target.getPath(), limit(name));
                if (result == 1) raw.delete();
                else {
                    target.delete();
                    if (result < 0) raw.delete();
                    else if (!raw.renameTo(target)) failed.set(true);
                }
                if (result >= 0) done();
            } catch (Throwable error) {
                failed.set(true);
            } finally {
                room.release();
            }
        });
    }

    private void done() { progress.update(finished.incrementAndGet(), percent); }

    private interface Reader { void read() throws IOException; }

    private int run(Reader reader) throws IOException {
        delete(work);
        if (!large.mkdirs()) throw new IOException("folder");
        boolean complete = false;
        try {
            reader.read();
            workers.shutdown();
            try { if (!workers.awaitTermination(30, TimeUnit.MINUTES)) throw new IOException("timeout"); }
            catch (InterruptedException stop) { throw new IOException(stop); }
            if (failed.get()) throw work.getUsableSpace() < RESERVE ? new NoSpaceException() : new IOException("convert");
            if (finished.get() == 0) throw new EmptyException();
            delete(large);
            File target = root(files);
            if (target.exists() && !delete(target)) throw new IOException("delete");
            if (!work.renameTo(target)) throw new IOException("rename");
            complete = true;
            return finished.get();
        } finally {
            if (!complete) {
                workers.shutdownNow();
                try { workers.awaitTermination(1, TimeUnit.MINUTES); }
                catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
                delete(work);
            }
        }
    }

    int installArchive(FileChannel channel) throws IOException {
        ByteBuffer head = ByteBuffer.allocate(6);
        while (head.hasRemaining() && channel.read(head, head.position()) >= 0) { }
        boolean seven = head.get(0) == '7' && head.get(1) == 'z' && (head.get(2) & 255) == 0xBC && (head.get(3) & 255) == 0xAF;
        return seven ? installSeven(channel) : installZip(channel);
    }

    private int installZip(FileChannel channel) throws IOException {
        Archive archive = new Archive(channel);
        return run(() -> {
            long total = 0, done = 0;
            for (Archive.Entry entry : archive.entries) total += entry.size;
            for (Archive.Entry entry : archive.entries) {
                add(entry.name, output -> archive.extract(entry, output));
                percent(done += entry.size, total);
            }
        });
    }

    private int installSeven(FileChannel channel) throws IOException {
        channel.position(0);
        return run(() -> {
            try (SevenZFile archive = new SevenZFile(channel)) {
                long total = 0, done = 0;
                for (SevenZArchiveEntry entry : archive.getEntries()) total += entry.getSize();
                byte[] buffer = new byte[256 * 1024];
                SevenZArchiveEntry entry;
                while ((entry = archive.getNextEntry()) != null) {
                    if (!entry.isDirectory() && entry.hasStream()) add(entry.getName(), output -> {
                        for (int length; (length = archive.read(buffer, 0, buffer.length)) > 0;) output.write(buffer, 0, length);
                    });
                    percent(done += entry.getSize(), total);
                }
            }
        });
    }

    interface Folder { void each(TexturePack pack) throws IOException; }

    int installFolder(Folder folder) throws IOException { return run(() -> folder.each(this)); }

    static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[256 * 1024];
        for (int length; (length = input.read(buffer)) > 0;) output.write(buffer, 0, length);
    }

    static boolean delete(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        return !file.exists() || file.delete();
    }
}
