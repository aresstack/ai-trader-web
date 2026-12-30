package demo.ui.fx.account;

import com.aresstack.aitrader.adapter.local.journal.JsonDepotCourse;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.depot.DepotCourseStore;
import com.aresstack.aitrader.application.depot.DepotDays;
import com.aresstack.aitrader.application.depot.DepotPart;
import com.aresstack.aitrader.application.depot.DepotRisk;
import com.aresstack.aitrader.application.depot.DepotSplit;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.today.cards.DepotSource;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.statistics.IndustryCourse;
import com.aresstack.aitrader.domain.statistics.MarketBeta;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.research.ResearchSetup;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * What the depot window knows beyond the bank's own figures: the day of every holding, its industry and beta, and the
 * course of the depot next to an index. Reads only, and nothing of it leaves this computer.
 */
public final class DepotDesk {
    /** An index the course of a depot can be laid beside. */
    public record Index(String name, String isin) {
    }

    public static final List<Index> INDEXES = List.of(new Index("DAX", "DE0008469008"), new Index("Euro Stoxx 50", "EU0009658145"), new Index("S&P 500", "US78378X1072"),
            new Index("Nasdaq 100", "US6311011026"));
    private static final AtomicInteger ADVISED = new AtomicInteger();
    /** Beta and industry are worked out from closed days; they do not change with every price. */
    private static final Duration LASTS = Duration.ofMinutes(20);

    /** @param read when it was looked up */
    private record About(MarketBeta beta, String industry, Instant read) {
    }

    private record Closes(NavigableMap<LocalDate, Double> days, Instant read) {
    }

    private final ResearchServices services;
    private final DepotCourseStore courses;
    private final Clock clock;
    private final Map<String, About> about = new ConcurrentHashMap<>();
    private final Map<String, Closes> closes = new ConcurrentHashMap<>();

    DepotDesk(ResearchServices services, DepotCourseStore courses, Clock clock) {
        this.services = services;
        this.courses = courses;
        this.clock = clock;
    }

    public static void install(ResearchSetup setup) {
        setup.services().provide(DepotDesk.class, new DepotDesk(setup.services(), new JsonDepotCourse(setup.folder("depot").resolve("verlauf.json")), setup.environment().clock()));
    }

    ResearchServices services() {
        return services;
    }

    public Clock clock() {
        return clock;
    }

    DepotDays days() {
        return services.find(DepotDays.class).orElse(null);
    }

    DepotCourseStore courses() {
        return courses;
    }

    // ── For an advisor ──────────────────────────────────────────

    /**
     * What the day did to a depot, its risks with their calculation, and how it is spread, in German. Waits a while for
     * prices that are not there yet; empty when nothing is known.
     *
     * @param situations how its products stand, by the instrument id of the position
     */
    public String describe(DepotSource.Depot depot, Map<String, ProductSituation> situations, Duration patience) {
        DepotDays days = days();
        if (days == null || depot.positions().isEmpty()) return "";
        String reader = "depot-advisor-" + ADVISED.incrementAndGet();
        days.watched(reader, true);
        try {
            TodayMoment moment = TodayMoment.at(clock.instant());
            long end = System.nanoTime() + patience.toNanos();
            DepotDays.Reading reading = days.read(depot, reader, moment);
            while (reading.pending() && System.nanoTime() < end) {
                Thread.sleep(150);
                reading = days.read(depot, reader, moment);
            }
            List<DepotPart> parts = reading.holdings().stream().map(held -> part(held, situations.get(held.value().position().instrumentId()))).toList();
            List<String> lines = new ArrayList<>();
            if (reading.gained().isPresent() && reading.newest() != null) {
                BigDecimal gained = BigDecimal.valueOf(reading.gained().getAsDouble());
                lines.add(TodayText.capital(TodayText.ago(reading.newest(), moment.today())) + ": " + (gained.signum() > 0 ? "+" : "") + AmountText.amount(gained) + " " + depot.currency()
                        + (reading.unknown() > 0 ? ", ohne " + reading.unknown() + " Positionen ohne Tageskurs" : ""));
            }
            DepotRisk.of(parts, moment.today()).forEach(statement -> lines.add("Risiko: " + statement.sentence() + " (" + statement.how() + ")"));
            for (DepotSplit.Aspect aspect : DepotSplit.Aspect.values()) {
                lines.add("Nach " + aspect.label() + ": " + DepotSplit.by(aspect, parts).stream().map(group -> group.name() + " " + Math.round(group.share()) + " %").collect(Collectors.joining(", ")));
            }
            return String.join("\n", lines);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return "";
        } finally {
            days.watched(reader, false);
        }
    }

