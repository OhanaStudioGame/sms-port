package org.smsunified.mobile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

final class Archive {
    static final class NotZipException extends IOException {}
    static final class DamagedException extends IOException {
        DamagedException(String message) { super(message); }
    }
    static final class MethodException extends IOException {
        final int method;
        MethodException(int method) {
            super("method " + method);
            this.method = method;
        }
    }

    static final class Entry {
        String name;
        int method, flags;
        long crc, packed, size, offset;
    }

    static final int ENCRYPTED = -1;
    private static final int STORED = 0, DEFLATED = 8, DEFLATED64 = 9;
    private static final long UNKNOWN = 0xFFFFFFFFL;
    private static final int LOCAL = 0x04034B50, CENTRAL = 0x02014B50, END = 0x06054B50;
    private static final int LOCATOR64 = 0x07064B50, END64 = 0x06064B50;

    private final FileChannel channel;
    private long base;
    final List<Entry> entries = new ArrayList<>();

    Archive(FileChannel channel) throws IOException {
        this.channel = channel;
        readDirectory();
    }

    private ByteBuffer read(long position, int length) throws IOException {
        if (position < 0 || length < 0 || position + length > channel.size()) throw new DamagedException("range");
        ByteBuffer buffer = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        while (buffer.hasRemaining())
            if (channel.read(buffer, position + buffer.position()) < 0) throw new DamagedException("end");
        buffer.flip();
        return buffer;
    }

    private static long unsigned(int value) { return value & UNKNOWN; }
    private static int unsigned(short value) { return value & 0xFFFF; }

    private void readDirectory() throws IOException {
        long length = channel.size();
        if (length < 4) throw new NotZipException();
        boolean starts = read(0, 4).getInt(0) == LOCAL;
        int window = (int)Math.min(length, 65557);
        ByteBuffer tail = read(length - window, window);
        int at = window - 22;
        while (at >= 0 && (tail.getInt(at) != END || at + 22 + unsigned(tail.getShort(at + 20)) > window)) --at;
        if (at < 0) {
            if (starts) throw new DamagedException("directory");
            throw new NotZipException();
        }
        long end = length - window + at;
        long count = unsigned(tail.getShort(at + 10));
        long size = unsigned(tail.getInt(at + 12));
        long offset = unsigned(tail.getInt(at + 16));
        long finish = end;
        if (end >= 20) {
            ByteBuffer locator = read(end - 20, 20);
            if (locator.getInt(0) == LOCATOR64) {
                long position = locator.getLong(8);
                if (position < 0 || position + 56 > length || read(position, 4).getInt(0) != END64) position = end - 76;
                ByteBuffer record = read(position, 56);
                if (record.getInt(0) != END64) throw new DamagedException("directory");
                count = record.getLong(32);
                size = record.getLong(40);
                offset = record.getLong(48);
                finish = position;
            }
        }
        if (size < 0 || size > finish || size > 256L * 1024 * 1024) throw new DamagedException("directory");
        base = finish - size - offset;
        ByteBuffer directory = read(finish - size, (int)size);
        if (size >= 4 && directory.getInt(0) != CENTRAL) {
            base = 0;
            directory = read(offset, (int)size);
        }
        while (directory.remaining() >= 46 && entries.size() < count) {
            int start = directory.position();
            if (directory.getInt(start) != CENTRAL) throw new DamagedException("directory");
            Entry entry = new Entry();
            entry.flags = unsigned(directory.getShort(start + 8));
            entry.method = unsigned(directory.getShort(start + 10));
            entry.crc = unsigned(directory.getInt(start + 16));
            entry.packed = unsigned(directory.getInt(start + 20));
            entry.size = unsigned(directory.getInt(start + 24));
            entry.offset = unsigned(directory.getInt(start + 42));
            int name = unsigned(directory.getShort(start + 28)), extra = unsigned(directory.getShort(start + 30));
            int next = start + 46 + name + extra + unsigned(directory.getShort(start + 32));
            if (next > directory.limit()) throw new DamagedException("directory");
            byte[] text = new byte[name];
            directory.position(start + 46);
            directory.get(text);
            entry.name = new String(text, StandardCharsets.UTF_8);
            readLarge(directory, start + 46 + name, extra, entry);
            entries.add(entry);
            directory.position(next);
        }
    }

