package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.briefing.ProductState;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What something costs and how it moved, for an advisor without a window: several securities, indexes and currencies
 * at once, each with its time and venue. A warrant comes with what is behind it, because its price means little alone.
 */
public final class QuoteTools {
    private static final int MOST = 10;
    /** More securities than this are answered with the daily prices that are kept already, so the broker is not asked for a year each. */
    private static final int READ_HISTORY = 3;
    private static final int YEAR = 260;
    private static final Pattern PAIR = Pattern.compile("([A-Za-z]{3})\\s*[/\\- ]\\s*([A-Za-z]{3})");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE dd.MM.", Locale.GERMANY);

    private final NamedSecurities securities;
    private final MarketOverview market;
    private final ListingPreference preference;
    private final Supplier<Optional<DailyHistory>> history;
    private final Supplier<ProductLinks> links;
    private final Function<Instrument, Optional<ProductSituation>> products;
    private final Supplier<CurrencyRates> rates;
    private final Executor worker;
    private final Clock clock;
    private final ZoneId zone;
    private Duration patience = Duration.ofSeconds(25);

    /**
     * @param products how a warrant, knock-out or certificate stands now; may wait for its prices
     * @param worker   reads several securities at once
     */
    public QuoteTools(NamedSecurities securities, MarketOverview market, ListingPreference preference, Supplier<Optional<DailyHistory>> history, Supplier<ProductLinks> links,
                      Function<Instrument, Optional<ProductSituation>> products, Supplier<CurrencyRates> rates, Executor worker, Clock clock, ZoneId zone) {
        this.securities = securities;
        this.market = market;
        this.preference = preference;
        this.history = history;
        this.links = links;
        this.products = products;
        this.rates = rates;
        this.worker = worker;
        this.clock = clock;
        this.zone = zone;
    }

    QuoteTools waiting(Duration time) {
        patience = time;
        return this;
    }

    public void register(DeskToolbox toolbox) {
        toolbox.topic(ToolTopic.of("market", "what securities, indexes and currencies cost now and how they moved", ""));
        toolbox.register(new DeskTool("market_quote",
                "What securities, indexes and currencies cost now and how they moved: price, change on the day, bid and ask, the day's "
                        + "range, then a week, a month, a quarter and a year, the distance to the year's high and the usual daily move. "
                        + "A warrant or certificate comes with its terms, how far the price behind it still has to move and what a day costs. "
                        + "Ask here before you name a price.",
                List.of(new DeskTool.Parameter("securities", "Names, WKN, ISIN or US symbols, indexes such as DAX, currency pairs such as EUR/USD; "
                        + "separated by commas, at most " + MOST + ".", DeskTool.Kind.TEXT, true)),
                arguments -> DeskToolResult.text(quotes(ToolArguments.of(arguments).several("securities")))));
    }

