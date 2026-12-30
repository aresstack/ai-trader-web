package com.aresstack.aitrader.adapter.python;

import java.io.IOException;
import java.io.InputStream;

/** The files of the room as they are shipped: the page, the worker, Pyodide and the Python packages. */
final class RoomFiles {
    private RoomFiles() {
    }

    /** @param path as the page asks for it, e.g. {@code /pyodide/pyodide.mjs}; null when there is no such file */
    static byte[] read(String path) {
        if (!path.matches("/(room|pyodide)/[A-Za-z0-9_.+-]+")) return null;
        try (InputStream file = RoomFiles.class.getResourceAsStream("/python" + path)) {
            return file == null ? null : file.readAllBytes();
        } catch (IOException unreadable) {
            return null;
        }
    }

    static String type(String path) {
        String end = path.substring(path.lastIndexOf('.') + 1);
        return switch (end) {
            case "html" -> "text/html; charset=utf-8";
            case "mjs", "js" -> "text/javascript; charset=utf-8";
            case "json" -> "application/json";
            case "wasm" -> "application/wasm";
            case "py" -> "text/plain; charset=utf-8";
            default -> "application/octet-stream";
        };
    }
}
