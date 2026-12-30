package com.aresstack.aitrader.adapter.local.backup;

import com.aresstack.aitrader.application.backup.BackupPart;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Which files below the data folder are the user's own, and what kind of data they are. The rule is: everything
 * the user made or decided belongs to a state, so a new feature's file is part of it without anybody thinking of
 * it. Left out is
 * <ul>
 *   <li>whatever could open something: the pairing with KeePass, tokens, key files, by place and by name;</li>
 *   <li>what the program fetched or computed and gets again by itself: prices, index lists, provider pages, logs.
 *       A feature keeps such files in a folder named {@code cache} and is done;</li>
 *   <li>what only means something on this computer, such as the folder of the states themselves; and wherever the
 *       user keeps them, the states and reports of this program, or every state would hold the ones before it.</li>
 * </ul>
 */
final class OwnData {
    /** Folders that are never part of a state, with everything below them. */
    private static final Set<String> FOLDERS_LEFT_OUT = Set.of(
            "keepass", "logs", "demo", "sound", "chart-memory", ZipBackupStore.DEFAULT_FOLDER, PreparedRestore.FOLDER,
            "informer/index-memberships", "informer/python", "research/history", "research/evidence", "research/briefing/headlines");
    private static final Set<String> FILES_LEFT_OUT = Set.of(
            "mcp-token.txt", "mcp-endpoint.txt", "launcher.properties", "setup.json", ZipBackupStore.SETTINGS_FILE,
            "research/etf/etf-pages.json", "research/etf/etf-master-data.json", "trading/exchange-rates.json");
    /** Working files, earlier versions, locks, and counters of what a provider was asked for. */
    private static final List<String> ENDINGS_LEFT_OUT = List.of(".tmp", ".part", ".bak", ".lck", ".lock", ".log", ".trace.db",
            "-fetches.properties", "-budget.properties");
    /** Should a secret ever be kept in a file against the rules, its name gives it away. */
    private static final List<String> SECRET_NAMES = List.of("token", "secret", "password", "passwort", "credential", "pairing");
    private static final List<String> SECRET_ENDINGS = List.of(".key", ".kdbx", ".pem", ".p12", ".pfx", ".jks");
    /** Every file this program packs for the user begins like this. */
    private static final String PACKED = "aitrader", PACKED_ENDING = ".zip";
    /** The features below {@code research/} whose data has a name of its own; all others are a window's details. */
    private static final Map<String, BackupPart> FEATURES = Map.ofEntries(
            Map.entry("alerts", BackupPart.ALERTS), Map.entry("practice", BackupPart.PRACTICE),
            Map.entry("journal", BackupPart.JOURNAL), Map.entry("ideas", BackupPart.IDEAS),
            Map.entry("insight", BackupPart.IDEAS), Map.entry("lab", BackupPart.IDEAS), Map.entry("briefing", BackupPart.IDEAS),
            Map.entry("daily", BackupPart.IDEAS),
            Map.entry("school", BackupPart.SCHOOL), Map.entry("replay", BackupPart.SCHOOL), Map.entry("trader", BackupPart.SETTINGS),
            Map.entry("news", BackupPart.SETTINGS), Map.entry("today", BackupPart.SETTINGS),
            Map.entry("background", BackupPart.SETTINGS));
    /** What is said about the lists themselves; the shares looked at last lie beside it and change all day. */
    private static final Set<String> ABOUT_WATCHLISTS = Set.of("research/watchlist/standard.json", "research/watchlist/lists.json");
    /** Collected over time and never delivered again: figures and analysts' ratings of companies. */
    private static final List<String> COMPANY_DATA = List.of("informer/fundamentals/", "informer/analysts/");
    private static final String SCREENER_RUNS = "research/screener/runs/";

    private OwnData() {
    }

