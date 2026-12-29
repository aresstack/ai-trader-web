package com.aresstack.hermes.speech;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Samples in [-1, 1] as a mono WAV file, 16-bit PCM. */
final class Wav {
    private Wav() {
    }

    static byte[] encode(float[] samples, int sampleRate) {
        int data = samples.length * 2;
        ByteBuffer out = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN);
        out.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + data).put(new byte[]{'W', 'A', 'V', 'E'});
        out.put(new byte[]{'f', 'm', 't', ' '}).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(sampleRate).putInt(sampleRate * 2).putShort((short) 2).putShort((short) 16);
        out.put(new byte[]{'d', 'a', 't', 'a'}).putInt(data);
        for (float sample : samples) {
            float clipped = Float.isNaN(sample) ? 0f : Math.max(-1f, Math.min(1f, sample));
            out.putShort((short) Math.round(clipped * 32767f));
        }
        return out.array();
    }
}
