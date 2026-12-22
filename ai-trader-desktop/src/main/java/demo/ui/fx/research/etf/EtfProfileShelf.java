package demo.ui.fx.research.etf;

import com.aresstack.aitrader.application.research.screener.ScreenerPort;
import com.aresstack.aitrader.application.research.screener.ScreenerStore;
import com.aresstack.aitrader.application.research.screener.Screeners;
import com.aresstack.aitrader.domain.research.etf.EtfFilter;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * The ETF profiles in the profile management of the stock screener: the same {@link Screeners}
 * service, profile type and file format, in an own instance so ETF profiles never show up among
 * the stock screeners. An ETF profile is stored as a screener profile of the provider
 * {@code etf}; each demand is one filter code {@code key=value}.
 */
final class EtfProfileShelf {
    static final String PROVIDER = "etf";

    private final Screeners screeners;

    /**
     * @param store   where the profiles are kept
     * @param earlier profiles of the screener's former own store; they become the first content of an empty store
     * @param link    address of the external ETF screener, for a profile's link
     */
    EtfProfileShelf(ScreenerStore store, Supplier<List<EtfProfile>> earlier, String link, Clock clock) {
        screeners = new Screeners(new Port(earlier, link), store, clock);
    }

    /** The management itself, e.g. for a shared profile dialog. */
    Screeners screeners() {
        return screeners;
    }

    /** The stored profiles in their order; never empty, the first profile comes back when all were deleted. */
    List<EtfProfile> profiles() {
        List<EtfProfile> all = new ArrayList<>();
        for (ScreenerProfile stored : screeners.profiles()) {
            if (!PROVIDER.equals(stored.provider())) continue;
            try {
                all.add(decode(stored));
            } catch (RuntimeException unreadable) {
                // A profile this version cannot read stays stored and is not offered.
            }
        }
        return all.isEmpty() ? List.of(EtfProfile.msciWorld()) : all;
    }

    void save(EtfProfile profile) {
        screeners.save(encode(profile));
    }

    void delete(String id) {
        screeners.delete(id);
    }

    // ── Codec ──────────────────────────────────────────────────

    static ScreenerProfile encode(EtfProfile profile) {
        List<String> codes = new ArrayList<>();
        if (!profile.indexFamily().isEmpty()) codes.add("index=" + profile.indexFamily());
        for (String modifier : profile.indexModifiers()) codes.add("indexModifier=" + modifier);
        for (String term : profile.searchTerms()) codes.add("search=" + term);
        if (!profile.screenerQuery().isEmpty()) codes.add("screenerQuery=" + profile.screenerQuery());
        EtfFilter filter = profile.filter();
        if (filter.ucits() != null) codes.add("ucits=" + filter.ucits().name());
        if (filter.distribution() != null) codes.add("distribution=" + filter.distribution().name());
        if (filter.hedging() != null) codes.add("hedging=" + filter.hedging().name());
        if (!filter.hedgeCurrency().isEmpty()) codes.add("hedgeCurrency=" + filter.hedgeCurrency());
        if (filter.replication() != null) codes.add("replication=" + filter.replication().name());
        if (filter.maxOngoingCharges() != null) codes.add("maxOngoingCharges=" + filter.maxOngoingCharges().toPlainString());
        if (filter.minFundVolume() != null) {
            codes.add("minFundVolume=" + filter.minFundVolume().amount().toPlainString() + " " + filter.minFundVolume().currency());
        }
        if (filter.minAverageVolume() != null) codes.add("minAverageVolume=" + filter.minAverageVolume().toPlainString());
        return new ScreenerProfile(profile.id(), profile.name(), PROVIDER, codes, "", "");
    }