    String quotes(List<String> asked) {
        // "Amazon.com, Inc." is one company.
        List<String> names = asked.stream().filter(name -> !name.matches("(?i)(inc|corp|ltd|ag|se|co|plc|nv|sa)\\.?")).toList();
        if (names.isEmpty()) return "Nenn mindestens ein Wertpapier, einen Index oder ein Währungspaar.";
        List<String> shown = names.size() > MOST ? names.subList(0, MOST) : names;
        List<CompletableFuture<String>> reading = shown.stream()
                .map(name -> CompletableFuture.supplyAsync(() -> one(name, shown.size() <= READ_HISTORY), worker)).toList();
        long end = System.nanoTime() + patience.toNanos();
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < shown.size(); i++) {
            texts.add(answer(shown.get(i), reading.get(i), end - System.nanoTime()));
        }
        if (names.size() > MOST) texts.add("Mehr als " + MOST + " auf einmal gehen nicht; es fehlen " + String.join(", ", names.subList(MOST, names.size())) + ".");
        return String.join("\n\n", texts);
    }

    private static String answer(String name, CompletableFuture<String> reading, long left) {
        try {
            return reading.get(Math.max(1, left), TimeUnit.NANOSECONDS);
        } catch (TimeoutException late) {
            reading.cancel(true);
            return name + ": Der Kurs kam nicht rechtzeitig. Frag gleich noch einmal.";
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return name + ": abgebrochen.";
        } catch (ExecutionException failed) {
            return name + ": " + NamedSecurities.reason(failed.getCause());
        }
    }

    private String one(String name, boolean readHistory) {
        Optional<String> currency = currency(name);
        if (currency.isPresent()) return currency.get();
        NamedSecurities.Found found = securities.find(name);
        if (!found.known()) return "„" + name + "“: " + found.problem();
        Instrument instrument = found.instrument();
        List<String> lines = new ArrayList<>();
        lines.add(securities.title(instrument) + (found.others().isEmpty() ? "" : " · auch möglich: " + String.join("; ", found.others())));
        ProductLinks known = links.get();
        ProductLink link = known.find(instrument);
        if (link.product()) {
            product(known.await(instrument, Duration.ofSeconds(8)), lines);
            return String.join("\n", lines);
        }
        Price price = prices(instrument, lines);
        if (!instrument.isIndex()) {
            List<ProductLink> on = known.on(instrument).stream().filter(product -> !product.ended(today())).toList();
            if (!on.isEmpty()) {
                lines.add("Scheine und Zertifikate darauf, die im Programm schon vorkamen: " + String.join("; ",
                        on.stream().limit(5).map(product -> securities.title(product.instrument()) + ", " + product.type().label()).toList()));
            }
        }
        past(instrument, price, readHistory, lines);
        return String.join("\n", lines);
    }

    // ── The price now ──────────────────────────────────────────

    /** A price with the currency it is in; null where none is known. */
    private record Price(BigDecimal value, String currency) {
    }

    /** At home first, where the volume and the strikes of the products are; then where the user looks at it. */
    private Price prices(Instrument instrument, List<String> lines) {
        List<Listing> listings;
        try {
            listings = market.listings(instrument);
        } catch (RuntimeException unavailable) {
            lines.add("Kein laufender Kurs: " + NamedSecurities.reason(unavailable));
            return new Price(null, instrument.currency());
        }
        Optional<Listing> chosen = preference.choose(instrument, listings);
        Optional<Listing> home = instrument.isin().startsWith("US") ? HomeMarket.US.choose(listings) : Optional.empty();
        List<Listing> asked = new ArrayList<>();
        home.ifPresent(asked::add);
        chosen.filter(listing -> home.isEmpty() || !listing.currency().equalsIgnoreCase(home.get().currency())).ifPresent(asked::add);
        if (asked.isEmpty()) {
            lines.add("Kein Handelsplatz mit Kurs gefunden.");
            return new Price(null, instrument.currency());
        }
        Price first = null;
        for (Listing listing : asked) {
            Price price = price(listing, lines);
            if (first == null) first = price;
        }
        return first;
    }

    private Price price(Listing listing, List<String> lines) {
        MarketDataSnapshot now;
        try {
            now = market.marketData(listing);
        } catch (RuntimeException unavailable) {
            lines.add(listing.venue() + ": kein Kurs, " + NamedSecurities.reason(unavailable));
            return new Price(null, listing.currency());
        }
        String currency = LivePrices.unit(listing.currency());
        Optional<MarketDataSnapshot.Quote> bid = now.bid().filter(LivePrices::priced), ask = now.ask().filter(LivePrices::priced);
        Optional<MarketDataSnapshot.Quote> last = now.last().filter(LivePrices::priced);
        BigDecimal value = LivePrices.value(now).orElse(null);
        if (value == null) {
            lines.add(listing.venue() + ": kein Kurs");
            return new Price(null, currency);
        }
        Instant time = last.or(() -> bid).or(() -> ask).map(MarketDataSnapshot.Quote::time).orElse(null);
        StringBuilder text = new StringBuilder(listing.venue()).append(": ").append(BriefingText.price(value, currency));
        if (last.isEmpty()) text.append(" (Mitte aus Geld und Brief)");
        now.previousClose().filter(close -> close.signum() > 0).ifPresent(close ->
                text.append(", ").append(change(close, value)).append(" zum Vortag (").append(BriefingText.price(close, "")).append(')'));
        text.append(", ").append(when(time, now.receivedAt())).append(quality(now.quality()));
        if (bid.isPresent() && ask.isPresent()) {
            BigDecimal spread = ask.get().price().subtract(bid.get().price());
            text.append("; Geld ").append(BriefingText.price(bid.get().price(), "")).append(", Brief ").append(BriefingText.price(ask.get().price(), ""));
            if (spread.signum() >= 0) text.append(", Spanne ").append(BriefingText.number(spread.doubleValue() / ask.get().price().doubleValue() * 100, 2)).append(" %");
        }
        if (now.low().isPresent() && now.high().isPresent() && now.low().get().signum() > 0) {
            text.append("; Tag ").append(BriefingText.price(now.low().get(), "")).append(" bis ").append(BriefingText.price(now.high().get(), ""));
        }
        now.dayVolume().filter(volume -> volume.signum() > 0 && !currency.equals(LivePrices.POINTS)).ifPresent(volume -> text.append("; ").append(BriefingText.number(volume, 0)).append(" Stück gehandelt"));
        lines.add(text.toString());
        return new Price(value, currency);
    }

    private String when(Instant time, Instant received) {
        Instant shown = time == null ? received : time;
        LocalDate day = LocalDate.ofInstant(shown, zone);
        return (time == null ? "abgerufen " : "") + (day.equals(today()) ? "" : DAY.format(day) + " ") + TIME.format(shown.atZone(zone));
    }

    /** The provider's word for how old its prices are. */
    private static String quality(String word) {
        String text = word == null ? "" : word.toLowerCase(Locale.ROOT);
        if (text.contains("delay") || text.equals("dly")) return ", verzögert";
        if (text.contains("eod") || text.contains("end") || text.contains("close")) return ", Tagesschluss";
        return text.contains("real") || text.equals("rt") || text.equals("live") ? ", Echtzeit" : "";
    }

    // ── A product and what is behind it ────────────────────────

    private void product(ProductLink link, List<String> lines) {
        CompletableFuture<Optional<ProductSituation>> standing = CompletableFuture.supplyAsync(() -> products.apply(link.instrument()), worker);
        Price own = prices(link.instrument(), lines);
        if (link.state() == ProductLink.State.AMBIGUOUS) {
            lines.add("Worauf es sich bezieht, steht nicht fest: " + String.join(", ", link.candidates().stream().map(Instrument::name).toList())
                    + ". Der Nutzer wählt es im Fenster des Scheins.");
        }
        if (link.underlying().isEmpty() && link.terms().isEmpty()) {
            lines.add("Bedingungen und Basiswert sind noch nicht bekannt.");
            return;
        }
        List<String> behind = new ArrayList<>();
        Price price = null;
        if (link.underlying().isPresent()) {
            Instrument underlying = link.underlying().get();
            behind.add("Dahinter: " + securities.title(underlying));
            price = link.listing().isPresent() ? price(link.listing().get(), behind) : prices(underlying, behind);
        }
        if (link.terms().isPresent()) {
            var terms = link.terms().get();
            // A price in another currency than the strike says nothing about the distance to it.
            boolean comparable = price != null && price.value() != null
                    && (terms.underlyingCurrency().isEmpty() || terms.underlyingCurrency().equalsIgnoreCase(price.currency()));
            ProductState state = new ProductState(terms, link.underlying().orElse(null), comparable ? price.value() : null, own.value());
            lines.add(state.summary() + ". " + state.text(today()) + ".");
            lines.add(String.join(", ", state.lines(today()).stream().filter(line -> !line.label().equals("Basiswert"))
                    .map(line -> line.label() + " " + line.value()).toList()));
        }
        needs(standing).ifPresent(lines::add);
        lines.addAll(behind);
    }

    /** How much time and movement the product still needs; the price does not wait long for it. */
    private Optional<String> needs(CompletableFuture<Optional<ProductSituation>> standing) {
        try {
            return standing.get(patience.toMillis() / 3, TimeUnit.MILLISECONDS).map(ProductText::sentence).filter(sentence -> !sentence.isBlank());
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException unknown) {
            standing.cancel(false);
        }
        return Optional.empty();
    }

    // ── How it moved ───────────────────────────────────────────

    private void past(Instrument instrument, Price price, boolean read, List<String> lines) {
        if (instrument.isin().isBlank()) return;
        DailySeries series = series(instrument, read).orElse(null);
        if (series == null || series.bars().size() < 2) return;
        List<DailyBar> bars = series.bars();
        DailyBar last = bars.get(bars.size() - 1);
        String currency = LivePrices.unit(series.listing().currency());
        // The day that still runs has its bar already.
        String until = last.session().equals(today()) ? "heute" : "zum Schluss am " + DAY.format(last.session());
        List<String> parts = new ArrayList<>();
        since(bars, last, last.session().minusWeeks(1), "1 Woche", parts);
        since(bars, last, last.session().minusMonths(1), "1 Monat", parts);
        since(bars, last, last.session().minusMonths(3), "3 Monate", parts);
        since(bars, last, last.session().minusMonths(6), "6 Monate", parts);
        since(bars, last, last.session().minusYears(1), "1 Jahr", parts);
        if (price.value() == null) {
            lines.add("Letzter gespeicherter Schlusskurs: " + BriefingText.price(last.close(), currency) + " am " + BriefingText.shortDay(last.session()));
        }
        if (!parts.isEmpty()) {
            lines.add("Entwicklung bis " + until + ": " + String.join(", ", parts));
        }
        PriceRange.of(bars, today()).ifPresent(range -> {
            StringBuilder text = new StringBuilder(range.since().isAfter(today().minusWeeks(51)) ? "Spanne seit " + BriefingText.shortDay(range.since()) + " " : "52 Wochen ")
                    .append(BriefingText.price(range.low(), "")).append(" bis ").append(BriefingText.price(range.high(), currency)).append(", ")
                    .append(BriefingText.percent(range.belowHigh(last.close()))).append(" unter dem Hoch vom ").append(BriefingText.shortDay(range.highOn()));
            average(bars, 50).ifPresent(average -> text.append("; ").append(side(last.close(), average, 50)));
            average(bars, 200).ifPresent(average -> text.append(", ").append(side(last.close(), average, 200)));
            usual(bars).ifPresent(usual -> text.append("; üblich am Tag ±").append(BriefingText.percent(usual)));
            lines.add(text.toString());
        });
    }

    private Optional<DailySeries> series(Instrument instrument, boolean read) {
        try {
            HomeMarket home = instrument.isin().startsWith("US") ? HomeMarket.US : HomeMarket.GERMANY;
            return history.get().flatMap(shared -> read ? shared.series(instrument.isin(), instrument.name(), home, YEAR) : shared.stored(instrument.isin(), home));
        } catch (RuntimeException unavailable) {
            // The price itself stands above; how it moved is an extra.
            return Optional.empty();
        }
    }

    /** From the last close on or before a day; nothing when the prices do not reach back that far. */
    private static void since(List<DailyBar> bars, DailyBar last, LocalDate day, String label, List<String> parts) {
        DailyBar from = null;
        for (DailyBar bar : bars) {
            if (bar.session().isAfter(day)) break;
            from = bar;
        }
        if (from == null || from.session().isBefore(day.minusDays(10)) || from.close().signum() <= 0) return;
        parts.add(label + " " + change(from.close(), last.close()));
    }

    private static Optional<BigDecimal> average(List<DailyBar> bars, int days) {
        if (bars.size() < days) return Optional.empty();
        BigDecimal sum = bars.subList(bars.size() - days, bars.size()).stream().map(DailyBar::close).reduce(BigDecimal.ZERO, BigDecimal::add);
        return Optional.of(sum.divide(BigDecimal.valueOf(days), 6, RoundingMode.HALF_UP));
    }

    private static String side(BigDecimal close, BigDecimal average, int days) {
        return (close.compareTo(average) >= 0 ? "über" : "unter") + " dem " + days + "-Tage-Schnitt (" + BriefingText.price(average, "") + ")";
    }

    /** The middle of the last sixty daily moves, whatever their direction, in percent. */
    private static Optional<Double> usual(List<DailyBar> bars) {
        if (bars.size() < 21) return Optional.empty();
        List<Double> moves = new ArrayList<>();
        for (int i = Math.max(1, bars.size() - 60); i < bars.size(); i++) {
            double before = bars.get(i - 1).close().doubleValue();
            if (before > 0) moves.add(Math.abs(bars.get(i).close().doubleValue() / before - 1) * 100);
        }
        moves.sort(null);
        return moves.isEmpty() ? Optional.empty() : Optional.of(moves.get(moves.size() / 2));
    }

    // ── Currencies ─────────────────────────────────────────────

    private Optional<String> currency(String name) {
        String from, to;
        Matcher pair = PAIR.matcher(name.strip());
        if (pair.matches()) {
            from = pair.group(1).toUpperCase(Locale.ROOT);
            to = pair.group(2).toUpperCase(Locale.ROOT);
            if (!currencyCode(from) || !currencyCode(to)) return Optional.empty();
        } else if (name.strip().matches("(?i)(us-?\\s?)?dollar(kurs)?|euro(kurs)?|euro[/\\- ]dollar|eurusd")) {
            from = "EUR";
            to = "USD";
        } else return Optional.empty();
        CurrencyRates known = rates.get();
        return Optional.of(known.rate(from, to).map(rate -> "1 " + from + " = " + BriefingText.number(rate.value(), 4) + " " + to + ", 1 " + to + " = "
                + BriefingText.number(rate.inverse().value(), 4) + " " + from + ", " + rate.origin()).orElseGet(() -> from + "/" + to + ": " + known.missing(from, to)));
    }

    private static boolean currencyCode(String code) {
        try {
            java.util.Currency.getInstance(code);
            return true;
        } catch (IllegalArgumentException none) {
            return false;
        }
    }

    // ── Words ──────────────────────────────────────────────────

    private LocalDate today() {
        return LocalDate.now(clock.withZone(zone));
    }

    private static String change(BigDecimal from, BigDecimal to) {
        double percent = (to.doubleValue() / from.doubleValue() - 1) * 100;
        // Two decimals for the small moves of a day, as every window shows them.
        return Math.abs(percent) < 10 ? (percent < 0 ? "−" : "+") + BriefingText.number(Math.abs(percent), 2) + " %" : BriefingText.signed(percent);
    }
}
