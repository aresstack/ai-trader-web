package demo.ui.fx.research.etf;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.domain.research.etf.EtfSpecial;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * What the ETF window keeps on the user's machine about buying ETFs, in one versioned document ({@code etf-screener.json} in
 * the feature's folder): the promotions a person entered and the planning figures. A document that cannot be read leaves the
 * defaults in force and is not overwritten until the user changes something.
 */
final class EtfFiles {
    private static final Logger LOG = Logger.getLogger(EtfFiles.class.getName());

    /**
     * Planning figures as the user typed them.
     *
     * @param targets wanted results after trading costs
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Settings(String budget, String currency, List<String> targets, String broker, String depotModel,
                    String manualPurchaseFee, String manualSaleFee) {
        Settings {
            budget = budget == null || budget.isBlank() ? "2000" : budget;
            currency = currency == null || currency.isBlank() ? "EUR" : currency;
            targets = targets == null ? List.of("10", "50") : List.copyOf(targets);
            broker = broker == null || broker.isBlank() ? "comdirect" : broker;
            depotModel = depotModel == null ? "" : depotModel;
            manualPurchaseFee = manualPurchaseFee == null ? "" : manualPurchaseFee;
            manualSaleFee = manualSaleFee == null ? "" : manualSaleFee;
        }

        static Settings defaults() {
            return new Settings(null, null, null, null, null, null, null);
        }

        Settings withBudget(String next) {
            return new Settings(next, currency, targets, broker, depotModel, manualPurchaseFee, manualSaleFee);
        }
    }

    /** Files written before the list of funds came with the application hold more; the rest of them is not needed any more. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Data(List<EtfSpecial> specials, Settings settings) {
        Data {
            specials = specials == null ? List.of() : List.copyOf(specials);
            settings = settings == null ? Settings.defaults() : settings;
        }
    }

    private final VersionedJsonFile file;
    private final ObjectMapper mapper = VersionedJsonFile.mapper();
    private Data data;

    EtfFiles(Path folder) {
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
        return new Data(null, null);
    }

    private synchronized void write(Data next) {
        data = next;
        try {
            file.write(mapper.valueToTree(next));
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "ETF-Screener: Daten konnten nicht gespeichert werden.", failure);
        }
    }

    synchronized List<EtfSpecial> specials() {
        return data.specials();
    }

    synchronized void saveSpecials(List<EtfSpecial> specials) {
        write(new Data(specials, data.settings()));
    }

    synchronized Settings settings() {
        return data.settings();
    }

    synchronized void saveSettings(Settings settings) {
        if (!settings.equals(data.settings())) write(new Data(data.specials(), settings));
    }
}
