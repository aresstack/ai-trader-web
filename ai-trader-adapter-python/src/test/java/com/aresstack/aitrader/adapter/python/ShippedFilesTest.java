package com.aresstack.aitrader.adapter.python;

import com.aresstack.aitrader.application.python.PythonTools;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

/** The foreign files are exactly those of the official release, and nothing outside the room can be read. */
class ShippedFilesTest {
    @Test void everyFileIsTheReleased() throws IOException, NoSuchAlgorithmException {
        String sums = new String(RoomFiles.read("/pyodide/SHA256SUMS"), StandardCharsets.US_ASCII);
        assertTrue(sums.lines().count() > 20);
        for (String line : sums.lines().toList()) {
            String[] entry = line.split(" {2}");
            byte[] file = RoomFiles.read("/pyodide/" + entry[1]);
            assertNotNull(file, entry[1]);
            assertEquals(entry[0], HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file)), entry[1]);
        }
    }

    @Test void theListOfPackagesNamesOnlyWhatIsThere() throws IOException {
        var packages = new ObjectMapper().readTree(RoomFiles.read("/pyodide/pyodide-lock.json")).path("packages");
        assertTrue(packages.has("pandas") && packages.has("matplotlib") && packages.has("statsmodels"));
        packages.forEach(one -> assertNotNull(RoomFiles.read("/pyodide/" + one.path("file_name").asText()), one.path("name").asText()));
    }

    @Test void nothingElseCanBeRead() {
        assertNull(RoomFiles.read("/room/../pyodide/pyodide.mjs"));
        assertNull(RoomFiles.read("/pyodide/"));
        assertNull(RoomFiles.read("/META-INF/MANIFEST.MF"));
        assertNull(RoomFiles.read("/room/%2e%2e/secret"));
    }

    /** An advisor learns of the data functions from the guide alone. */
    @Test void theGuideNamesEveryDataFunction() {
        String desk = new String(RoomFiles.read("/room/desk.py"), StandardCharsets.UTF_8);
        String names = desk.substring(desk.indexOf("__all__ = [") + 11, desk.indexOf(']', desk.indexOf("__all__ = [")));
        for (String name : names.replace("\"", "").split(",\\s*")) assertTrue(PythonTools.guide().contains("\ndesk." + name + "(") || name.equals("DataError"), name);
    }
}
