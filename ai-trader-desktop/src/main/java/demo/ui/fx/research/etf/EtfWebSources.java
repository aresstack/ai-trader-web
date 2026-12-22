package demo.ui.fx.research.etf;

import com.aresstack.aitrader.adapter.comdirect.etf.ComdirectEtfPages;
import com.aresstack.aitrader.adapter.comdirect.etf.ComdirectEtfSearch;
import com.aresstack.aitrader.adapter.comdirect.informer.BrowserBridge;
import com.aresstack.aitrader.application.research.etf.EtfMasterDataPort;
import com.aresstack.aitrader.application.research.etf.EtfRawRow;
import com.aresstack.aitrader.application.research.etf.EtfSearchPort;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The ETF screener's automatic readers of comdirect's public fund pages and what they keep:
 * the master data read so far ({@code etf-master-data.json}) and, optionally, other page
 * addresses ({@code etf-pages.json} with the lists {@code masterData} and {@code search},
 * {@code %s} standing for the ISIN or the search text) for the day the provider moves a page.
 */
final class EtfWebSources {
    private static final Logger LOG = Logger.getLogger(EtfWebSources.class.getName());

    private final VersionedJsonFile kept;
    private final ObjectMapper mapper = VersionedJsonFile.mapper();
    private final EtfMasterDataPort masterData;
    private final EtfSearchPort search;

    /** Nothing is read from the web, e.g. in demo mode and in tests; kept facts are still used. */
    static EtfWebSources offline(Path folder, String reason) {
        return new EtfWebSources(folder, EtfMasterDataPort.none(reason), new EtfSearchPort() {
            @Override public String name() { return ComdirectEtfSearch.SOURCE; }
            @Override public boolean available() { return false; }
            @Override public String note() { return reason; }
            @Override public List<EtfRawRow> find(String text) { return List.of(); }
        });
    }

    /** comdirect's public pages through the given browser, one browser per reading. */
    static EtfWebSources comdirect(Path folder, Supplier<BrowserBridge> browsers, Clock clock) {
        List<String> masterAddresses = List.of();
        List<String> searchAddresses = List.of();
        try {
            Path file = folder.resolve("etf-pages.json");
            JsonNode node = java.nio.file.Files.exists(file) ? new ObjectMapper().readTree(java.nio.file.Files.readString(file)) : null;
            if (node != null) {
                masterAddresses = texts(node.path("masterData"));
                searchAddresses = texts(node.path("search"));
            }
        } catch (java.io.IOException | RuntimeException unreadable) {
            LOG.log(Level.WARNING, "ETF-Screener: etf-pages.json nicht lesbar, es gelten die eingebauten Adressen.", unreadable);
        }
        return new EtfWebSources(folder, new ComdirectEtfPages(browsers, masterAddresses, clock), new ComdirectEtfSearch(browsers, searchAddresses));
    }

    EtfWebSources(Path folder, EtfMasterDataPort masterData, EtfSearchPort search) {
        this.kept = new VersionedJsonFile(folder.resolve("etf-master-data.json"), 1, TradingContracts.VERSION, null);
        this.masterData = masterData;
        this.search = search;
    }

    EtfMasterDataPort masterData() {
        return masterData;
    }

    EtfSearchPort search() {
        return search;
    }

    /** The master data kept from earlier sessions; none when the file is missing or unreadable. */
    List<EtfMasterFacts> kept() {
        List<EtfMasterFacts> facts = new ArrayList<>();
        try {
            JsonNode node = kept.read().orElse(null);
            if (node != null) for (JsonNode entry : node.path("facts")) facts.add(mapper.treeToValue(entry, EtfMasterFacts.class));
        } catch (Exception unreadable) {
            LOG.log(Level.WARNING, "ETF-Screener: gespeicherte Stammdaten nicht lesbar, sie werden neu gelesen.", unreadable);
            return List.of();
        }
        return facts;
    }

    void keep(Collection<EtfMasterFacts> facts) {
        try {
            kept.write(mapper.createObjectNode().set("facts", mapper.valueToTree(List.copyOf(facts))));
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "ETF-Screener: Stammdaten konnten nicht gespeichert werden.", failure);
        }
    }

    private static List<String> texts(JsonNode node) {
        List<String> texts = new ArrayList<>();
        for (JsonNode entry : node) if (entry.isTextual() && entry.asText().contains("%s")) texts.add(entry.asText());
        return texts;
    }
}
