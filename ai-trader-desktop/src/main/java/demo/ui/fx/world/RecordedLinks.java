package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;
import com.aresstack.aitrader.application.impact.Source;
import com.aresstack.aitrader.application.insight.CompanyCountries;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.insight.CountryLink;
import com.aresstack.aitrader.domain.world.MarketRegion;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The countries a company sells to and buys from as far as somebody recorded them with a source: the user in the
 * hypothesis window or an advisor. The impact chain asks for hundreds of companies at once, so all of them are read
 * together and kept for a minute.
 */
final class RecordedLinks implements Function<String, List<Exposure>> {
    private static final Duration KEPT = Duration.ofMinutes(1);
    /** How {@link com.aresstack.aitrader.domain.insight.Hypothesis.Security#subject()} names a security with an ISIN. */
    private static final String ISIN = "isin:";

    private final Supplier<Optional<CompanyCountries>> store;
    private final List<String> countries;
    private final Clock clock;
    private Map<String, List<Exposure>> known = Map.of();
    private Instant readAt;

    RecordedLinks(Supplier<Optional<CompanyCountries>> store, WorldCountries countries, Clock clock) {
        this.store = store;
        this.countries = Arrays.stream(MarketRegion.values()).flatMap(region -> countries.in(region).stream()).map(WorldCountries.Country::code).toList();
        this.clock = clock;
    }

    @Override public List<Exposure> apply(String isin) {
        return known().getOrDefault(isin, List.of());
    }

    private synchronized Map<String, List<Exposure>> known() {
        Instant now = clock.instant();
        if (readAt != null && Duration.between(readAt, now).abs().compareTo(KEPT) < 0) return known;
        readAt = now;
        CompanyCountries links = store.get().orElse(null);
        if (links == null) return known;
        try {
            Map<String, List<Exposure>> found = new HashMap<>();
            for (String country : countries) {
                for (CountryLink link : links.to(country)) {
                    exposure(link).ifPresent(exposure -> found.computeIfAbsent(exposure.isin(), isin -> new ArrayList<>()).add(exposure));
                }
            }
            known = found;
        } catch (RuntimeException unreadable) {
            // What was read before stays; the documented figures of the table are there in any case.
        }
        return known;
    }

    static Optional<Exposure> exposure(CountryLink link) {
        boolean supply = link.kind() == CountryLink.Kind.SUPPLY;
        if (!supply && link.kind() != CountryLink.Kind.SALES || !link.subject().startsWith(ISIN)) return Optional.empty();
        String day = link.recordedAt().atZone(ZoneId.systemDefault()).toLocalDate().toString();
        boolean address = link.source().startsWith("http://") || link.source().startsWith("https://");
        Source source = new Source("", address ? host(link.source()) : link.source(), "eingetragen " + day, address ? link.source() : "");
        return Optional.of(new Exposure(link.subject().substring(ISIN.length()), link.country(),
                link.sharePercent() == null ? null : link.sharePercent().doubleValue(), supply ? Exposure.SUPPLY : Exposure.SALES, "", source));
    }

    private static String host(String address) {
        String rest = address.substring(address.indexOf("://") + 3);
        int end = rest.indexOf('/');
        String host = end < 0 ? rest : rest.substring(0, end);
        return host.startsWith("www.") ? host.substring(4) : host;
    }
}
