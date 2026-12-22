package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.Instrument;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * US ticker symbols the user assigned to instruments, and the contact line for requests to the
 * SEC. The broker delivers no US symbol, so an assignment by hand is the confirmed link; it is
 * stored per ISIN, or per broker id for an instrument without ISIN.
 */
public final class SymbolAssignments implements SymbolLookup {
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final Map<String, String> symbols = new TreeMap<>();
    private final Path file;
    private String secContact = "";

    SymbolAssignments(Path file) {
        this.file = file;
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            JsonNode root = json.readTree(file.toFile());
            root.path("symbols").fields().forEachRemaining(entry -> symbols.put(entry.getKey(), entry.getValue().asText("")));
            secContact = root.path("secContact").asText("");
        } catch (IOException | RuntimeException damaged) {
            // Start without assignments; the next change writes a fresh file.
        }
    }

    @Override public synchronized SymbolMatch symbolOf(Instrument instrument) {
        if (instrument == null) return SymbolMatch.none("");
        String symbol = symbols.get(key(instrument));
        return symbol == null || symbol.isBlank() ? SymbolMatch.none("Kein US-Symbol zugeordnet")
                : new SymbolMatch(symbol, true, "von Hand zugeordnet");
    }

    /** Assign or, with an empty symbol, remove the assignment. */
    public synchronized void assign(Instrument instrument, String symbol) {
        String value = symbol == null ? "" : symbol.strip().toUpperCase(Locale.ROOT);
        if (!value.isEmpty() && !value.matches("[A-Z][A-Z0-9.\\-]{0,9}")) {
            throw new IllegalArgumentException("„" + symbol + "“ ist kein US-Tickersymbol (z. B. KO oder BRK.B).");
        }
        if (value.isEmpty()) symbols.remove(key(instrument));
        else symbols.put(key(instrument), value);
        save();
    }

    public synchronized String secContact() {
        return secContact;
    }

    public synchronized void setSecContact(String value) {
        secContact = value == null ? "" : value.replaceAll("[\\r\\n]+", " ").strip();
        save();
    }

    private static String key(Instrument instrument) {
        return instrument.isin().isBlank() ? "id:" + instrument.id() : instrument.isin().toUpperCase(Locale.ROOT);
    }

    private void save() {
        if (file == null) return;
        try {
            ObjectNode root = json.createObjectNode();
            root.put("schema", 1);
            root.put("secContact", secContact);
            ObjectNode values = root.putObject("symbols");
            symbols.forEach(values::put);
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            json.writeValue(temporary.toFile(), root);
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            java.util.logging.Logger.getLogger(SymbolAssignments.class.getName()).warning("Symbolzuordnungen konnten nicht gespeichert werden.");
        }
    }
}
