package demo.ui.fx.research.etf;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.research.etf.EtfProfileStore;
import com.aresstack.aitrader.application.research.etf.EtfRawRow;
import com.aresstack.aitrader.application.research.etf.EtfSpecialSource;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfSpecial;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * What the ETF screener keeps on the user's machine, in one versioned document
 * ({@code etf-screener.json} in the feature's folder): the profiles, the promotions a person
 * entered, the planning figures and the last imported table. A document that cannot be read
 * leaves the defaults in force and is not overwritten until the user changes something.
 */
final class EtfFiles implements EtfProfileStore {
    private static final Logger LOG = Logger.getLogger(EtfFiles.class.getName());

    /**
     * Planning figures as the user typed them.
     *
     * @param targets wanted results after trading costs
     */
    record Settings(String budget, String currency, List<String> targets, String broker, String depotModel,
                    String manualPurchaseFee, String manualSaleFee, String activeProfile) {
        Settings {
            budget = budget == null || budget.isBlank() ? "2000" : budget;
            currency = currency == null || currency.isBlank() ? "EUR" : currency;
            targets = targets == null ? List.of("10", "50") : List.copyOf(targets);
            broker = broker == null || broker.isBlank() ? "comdirect" : broker;
            depotModel = depotModel == null ? "" : depotModel;
            manualPurchaseFee = manualPurchaseFee == null ? "" : manualPurchaseFee;
            manualSaleFee = manualSaleFee == null ? "" : manualSaleFee;
            activeProfile = activeProfile == null ? "" : activeProfile;
        }

        static Settings defaults() {
            return new Settings(null, null, null, null, null, null, null, null);
        }
    }

    /** The last imported table with its provider and the moment of the import. */
    record Imported(String provider, Instant at, List<EtfRawRow> rows) {
        Imported {
            rows = rows == null ? List.of() : List.copyOf(rows);
        }
    }

    record Data(List<EtfProfile> profiles, List<EtfSpecial> specials, Settings settings, Imported imported) {
        Data {
            profiles = profiles == null ? List.of() : List.copyOf(profiles);
            specials = specials == null ? List.of() : List.copyOf(specials);
            settings = settings == null ? Settings.defaults() : settings;
        }
    }

    private final VersionedJsonFile file;
    private final ObjectMapper mapper = VersionedJsonFile.mapper();
    private final Path folder;
    private Data data;

    EtfFiles(Path folder) {
        this.folder = folder;
        file = new VersionedJsonFile(folder.resolve("etf-screener.json"), 1, TradingContracts.VERSION, null);
        data = read();
    }

    private Data read() {
        try {
            JsonNode node = file.read().orElse(null);
            if (node != null) return mapper.treeToValue(node, Data.class);
        } catch (Exception unreadable) {
            LOG.log(Level.WARNING, "ETF-Screener: gespeicherte Daten nicht lesbar, es gelten die Vorgaben.", unreadable);
        }
        return new Data(null, null, null, null);
    }

    /** The folder of the ETF screener's files. */
    Path folder() {
        return folder;
    }

    synchronized Data data() {
        return data;
    }

    private synchronized void write(Data next) {
        data = next;
        try {
            file.write(mapper.valueToTree(next));
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "ETF-Screener: Daten konnten nicht gespeichert werden.", failure);
        }
    }

    @Override public synchronized List<EtfProfile> load() {
        return data.profiles();
    }

    @Override public synchronized void save(List<EtfProfile> profiles) {
        write(new Data(profiles, data.specials(), data.settings(), data.imported()));
    }

    synchronized List<EtfSpecial> specials() {
        return data.specials();
    }

    synchronized void saveSpecials(List<EtfSpecial> specials) {
        write(new Data(data.profiles(), specials, data.settings(), data.imported()));
    }

    synchronized Settings settings() {
        return data.settings();
    }

    synchronized void saveSettings(Settings settings) {
        if (!settings.equals(data.settings())) write(new Data(data.profiles(), data.specials(), settings, data.imported()));
    }

    synchronized Imported imported() {
        return data.imported();
    }

    synchronized void saveImported(Imported imported) {
        write(new Data(data.profiles(), data.specials(), data.settings(), imported));
    }

    /** The promotions as {@link EtfSpecialSource}; {@link #load()} is taken by the profiles. */
    EtfSpecialSource specialSource() {
        return new EtfSpecialSource() {
            @Override public List<EtfSpecial> load() { return specials(); }

            @Override public void save(List<EtfSpecial> specials) { saveSpecials(specials); }
        };
    }
}
