package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CountryIndustries;
import com.aresstack.aitrader.application.impact.CountryIndustries.Firm;
import com.aresstack.aitrader.domain.Instrument;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The large companies of the world by country and industry, read once for the window and the advisors together, and the
 * way from a company that has only a name to its share.
 */
final class IndustryBook implements Supplier<CountryIndustries> {
    private final Supplier<CountryIndustries> reader;
    private final Predicate<Firm> reachable;
    private final Function<String, List<Instrument>> search;
    private CountryIndustries read;

    /**
     * @param reachable whether the application can show a share of the company at all; in the demo only invented ones are
     * @param search    what the broker finds for a name; may wait
     */
    IndustryBook(Supplier<CountryIndustries> reader, Predicate<Firm> reachable, Function<String, List<Instrument>> search) {
        this.reader = reader;
        this.reachable = reachable;
        this.search = search;
    }

    /** Reads some tables the first time; call it from a worker. */
    @Override public synchronized CountryIndustries get() {
        if (read == null) read = reader.get();
        return read;
    }

    boolean reachable(Firm firm) {
        return reachable.test(firm);
    }

    /** The share of a company whose ISIN nobody has written down; only one that carries its name counts. May wait. */
    Optional<Instrument> byName(Firm firm) {
        String first = firm.name().split("[ -]")[0].toLowerCase(Locale.ROOT);
        return search.apply(firm.name()).stream().filter(found -> found.type().isBlank() || found.type().equalsIgnoreCase("Aktie"))
                .filter(found -> found.name().toLowerCase(Locale.ROOT).contains(first)).findFirst();
    }
}
