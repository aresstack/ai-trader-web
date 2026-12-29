package com.aresstack.aitrader.adapter.avatar;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Reads the sound out of a WAV file, for tests and previews. */
final class Wavs {
    private Wavs() {
    }

    static Sound read(byte[] wav) {
        ByteBuffer bytes = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        int rate = 0;
        int channels = 1;
        int at = 12;
        while (at + 8 <= wav.length) {
            String id = new String(wav, at, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int size = bytes.getInt(at + 4);
            if (id.equals("fmt ")) {
                channels = bytes.getShort(at + 10);
                rate = bytes.getInt(at + 12);
            } else if (id.equals("data")) {
                int length = Math.min(size < 0 ? Integer.MAX_VALUE : size, wav.length - at - 8) / 2 / channels;
                short[] samples = new short[length];
                for (int i = 0; i < length; i++) samples[i] = bytes.getShort(at + 8 + 2 * i * channels);
                return new Sound(rate, samples);
            }
            at += 8 + size + (size & 1);
        }
        throw new IllegalArgumentException("no sound in this WAV");
    }
}
