package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.context.CompanyFactsPort;
import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.Trend;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What a company earns, owns and owes and what analysts say about it, as tools of the desk: for every share the
 * application can name, German ones as well as American ones. Every answer says where its figures come from and of
 * which day they are, and a missing part comes with the reason, so an advisor explains figures instead of guessing
 * them. The tools only read.
 */
public final class CompanyTools {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final int YEARS = 5;
    private static final int QUARTERS = 5;
    private static final int DIVIDENDS = 6;
    private static final int RATINGS = 25;
    private static final int DESCRIPTION = 700;
    private static final String NUMBER_ORDER = "Neueste zuerst; e = Schätzung.";

    private final SecurityLookup lookup;
    private final SecurityInformation information;
    private final Function<String, Optional<SecurityFundamentals>> bySymbol;
    private final Supplier<MarketContext> context;
    private final Executor worker;
    private final ZoneId zone;
    private Duration firstRead = Duration.ofSeconds(75);
    private Duration readAgain = Duration.ofSeconds(12);

    /**
     * @param bySymbol figures of a company of which only the US symbol is known; empty when there are none
     * @param context  estimates and report dates per US symbol; may answer null while no such source is set up
     * @param worker   runs the slow reading, so an answer can come before it is done
     */
    public CompanyTools(SecurityLookup lookup, SecurityInformation information, Function<String, Optional<SecurityFundamentals>> bySymbol,
                        Supplier<MarketContext> context, Executor worker, ZoneId zone) {
        this.lookup = lookup;
        this.information = information;
        this.bySymbol = bySymbol == null ? symbol -> Optional.empty() : bySymbol;
        this.context = context == null ? () -> null : context;
        this.worker = worker;
        this.zone = zone;
    }

    /** For tests: how long an answer waits for a first reading and for a newer one. */
    CompanyTools waiting(Duration first, Duration again) {
        firstRead = first;
        readAgain = again;
        return this;
    }

    public void register(DeskToolbox toolbox) {
        DeskTool.Parameter security = new DeskTool.Parameter("security",
                "The share: company name, ISIN, WKN or US ticker symbol, e.g. Siemens, DE0007164600 or NVDA.", DeskTool.Kind.TEXT, true);
        toolbox.register(new DeskTool("data_company",
                "The business figures of a company, for German shares as well as American and other ones: sales, profit, "
                        + "margins, cash flow, equity, debt, earnings and dividend per share over the last fiscal years, for US "
                        + "companies also the last quarters and the last twelve months, plus a short portrait, the dividends, the "
                        + "estimates and the next report date where a source gives them. Every block names its source and its "
                        + "date. Use it whenever the talk is about whether a company is sound, growing, cheap or expensive, "
                        + "and to explain such figures.",
                List.of(security, new DeskTool.Parameter("years", "Fiscal years to show, default " + YEARS + ", at most 10.", DeskTool.Kind.NUMBER, false)),
                arguments -> DeskToolResult.text(company(asked(arguments), number(arguments, "years", YEARS)))));
        toolbox.register(new DeskTool("data_analysts",
                "What analysts say about a share: how many recommend buying, holding or selling, the single ratings with "
                        + "house, day and price target, and the average target. The single ratings come from the comdirect "
                        + "customer area and need the user's login; without it you get the counts another source gives, or the "
                        + "reason why there are none.",
                List.of(security),
                arguments -> DeskToolResult.text(analysts(asked(arguments)))));
    }

    /** Older conversations name the share by {@code symbol}. */
    private static String asked(Map<String, Object> arguments) {
        for (String name : List.of("security", "symbol", "isin", "name")) {
            Object value = arguments.get(name);
            if (value != null && !value.toString().isBlank()) return value.toString().strip();
        }
        return "";
    }

    // ── Company ────────────────────────────────────────────────

