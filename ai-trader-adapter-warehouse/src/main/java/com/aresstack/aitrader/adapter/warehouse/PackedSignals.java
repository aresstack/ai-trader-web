package com.aresstack.aitrader.adapter.warehouse;

import com.aresstack.aitrader.application.evidence.ShareSignals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** The days, prices and signals of one share as a compact block of bytes; ten years take about 40 KB. */
final class PackedSignals {
    private PackedSignals() {
    }

    static byte[] pack(ShareSignals share) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(48_000);
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(bytes, deflater, 8192))) {
            rising(out, share.days());
            for (float price : share.open()) out.writeFloat(price);
            for (float price : share.close()) out.writeFloat(price);
            out.write(share.trend());
            Map<String, int[]> signals = new TreeMap<>(share.signals());
            number(out, signals.size());
            for (Map.Entry<String, int[]> entry : signals.entrySet()) {
                out.writeUTF(entry.getKey());
                rising(out, entry.getValue());
            }
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        } finally {
            deflater.end();
        }
        return bytes.toByteArray();
    }

    static ShareSignals unpack(String isin, String name, String market, long stamp, byte[] content) {
        try (DataInputStream in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(content)))) {
            int[] days = rising(in);
            float[] open = new float[days.length];
            float[] close = new float[days.length];
            for (int i = 0; i < days.length; i++) open[i] = in.readFloat();
            for (int i = 0; i < days.length; i++) close[i] = in.readFloat();
            byte[] trend = in.readNBytes(days.length);
            int subjects = number(in);
            Map<String, int[]> signals = new HashMap<>();
            for (int i = 0; i < subjects; i++) signals.put(in.readUTF(), rising(in));
            return new ShareSignals(isin, name, market, stamp, days, open, close, trend, signals);
        } catch (IOException damaged) {
            throw new UncheckedIOException("Die gespeicherten Signale von " + name + " sind beschädigt.", damaged);
        }
    }

    /** Ascending numbers as the steps between them, which mostly fit into one byte. */
    private static void rising(DataOutputStream out, int[] values) throws IOException {
        number(out, values.length);
        int before = 0;
        for (int value : values) {
            number(out, value - before);
            before = value;
        }
    }

    private static int[] rising(DataInputStream in) throws IOException {
        int[] values = new int[number(in)];
        int before = 0;
        for (int i = 0; i < values.length; i++) values[i] = before += number(in);
        return values;
    }

    private static void number(DataOutputStream out, int value) throws IOException {
        while ((value & ~0x7F) != 0) {
            out.writeByte(value & 0x7F | 0x80);
            value >>>= 7;
        }
        out.writeByte(value);
    }

    private static int number(DataInputStream in) throws IOException {
        int value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int next = in.readUnsignedByte();
            value |= (next & 0x7F) << shift;
            if ((next & 0x80) == 0) return value;
        }
        throw new IOException("not a number");
    }
}
