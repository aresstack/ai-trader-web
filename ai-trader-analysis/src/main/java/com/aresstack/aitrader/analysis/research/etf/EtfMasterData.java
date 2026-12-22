package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.research.etf.EtfMasterDataPort;
import com.aresstack.aitrader.domain.research.etf.EtfIndexIdentity;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * The stated master data of share classes, read once and kept: ongoing charges, fund volume,
 * replication, use of income and benchmark no longer have to be typed or pasted. Facts are kept
 * for {@link #maxAge}; after that they are read again, and when that fails the older facts stay
 * in use with their date. A stated fact replaces what was only read from the fund name.
 */
public final class EtfMasterData {
    /** How many share classes one completion reads at most; the rest follows with the next run. */
    public static final int MAX_READS = 25;
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");

    /**
     * @param read     share classes read now
     * @param failed   share classes that could not be read now, with the reason
     * @param deferred share classes left for the next run
     */
    public record Outcome(int read, Map<String, String> failed, int deferred) {
        public Outcome {
            failed = Map.copyOf(failed);
        }
    }

    private final EtfMasterDataPort port;
    private final EtfNames names;
    private final Clock clock;
    private final Duration maxAge;
    private final Consumer<Collection<EtfMasterFacts>> save;
    private final Map<String, EtfMasterFacts> known = new ConcurrentHashMap<>();
    /** Share classes whose read failed or stated nothing, with the time, so they are not asked on every run. */
    private final Map<String, Instant> misses = new ConcurrentHashMap<>();

    /**
     * @param stored facts kept from earlier sessions
     * @param save   called with all facts whenever new ones were read
     */
    public EtfMasterData(EtfMasterDataPort port, EtfNames names, Clock clock, Duration maxAge, Collection<EtfMasterFacts> stored,
                         Consumer<Collection<EtfMasterFacts>> save) {
        this.port = port;
        this.names = names;
        this.clock = clock;
        this.maxAge = maxAge;
        this.save = save == null ? facts -> { } : save;
        if (stored != null) for (EtfMasterFacts facts : stored) known.put(facts.isin(), facts);
    }

    /** No master data source: nothing is read and products stay as their sources state them. */
    public static EtfMasterData none(String reason, Clock clock) {
        return new EtfMasterData(EtfMasterDataPort.none(reason), new EtfNames(), clock, Duration.ofDays(7), List.of(), null);
    }

    public EtfMasterDataPort port() {
        return port;
    }

    /** The kept facts of a share class, however old. */
    public Optional<EtfMasterFacts> known(String isin) {
        return Optional.ofNullable(isin == null ? null : known.get(isin));
    }

    /** The newest reading among the given share classes; empty when none is known. */
    public Optional<Instant> newest(Collection<String> isins) {
        return isins.stream().map(known::get).filter(java.util.Objects::nonNull).map(EtfMasterFacts::readAt).max(Instant::compareTo);
    }

    /** Share classes of the list whose facts are missing or older than the allowed age and worth asking now. */
    public List<String> due(Collection<String> isins) {
        Instant now = clock.instant();
        List<String> due = new ArrayList<>();
        for (String isin : new LinkedHashSet<>(isins)) {
            if (isin == null || !ISIN.matcher(isin).matches()) continue;
            EtfMasterFacts facts = known.get(isin);
            if (facts != null && facts.readAt().plus(maxAge).isAfter(now)) continue;
            Instant missed = misses.get(isin);
            if (missed != null && missed.plus(Duration.ofHours(1)).isAfter(now)) continue;
            due.add(isin);
        }
        return due;
    }

    /** Read what is due, at most {@link #MAX_READS} share classes; blocks while the source is read. */
    public Outcome refresh(Collection<String> isins) {
        List<String> due = due(isins);
        if (due.isEmpty() || !port.available()) return new Outcome(0, Map.of(), port.available() ? 0 : due.size());
        List<String> now = due.subList(0, Math.min(MAX_READS, due.size()));
        EtfMasterDataPort.Batch batch;
        try {
            batch = port.read(List.copyOf(now));
        } catch (RuntimeException failure) {
            String reason = failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage();
            Map<String, String> failed = new LinkedHashMap<>();
            for (String isin : now) {
                failed.put(isin, reason);
                misses.put(isin, clock.instant());
            }
            return new Outcome(0, failed, due.size() - now.size());
        }
        int read = 0;
        Map<String, String> failed = new LinkedHashMap<>(batch.failures());
        for (String isin : now) {
            EtfMasterFacts facts = batch.facts().get(isin);
            if (facts != null && facts.informative()) {
                known.put(isin, facts);
                misses.remove(isin);
                read++;
            } else {
                failed.putIfAbsent(isin, "Die Seite nennt keine erkennbaren Stammdaten.");
                misses.put(isin, clock.instant());
            }
        }
        if (read > 0) save.accept(List.copyOf(known.values()));
        return new Outcome(read, failed, due.size() - now.size());
    }

    /** The product with the kept facts of its share class; unchanged when none are known. */
    public EtfProduct apply(EtfProduct product) {
        EtfMasterFacts facts = product.isin().isEmpty() ? null : known.get(product.isin());
        return facts == null ? product : apply(product, facts);
    }

    /** A stated fact replaces the product's value and names its source; everything else stays. */
    EtfProduct apply(EtfProduct product, EtfMasterFacts facts) {
        String source = facts.source();
        Map<String, String> provenance = new LinkedHashMap<>(product.provenance());
        EtfIndexIdentity index = product.index();
        if (!facts.benchmark().isEmpty()) {
            EtfIndexIdentity stated = names.index(indexName(facts.benchmark()));
            if (stated.known()) {
                index = stated;
                provenance.put("Index", source);
            }
        }
        EtfProduct.Ucits ucits = product.ucits();
        if (facts.ucits() != EtfProduct.Ucits.UNKNOWN) {
            ucits = facts.ucits();
            provenance.put("UCITS", source);
        }
        EtfProduct.Distribution distribution = product.distribution();
        if (facts.distribution() != EtfProduct.Distribution.UNKNOWN) {
            distribution = facts.distribution();
            provenance.put("Ausschüttung", source);
        }
        EtfProduct.Replication replication = product.replication();
        if (facts.replication() != EtfProduct.Replication.UNKNOWN) {
            replication = facts.replication();
            provenance.put("Replikation", source);
        }
        String currency = product.fundCurrency();
        if (!facts.fundCurrency().isEmpty()) {
            currency = facts.fundCurrency();
            provenance.put("Fondswährung", source);
        }
        if (facts.ongoingCharges() != null) provenance.put("laufende Kosten", source);
        if (facts.fundVolume() != null) provenance.put("Fondsvolumen", source);
        Set<String> sources = new LinkedHashSet<>(product.sources());
        sources.add(source);
        return new EtfProduct(product.isin(), product.wkn(), product.ticker(), product.name().isEmpty() ? facts.name() : product.name(),
                facts.provider().isEmpty() ? product.provider() : facts.provider(), index, ucits, distribution, product.hedging(),
                product.hedgeCurrency(), replication, product.leverage(), currency,
                facts.ongoingCharges() == null ? product.ongoingCharges() : facts.ongoingCharges(),
                facts.fundVolume() == null ? product.fundVolume() : facts.fundVolume(), product.averageVolume(),
                product.instrument(), sources, provenance);
    }

    private static final Pattern VARIANT_WORDS = Pattern.compile(
            "(?i)\\b(index|indizes|net|gross|total|return|nr|tr|ntr|gtr|gdtr|ndtr|price|performance|kursindex|usd|eur|gbp|chf)\\b");

    /**
     * A benchmark text without what only describes the index variant: "MSCI World Index (USD) Net
     * Total Return" is the MSCI World. Brackets go, their content stays unless it is only such a
     * description, so "MSCI World (ex USA) Index" remains the MSCI World ex USA.
     */
    static String indexName(String benchmark) {
        return VARIANT_WORDS.matcher(benchmark.replaceAll("[()\\[\\]]", " ")).replaceAll(" ").replaceAll("\\s+", " ").strip();
    }
}