    String company(String asked, int years) {
        SecurityLookup.Answer answer = lookup.find(asked);
        if (!answer.found()) return unknown(asked, answer);
        SecurityLookup.Security security = answer.security();
        StringBuilder text = new StringBuilder();
        Read<SecurityFundamentals> read = security.isin().isEmpty() ? symbolOnly(security)
                : read(security.isin(), "Fundamentaldaten", () -> information.fundamentals(security.isin()).filter(SecurityFundamentals::available),
                        () -> information.fundamentalsStale(security.isin()), () -> information.refreshFundamentals(security.isin()));
        SecurityFundamentals snapshot = read.value();
        SecurityLookup.Security named = snapshot == null ? security : completed(security, snapshot);
        text.append(named.described()).append('\n');
        others(text, answer);
        if (snapshot == null || !snapshot.available()) {
            text.append(nothing(snapshot == null ? null : snapshot.error(), read.problem(), "Geschäftszahlen")).append('\n');
        } else {
            text.append("Quelle: ").append(snapshot.source()).append(", gelesen ").append(moment(snapshot.collectedAt())).append('\n');
            if (read.problem() != null) text.append("Nicht aufgefrischt: ").append(read.problem()).append('\n');
            if (snapshot.error() != null) text.append("Hinweis: ").append(snapshot.error()).append('\n');
            profile(text, snapshot);
            figures(text, snapshot, Math.max(1, Math.min(years, 10)));
            dividends(text, snapshot);
            sections(text, snapshot.sections());
            if (snapshot.forecast() == DataAvailability.LOGIN_REQUIRED) {
                text.append("Bilanzprognose: zeigt comdirect nur nach der Anmeldung.\n");
            }
        }
        facts(text, named.symbol(), part -> !recommendation(part));
        return text.toString().stripTrailing();
    }

    private Read<SecurityFundamentals> symbolOnly(SecurityLookup.Security security) {
        try {
            return new Read<>(bySymbol.apply(security.symbol()).orElse(null), null);
        } catch (RuntimeException failure) {
            return new Read<>(null, message(failure));
        }
    }

    /** The symbol stands in the snapshot once both sources agree on the company; the name only if nobody knew it. */
    private static SecurityLookup.Security completed(SecurityLookup.Security security, SecurityFundamentals snapshot) {
        String symbol = security.symbol().isEmpty() ? snapshot.profile().attributes().getOrDefault("Symbol (USA)", "") : security.symbol();
        return new SecurityLookup.Security(security.isin(), security.wkn().isEmpty() ? snapshot.wkn() : security.wkn(), symbol,
                snapshot.name().isEmpty() ? security.name() : snapshot.name());
    }

    private static void profile(StringBuilder text, SecurityFundamentals snapshot) {
        if (!snapshot.profile().branch().isEmpty()) text.append("Branche: ").append(snapshot.profile().branch()).append('\n');
        String description = snapshot.profile().description();
        if (!description.isEmpty()) {
            text.append("Porträt: ").append(description.length() > DESCRIPTION ? description.substring(0, DESCRIPTION).strip() + " …" : description).append('\n');
        }
        List<String> facts = new ArrayList<>();
        snapshot.profile().attributes().forEach((key, value) -> {
            if (!List.of("ISIN", "WKN", "Symbol (USA)", "Symbol", "Telefon", "Fax", "Email", "Kontakt", "Internet").contains(key)) facts.add(key + " " + value);
        });
        if (!facts.isEmpty()) text.append("Eckdaten: ").append(String.join("; ", facts)).append('\n');
    }

    private static void figures(StringBuilder text, SecurityFundamentals snapshot, int years) {
        List<String> periods = snapshot.periods();
        List<String> annual = periods.stream().filter(period -> period.matches("(19|20)\\d{2}.*")).sorted(java.util.Comparator.reverseOrder()).toList();
        long estimates = annual.stream().filter(period -> period.endsWith("e")).count();
        List<String> shown = new ArrayList<>(annual.stream().limit(years + estimates).toList());
        table(text, "Geschäftsjahre. " + NUMBER_ORDER, snapshot, List.copyOf(shown));
        List<String> quarters = periods.stream().filter(period -> period.startsWith("Q")).limit(QUARTERS).toList();
        table(text, "Quartale (Zählung des Unternehmens)", snapshot, quarters);
        List<String> rest = periods.stream().filter(period -> !annual.contains(period) && !period.startsWith("Q")).toList();
        for (String period : rest) {
            List<String> values = snapshot.figures().stream().filter(figure -> figure.period().equals(period) && figure.present())
                    .map(figure -> figure.label() + " " + figure.rawText() + unit(figure, true)).toList();
            if (!values.isEmpty()) text.append(period.isEmpty() ? "Aktuell" : capital(period)).append(": ").append(String.join("; ", values)).append('\n');
        }
        perShare(text, snapshot);
        shown.addAll(quarters);
        shown.addAll(rest);
        origins(text, snapshot, shown);
    }

