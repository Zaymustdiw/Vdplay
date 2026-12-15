package com.example.videoplayer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal Matroska (.mkv / .webm) chapter reader. Walks the top-level elements
 * of the Segment, follows the SeekHead if chapters are stored after the
 * clusters, and returns the chapter start times and titles.
 * Pure Java, no Android classes, so it can be tested on any JVM.
 */
public final class ChapterParser {

    public static final class Chapter {
        public final long startMs;
        public final String title;

        Chapter(long startMs, String title) {
            this.startMs = startMs;
            this.title = title;
        }
    }

    private static final long ID_EBML = 0x1A45DFA3L;
    private static final long ID_SEGMENT = 0x18538067L;
    private static final long ID_SEEKHEAD = 0x114D9B74L;
    private static final long ID_CLUSTER = 0x1F43B675L;
    private static final long ID_CHAPTERS = 0x1043A770L;
    private static final long ID_SEEK = 0x4DBB;
    private static final long ID_SEEK_ID = 0x53AB;
    private static final long ID_SEEK_POS = 0x53AC;
    private static final long ID_EDITION = 0x45B9;
    private static final long ID_ATOM = 0xB6;
    private static final long ID_TIME_START = 0x91;
    private static final long ID_HIDDEN = 0x98;
    private static final long ID_DISPLAY = 0x80;
    private static final long ID_CHAP_STRING = 0x85;

    private static final int MAX_BODY = 4 * 1024 * 1024;

    private ChapterParser() {}

