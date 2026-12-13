package com.google.android.patch.cameralooks;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Reads only the crashing thread and relative addresses from Android's tombstone protobuf. */
final class FairphoneTombstone {
    private static final int MAX_TRACE = 8 * 1024 * 1024;
    private static final int MAX_FRAMES = 24;

    private FairphoneTombstone() {}

    static void append(InputStream trace, StringBuilder report) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int count; (count = trace.read(buffer)) != -1; ) {
            if (count > MAX_TRACE - data.size()) throw new IOException("Oversized native trace");
            data.write(buffer, 0, count);
        }
        byte[] bytes = data.toByteArray();
        Proto tombstone = new Proto(bytes, 0, bytes.length);
        long crashingTid = -1;
        while (tombstone.next()) {
            if (tombstone.field == 6 && tombstone.wire == 0) {
                crashingTid = tombstone.number;
            } else if (tombstone.field == 14 && tombstone.wire == 2) {
                String abort = tombstone.text(512);
                if (abort.contains("aion_context.cc:18") && abort.contains("valid_")) {
                    report.append("Native abort: AION buffer initialization failed\n");
                }
            }
        }
        if (crashingTid < 0) return;

        tombstone = new Proto(bytes, 0, bytes.length);
        while (tombstone.next()) {
            if (tombstone.field != 16 || tombstone.wire != 2) continue;
            Proto entry = tombstone.message();
            long tid = 0;
            Proto thread = null;
            while (entry.next()) {
                if (entry.field == 1 && entry.wire == 0) tid = entry.number;
                if (entry.field == 2 && entry.wire == 2) thread = entry.message();
            }
            if (tid == crashingTid && thread != null) {
                appendFrames(thread, report);
                return;
            }
        }
    }

    private static void appendFrames(Proto thread, StringBuilder report) throws IOException {
        int index = 0;
        while (index < MAX_FRAMES && thread.next()) {
            if (thread.field != 4 || thread.wire != 2) continue;
            Proto frame = thread.message();
            long offset = 0;
            String path = "";
            String buildId = "";
            while (frame.next()) {
                if (frame.field == 1 && frame.wire == 0) offset = frame.number;
                if (frame.field == 6 && frame.wire == 2) path = frame.text(1024);
                if (frame.field == 8 && frame.wire == 2) buildId = frame.text(128);
            }
            String library = path.substring(path.lastIndexOf('/') + 1);
            if (!library.matches("lib[A-Za-z0-9_.+\\-]{1,96}\\.so|base\\.apk|boot\\.oat")) {
                library = "[other code]";
            }
            report.append('#').append(index++).append(' ').append(library)
                    .append(" +0x").append(Long.toHexString(offset));
            if (buildId.matches("[A-Fa-f0-9]{8,128}")) {
                report.append(" (build ID ").append(buildId).append(')');
            }
            report.append('\n');
        }
    }

    private static final class Proto {
        private final byte[] bytes;
        private final int end;
        private int position;
        private int start;
        private int field;
        private int wire;
        private long number;

        Proto(byte[] bytes, int start, int end) {
            this.bytes = bytes;
            this.position = start;
            this.end = end;
        }

        boolean next() throws IOException {
            if (position == end) return false;
            long tag = varint();
            if (tag < 8 || tag > 0xffff_ffffL) throw new IOException("Invalid protobuf tag");
            field = (int) (tag >>> 3);
            wire = (int) (tag & 7);
            switch (wire) {
                case 0 -> number = varint();
                case 1 -> skip(8);
                case 2 -> {
                    long length = varint();
                    start = position;
                    skip(length);
                }
                case 5 -> skip(4);
                default -> throw new IOException("Invalid protobuf wire type");
            }
            return true;
        }

        private void skip(long length) throws IOException {
            if (length < 0 || length > end - position) throw new IOException("Truncated protobuf field");
            position += (int) length;
        }

        private long varint() throws IOException {
            long value = 0;
            for (int shift = 0; shift < 64 && position < end; shift += 7) {
                int next = bytes[position++] & 0xff;
                if (shift == 63 && next > 1) break;
                value |= (long) (next & 0x7f) << shift;
                if (next < 0x80) return value;
            }
            throw new IOException("Invalid protobuf varint");
        }

        Proto message() {
            return new Proto(bytes, start, position);
        }

        String text(int limit) {
            return position - start <= limit
                    ? new String(bytes, start, position - start, StandardCharsets.UTF_8) : "";
        }
    }
}
