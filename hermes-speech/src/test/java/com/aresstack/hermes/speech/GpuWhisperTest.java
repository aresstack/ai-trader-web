package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpuWhisperTest {
    private static void zip(Path archive, String entry, String content) throws Exception {
        try (OutputStream out = Files.newOutputStream(archive); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry(entry));
            zip.write(content.getBytes());
            zip.closeEntry();
        }
    }

    @Test
    void writesSixteenKilohertzMonoWav() {
        byte[] wav = GpuWhisper.wav(new float[]{0f, 1f, -1f, 0.5f});
        ByteBuffer header = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);

        assertEquals(44 + 8, wav.length);
        assertEquals("RIFF", new String(wav, 0, 4));
        assertEquals(1, header.getShort(22)); // mono
        assertEquals(16000, header.getInt(24));
        assertEquals(16, header.getShort(34));
        assertEquals(0, header.getShort(44));
        assertEquals(32767, header.getShort(46));
        assertEquals(-32767, header.getShort(48));
    }

    @Test
    void knowsTheChecksumOfAFile(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("abc.txt");
        Files.writeString(file, "abc");

        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", GpuWhisper.sha256(file));
    }

    @Test
    void unpacksIntoItsFolder(@TempDir Path folder) throws Exception {
        Path archive = folder.resolve("a.zip");
        zip(archive, "Release/whisper-server.exe", "program");

        GpuWhisper.unpack(archive, folder.resolve("out"));

        assertEquals("program", Files.readString(folder.resolve("out/Release/whisper-server.exe")));
    }

    @Test
    void refusesAnArchiveThatWritesOutsideItsFolder(@TempDir Path folder) throws Exception {
        Path archive = folder.resolve("evil.zip");
        zip(archive, "../escaped.txt", "x");

        assertThrows(java.io.IOException.class, () -> GpuWhisper.unpack(archive, folder.resolve("out")));
        assertFalse(Files.exists(folder.resolve("escaped.txt")));
    }

    @Test
    void isNotInstalledBeforeProgramAndModelAreThere(@TempDir Path home) throws Exception {
        GpuWhisper whisper = new GpuWhisper(home, "large-v3", "de", new Downloads());
        assertFalse(whisper.installed());
        assertTrue(whisper.describe().contains("wird eingerichtet"));

        Files.createDirectories(home.resolve("whisper-cpp/" + GpuWhisper.BUILD + "/Release"));
        Files.writeString(home.resolve("whisper-cpp/" + GpuWhisper.BUILD + "/Release/whisper-server.exe"), "x");
        Files.createDirectories(home.resolve("models"));
        Files.writeString(home.resolve("models/ggml-large-v3.bin"), "x");

        assertTrue(whisper.installed());
        assertTrue(whisper.describe().startsWith("large-v3 auf der Grafikkarte"));
    }

    @Test
    void leavesTheServerOfAnotherRunningProgramAlone(@TempDir Path folder) throws Exception {
        // The note of a program that is alive (this test's own process stands in for it) while another one starts.
        Path note = folder.resolve("server-" + ProcessHandle.current().pid() + ".pid");
        Files.writeString(note, "999999999");

        GpuWhisper.stopLeftOver(note, 1L);

        assertTrue(Files.exists(note), "another running program's server is not a left-over");
    }

    @Test
    void clearsTheNoteOfAProgramThatIsGone(@TempDir Path folder) throws Exception {
        Path note = folder.resolve("server-999999999.pid");
        Files.writeString(note, "999999998");

        GpuWhisper.stopLeftOver(note, 1L);

        assertFalse(Files.exists(note));
    }
}