    /** One line per figure with its unit, one cell per period; a figure without any value there is left out. */
    private static void table(StringBuilder text, String title, SecurityFundamentals snapshot, List<String> periods) {
        if (periods.isEmpty()) return;
        text.append(title).append("\nKennzahl | ").append(String.join(" | ", periods)).append('\n');
        for (String label : snapshot.labels()) {
            List<String> cells = new ArrayList<>();
            String unit = "";
            boolean any = false;
            for (String period : periods) {
                FundamentalFigure figure = snapshot.figure(label, period).orElse(null);
                boolean present = figure != null && figure.present();
                cells.add(present ? figure.rawText() : "–");
                if (present && unit.isEmpty()) unit = unit(figure, false);
                any |= present;
            }
            if (any) text.append(label).append(unit.isEmpty() ? "" : " (" + unit + ")").append(" | ").append(String.join(" | ", cells)).append('\n');
        }
    }

    /** "USD" for a cell that already says "215,94 Mrd."; with a blank before it for running text. */
    private static String unit(FundamentalFigure figure, boolean inline) {
        String unit = figure.unit().replace("Mrd.", "").replace("Mio.", "").replace("Tsd.", "").strip();
        if (unit.isEmpty() || figure.rawText().contains(unit)) return "";
        return inline ? " " + unit : unit;
    }

    /**
     * What a share price has to be divided by: the application gives the figures, the price comes from the market. So
     * an advisor works out the ratios of today instead of quoting those of some day.
     */
    private static void perShare(StringBuilder text, SecurityFundamentals snapshot) {
        FundamentalFigure earnings = newest(snapshot, FigureNames.EARNINGS_PER_SHARE);
        FundamentalFigure shares = newest(snapshot, "Aktien im Umlauf");
        FundamentalFigure equity = newest(snapshot, FigureNames.EQUITY);
        FundamentalFigure revenue = newest(snapshot, FigureNames.REVENUE);
        List<String> parts = new ArrayList<>();
        if (earnings != null && earnings.value().signum() > 0) {
            parts.add("KGV = Kurs ÷ " + number(earnings.value()) + " (Ergebnis je Aktie, " + earnings.period() + ")");
        } else if (earnings != null) {
            parts.add("kein KGV, weil das Unternehmen zuletzt Verlust gemacht hat");
        }
        if (shares != null && shares.baseValue().signum() > 0) {
            if (equity != null && equity.value().signum() > 0) parts.add("KBV = Kurs ÷ " + ratio(equity, shares) + " (Eigenkapital je Aktie, berechnet)");
            if (revenue != null) parts.add("KUV = Kurs ÷ " + ratio(revenue, shares) + " (Umsatz je Aktie, " + revenue.period() + ", berechnet)");
        }
        if (parts.isEmpty() || earnings == null) return;
        String currency = earnings.unit();
        text.append("Bewertung zum heutigen Kurs, der dafür in ").append(currency.isEmpty() ? "der Währung der Zahlen" : currency)
                .append(" stehen muss: ").append(String.join("; ", parts)).append('\n');
        if (earnings.origin().contains("nicht je ADR")) {
            text.append("Achtung: Je Aktie heißt hier je Stammaktie; der Kurs eines in den USA gehandelten ADR kann für mehrere davon stehen.\n");
        }
    }

