package demo.ui.fx.sound;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;

/**
 * Windows' default playback device through {@code winmm}'s wave output, opened on the "wave mapper": the
 * device Windows has chosen as default, the same the advisors' voice plays on ({@code PlaySound} goes this
 * way too). Windows mixes it with every other sound and moves it along when the user chooses another default
 * device.
 */
final class WaveOut implements SoundOutput {
    interface WinMM extends StdCallLibrary {
        int waveOutOpen(PointerByReference handle, int device, Pointer format, Pointer callback, Pointer instance, int flags);

        int waveOutPrepareHeader(Pointer handle, Pointer header, int size);

        int waveOutUnprepareHeader(Pointer handle, Pointer header, int size);

        int waveOutWrite(Pointer handle, Pointer header, int size);

        int waveOutReset(Pointer handle);

        int waveOutClose(Pointer handle);
    }

    private static final int WAVE_MAPPER = -1;
    private static final int WHDR_DONE = 0x1;
    private static final int WHDR_INQUEUE = 0x10;
    /** Blocks of a twentieth of a second; four of them wait at most, so a change is heard within a fifth. */
    private static final int BLOCKS = 4;

    private static final int POINTER = Native.POINTER_SIZE;
    private static final int HEADER_LENGTH = POINTER;
    private static final int HEADER_FLAGS = 2 * POINTER + 8;
    private static final int HEADER_SIZE = 4 * POINTER + 16;

    private final WinMM winmm;
    private final Pointer handle;
    private final Memory[] headers = new Memory[BLOCKS];
    private final Memory[] data = new Memory[BLOCKS];
    private final boolean[] queued = new boolean[BLOCKS];
    private final int blockBytes;
    private volatile boolean closed;

    WaveOut(float sampleRate, int channels) {
        winmm = Native.load("winmm", WinMM.class);
        int rate = Math.round(sampleRate);
        int frame = 2 * channels;
        Memory format = new Memory(18);
        format.setShort(0, (short) 1); // PCM
        format.setShort(2, (short) channels);
        format.setInt(4, rate);
        format.setInt(8, rate * frame);
        format.setShort(12, (short) frame);
        format.setShort(14, (short) 16);
        format.setShort(16, (short) 0);
        PointerByReference opened = new PointerByReference();
        int result = winmm.waveOutOpen(opened, WAVE_MAPPER, format, null, null, 0);
        if (result != 0) throw new IllegalStateException("waveOutOpen: Fehler " + result);
        handle = opened.getValue();
        blockBytes = rate / 20 * frame;
        for (int i = 0; i < BLOCKS; i++) {
            data[i] = new Memory(blockBytes);
            headers[i] = new Memory(HEADER_SIZE);
            headers[i].clear();
            headers[i].setPointer(0, data[i]);
            headers[i].setInt(HEADER_LENGTH, blockBytes);
            result = winmm.waveOutPrepareHeader(handle, headers[i], HEADER_SIZE);
            if (result != 0) {
                winmm.waveOutClose(handle);
                throw new IllegalStateException("waveOutPrepareHeader: Fehler " + result);
            }
        }
    }

    @Override
    public synchronized void write(byte[] samples, int offset, int length) {
        while (length > 0 && !closed) {
            int block = free();
            if (block < 0) {
                pause();
                continue;
            }
            int part = Math.min(length, blockBytes);
            data[block].write(0, samples, offset, part);
            headers[block].setInt(HEADER_LENGTH, part);
            headers[block].setInt(HEADER_FLAGS, headers[block].getInt(HEADER_FLAGS) & ~WHDR_DONE);
            int result = winmm.waveOutWrite(handle, headers[block], HEADER_SIZE);
            if (result != 0) {
                if (!closed) LOG.log(System.Logger.Level.WARNING, "Sound: waveOutWrite failed with error {0}", result);
                return;
            }
            queued[block] = true;
            offset += part;
            length -= part;
        }
    }

    /** A block Windows is not playing from, or -1. */
    private int free() {
        for (int i = 0; i < BLOCKS; i++) {
            if (!queued[i]) return i;
            int flags = headers[i].getInt(HEADER_FLAGS);
            if ((flags & WHDR_DONE) != 0 && (flags & WHDR_INQUEUE) == 0) {
                queued[i] = false;
                return i;
            }
        }
        return -1;
    }

    private boolean playing() {
        for (int i = 0; i < BLOCKS; i++) {
            if (queued[i] && (headers[i].getInt(HEADER_FLAGS) & WHDR_DONE) == 0) return true;
        }
        return false;
    }

    private static void pause() {
        try {
            Thread.sleep(3);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void silence() {
        if (!closed) winmm.waveOutReset(handle);
    }

    @Override
    public synchronized void drain() {
        long end = System.nanoTime() + 2_000_000_000L;
        while (!closed && playing() && System.nanoTime() < end && !Thread.currentThread().isInterrupted()) pause();
    }

    @Override
    public String name() {
        return "Windows default device (winmm wave mapper)";
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        // Ends a write that is waiting, and gives every block back.
        winmm.waveOutReset(handle);
        synchronized (this) {
            for (Memory header : headers) winmm.waveOutUnprepareHeader(handle, header, HEADER_SIZE);
            winmm.waveOutClose(handle);
        }
    }
}
