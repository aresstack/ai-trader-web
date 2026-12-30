package com.aresstack.aitrader.adapter.local.practice;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.practice.PracticeStore;
import com.aresstack.aitrader.domain.practice.PracticeAccount;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.practice.PracticeSettings;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Practice accounts as one readable file each, {@code uebung-1.json} and so on. Accounts that were
 * started over or deleted move to the folder {@code archiv}. A file this version cannot read is
 * neither shown nor overwritten, and its number is never given away again.
 */
final class JsonPracticeStore implements PracticeStore {
    static final int SCHEMA = 1;
    static final String SETTINGS = "einstellungen.json";
    static final String ARCHIVE = "archiv";
    private static final Pattern ACCOUNT = Pattern.compile("uebung-(\\d{1,9})\\.json");
    private static final Pattern NUMBERED = Pattern.compile("uebung-(\\d{1,9})\\b.*");
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final ObjectMapper mapper = VersionedJsonFile.mapper().copy()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final Path directory;
    private final Path archive;
    private final VersionedJsonFile settings;

    JsonPracticeStore(Path directory) {
        // Amounts as text: a number in JSON would come back as 90.0 for 90 or 2.5 for 2.50.
        mapper.configOverride(BigDecimal.class).setFormat(JsonFormat.Value.forShape(JsonFormat.Shape.STRING));
        this.directory = directory;
        this.archive = directory.resolve(ARCHIVE);
        this.settings = document(directory.resolve(SETTINGS));
    }

    private static VersionedJsonFile document(Path file) {
        return new VersionedJsonFile(file, SCHEMA, TradingContracts.VERSION, null);
    }

    @Override public synchronized List<PracticeAccount> load() {
        Map<Integer, PracticeAccount> accounts = new TreeMap<>();
        for (Path file : files(directory)) {
            Matcher name = ACCOUNT.matcher(file.getFileName().toString());
            if (!name.matches()) continue;
            read(document(file), PracticeAccount.class).filter(account -> file.equals(fileOf(account)))
                    .ifPresentOrElse(account -> accounts.put(Integer.parseInt(name.group(1)), account),
                            () -> warn("Practice account " + file.getFileName() + " cannot be read and is left untouched.", null));
        }
        return List.copyOf(accounts.values());
    }

    @Override public synchronized int nextNumber() {
        return Stream.concat(files(directory).stream(), files(archive).stream())
                .map(file -> NUMBERED.matcher(file.getFileName().toString())).filter(Matcher::matches)
                .mapToInt(name -> Integer.parseInt(name.group(1))).max().orElse(0) + 1;
    }

    @Override public synchronized void save(PracticeAccount account) {
        document(fileOf(account)).write(mapper.valueToTree(account));
    }

    @Override public synchronized void archive(PracticeAccount account) {
        String name = nameOf(account) + "-" + MOMENT.format(LocalDateTime.now());
        Path file = archive.resolve(name + ".json");
        for (int again = 2; Files.exists(file); again++) file = archive.resolve(name + "-" + again + ".json");
        document(file).write(mapper.valueToTree(account));
    }

    @Override public synchronized void remove(PracticeAccount account) {
        Path file = fileOf(account);
        try {
            Files.deleteIfExists(file.resolveSibling(file.getFileName() + ".bak"));
            Files.deleteIfExists(file);
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not delete " + file.getFileName() + ".", failure);
        }
    }

    @Override public synchronized PracticeSettings settings() {
        return read(settings, PracticeSettings.class).orElse(PracticeSettings.USUAL);
    }

    @Override public synchronized void save(PracticeSettings value) {
        settings.write(mapper.valueToTree(value));
    }

    private <T> Optional<T> read(VersionedJsonFile file, Class<T> type) {
        Optional<JsonNode> data = file.read();
        if (data.isEmpty()) return Optional.empty();
        try {
            return Optional.of(mapper.treeToValue(data.get(), type));
        } catch (JsonProcessingException | RuntimeException unreadable) {
            warn(file.file().getFileName() + " has a form this version does not know.", unreadable);
            return Optional.empty();
        }
    }

    private Path fileOf(PracticeAccount account) {
        return directory.resolve(nameOf(account) + ".json");
    }

    private static String nameOf(PracticeAccount account) {
        return "uebung-" + PracticeAccounts.numberOf(account.accountId());
    }

    private static List<Path> files(Path folder) {
        if (!Files.isDirectory(folder)) return List.of();
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.filter(Files::isRegularFile).sorted().toList();
        } catch (IOException | UncheckedIOException unreadable) {
            warn("The folder of the practice accounts cannot be read.", unreadable);
            return List.of();
        }
    }

    private static void warn(String message, Throwable cause) {
        System.getLogger(JsonPracticeStore.class.getName()).log(System.Logger.Level.WARNING, message, cause);
    }
}
