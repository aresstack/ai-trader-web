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

/** A complete copy of a database that is in use; its file is locked and cannot simply be read. */
final class DatabaseCopy {
    private DatabaseCopy() {
    }

    /** @param file name of the database's file */
    static void write(Connection connection, String file, Path target) throws IOException {
        Path packed = Files.createTempFile("aitrader-", ".zip");
        try (Statement statement = connection.createStatement()) {
            // The database's own way to a copy while it is open: its file, packed.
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
            throw new IOException("Der Speicher lässt sich nicht kopieren.", failure);
        } finally {
            Files.deleteIfExists(packed);
        }
    }
}