    /**
     * The kind of data a file holds, or nothing when it does not belong to a state.
     *
     * @param path the file below the data folder, with forward slashes
     */
    static Optional<BackupPart> partOf(String path) {
        if (path.isEmpty() || path.startsWith("/") || path.contains("\\") || path.contains(":")) return Optional.empty();
        List<String> steps = List.of(path.split("/", -1));
        if (steps.contains("..") || steps.contains(".") || steps.contains("")) return Optional.empty();
        if (leftOut(path, steps)) return Optional.empty();
        if (ABOUT_WATCHLISTS.contains(path)) return Optional.of(BackupPart.WATCHLISTS);
        String name = steps.getLast();
        return switch (steps.size() == 1 ? "" : steps.getFirst()) {
            case "" -> Optional.of(name.startsWith("watchlists.") ? BackupPart.WATCHLISTS
                    : name.startsWith("drawings.") ? BackupPart.DRAWINGS : BackupPart.SETTINGS);
            case "whiteboard" -> Optional.of(BackupPart.DRAWINGS);
            case "practice" -> Optional.of(BackupPart.PRACTICE);
            case "trading" -> Optional.of(BackupPart.TRADING);
            case "assistant" -> Optional.of(path.startsWith("assistant/conversations/") ? BackupPart.CONVERSATIONS : BackupPart.SETTINGS);
            case "informer" -> COMPANY_DATA.stream().anyMatch(path::startsWith) ? Optional.of(BackupPart.COMPANIES) : Optional.empty();
            case "research" -> Optional.of(steps.size() == 2 ? BackupPart.WINDOWS : FEATURES.getOrDefault(steps.get(1), BackupPart.WINDOWS));
            default -> Optional.of(BackupPart.WINDOWS);
        };
    }

    private static boolean leftOut(String path, List<String> steps) {
        String name = steps.getLast().toLowerCase(Locale.ROOT);
        if (FILES_LEFT_OUT.contains(path) || steps.subList(0, steps.size() - 1).contains("cache")) return true;
        for (String folder : FOLDERS_LEFT_OUT) if (path.startsWith(folder + "/")) return true;
        if (name.startsWith(PACKED) && name.endsWith(PACKED_ENDING)) return true;
        for (String ending : ENDINGS_LEFT_OUT) if (name.endsWith(ending)) return true;
        for (String ending : SECRET_ENDINGS) if (name.endsWith(ending)) return true;
        for (String secret : SECRET_NAMES) if (name.contains(secret)) return true;
        return false;
    }

    /**
     * What the program collects again and again, one file each time, named by its time: of the lists a screener
     * delivered the last one matters, of a company's figures the last of every month. Only that one goes into a
     * state, and bringing a state back adds to them without taking any away.
     */
    private static Optional<String> series(String path) {
        String folder = path.substring(0, path.lastIndexOf('/') + 1);
        if (path.startsWith(SCREENER_RUNS)) return Optional.of(folder);
        if (COMPANY_DATA.stream().noneMatch(path::startsWith)) return Optional.empty();
        String month = path.substring(folder.length());
        return Optional.of(folder + month.substring(0, Math.min(6, month.length())));
    }

    /** All files of the user's below the data folder, by their path. */
    static Map<String, Path> below(Path home) throws IOException {
        Map<String, Path> found = new TreeMap<>();
        walk(home, (path, file) -> {
            if (partOf(path).isPresent()) found.put(path, file);
        });
        Map<String, String> newest = new HashMap<>();
        for (String path : List.copyOf(found.keySet())) {
            // In order of their names, and so of their times.
            series(path).map(series -> newest.put(series, path)).ifPresent(found::remove);
        }
        return found;
    }

    /**
     * Everything that has to go before these parts are brought back: the files themselves, and what a store keeps
     * beside them and would fall back to when its file is missing.
     */
    static Map<String, Path> replacedBy(Path home, Set<BackupPart> parts) throws IOException {
        Map<String, Path> found = new TreeMap<>();
        walk(home, (path, file) -> {
            String owner = owner(path);
            if (series(owner).isEmpty() && partOf(owner).filter(parts::contains).isPresent()) found.put(path, file);
        });
        return found;
    }

    /** The file another one is an earlier version or a trace of; any other is its own. */
    static String owner(String path) {
        if (path.endsWith(".bak") || path.endsWith(".tmp")) return path.substring(0, path.length() - 4);
        if (path.endsWith(".trace.db")) return path.substring(0, path.length() - ".trace.db".length()) + ".mv.db";
        return path;
    }

    private interface Found {
        void file(String path, Path file);
    }

    private static void walk(Path home, Found found) throws IOException {
        if (!Files.isDirectory(home)) return;
        Files.walkFileTree(home, new SimpleFileVisitor<>() {
            @Override public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) {
                // Caches hold thousands of files; there is no need to look at them one by one.
                return FOLDERS_LEFT_OUT.contains(relative(home, folder)) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (attributes.isRegularFile()) found.file(relative(home, file), file);
                return FileVisitResult.CONTINUE;
            }

            @Override public FileVisitResult visitFileFailed(Path file, IOException gone) {
                // A temporary file that vanished meanwhile.
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static String relative(Path home, Path file) {
        return home.relativize(file).toString().replace('\\', '/');
    }
}
