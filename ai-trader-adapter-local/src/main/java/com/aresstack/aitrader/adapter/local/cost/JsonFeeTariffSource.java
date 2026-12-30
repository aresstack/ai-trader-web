package com.aresstack.aitrader.adapter.local.cost;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.trading.cost.ModeAwareTariffSource;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.OwnConditions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.Objects;
import java.util.Optional;

/**
 * What orders cost at the user's bank. The program brings comdirect's price list along ({@code comdirect-tariff.json}),
 * so nobody has to enter anything. Two files in the trading data directory change it: {@code fees/conditions.json} holds
 * what the user pays differently, e.g. a discount, and is applied to the list; {@code fees/tariff.json} holds rules of the
 * user's own and replaces it. Both are read again when they change. Rules that cannot be read count for nothing, with the
 * reason logged and kept in {@link #problem()}.
 *
 * <p>The demo desk gets the bundled synthetic tariff instead and never the user's own.
 */
public final class JsonFeeTariffSource implements ModeAwareTariffSource {
    static final int SCHEMA = 1;
    /** The rule for exchanges abroad; a price for new customers does not count there. */
    private static final String ABROAD = "ausland";
    private static final Logger LOG = System.getLogger(JsonFeeTariffSource.class.getName());
    private static final ObjectMapper EXACT = VersionedJsonFile.mapper().copy().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    private final Path file;
    private final Path conditionsFile;
    private FeeTariff saved;
    private FileTime savedAt;
    private FeeTariff demo;
    private FeeTariff published;
    private OwnConditions conditions = OwnConditions.NONE;
    private FileTime conditionsAt;
    private FeeTariff list;
    private String problem = "";

    public JsonFeeTariffSource(Path directory) {
        this.file = directory.resolve("fees").resolve("tariff.json");
        this.conditionsFile = directory.resolve("fees").resolve("conditions.json");
    }

    /** Where the user's own rules lie, when there are any. */
    public Path file() {
        return file;
    }

    /** Why the user's own rules could not be read last time; empty when they could, or when there are none. */
    public synchronized String problem() {
        return problem;
    }

    @Override public synchronized FeeTariff load(TradingMode mode) {
        if (mode == TradingMode.DEMO) {
            if (demo == null) demo = bundled("fees/demo-tariff.json");
            return demo;
        }
        return own().orElseGet(this::list);
    }

    /** The bank's price list as it was published, without the user's conditions. */
    public synchronized FeeTariff published() {
        if (published == null) published = bundled("fees/comdirect-tariff.json");
        return published;
    }

    /** The user's own rules, when there are any: they replace the price list. */
    public synchronized Optional<FeeTariff> own() {
        return saved();
    }

    /** The bank's price list as it would be with these conditions, to show what they change before they are saved. */
    public FeeTariff publishedWith(OwnConditions wanted) {
        return wanted.on(published(), JsonFeeTariffSource::domestic);
    }

    /** What the user pays differently from the price list. */
    public synchronized OwnConditions conditions() {
        try {
            FileTime modified = Files.isRegularFile(conditionsFile) ? Files.getLastModifiedTime(conditionsFile) : null;
            if (Objects.equals(modified, conditionsAt)) return conditions;
            conditionsAt = modified;
            conditions = modified == null ? OwnConditions.NONE
                    : conditionsDocument().read().map(FeeTariffJson::conditions).orElse(OwnConditions.NONE);
        } catch (IOException | RuntimeException failure) {
            LOG.log(Level.WARNING, "Eigene Konditionen nicht lesbar: " + failure.getMessage());
            conditions = OwnConditions.NONE;
        }
        list = null;
        return conditions;
    }

    /** From now on these rules of the user's own count; the previous file becomes the backup. */
    public synchronized void save(FeeTariff tariff) {
        new VersionedJsonFile(file, SCHEMA, TradingContracts.VERSION, null).write(FeeTariffJson.write(tariff));
        forget();
    }

    public synchronized void save(OwnConditions changed) {
        conditionsDocument().write(FeeTariffJson.write(changed));
        conditionsAt = null;
        conditions = OwnConditions.NONE;
        list = null;
    }

    /** From now on the bank's price list counts again; the user's rules stay beside it as a backup. */
    public synchronized void discardOwn() {
        try {
            if (Files.isRegularFile(file)) {
                Files.move(file, file.resolveSibling(file.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("Die eigenen Regeln ließen sich nicht entfernen.", failure);
        }
        forget();
    }

    private FeeTariff list() {
        OwnConditions now = conditions();
        if (list == null) list = publishedWith(now);
        return list;
    }

    private static boolean domestic(FeeRule rule) {
        return !rule.id().equals(ABROAD);
    }

    private VersionedJsonFile conditionsDocument() {
        return new VersionedJsonFile(conditionsFile, SCHEMA, TradingContracts.VERSION, null);
    }

    private void forget() {
        saved = null;
        savedAt = null;
        problem = "";
    }

    private Optional<FeeTariff> saved() {
        try {
            if (!Files.isRegularFile(file)) {
                forget();
                return Optional.empty();
            }
            FileTime modified = Files.getLastModifiedTime(file);
            if (modified.equals(savedAt)) return Optional.ofNullable(saved);
            savedAt = modified;
            saved = null;
            JsonNode root = EXACT.readTree(file.toFile());
            if (root == null || root.path("schema").asInt(1) > SCHEMA) {
                return fail("Deine eigenen Gebührenregeln stammen aus einer neueren Programmversion.");
            }
            FeeTariff read = FeeTariffJson.read(root.get("data"));
            problem = "";
            // Rules nobody confirmed, like the ones earlier versions of the program placed here to be corrected, say nothing.
            if (read.verified()) saved = read;
            return Optional.ofNullable(saved);
        } catch (IOException | RuntimeException failure) {
            return fail("Deine eigenen Gebührenregeln sind nicht lesbar: " + failure.getMessage());
        }
    }

    private Optional<FeeTariff> fail(String reason) {
        if (!reason.equals(problem)) LOG.log(Level.WARNING, reason + " Es gilt die Preisliste der Bank.");
        problem = reason;
        return Optional.empty();
    }

    static FeeTariff bundled(String name) {
        try (InputStream stream = resource(name).orElseThrow(() -> new IOException("Ressource fehlt: " + name))) {
            return FeeTariffJson.read(EXACT.readTree(stream).get("data"));
        } catch (IOException | RuntimeException failure) {
            LOG.log(Level.WARNING, "Mitgelieferte Preisliste " + name + " nicht lesbar: " + failure.getMessage());
            return FeeTariff.none();
        }
    }

    private static Optional<InputStream> resource(String name) {
        return Optional.ofNullable(JsonFeeTariffSource.class.getClassLoader().getResourceAsStream(name));
    }
}