    /** Returns the chapters of the file, or an empty list if there are none. */
    public static List<Chapter> parse(FileChannel ch) {
        try {
            return parseInternal(ch);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static List<Chapter> parseInternal(FileChannel ch) throws IOException {
        long[] h = header(ch, 0);
        if (h == null || h[0] != ID_EBML) return new ArrayList<>();
        long pos = h[2] + h[1];
        h = header(ch, pos);
        if (h == null || h[0] != ID_SEGMENT) return new ArrayList<>();
        long segStart = pos + h[2];
        pos = segStart;

        long chapterPos = -1;
        boolean jumped = false;
        for (int i = 0; i < 256; i++) {
            h = header(ch, pos);
            if (h == null || h[1] < 0) break;
            long id = h[0];
            long body = pos + h[2];
            if (id == ID_CHAPTERS) {
                return readChapters(ch, body, h[1]);
            } else if (id == ID_SEEKHEAD) {
                byte[] b = readBody(ch, body, h[1]);
                long p = findChapterSeek(b);
                if (p >= 0) chapterPos = segStart + p;
            } else if (id == ID_CLUSTER) {
                if (chapterPos >= 0 && !jumped) {
                    jumped = true;
                    pos = chapterPos;
                    continue;
                }
                break;
            }
            pos = body + h[1];
        }
        return new ArrayList<>();
    }

    private static List<Chapter> readChapters(FileChannel ch, long body, long size)
            throws IOException {
        byte[] b = readBody(ch, body, size);
        List<Chapter> out = new ArrayList<>();
        int p = 0;
        while (p < b.length) {
            long[] e = element(b, p);
            if (e == null) break;
            int dataStart = (int) (p + e[2]);
            int dataEnd = (int) Math.min(b.length, dataStart + e[1]);
            if (e[0] == ID_EDITION) {
                parseEdition(b, dataStart, dataEnd, out);
                if (!out.isEmpty()) break; // first edition with chapters is enough
            }
            p = dataEnd;
        }
        java.util.Collections.sort(out, (x, y) -> Long.compare(x.startMs, y.startMs));
        return out;
    }

    private static void parseEdition(byte[] b, int start, int end, List<Chapter> out) {
        int p = start;
        while (p < end) {
            long[] e = element(b, p);
            if (e == null) break;
            int ds = (int) (p + e[2]);
            int de = (int) Math.min(end, ds + e[1]);
            if (e[0] == ID_ATOM) {
                long startNs = -1;
                String title = null;
                boolean hidden = false;
                int q = ds;
                while (q < de) {
                    long[] c = element(b, q);
                    if (c == null) break;
                    int cs = (int) (q + c[2]);
                    int ce = (int) Math.min(de, cs + c[1]);
                    if (c[0] == ID_TIME_START) {
                        startNs = readUInt(b, cs, ce - cs);
                    } else if (c[0] == ID_HIDDEN) {
                        hidden = readUInt(b, cs, ce - cs) != 0;
                    } else if (c[0] == ID_DISPLAY && title == null) {
                        title = readDisplayTitle(b, cs, ce);
                    }
                    q = ce;
                }
                if (startNs >= 0 && !hidden) {
                    String t = (title == null || title.trim().isEmpty())
                            ? "Chapter " + (out.size() + 1) : title.trim();
                    out.add(new Chapter(startNs / 1_000_000L, t));
                }
            }
            p = de;
        }
    }

    private static String readDisplayTitle(byte[] b, int start, int end) {
        int p = start;
        while (p < end) {
            long[] e = element(b, p);
            if (e == null) break;
            int ds = (int) (p + e[2]);
            int de = (int) Math.min(end, ds + e[1]);
            if (e[0] == ID_CHAP_STRING) {
                return new String(b, ds, de - ds, java.nio.charset.StandardCharsets.UTF_8);
            }
            p = de;
        }
        return null;
    }

    private static long findChapterSeek(byte[] b) {
        int p = 0;
        while (p < b.length) {
            long[] e = element(b, p);
            if (e == null) break;
            int ds = (int) (p + e[2]);
            int de = (int) Math.min(b.length, ds + e[1]);
            if (e[0] == ID_SEEK) {
                long seekId = -1;
                long seekPos = -1;
                int q = ds;
                while (q < de) {
                    long[] c = element(b, q);
                    if (c == null) break;
                    int cs = (int) (q + c[2]);
                    int ce = (int) Math.min(de, cs + c[1]);
                    if (c[0] == ID_SEEK_ID) seekId = readUInt(b, cs, ce - cs);
                    if (c[0] == ID_SEEK_POS) seekPos = readUInt(b, cs, ce - cs);
                    q = ce;
                }
                if (seekId == ID_CHAPTERS && seekPos >= 0) return seekPos;
            }
            p = de;
        }
        return -1;
    }

    // ---- EBML primitives --------------------------------------------------

    private static byte[] readBody(FileChannel ch, long pos, long size) throws IOException {
        if (size < 0 || size > MAX_BODY) throw new IOException("element too large");
        ByteBuffer buf = ByteBuffer.allocate((int) size);
        long p = pos;
        while (buf.hasRemaining()) {
            int n = ch.read(buf, p);
            if (n < 0) break;
            p += n;
        }
        return buf.array();
    }

    /** {id, size, headerLength} read from the channel, or null at end of file. */
    private static long[] header(FileChannel ch, long pos) throws IOException {
        ByteBuffer buf = ByteBuffer.allocate(16);
        int n = ch.read(buf, pos);
        if (n <= 0) return null;
        return element(buf.array(), 0, n);
    }

    private static long[] element(byte[] b, int pos) {
        return element(b, pos, b.length);
    }

    /** {id, size, headerLength} for the element at pos, or null if malformed. */
    private static long[] element(byte[] b, int pos, int limit) {
        if (pos >= limit) return null;
        int first = b[pos] & 0xFF;
        int idLen = Integer.numberOfLeadingZeros(first) - 24 + 1;
        if (idLen < 1 || idLen > 4 || pos + idLen >= limit) return null;
        long id = 0;
        for (int i = 0; i < idLen; i++) id = (id << 8) | (b[pos + i] & 0xFF);

        int sp = pos + idLen;
        int sFirst = b[sp] & 0xFF;
        int sLen = Integer.numberOfLeadingZeros(sFirst) - 24 + 1;
        if (sLen < 1 || sLen > 8 || sp + sLen > limit) return null;
        long size = sFirst & (0xFF >> sLen);
        boolean allOnes = size == (0xFF >> sLen);
        for (int i = 1; i < sLen; i++) {
            int v = b[sp + i] & 0xFF;
            size = (size << 8) | v;
            if (v != 0xFF) allOnes = false;
        }
        if (allOnes) size = -1; // unknown size
        return new long[]{id, size, idLen + sLen};
    }

    private static long readUInt(byte[] b, int off, int len) {
        long v = 0;
        for (int i = 0; i < len && i < 8; i++) v = (v << 8) | (b[off + i] & 0xFF);
        return v;
    }
}
