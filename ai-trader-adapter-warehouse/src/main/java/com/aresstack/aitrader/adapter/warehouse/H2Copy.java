package com.aresstack.aitrader.adapter.warehouse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** The database's own way to a complete copy of its file while it is in use. */
final class H2Copy {
    private H2Copy() {
    }

    /** @param file name of the database's file in its folder */
    static void of(Connection connection, String file, Path target) throws IOException {
        Path packed = Files.createTempFile("aitrader-", ".zip");
        try (Statement statement = connection.createStatement()) {
            statement.execute("BACKUP TO '" + packed.toAbsolutePath().toString().replace("'", "''") + "'");
            try (ZipInputStream files = new ZipInputStream(Files.newInputStream(packed))) {
                for (ZipEntry entry = files.getNextEntry(); entry != null; entry = files.getNextEntry()) {
                    if (!entry.getName().endsWith(file)) continue;
                    Files.copy(files, target, StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
            }
            throw new IOException("The copy holds no " + file + ".");
        } catch (SQLException failure) {
            throw new IOException("Die Datenbank " + file + " lässt sich nicht kopieren.", failure);
        } finally {
            Files.deleteIfExists(packed);
        }
    }
}
