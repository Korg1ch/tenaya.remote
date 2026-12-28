// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.protocol;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lightweight zero-dependency Protobuf v2/v3 wire codec with varint length framing.
 */
public final class ProtoCodec {
    private static final int MAX_FRAME_SIZE = 1024 * 1024;

    private ProtoCodec() {}

    public static final class Msg {
        private final Map<Integer, List<Object>> fields = new HashMap<>();

        public boolean has(int field) {
            return fields.containsKey(field);
        }

        public Integer getInt(int field) {
            List<Object> vals = fields.get(field);
            if (vals == null) return null;
            for (Object v : vals) {
                if (v instanceof Long) return ((Long) v).intValue();
            }
            return null;
        }

        public byte[] getBytes(int field) {
            List<Object> vals = fields.get(field);
            if (vals == null) return null;
            for (Object v : vals) {
                if (v instanceof byte[]) return (byte[]) v;
            }
            return null;
        }

        public String getString(int field) {
            byte[] b = getBytes(field);
            return b == null ? null : new String(b, StandardCharsets.UTF_8);
        }

        public Msg getMsg(int field) throws IOException {
            byte[] b = getBytes(field);
            return b == null ? null : parse(b);
        }

        public static Msg parse(byte[] data) throws IOException {
            Msg m = new Msg();
            int i = 0;
            while (i < data.length) {
                long[] tagRes = readVarint(data, i);
                long tag = tagRes[0];
                i = (int) tagRes[1];
                int field = (int) (tag >>> 3);
                int wire = (int) (tag & 0x07);
                if (wire == 0) {
                    long[] valRes = readVarint(data, i);
                    i = (int) valRes[1];
                    add(m, field, Long.valueOf(valRes[0]));
                } else if (wire == 1) {
                    if (i + 8 > data.length) throw new EOFException("fixed64");
                    i += 8;
                } else if (wire == 2) {
                    long[] lenRes = readVarint(data, i);
                    long rawLen = lenRes[0];
                    i = (int) lenRes[1];
                    if (rawLen < 0 || rawLen > data.length - i) {
                        throw new EOFException("bytes");
                    }
                    int len = (int) rawLen;
                    byte[] copy = new byte[len];
                    System.arraycopy(data, i, copy, 0, len);
                    i += len;
                    add(m, field, copy);
                } else if (wire == 5) {
                    if (i + 4 > data.length) throw new EOFException("fixed32");
                    i += 4;
                } else {
                    throw new IOException("Unsupported wire type " + wire);
                }
            }
            return m;
        }

        private static void add(Msg m, int field, Object val) {
            List<Object> list = m.fields.get(field);
            if (list == null) {
                list = new ArrayList<>(2);
                m.fields.put(field, list);
            }
            list.add(val);
        }
    }

    public static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        public void writeVarintField(int field, long val) {
            writeRawVarint(((long) field << 3) | 0L);
            writeRawVarint(val);
        }

        public void writeBytesField(int field, byte[] b) {
            writeRawVarint(((long) field << 3) | 2L);
            writeRawVarint(b.length);
            out.write(b, 0, b.length);
        }

        public void writeStringField(int field, String s) {
            writeBytesField(field, s.getBytes(StandardCharsets.UTF_8));
        }

        public void writeMsgField(int field, Writer inner) {
            writeBytesField(field, inner.toByteArray());
        }

        private void writeRawVarint(long v) {
            while (true) {
                int b = (int) (v & 0x7FL);
                v >>>= 7;
                if (v == 0) {
                    out.write(b);
                    break;
                }
                out.write(b | 0x80);
            }
        }

        public byte[] toByteArray() {
            return out.toByteArray();
        }
    }

    private static long[] readVarint(byte[] data, int off) throws IOException {
        long res = 0;
        int shift = 0;
        for (int idx = 0; idx < 10; idx++) {
            if (off >= data.length) throw new EOFException("varint");
            int b = data[off++] & 0xFF;
            if (idx == 9 && (b & 0xFE) != 0) {
                throw new IOException("varint overflow");
            }
            res |= ((long) (b & 0x7F)) << shift;
            if ((b & 0x80) == 0) return new long[]{res, off};
            shift += 7;
        }
        throw new IOException("varint overflow");
    }

    public static Msg readDelimited(InputStream in) throws IOException {
        long lenLong = 0;
        int shift = 0;
        boolean complete = false;
        for (int idx = 0; idx < 10; idx++) {
            int b = in.read();
            if (b < 0) throw new EOFException("stream closed");
            if (idx == 9 && (b & 0xFE) != 0) {
                throw new IOException("Frame length varint overflow");
            }
            lenLong |= ((long) (b & 0x7F)) << shift;
            if ((b & 0x80) == 0) {
                complete = true;
                break;
            }
            shift += 7;
        }
        if (!complete) {
            throw new IOException("Frame length varint overflow");
        }
        if (lenLong < 0 || lenLong > MAX_FRAME_SIZE) {
            throw new IOException("Invalid frame size: " + lenLong);
        }
        int len = (int) lenLong;
        byte[] buf = new byte[len];
        int pos = 0;
        while (pos < len) {
            int r = in.read(buf, pos, len - pos);
            if (r < 0) throw new EOFException("truncated frame");
            pos += r;
        }
        return Msg.parse(buf);
    }

    public static void writeDelimited(OutputStream out, byte[] payload) throws IOException {
        if (payload == null) throw new IOException("Null payload");
        ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 5);
        int v = payload.length;
        while (true) {
            int b = v & 0x7F;
            v >>>= 7;
            if (v == 0) {
                frame.write(b);
                break;
            }
            frame.write(b | 0x80);
        }
        frame.write(payload);
        out.write(frame.toByteArray());
        out.flush();
    }
}