    private static void readLarge(ByteBuffer data, int at, int length, Entry entry) {
        int end = at + length;
        while (at + 4 <= end) {
            int id = unsigned(data.getShort(at)), size = unsigned(data.getShort(at + 2));
            at += 4;
            if (at + size > end) return;
            if (id == 1) {
                int stop = at + size;
                if (entry.size == UNKNOWN && at + 8 <= stop) { entry.size = data.getLong(at); at += 8; }
                if (entry.packed == UNKNOWN && at + 8 <= stop) { entry.packed = data.getLong(at); at += 8; }
                if (entry.offset == UNKNOWN && at + 8 <= stop) entry.offset = data.getLong(at);
                return;
            }
            at += size;
        }
    }

    void extract(Entry entry, OutputStream output) throws IOException {
        if ((entry.flags & 1) != 0) throw new MethodException(ENCRYPTED);
        if (entry.method != STORED && entry.method != DEFLATED && entry.method != DEFLATED64)
            throw new MethodException(entry.method);
        long header = base + entry.offset;
        ByteBuffer local = read(header, 30);
        if (local.getInt(0) != LOCAL) throw new DamagedException("entry");
        long start = header + 30 + unsigned(local.getShort(26)) + unsigned(local.getShort(28));
        if (entry.packed < 0 || start + entry.packed > channel.size()) throw new DamagedException("entry");
        Checked checked = new Checked(output, entry.size);
        if (entry.method == DEFLATED64) new Inflate64(new Section(start, entry.packed), checked).run();
        else if (entry.method == DEFLATED) inflate(new Section(start, entry.packed), checked);
        else {
            InputStream input = new Section(start, entry.packed);
            byte[] buffer = new byte[65536];
            for (int length; (length = input.read(buffer, 0, buffer.length)) > 0;) checked.write(buffer, 0, length);
        }
        checked.verify(entry.crc);
    }

    private static void inflate(InputStream input, Checked output) throws IOException {
        Inflater inflater = new Inflater(true);
        try {
            byte[] packed = new byte[65536], plain = new byte[65536];
            while (!inflater.finished()) {
                int length = inflater.inflate(plain);
                if (length > 0) {
                    output.write(plain, 0, length);
                } else if (inflater.needsInput() && !inflater.finished()) {
                    int count = input.read(packed, 0, packed.length);
                    if (count <= 0) throw new DamagedException("data");
                    inflater.setInput(packed, 0, count);
                } else if (inflater.needsDictionary()) {
                    throw new DamagedException("data");
                }
            }
        } catch (DataFormatException exception) {
            throw new DamagedException("data");
        } finally {
            inflater.end();
        }
    }

    private final class Section extends InputStream {
        private long position, remaining;
        private final byte[] buffer = new byte[65536];
        private int at, limit;

        Section(long position, long remaining) {
            this.position = position;
            this.remaining = remaining;
        }

        private boolean fill() throws IOException {
            if (remaining <= 0) return false;
            int length = (int)Math.min(buffer.length, remaining);
            length = channel.read(ByteBuffer.wrap(buffer, 0, length), position);
            if (length <= 0) return false;
            position += length;
            remaining -= length;
            at = 0;
            limit = length;
            return true;
        }

        @Override public int read() throws IOException { return at < limit || fill() ? buffer[at++] & 0xFF : -1; }

        @Override public int read(byte[] target, int offset, int length) throws IOException {
            if (at == limit && !fill()) return -1;
            int count = Math.min(length, limit - at);
            System.arraycopy(buffer, at, target, offset, count);
            at += count;
            return count;
        }
    }

    private static final class Checked extends OutputStream {
        private final OutputStream output;
        private final long expected;
        private final CRC32 crc = new CRC32();
        private long written;

        Checked(OutputStream output, long expected) {
            this.output = output;
            this.expected = expected;
        }

        @Override public void write(int value) throws IOException { write(new byte[] {(byte)value}, 0, 1); }

        @Override public void write(byte[] data, int offset, int length) throws IOException {
            written += length;
            if (written > expected) throw new DamagedException("size");
            crc.update(data, offset, length);
            output.write(data, offset, length);
        }

        void verify(long value) throws IOException {
            if (written != expected || crc.getValue() != value) throw new DamagedException("checksum");
        }
    }

