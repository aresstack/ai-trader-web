package com.aresstack.aitrader.adapter.local.cost;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.trading.cost.ModeAwareTariffSource;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;

import java.io.IOException;
import java.io.InputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Optional;

/**
 * The fee tariff as a versioned JSON file in the trading data directory
 * ({@code fees/tariff.json}). On first use an unverified template is put there for the user to
 * fill in; until he confirms it every fee stays unknown. The file is read again when it changes.
 * A file that cannot be read or validated yields no tariff, with the reason logged and kept in
 * {@link #problem()}. The demo desk gets the bundled synthetic tariff instead and never the
 * user's own.
 */
public final class JsonFeeTariffSource implements ModeAwareTariffSource {
    static final int SCHEMA = 1;
    private static final Logger LOG = System.getLogger(JsonFeeTariffSource.class.getName());
    private static final ObjectMapper EXACT = VersionedJsonFile.mapper().copy().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    private final Path file;
    private FeeTariff cached;
    private FileTime cachedAt;
    private FeeTariff demo;
    private String problem = "";

    public JsonFeeTariffSource(Path directory) {
        this.file = directory.resolve("fees").resolve("tariff.json");
    }

    public Path file() {
        return file;
    }

    /** Why the last reading produced no tariff; empty when it worked. */
    public synchronized String problem() {
        return problem;
    }

    @Override public synchronized FeeTariff load(TradingMode mode) {
        if (mode == TradingMode.DEMO) {
            if (demo == null) demo = bundled("fees/demo-tariff.json");
            return demo;
        }
        try {
            if (!Files.isRegularFile(file)) placeTemplate();
            if (!Files.isRegularFile(file)) return fail("Keine Tarifdatei unter " + file + ".");
            FileTime modified = Files.getLastModifiedTime(file);
            if (cached != null && modified.equals(cachedAt)) return cached;
            JsonNode root = EXACT.readTree(file.toFile());
            if (root == null || root.path("schema").asInt(1) > SCHEMA) {
                return fail("Die Tarifdatei stammt aus einer neueren Programmversion.");
            }
            cached = FeeTariffJson.read(root.get("data"));
            cachedAt = modified;
            problem = "";
            return cached;
        } catch (IOException | RuntimeException failure) {
            return fail("Tarifdatei " + file.getFileName() + " nicht lesbar: " + failure.getMessage());
        }
    }

    /** Replace the user's tariff, e.g. after he confirmed it; the previous file becomes the backup. */
    public synchronized void save(FeeTariff tariff) {
        new VersionedJsonFile(file, SCHEMA, TradingContracts.VERSION, null).write(FeeTariffJson.write(tariff));
        cached = null;
        cachedAt = null;
    }

    private FeeTariff fail(String reason) {
        if (!reason.equals(problem)) LOG.log(Level.WARNING, reason + " Gebühren bleiben unbekannt.");
        problem = reason;
        cached = null;
        cachedAt = null;
        return FeeTariff.none();
    }

    private void placeTemplate() {
        try (InputStream template = resource("fees/tariff-template.json").orElse(null)) {
            if (template == null) return;
            Files.createDirectories(file.getParent());
            Files.copy(template, file);
        } catch (IOException failure) {
            LOG.log(Level.WARNING, "Tarifvorlage konnte nicht angelegt werden: " + failure.getMessage());
        }
    }

    static FeeTariff bundled(String name) {
        try (InputStream stream = resource(name).orElseThrow(() -> new IOException("Ressource fehlt: " + name))) {
            return FeeTariffJson.read(EXACT.readTree(stream).get("data"));
        } catch (IOException | RuntimeException failure) {
            LOG.log(Level.WARNING, "Mitgelieferter Tarif " + name + " nicht lesbar: " + failure.getMessage());
            return FeeTariff.none();
        }
    }

    private static Optional<InputStream> resource(String name) {
        return Optional.ofNullable(JsonFeeTariffSource.class.getClassLoader().getResourceAsStream(name));
    }
}