    /** The last twelve months when known, otherwise the newest fiscal year or balance; never an estimate. */
    private static FundamentalFigure newest(SecurityFundamentals snapshot, String label) {
        List<FundamentalFigure> row = snapshot.series(label).stream().filter(FundamentalFigure::present)
                .filter(figure -> figure.kind() != FundamentalFigure.Kind.ESTIMATE).toList();
        return row.stream().filter(figure -> figure.kind() == FundamentalFigure.Kind.CURRENT).findFirst()
                .or(() -> label.equals(FigureNames.REVENUE) || label.equals(FigureNames.EARNINGS_PER_SHARE) ? Optional.empty()
                        : row.stream().filter(figure -> figure.period().startsWith("Q")).findFirst())
                .or(() -> row.stream().max(java.util.Comparator.comparing(FundamentalFigure::period))).orElse(null);
    }

    private static String ratio(FundamentalFigure sum, FundamentalFigure shares) {
        return number(sum.baseValue().divide(shares.baseValue(), 4, java.math.RoundingMode.HALF_UP));
    }

    private static String number(BigDecimal value) {
        return String.format(Locale.GERMANY, "%,.2f", value);
    }

    /** Where the figures of each period come from, once per period instead of behind every number. */
    private static void origins(StringBuilder text, SecurityFundamentals snapshot, List<String> periods) {
        Map<String, List<String>> byOrigin = new LinkedHashMap<>();
        for (String period : periods) {
            Map<String, Integer> count = new LinkedHashMap<>();
            for (FundamentalFigure figure : snapshot.figures()) {
                if (!figure.period().equals(period) || !figure.present() || figure.origin().isEmpty() || figure.origin().startsWith("berechnet")) continue;
                count.merge(figure.origin().replaceAll(", (Quartal|Geschäftsjahr|Stand|je Stammaktie).*$", ""), 1, Integer::sum);
            }
            count.entrySet().stream().max(Map.Entry.comparingByValue())
                    .ifPresent(origin -> byOrigin.computeIfAbsent(origin.getKey(), key -> new ArrayList<>()).add(period.isEmpty() ? "aktuell" : period));
        }
        if (byOrigin.isEmpty()) return;
        List<String> lines = new ArrayList<>();
        byOrigin.forEach((origin, from) -> lines.add(origin + ": " + String.join(", ", from)));
        text.append("Herkunft: ").append(String.join("; ", lines)).append('\n');
    }

    private static void dividends(StringBuilder text, SecurityFundamentals snapshot) {
        // Without a day and a yield it is the row of the table once more.
        if (!snapshot.series(FigureNames.DIVIDEND_PER_SHARE).isEmpty()
                && snapshot.dividends().stream().allMatch(dividend -> dividend.date() == null && dividend.yield() == null)) return;
        List<String> parts = snapshot.dividends().stream().filter(dividend -> dividend.amount() != null).limit(DIVIDENDS)
                .map(CompanyTools::dividend).toList();
        if (!parts.isEmpty()) text.append("Dividenden: ").append(String.join("; ", parts)).append('\n');
    }

    private static String dividend(DividendRecord dividend) {
        return dividend.period() + ": " + number(dividend.amount()) + " " + dividend.currency()
                + (dividend.yield() == null ? "" : ", Rendite " + number(dividend.yield()) + " %")
                + (dividend.date() == null ? "" : ", " + DAY.format(dividend.date())) + (dividend.note().isEmpty() ? "" : " (" + dividend.note() + ")");
    }

    /** Tables the application keeps as the provider showed them, e.g. the broker's balance forecast. */
    private static void sections(StringBuilder text, List<InfoSection> sections) {
        for (InfoSection section : sections) {
            if (section.isEmpty()) continue;
            text.append(section.title().isEmpty() ? "Weitere Tabelle" : section.title()).append('\n');
            if (!section.columns().isEmpty()) text.append("  ").append(String.join(" | ", section.columns())).append('\n');
            section.rows().stream().limit(20).forEach(row -> text.append("  ").append(String.join(" | ", row)).append('\n'));
        }
    }