    static EtfProfile decode(ScreenerProfile stored) {
        String family = "";
        String query = "";
        String hedgeCurrency = "";
        List<String> modifiers = new ArrayList<>();
        List<String> terms = new ArrayList<>();
        EtfProduct.Hedging hedging = null;
        EtfFilter filter = EtfFilter.any();
        for (String code : stored.filters()) {
            int cut = code.indexOf('=');
            if (cut <= 0) continue;
            String key = code.substring(0, cut);
            String value = code.substring(cut + 1).strip();
            switch (key) {
                case "index" -> family = value;
                case "indexModifier" -> modifiers.add(value);
                case "search" -> terms.add(value);
                case "screenerQuery" -> query = value;
                case "ucits" -> filter = filter.withUcits(EtfProduct.Ucits.valueOf(value));
                case "distribution" -> filter = filter.withDistribution(EtfProduct.Distribution.valueOf(value));
                case "hedging" -> hedging = EtfProduct.Hedging.valueOf(value);
                case "hedgeCurrency" -> hedgeCurrency = value;
                case "replication" -> filter = filter.withReplication(EtfProduct.Replication.valueOf(value));
                case "maxOngoingCharges" -> filter = filter.withMaxOngoingCharges(new BigDecimal(value));
                case "minFundVolume" -> {
                    String[] parts = value.split("\\s+");
                    filter = filter.withMinFundVolume(new Money(new BigDecimal(parts[0]), parts.length > 1 ? parts[1].toUpperCase(Locale.ROOT) : "EUR"));
                }
                case "minAverageVolume" -> filter = filter.withMinAverageVolume(new BigDecimal(value));
                default -> { }
            }
        }
        filter = filter.withHedging(hedging, hedgeCurrency);
        return new EtfProfile(stored.id(), stored.name(), family, modifiers, terms, query, filter);
    }

    private static String label(String code) {
        int cut = code.indexOf('=');
        if (cut <= 0) return code;
        String value = code.substring(cut + 1);
        return switch (code.substring(0, cut)) {
            case "index" -> "Index " + value;
            case "indexModifier" -> "Zusatz " + value;
            case "search" -> "Suche „" + value + "“";
            case "screenerQuery" -> "Screener-Filter " + value;
            case "ucits" -> EtfProduct.Ucits.valueOf(value).label();
            case "distribution" -> EtfProduct.Distribution.valueOf(value).label();
            case "hedging" -> EtfProduct.Hedging.valueOf(value).label();
            case "hedgeCurrency" -> "gesichert in " + value;
            case "replication" -> EtfProduct.Replication.valueOf(value).label();
            case "maxOngoingCharges" -> "laufende Kosten höchstens " + value.replace('.', ',') + " %";
            case "minFundVolume" -> "Fondsvolumen ab " + value;
            case "minAverageVolume" -> "Tagesumsatz ab " + value + " Stück";
            default -> code;
        };
    }

    /** The ETF side of the profile management; results are never read through it. */
    private record Port(Supplier<List<EtfProfile>> earlier, String link) implements ScreenerPort {
        @Override public String provider() { return PROVIDER; }
        @Override public String providerName() { return "ETF-Screener"; }

        @Override public List<ScreenerProfile> presets() {
            List<EtfProfile> known = earlier.get();
            return (known == null || known.isEmpty() ? List.of(EtfProfile.msciWorld()) : known).stream().map(EtfProfileShelf::encode).toList();
        }

        @Override public ScreenerProfile profileFromLink(String id, String name, String address) {
            throw new IllegalArgumentException("ETF-Profile entstehen aus den Filtern des ETF-Screeners, nicht aus einem Link.");
        }

        @Override public Description describe(ScreenerProfile profile) {
            List<String> labels = new ArrayList<>();
            for (String code : profile.filters()) {
                try {
                    labels.add(label(code));
                } catch (RuntimeException unknown) {
                    labels.add(code);
                }
            }
            return new Description(labels, "", "", "");
        }

        @Override public String link(ScreenerProfile profile) { return link; }
        @Override public boolean directAccess() { return false; }

        @Override public ScreenerTable fetch(ScreenerProfile profile) {
            throw new ScreenerException("Der ETF-Screener liest seine Treffer selbst.");
        }

        @Override public ScreenerTable read(ScreenerProfile profile, String copiedText) {
            throw new ScreenerException("Der ETF-Screener liest seine Treffer selbst.");
        }
    }
}