    // ── The index beside it ─────────────────────────────────────

    public Index index() {
        String chosen = courses.index();
        return INDEXES.stream().filter(index -> index.isin().equals(chosen)).findFirst().orElse(INDEXES.getFirst());
    }

    public void index(Index index) {
        courses.index(index.isin());
    }

    /** Its closes by day; empty when nobody delivers them. May wait for the network. */
    NavigableMap<LocalDate, Double> closes(Index index) {
        Closes known = closes.get(index.isin());
        if (known != null && Duration.between(known.read(), clock.instant()).compareTo(LASTS) < 0) return known.days();
        NavigableMap<LocalDate, Double> days = new TreeMap<>();
        try {
            services.find(DailyHistory.class).flatMap(history -> history.series(index.isin(), index.name(), Subject.INDEXES, 260))
                    .ifPresent(series -> series.bars().stream().filter(bar -> bar.close() != null).forEach(bar -> days.put(bar.session(), bar.close().doubleValue())));
        } catch (RuntimeException unreachable) {
            // The course of the depot stands without one.
        }
        closes.put(index.isin(), new Closes(days, clock.instant()));
        return days;
    }

    // ── What a holding is about ─────────────────────────────────

    /** Reads stored days from the disk, so not on the JavaFX thread. @param situation how a product stands; null while not known */
    DepotPart part(DepotDays.Held held, ProductSituation situation) {
        PositionValuation value = held.value();
        Instrument paper = value.instrument();
        Double worth = value.marketValue() == null ? null : value.marketValue().doubleValue();
        Double profit = value.unrealisedProfit() == null ? null : value.unrealisedProfit().doubleValue();
        if (paper == null) return new DepotPart(value.displayName(), value.displayName(), value.position().instrumentId(), "Unbekannt", false, "", "", worth, held.gained(), profit, null, null, false, null);
        ProductLink link = services.findOr(ProductLinks.class, ProductLinks.none()).find(paper);
        Instrument share = link.known() ? link.subject() : paper;
        boolean product = link.product(), index = share.isIndex();
        About found = index ? new About(null, "", clock.instant()) : about(share.isin());
        String name = commonName(value.displayName());
        return new DepotPart(name, commonName(share.name()), share.isin().isBlank() ? share.id() : share.isin(), kind(paper, link), product && leveraged(link.type()), found.industry(),
                product && !link.known() ? "" : share.currency(), worth, held.gained(), profit, link.lastDay().orElse(null), found.beta(), index, product ? situation : null);
    }

    private static String commonName(String name) {
        return TodayText.name(name);
    }

    private About about(String isin) {
        if (isin.isBlank()) return new About(null, "", clock.instant());
        About known = about.get(isin);
        if (known != null && Duration.between(known.read(), clock.instant()).compareTo(LASTS) < 0) return known;
        SecurityStatistics statistics = services.find(SecurityStatistics.class).orElse(null);
        About read = new About(null, "", clock.instant());
        try {
            if (statistics != null) read = new About(statistics.beta(isin).orElse(null), statistics.industry(isin).map(IndustryCourse::industry).orElse(""), clock.instant());
        } catch (RuntimeException unreadable) {
            // Then it counts like its market.
        }
        about.put(isin, read);
        return read;
    }

    static String kind(Instrument paper, ProductLink link) {
        if (link.product() || SecurityForm.of(paper) == SecurityForm.DERIVATIVE) {
            return switch (link.type()) {
                case CLASSIC_CALL, CLASSIC_PUT, DISCOUNT_CALL, DISCOUNT_PUT -> "Optionsscheine";
                case TURBO_LONG, TURBO_SHORT -> "Knock-outs";
                default -> "Zertifikate";
            };
        }
        return switch (SecurityForm.of(paper)) {
            case STOCK -> "Aktien";
            case FUND -> "Fonds und ETFs";
            default -> "Sonstiges";
        };
    }

    /** Whether it can end worthless. */
    static boolean leveraged(ProductType type) {
        return switch (type) {
            case CLASSIC_CALL, CLASSIC_PUT, DISCOUNT_CALL, DISCOUNT_PUT, TURBO_LONG, TURBO_SHORT, FACTOR_LONG, FACTOR_SHORT -> true;
            default -> false;
        };
    }
}