    private void facts(StringBuilder text, String symbol, java.util.function.Predicate<CompanyFactsPort.Part> wanted) {
        MarketContext outside = context.get();
        if (outside == null || symbol.isEmpty()) return;
        for (MarketContext.Answer<CompanyFactsPort.Part> answer : outside.facts(symbol)) {
            if (answer.failed()) {
                text.append(answer.label()).append(": nichts, weil: ").append(answer.failure()).append('\n');
                continue;
            }
            for (CompanyFactsPort.Part part : answer.items()) {
                if (!wanted.test(part)) continue;
                text.append(part.title()).append(" (").append(answer.label()).append(", abgefragt ").append(moment(answer.asOf())).append(")\n");
                if (!part.failure().isEmpty()) text.append("  fehlt: ").append(part.failure()).append('\n');
                else if (part.lines().isEmpty()) text.append("  keine Angaben\n");
                for (String line : part.lines()) text.append("  ").append(line).append('\n');
            }
        }
    }

    private static boolean recommendation(CompanyFactsPort.Part part) {
        return part.title().contains("Empfehlungen");
    }

    // ── Analysts ───────────────────────────────────────────────

    String analysts(String asked) {
        SecurityLookup.Answer answer = lookup.find(asked);
        if (!answer.found()) return unknown(asked, answer);
        SecurityLookup.Security security = answer.security();
        StringBuilder text = new StringBuilder(security.described()).append('\n');
        others(text, answer);
        AnalystOpinions snapshot = null;
        if (!security.isin().isEmpty()) {
            Read<AnalystOpinions> read = read(security.isin(), "Analystenbewertungen",
                    () -> information.analysts(security.isin()).filter(AnalystOpinions::available), () -> information.analystsStale(security.isin()),
                    () -> information.refreshAnalysts(security.isin()));
            snapshot = read.value();
            if (snapshot == null || !snapshot.available()) {
                text.append(snapshot != null && snapshot.availability() == DataAvailability.LOGIN_REQUIRED
                        ? "Einzelne Analystenbewertungen zeigt comdirect nur nach der Anmeldung"
                        + (information.authenticated() ? "; die Seite hat die Anmeldung nicht angenommen." : ". Der Nutzer ist gerade nicht angemeldet.")
                        + (snapshot.error() == null ? "" : " " + snapshot.error())
                        : nothing(snapshot == null ? null : snapshot.error(), read.problem(), "Analystenbewertungen")).append('\n');
            } else {
                text.append("Quelle: ").append(snapshot.source()).append(", gelesen ").append(moment(snapshot.collectedAt())).append('\n');
                if (read.problem() != null) text.append("Nicht aufgefrischt: ").append(read.problem()).append('\n');
                if (snapshot.error() != null) text.append("Hinweis: ").append(snapshot.error()).append('\n');
                snapshot.provider().ifPresent(consensus -> text.append("Urteil laut Quelle: ").append(consensus(consensus)).append('\n'));
                snapshot.derived().ifPresent(consensus -> text.append("Aus den Einzelbewertungen berechnet: ").append(consensus(consensus)).append('\n'));
                ratings(text, snapshot);
                sections(text, snapshot.ratings().isEmpty() ? snapshot.sections()
                        : snapshot.sections().stream().filter(section -> section.title().equals(AnalystOpinions.REASONS)).toList());
            }
        }
        String symbol = symbol(security);
        // The counts already stand above when they come from the same source.
        if (snapshot == null || !snapshot.available() || snapshot.authenticated()) facts(text, symbol, CompanyTools::recommendation);
        return text.toString().stripTrailing();
    }

    private String symbol(SecurityLookup.Security security) {
        if (!security.symbol().isEmpty() || security.isin().isEmpty()) return security.symbol();
        return information.fundamentals(security.isin()).map(known -> known.profile().attributes().getOrDefault("Symbol (USA)", "")).orElse("");
    }