    static final class Inflate64 {
        private static final int[] LENGTH = {3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 3};
        private static final int[] LENGTH_BITS = {0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 16};
        private static final int[] ORDER = {16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15};
        private final InputStream input;
        private final OutputStream output;
        private final byte[] window = new byte[65536];
        private int at, bits, held;
        private long total;

        Inflate64(InputStream input, OutputStream output) {
            this.input = input;
            this.output = output;
        }

        private int take(int count) throws IOException {
            while (held < count) {
                int next = input.read();
                if (next < 0) throw new DamagedException("data");
                bits |= next << held;
                held += 8;
            }
            int value = bits & ((1 << count) - 1);
            bits >>>= count;
            held -= count;
            return value;
        }

        private void put(byte value) throws IOException {
            window[at++] = value;
            ++total;
            if (at == window.length) {
                output.write(window, 0, at);
                at = 0;
            }
        }

        private static final class Codes {
            final int[] counts = new int[16];
            final int[] symbols;

            Codes(int[] lengths, int from, int size) {
                symbols = new int[size];
                for (int i = 0; i < size; ++i) ++counts[lengths[from + i]];
                counts[0] = 0;
                int[] offsets = new int[16];
                for (int i = 1; i < 15; ++i) offsets[i + 1] = offsets[i] + counts[i];
                for (int i = 0; i < size; ++i) if (lengths[from + i] != 0) symbols[offsets[lengths[from + i]]++] = i;
            }
        }

        private int decode(Codes codes) throws IOException {
            int code = 0, first = 0, index = 0;
            for (int length = 1; length <= 15; ++length) {
                code |= take(1);
                int count = codes.counts[length];
                if (code - first < count) return codes.symbols[index + code - first];
                index += count;
                first = first + count << 1;
                code <<= 1;
            }
            throw new DamagedException("data");
        }

        void run() throws IOException {
            boolean last;
            do {
                last = take(1) == 1;
                int type = take(2);
                if (type == 0) {
                    take(held & 7);
                    int length = take(16);
                    if ((take(16) ^ length) != 0xFFFF) throw new DamagedException("data");
                    while (length-- > 0) put((byte)take(8));
                } else if (type == 1) {
                    int[] lengths = new int[320];
                    for (int i = 0; i < 288; ++i) lengths[i] = i < 144 ? 8 : i < 256 ? 9 : i < 280 ? 7 : 8;
                    for (int i = 288; i < 320; ++i) lengths[i] = 5;
                    block(new Codes(lengths, 0, 288), new Codes(lengths, 288, 32));
                } else if (type == 2) {
                    int literals = take(5) + 257, distances = take(5) + 1, count = take(4) + 4;
                    int[] lengths = new int[320];
                    for (int i = 0; i < count; ++i) lengths[ORDER[i]] = take(3);
                    Codes codes = new Codes(lengths, 0, 19);
                    lengths = new int[320];
                    for (int i = 0; i < literals + distances;) {
                        int symbol = decode(codes);
                        if (symbol < 16) {
                            lengths[i++] = symbol;
                            continue;
                        }
                        if (symbol == 16 && i == 0) throw new DamagedException("data");
                        int value = symbol == 16 ? lengths[i - 1] : 0;
                        int repeat = symbol == 16 ? 3 + take(2) : symbol == 17 ? 3 + take(3) : 11 + take(7);
                        if (i + repeat > literals + distances) throw new DamagedException("data");
                        while (repeat-- > 0) lengths[i++] = value;
                    }
                    block(new Codes(lengths, 0, literals), new Codes(lengths, literals, distances));
                } else {
                    throw new DamagedException("data");
                }
            } while (!last);
            output.write(window, 0, at);
        }

        private void block(Codes literals, Codes distances) throws IOException {
            for (;;) {
                int symbol = decode(literals);
                if (symbol < 256) {
                    put((byte)symbol);
                    continue;
                }
                if (symbol == 256) return;
                if (symbol > 285) throw new DamagedException("data");
                int length = LENGTH[symbol - 257] + take(LENGTH_BITS[symbol - 257]);
                int code = decode(distances);
                int extra = code < 4 ? 0 : (code >> 1) - 1;
                int distance = (code < 4 ? code : (2 + (code & 1)) << extra) + 1 + take(extra);
                if (distance > total || distance > window.length) throw new DamagedException("data");
                while (length-- > 0) put(window[at - distance & 0xFFFF]);
            }
        }
    }
}
