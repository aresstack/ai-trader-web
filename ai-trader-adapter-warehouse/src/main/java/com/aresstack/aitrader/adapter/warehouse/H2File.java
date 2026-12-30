package com.aresstack.aitrader.adapter.warehouse;

import java.nio.file.Path;

/** Where a database of the program lies, as the driver wants to hear it. */
final class H2File {
    private static final String ENDING = ".mv.db";

    private H2File() {
    }

    /**
     * The address of a database in the given folder. Its file is read in a way that survives the interruption of a thread:
     * with the usual one, a single reader that is called off while it reads leaves the whole database unusable until the
     * program is started again. What is on disk is the same either way.
     *
     * @param file name of the database's file in its folder, such as {@code reports.mv.db}
     */
    static String in(Path folder, String file) {
        return "jdbc:h2:async:" + folder.toAbsolutePath().resolve(file.substring(0, file.length() - ENDING.length())).toString().replace('\\', '/');
    }
}