    private static String consensus(AnalystConsensus consensus) {
        List<String> parts = new ArrayList<>();
        if (consensus.total() > 0) parts.add(consensus.buy() + " kaufen, " + consensus.hold() + " halten, " + consensus.sell() + " verkaufen");
        if (consensus.averageTarget() != null) parts.add("Kursziel im Mittel " + number(consensus.averageTarget()) + " " + consensus.currency());
        if (consensus.lowTarget() != null && consensus.highTarget() != null) {
            parts.add("Spanne " + number(consensus.lowTarget()) + " bis " + number(consensus.highTarget()) + " " + consensus.currency());
        }
        if (consensus.analystCount() != null) parts.add(consensus.analystCount() + " Analysten");
        if (consensus.asOf() != null) parts.add("Stand " + DAY.format(consensus.asOf()));
        return String.join("; ", parts);
    }

    private void ratings(StringBuilder text, AnalystOpinions snapshot) {
        if (snapshot.ratings().isEmpty()) return;
        lately(text, snapshot);
        text.append("Einzelne Bewertungen: Tag | Haus | Urteil | Kursziel\n");
        for (AnalystRating rating : snapshot.ratings().stream().limit(RATINGS).toList()) {
            text.append("  ").append(rating.date() == null ? "–" : DAY.format(rating.date())).append(rating.time() == null ? "" : " " + rating.time())
                    .append(" | ").append(rating.house()).append(" | ").append(advice(rating)).append(" | ").append(target(rating));
            // The headline repeats what stands in front of it, unless something could not be read from it.
            boolean said = rating.recommendation() != AnalystRating.Recommendation.OTHER && rating.targetPrice() != null && rating.ratingTrend() != Trend.UNKNOWN;
            text.append(rating.note().isEmpty() || said ? "" : " | " + rating.note()).append('\n');
        }
        if (snapshot.ratings().size() > RATINGS) text.append("  (").append(snapshot.ratings().size() - RATINGS).append(" ältere nicht gezeigt)\n");
    }

    /** "Overweight (Kaufen), herabgestuft von Kaufen": the house's own word, what it means and what it was. */
    private static String advice(AnalystRating rating) {
        String word = rating.rawRecommendation();
        String meaning = rating.recommendation().label();
        String advice = word.isEmpty() ? meaning : meaning.isEmpty() || word.equalsIgnoreCase(meaning) ? word : word + " (" + meaning + ")";
        if (advice.isEmpty()) return "–";
        String from = rating.previous() == null || rating.previous() == rating.recommendation() || rating.previous().label().isEmpty() ? "" : " von " + rating.previous().label();
        return advice + switch (rating.ratingTrend()) {
            case UP -> ", hochgestuft" + from;
            case DOWN -> ", herabgestuft" + from;
            case SAME -> ", belassen";
            case NEW -> ", neu aufgenommen";
            case UNKNOWN -> "";
        };
    }

    private static String target(AnalystRating rating) {
        String from = rating.previousTarget() == null || rating.targetTrend() == Trend.SAME ? "" : " von " + number(rating.previousTarget());
        String way = switch (rating.targetTrend()) {
            case UP -> "angehoben" + from;
            case DOWN -> "gesenkt" + from;
            case SAME -> "unverändert";
            case NEW, UNKNOWN -> "";
        };
        if (rating.targetPrice() == null) return way.isEmpty() ? "–" : "Ziel " + way + ", Betrag nicht genannt";
        return number(rating.targetPrice()) + (rating.currency().isEmpty() ? "" : " " + rating.currency()) + (way.isEmpty() ? "" : ", " + way);
    }

    /** Which way the houses went lately says more than the bare count, which holds calls of many months. */
    private void lately(StringBuilder text, AnalystOpinions snapshot) {
        LocalDate from = LocalDate.ofInstant(snapshot.collectedAt(), zone).minusMonths(3);
        List<AnalystRating> recent = snapshot.ratings().stream().filter(rating -> rating.date() != null && !rating.date().isBefore(from)).toList();
        List<String> parts = new ArrayList<>();
        count(parts, recent, AnalystRating::ratingTrend, Trend.UP, "hochgestuft");
        count(parts, recent, AnalystRating::ratingTrend, Trend.DOWN, "herabgestuft");
        count(parts, recent, AnalystRating::targetTrend, Trend.UP, "Kursziel angehoben");
        count(parts, recent, AnalystRating::targetTrend, Trend.DOWN, "Kursziel gesenkt");
        if (!parts.isEmpty()) text.append("In den letzten 3 Monaten (").append(recent.size()).append(" Bewertungen): ").append(String.join(", ", parts)).append('\n');
    }

