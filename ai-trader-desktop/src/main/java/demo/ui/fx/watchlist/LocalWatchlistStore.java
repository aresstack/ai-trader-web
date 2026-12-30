package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

public final class LocalWatchlistStore implements WatchlistStore {
    private final Path file;

    public LocalWatchlistStore(Path file) {
        this.file = file;
    }

    @Override public synchronized List<Watchlist> load() {
        if (!Files.exists(file)) return new ArrayList<>();
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.loadFromXML(input);
            int count = count(properties, "lists");
            List<Watchlist> result = new ArrayList<>();
            for (int i = 0; i < count; i++) result.add(readList(properties, "list." + i + "."));
            return result;
        } catch (IOException | RuntimeException failure) {
            throw new IllegalStateException("Watchlists konnten nicht geladen werden.", failure);
        }
    }

    private Watchlist readList(Properties properties, String prefix) {
        List<WatchlistEntry> entries = new ArrayList<>();
        int count = count(properties, prefix + "entries");
        for (int i = 0; i < count; i++) {
            String key = prefix + "entry." + i + ".";
            String factor = properties.getProperty(key + "factor", "");
            Listing listing = new Listing(new ListingId(required(properties, key + "listing")),
                    required(properties, key + "instrument"), required(properties, key + "exchange"),
                    properties.getProperty(key + "venue", ""), properties.getProperty(key + "currency", ""),
                    factor.isEmpty() ? null : new BigDecimal(factor));
            entries.add(new WatchlistEntry(properties.getProperty(key + "name", ""), listing,
                    properties.getProperty(key + "group", ""), properties.getProperty(key + "isin", ""),
                    properties.getProperty(key + "wkn", ""), day(properties.getProperty(key + "since", "")),
                    price(properties.getProperty(key + "start", ""))));
        }
        return new Watchlist(required(properties, prefix + "id"), required(properties, prefix + "name"), entries,
                readIndexLink(properties, prefix + "index."));
    }

    /** Optional link of an index watchlist; files written before index watchlists have none. */
    private IndexWatchlistLink readIndexLink(Properties properties, String prefix) {
        String isin = properties.getProperty(prefix + "isin", "");
        if (isin.isBlank()) return null;
        return new IndexWatchlistLink(isin, properties.getProperty(prefix + "name", ""),
                Instant.parse(required(properties, prefix + "composition")), Instant.parse(required(properties, prefix + "synced")));
    }

    @Override public synchronized void save(List<Watchlist> watchlists) {
        Properties properties = new Properties();
        properties.setProperty("lists", Integer.toString(watchlists.size()));
        for (int i = 0; i < watchlists.size(); i++) writeList(properties, "list." + i + ".", watchlists.get(i));
        Path parent = file.toAbsolutePath().getParent();
        Path temporary = null;
        try {
            Files.createDirectories(parent);
            temporary = Files.createTempFile(parent, "watchlists-", ".tmp");
            try (OutputStream output = Files.newOutputStream(temporary)) {
                properties.storeToXML(output, "AiTrader watchlists", "UTF-8");
            }
            demo.ui.fx.workspace.AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new IllegalStateException("Watchlists konnten nicht gespeichert werden.", failure);
        } finally {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
            }
        }
    }

    private void writeList(Properties properties, String prefix, Watchlist list) {
        properties.setProperty(prefix + "id", list.id());
        properties.setProperty(prefix + "name", list.name());
        properties.setProperty(prefix + "entries", Integer.toString(list.entries().size()));
        list.index().ifPresent(link -> {
            properties.setProperty(prefix + "index.isin", link.indexIsin());
            properties.setProperty(prefix + "index.name", link.indexName());
            properties.setProperty(prefix + "index.composition", link.compositionAt().toString());
            properties.setProperty(prefix + "index.synced", link.syncedAt().toString());
        });
        for (int i = 0; i < list.entries().size(); i++) {
            WatchlistEntry entry = list.entries().get(i);
            Listing listing = entry.listing();
            String key = prefix + "entry." + i + ".";
            properties.setProperty(key + "name", entry.instrumentName());
            properties.setProperty(key + "listing", listing.id().value());
            properties.setProperty(key + "instrument", listing.instrumentId());
            properties.setProperty(key + "exchange", listing.exchangeId());
            properties.setProperty(key + "venue", listing.venue());
            properties.setProperty(key + "currency", listing.currency());
            if (listing.priceFactor() != null) properties.setProperty(key + "factor", listing.priceFactor().toPlainString());
            if (entry.grouped()) properties.setProperty(key + "group", entry.group());
            if (!entry.isin().isEmpty()) properties.setProperty(key + "isin", entry.isin());
            if (!entry.wkn().isEmpty()) properties.setProperty(key + "wkn", entry.wkn());
            entry.since().ifPresent(day -> properties.setProperty(key + "since", day.toString()));
            entry.startPrice().ifPresent(price -> properties.setProperty(key + "start", price.toPlainString()));
        }
    }

    /** A day or price that cannot be read is worth no list: the change since then starts anew. */
    private static LocalDate day(String text) {
        try {
            return text.isBlank() ? null : LocalDate.parse(text);
        } catch (java.time.DateTimeException damaged) {
            return null;
        }
    }

    private static BigDecimal price(String text) {
        try {
            return text.isBlank() ? null : new BigDecimal(text);
        } catch (NumberFormatException damaged) {
            return null;
        }
    }

    private int count(Properties properties, String key) {
        int count = Integer.parseInt(required(properties, key));
        if (count < 0 || count > 10000) throw new IllegalArgumentException("Invalid entry count.");
        return count;
    }

    private String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.trim().isEmpty()) throw new IllegalArgumentException("Missing " + key);
        return value;
    }
}