    private static void count(List<String> parts, List<AnalystRating> ratings, Function<AnalystRating, Trend> which, Trend wanted, String words) {
        long count = ratings.stream().filter(rating -> which.apply(rating) == wanted).count();
        if (count > 0) parts.add(count + " mal " + words);
    }

    // ── Reading ────────────────────────────────────────────────

    /** @param problem why there is nothing newer; null when the value is fresh */
    private record Read<T>(T value, String problem) {
    }

    /**
     * What is stored, refreshed when it is old. The pages behind it are slow, so the answer does not wait for ever:
     * what arrives later is stored and there with the next question.
     */
    private <T> Read<T> read(String isin, String what, Supplier<Optional<T>> stored, Supplier<Boolean> stale, Supplier<T> refresh) {
        Optional<T> kept = stored.get();
        if (kept.isPresent() && !stale.get()) return new Read<>(kept.get(), null);
        AtomicReference<String> failure = new AtomicReference<>();
        var listening = information.observe(event -> {
            if (event instanceof SecurityInformation.Event.Failed failed && failed.isin().equals(isin) && failed.what().equals(what)) failure.set(failed.message());
        });
        try {
            T value = CompletableFuture.supplyAsync(refresh, worker)
                    .get((kept.isPresent() ? readAgain : firstRead).toMillis(), TimeUnit.MILLISECONDS);
            if (value == null) return new Read<>(null, "wird gerade gelesen, frag in einer halben Minute noch einmal");
            return new Read<>(value, failure.get());
        } catch (TimeoutException slow) {
            return new Read<>(kept.orElse(null), "wird noch gelesen, frag in einer halben Minute noch einmal");
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause() == null ? failed : failed.getCause();
            return new Read<>(kept.orElse(null), message(cause));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return new Read<>(kept.orElse(null), "Abruf abgebrochen");
        } finally {
            listening.close();
        }
    }

    // ── Words ──────────────────────────────────────────────────

    private static String unknown(String asked, SecurityLookup.Answer answer) {
        if (asked.isEmpty()) return "Nenne die Aktie: Name, ISIN, WKN oder US-Symbol.";
        if (answer.others().isEmpty()) return "Kein Wertpapier „" + asked + "“ gefunden. Nenne die ISIN oder die WKN; ohne Anmeldung bei comdirect kennt das Programm nur Indexmitglieder, Watchlist-Werte und Unternehmen bei der SEC.";
        return "„" + asked + "“ passt auf mehrere Wertpapiere, nenne eines genauer:\n"
                + String.join("\n", answer.others().stream().map(security -> "  " + security.described()).toList());
    }

    private static void others(StringBuilder text, SecurityLookup.Answer answer) {
        if (answer.others().isEmpty()) return;
        text.append("Auch möglich: ").append(String.join("; ", answer.others().stream().limit(4).map(SecurityLookup.Security::described).toList())).append('\n');
    }

    private static String nothing(String error, String problem, String what) {
        String reason = error != null && !error.isBlank() ? error : problem;
        return "Keine " + what + (reason == null ? ": Keine Quelle führt dieses Wertpapier." : ", weil: " + reason);
    }

    private String moment(Instant instant) {
        return instant == null ? "unbekannt" : MOMENT.format(instant.atZone(zone));
    }

    private static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String message(Throwable failure) {
        return failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage().strip();
    }

    private static int number(Map<String, Object> arguments, String name, int fallback) {
        Object value = arguments.get(name);
        if (value == null || value.toString().isBlank()) return fallback;
        try {
            return (int) Double.parseDouble(value.toString().strip());
        } catch (NumberFormatException unreadable) {
            return fallback;
        }
    }
}
