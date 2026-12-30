package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.MarketDepthFeed;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.depth.DepthFill;
import com.aresstack.aitrader.application.depth.DepthPicture;
import com.aresstack.aitrader.application.depth.DepthText;
import com.aresstack.aitrader.application.exchanges.ExchangeBoard;
import com.aresstack.aitrader.application.exchanges.ExchangeComparison;
import com.aresstack.aitrader.application.exchanges.HomeExchange;
import com.aresstack.aitrader.application.exchanges.OrderAmount;
import com.aresstack.aitrader.application.exchanges.QuoteFacts;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.application.exchanges.UsualOrder;
import com.aresstack.aitrader.application.exchanges.VenueAnswer;
import com.aresstack.aitrader.application.exchanges.VenueHistories;
import com.aresstack.aitrader.application.exchanges.VenueHistory;
import com.aresstack.aitrader.application.exchanges.VenueNow;
import com.aresstack.aitrader.application.exchanges.VenueOffer;
import com.aresstack.aitrader.application.exchanges.VenueOffers;
import com.aresstack.aitrader.application.exchanges.VenueQuote;
import com.aresstack.aitrader.application.exchanges.VenueSession;
import com.aresstack.aitrader.application.exchanges.VenueText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.timesales.QuoteTrail;
import com.aresstack.aitrader.application.timesales.TimeAndSales;
import com.aresstack.aitrader.application.timesales.TimeAndSalesProjection;
import com.aresstack.aitrader.application.timesales.TimeAndSalesView;
import com.aresstack.aitrader.application.timesales.TradeFilter;
import com.aresstack.aitrader.application.timesales.TradeFlow;
import com.aresstack.aitrader.application.timesales.TradeText;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.DepthStatus;
import com.aresstack.aitrader.domain.depth.MarketDepth;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Where a security is bought and sold best right now, for an advisor without a window: what an order comes to at every venue, the
 * order book of one of them, and what has just been traded there. The sentences are those of the windows "Börsenplätze",
 * "Markttiefe" and "Umsätze".
 *
 * <p>A warrant is quoted by its issuer: it has no order book, and nobody reports its trades. Then the issuer's bid and ask stand
 * there, and the answer names the share behind it, because that is where the trading is.</p>
 */
public final class VenueTools {
    /** So many of the trades that stand out are listed, and so many of the last ones. */
    private static final int LARGE = 12, LATEST = 5;
    private static final String NOWHERE = "Für diesen Wert kennt der Broker keinen Handelsplatz.";
    /** Words for the trade with the house itself instead of an exchange. */
    private static final List<String> DIRECT = List.of("direkt", "direct", "emittent", "issuer", "livetrading", "live trading");

    /**
     * What the windows about prices work with. Whatever may be installed later than the tools is asked for every time.
     *
     * @param trades gives null where the data source has no single trades
     * @param usual  how much an order for a security is about when nobody says it
     */
    public record Desk(MarketOverview market, Supplier<NamedSecurities> securities, ListingPreference preference, Supplier<TimeAndSales> trades,
                       Supplier<CostPlanning> costs, Supplier<CurrencyRates> rates, Supplier<ProductLinks> links, SpreadMemory spreads,
                       VenueHistories histories, BiFunction<Instrument, Side, UsualOrder> usual) {
    }

    /** The security somebody asks about, and what it follows. */
    private record Asked(Instrument instrument, ProductLink link) {
        boolean product() {
            return link.product();
        }

        boolean direct(Listing venue) {
            return VenueOffers.direct(venue, VenueOffers.issuer(link));
        }
    }

    /** The order somebody has in mind. @param amount null when they did not say how much */
    private record Wanted(Side side, OrderAmount amount) {
        boolean buy() {
            return side == Side.BUY;
        }
    }

    private final Desk desk;
    private final Executor worker;
    private final Clock clock;
    private final ZoneId zone;
    private Duration patience = Duration.ofSeconds(6);

    /** @param worker asks a provider again where one question is not enough */
    public VenueTools(Desk desk, Executor worker, Clock clock, ZoneId zone) {
        this.desk = Objects.requireNonNull(desk, "desk");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    VenueTools waiting(Duration time) {
        patience = time;
        return this;
    }

    public void register(DeskToolbox toolbox) {
        toolbox.topic(ToolTopic.of("venue", "where an order costs the least right now or a sale brings the most, fee included; the order book of a venue; its single "
                        + "trades: who is in a hurry, which ones stand out",
                "Wo ein Kauf gerade am wenigsten kostet oder ein Verkauf am meisten bringt, rechnet venue_compare für alle Handelsplätze aus, mit Gebühr und in "
                        + "Euro; rechne das nie selbst. Nenn den Platz, den Betrag und was im Weg steht, etwa eine geschlossene Heimatbörse oder zu wenige Stücke, "
                        + "und rate zu einem Limit, vor allem bei einem Schein. venue_book liest das Orderbuch, venue_trades die einzelnen Umsätze. Beides gilt "
                        + "nur für den Augenblick: Aufträge können in Sekunden verschwinden, und ein großer Umsatz sagt nicht, wohin der Kurs geht. Einen "
                        + "Optionsschein stellt sein Emittent; Orderbuch und Umsätze liest du dann bei der Aktie dahinter. Zeigen kannst du das alles in den "
                        + "Fenstern exchanges, depth und time_and_sales. Im Fenster exchanges übernimmt der Nutzer einen Platz mit einem Klick in Chart und Order.",
                "handelsplatz", "handelsplätze", "börsenplatz", "börsenplätze", "wo kauf", "wo verkauf", "wo soll ich", "wo bekomme ich", "am günstigsten", "am billigsten",
                "günstiger kaufen", "teurer als", "gebühr", "spanne", "spread", "geld und brief", "geldkurs", "briefkurs", "orderbuch", "markttiefe", "große aufträge",
                "große order", "große umsätze", "auffällige umsätze", "umsätze bei", "umsätze in", "letzten umsätze", "einzelne umsätze", "wer kauft", "wer verkauft",
                "gehandelt", "direkthandel", "livetrading", "xetra", "tradegate", "gettex", "quotrix"));
        DeskTool.Parameter security = new DeskTool.Parameter("security", "Name, WKN, ISIN or US symbol of one security.", DeskTool.Kind.TEXT, true),
                venue = text("venue", "Name of the trading venue, e.g. Xetra, Tradegate, Stuttgart, or issuer for the direct trade with a warrant's issuer. Left out: for "
                        + "a share the one where most is traded, for a warrant its issuer or its exchange."),
                side = text("side", "buy or sell; buy when left out."),
                pieces = new DeskTool.Parameter("pieces", "Number of pieces. With neither pieces nor amount: for a sale what the user holds, else what the user usually "
                        + "puts into a trade.", DeskTool.Kind.NUMBER, false),
                amount = new DeskTool.Parameter("amount", "Instead of pieces: the sum of the order in euros.", DeskTool.Kind.NUMBER, false);
        toolbox.register(new DeskTool("venue_compare",
                "Where an order for a security costs the least right now, or a sale brings the most: what it comes to at every trading venue with the bank's fee and in "
                        + "euros, the best first, each with price, age, gap between bid and ask, pieces on offer and trading hours, and what stands in the way. For a "
                        + "warrant the trade with its issuer is compared with the exchanges. Never work this out yourself. It sends no order.",
                List.of(security, side, pieces, amount), arguments -> {
            ToolArguments given = ToolArguments.of(arguments);
            Wanted wanted = wanted(given);
            return DeskToolResult.text(about(given, "Einen Index kann man nicht kaufen, nur Produkte darauf.", asked -> compare(asked, wanted)));
        }));
        toolbox.register(new DeskTool("venue_book",
                "The order book of a security at one venue: best bid and ask and the gap between them, who has more pieces waiting, buyers or sellers, orders that stand "
                        + "out by their size, up to ten prices on each side, and what the user's order would cost on average if it took what is there. For a warrant, "
                        + "which has none, the bid and ask of its issuer, whether it quotes now, and what buying and selling again at once would lose.",
                List.of(security, venue, side, pieces, amount), arguments -> {
            ToolArguments given = ToolArguments.of(arguments);
            Wanted wanted = wanted(given);
            return DeskToolResult.text(about(given, "Ein Index hat kein Orderbuch. Einen Index kann man nicht kaufen, nur Produkte darauf.",
                    asked -> book(asked, wanted, given.text("venue"))));
        }));
        toolbox.register(new DeskTool("venue_trades",
                "The single trades of a security at one venue: what the last minutes and the day come to, who was in a hurry, buyers or sellers, whether more is traded "
                        + "than usual, and the trades that stand out by their size, each with time, side, pieces and price. What an issuer sells of a warrant is not "
                        + "published; then ask for the share behind it.",
                List.of(security, venue, text("period", "today, 1 hour, 10 minutes or since yesterday; today when left out.")), arguments -> {
            ToolArguments given = ToolArguments.of(arguments);
            TimeAndSalesWindow window = window(given.text("period"));
            return DeskToolResult.text(about(given, "Einen Index handelt niemand direkt. Umsätze gibt es bei den Aktien darin und bei Produkten darauf.",
                    asked -> trades(asked, window, given.text("venue"))));
        }));
    }

    private static DeskTool.Parameter text(String name, String description) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.TEXT, false);
    }

    // ── What is asked ───────────────────────────────────────────

    /** @throws IllegalArgumentException when side or amount cannot be read */
    private static Wanted wanted(ToolArguments given) {
        Side side = switch (given.text("side").toLowerCase(Locale.GERMAN)) {
            case "", "buy", "kauf", "kaufen" -> Side.BUY;
            case "sell", "sale", "verkauf", "verkaufen" -> Side.SELL;
            default -> throw new IllegalArgumentException("Bei side geht buy oder sell, nicht „" + given.text("side") + "“.");
        };
        return new Wanted(side, positive(given, "pieces").map(OrderAmount::pieces).or(() -> positive(given, "amount").map(OrderAmount::money)).orElse(null));
    }

    private static Optional<BigDecimal> positive(ToolArguments given, String name) {
        Optional<BigDecimal> number = given.number(name);
        if (number.filter(value -> value.signum() <= 0).isPresent()) throw new IllegalArgumentException(name + " muss größer als null sein.");
        return number;
    }

    private static TimeAndSalesWindow window(String period) {
        String words = period.toLowerCase(Locale.GERMAN);
        if (words.isEmpty() || words.contains("heute") || words.contains("today") || words.contains("tag")) return TimeAndSalesWindow.TODAY;
        if (words.contains("gestern") || words.contains("yesterday")) return TimeAndSalesWindow.SINCE_YESTERDAY;
        if (words.contains("stunde") || words.contains("hour") || words.contains("60")) return TimeAndSalesWindow.SIXTY_MINUTES;
        if (words.contains("minut")) return TimeAndSalesWindow.TEN_MINUTES;
        throw new IllegalArgumentException("Bei period geht today, 1 hour, 10 minutes oder since yesterday, nicht „" + period + "“.");
    }

    /**
     * The answer about the security somebody names, below its name and, for a product, what it is.
     *
     * @param index what is said about an index, which nobody trades
     */
    private String about(ToolArguments given, String index, Function<Asked, String> answer) {
        NamedSecurities securities = desk.securities().get();
        NamedSecurities.Found found = securities.find(given.text("security"));
        if (!found.known()) return "„" + given.text("security") + "“: " + found.problem();
        Instrument instrument = found.instrument();
        List<String> lines = new ArrayList<>();
        lines.add(securities.title(instrument) + (found.others().isEmpty() ? "" : " · auch möglich: " + String.join("; ", found.others())));
        if (instrument.isIndex()) {
            lines.add(index);
            return String.join("\n", lines);
        }
        ProductLinks links = desk.links().get();
        ProductLink link = links.find(instrument);
        Asked asked = new Asked(instrument, link.product() ? links.await(instrument, Duration.ofSeconds(8)) : link);
        if (asked.product()) lines.add(ProductText.describe(asked.link()));
        try {
            lines.add(answer.apply(asked));
        } catch (RuntimeException unavailable) {
            lines.add(NamedSecurities.reason(unavailable));
        }
        return String.join("\n", lines);
    }

    /** "Kauf für etwa 2.000 € (so viel setzt der Nutzer üblicherweise ein)", with the pieces where nothing behind it names them. */
    private static String told(Wanted wanted, UsualOrder order, BigDecimal pieces) {
        return (wanted.buy() ? "Kauf" : "Verkauf") + (pieces == null ? "" : " von " + VenueText.pieces(pieces))
                + (order.amount().unit() == OrderAmount.Unit.MONEY ? " für etwa " + QuoteText.pieces(order.amount().value().setScale(0, RoundingMode.HALF_UP)) + " €" : "")
                + (order.why().isEmpty() ? "" : " (" + order.why() + ")");
    }

    private UsualOrder order(Asked asked, Wanted wanted) {
        return wanted.amount() != null ? new UsualOrder(wanted.amount(), "") : desk.usual().apply(asked.instrument(), wanted.side());
    }

    /** The pieces of the order at a price of a venue; a sum of money is one in euros. */
    private BigDecimal pieces(UsualOrder order, Optional<BigDecimal> price, String currency) {
        return order.amount().at(price.map(value -> desk.rates().get().convert(new Money(value, currency), VenueOffers.ACCOUNT).map(Money::amount).orElse(value)).orElse(null), null);
    }

    // ── All venues ──────────────────────────────────────────────

    private String compare(Asked asked, Wanted wanted) {
        ExchangeBoard board = board(asked.instrument());
        if (board.rows().isEmpty()) return NOWHERE;
        List<Listing> listings = board.rows().stream().map(VenueQuote::listing).toList();
        UsualOrder order = order(asked, wanted);
        CurrencyRates rates = desk.rates().get();
        VenueOffers.Answer answer = new VenueOffers(desk.costs().get(), rates).compare(board, asked.link(), wanted.side(), order.amount(), null);
        ListingId own = desk.preference().choose(asked.instrument(), listings).map(Listing::id).orElse(null);
        List<String> lines = new ArrayList<>();
        lines.add(told(wanted, order, answer.order().quantity()) + ". Stand " + QuoteText.moment(answer.at(), answer.at(), zone) + ".");
        lines.add(VenueAnswer.of(answer, own, asked.link(), HomeExchange.of(asked.link(), listings, answer.at()), desk.spreads(), zone).told());
        lines.add("Alle Handelsplätze, der beste zuerst:");
        for (VenueOffer offer : answer.rows()) lines.add("- " + VenueText.told(offer, wanted.buy(), answer.at(), zone));
        if (answer.feesMissing()) {
            lines.add("Ohne Gebühr gerechnet: Der Nutzer hat die Gebühren seiner Bank noch nicht bestätigt. Das geht im Fenster Börsenplätze mit „Gebühren bestätigen“.");
        }
        List<String> converted = answer.rates(rates);
        if (!converted.isEmpty()) lines.add("Wechselkurs: " + String.join("; ", converted));
        return String.join("\n", lines);
    }

    /** The prices of all venues, once each has answered or the patience is over. */
    private ExchangeBoard board(Instrument instrument) {
        AtomicReference<ExchangeComparison.Session> session = new AtomicReference<>();
        ExchangeComparison comparison = new ExchangeComparison(desk.market()::listings, desk.market()::subscribeMarketData, clock, ExchangeComparison.DEFAULT_STALE_AFTER);
        ExchangeBoard last = this.<ExchangeBoard>wait((board, failure) -> {
            session.set(comparison.open(instrument, board));
            return session.get();
        }, ExchangeBoard::complete).orElseThrow();
        return new ExchangeBoard(instrument, last.rows(), clock.instant());
    }

    // ── One venue ───────────────────────────────────────────────

    /** The venue somebody names, by its name, a part of it or its short code. */
    private static Listing named(String words, Asked asked, List<Listing> listings) {
        String wanted = words.toLowerCase(Locale.GERMAN).strip();
        return listings.stream().filter(venue -> venue.venue().equalsIgnoreCase(wanted) || venue.exchangeId().equalsIgnoreCase(wanted)).findFirst()
                .or(() -> listings.stream().filter(venue -> venue.venue().toLowerCase(Locale.GERMAN).contains(wanted) || wanted.contains(venue.venue().toLowerCase(Locale.GERMAN)))
                        .findFirst())
                .or(() -> DIRECT.stream().anyMatch(wanted::contains) ? listings.stream().filter(asked::direct).findFirst() : Optional.empty())
                .orElseThrow(() -> new IllegalArgumentException("„" + words + "“ ist kein Handelsplatz dieses Werts. Es gibt: "
                        + String.join(", ", listings.stream().map(Listing::venue).distinct().toList()) + "."));
    }

    /**
     * Where to look when nobody names a venue, the first one that has something counts: for a share where most of it is traded, then
     * where the user trades it. The price of a warrant is made by its issuer, but only an exchange reports its trades.
     */
    private List<Listing> venues(Asked asked, String words, List<Listing> listings, boolean trades) {
        if (!words.isEmpty()) return List.of(named(words, asked, listings));
        Optional<Listing> own = desk.preference().choose(asked.instrument(), listings);
        if (asked.product()) {
            Predicate<Listing> maker = trades ? Predicate.not(asked::direct) : asked::direct;
            return distinct(own.filter(maker).or(() -> listings.stream().filter(maker).findFirst()), own, listings);
        }
        Instant now = clock.instant();
        Optional<Listing> home = HomeExchange.of(asked.link(), listings, now).flatMap(exchange -> listings.stream().filter(exchange::is).findFirst())
                .or(() -> HomeMarket.GERMANY.choose(listings));
        // Nobody waits in the book of an exchange that is closed.
        boolean asleep = !trades && home.filter(venue -> VenueSession.at(asked.instrument(), venue, now).closed()).isPresent();
        return asleep ? distinct(own, home, listings) : distinct(home, own, listings);
    }

    private static List<Listing> distinct(Optional<Listing> first, Optional<Listing> second, List<Listing> all) {
        return Stream.of(first, second, all.stream().findFirst()).flatMap(Optional::stream).distinct().limit(2).toList();
    }

    private static String currency(Listing venue) {
        return venue.currency() == null || venue.currency().isBlank() ? VenueOffers.ACCOUNT : venue.currency();
    }

    /** "Geld 101,60 €, Brief 101,62 €, Spanne 2 Cent (0,02 %)." */
    private static String best(Optional<BigDecimal> bid, Optional<BigDecimal> ask, String currency) {
        return bid.map(price -> "Geld " + VenueText.each(price, currency)).orElse("Kein Geldkurs") + ", " + ask.map(price -> "Brief " + VenueText.each(price, currency)).orElse("kein Briefkurs")
                + (bid.isEmpty() || ask.isEmpty() ? "" : VenueText.spread(bid.get(), ask.get(), currency).map(spread -> ", Spanne " + spread).orElse("")) + ".";
    }

    /** The way to where a product is really traded; empty for a share, and for a product on an index, which nobody trades. */
    private Optional<String> behind(Asked asked, String tool) {
        return asked.link().underlying().filter(share -> asked.product() && !share.isIndex())
                .map(share -> "Gehandelt wird die Aktie dahinter: " + tool + " mit security=" + (share.wkn().isBlank() ? share.isin() : share.wkn()) + " (" + share.name() + ").");
    }

    // ── The order book ──────────────────────────────────────────

    private String book(Asked asked, Wanted wanted, String words) {
        List<Listing> listings = desk.market().listings(asked.instrument());
        if (listings.isEmpty()) return NOWHERE;
        List<Listing> venues = venues(asked, words, listings, false);
        for (Listing venue : venues) {
            Optional<MarketDepth> depth = depth(venue);
            DepthPicture picture = depth.map(DepthPicture::of).orElse(null);
            // One price on each side of a product is its issuer's, copied by the exchange.
            if (picture == null || picture.isEmpty() || asked.product() && picture.bids().size() < 2 && picture.asks().size() < 2) continue;
            return book(asked, wanted, picture, depth.get().quality());
        }
        return quoted(asked, wanted, venues.getFirst());
    }

    private Optional<MarketDepth> depth(Listing venue) {
        try {
            return wait((depth, failure) -> desk.market().subscribeMarketDepth(venue, MarketDepthFeed.DEFAULT_LEVELS, depth, failure),
                    depth -> depth.status() == DepthStatus.NOT_PROVIDED || !depth.bids().isEmpty() || !depth.asks().isEmpty());
        } catch (RuntimeException unavailable) {
            // The venue still has a price, and that one says why when nothing comes at all.
            return Optional.empty();
        }
    }

    private String book(Asked asked, Wanted wanted, DepthPicture picture, String quality) {
        Listing venue = picture.listing();
        Instant now = clock.instant();
        String currency = currency(venue);
        Optional<BigDecimal> bid = picture.best(BookSide.BID).flatMap(DepthPicture.Step::price), ask = picture.best(BookSide.ASK).flatMap(DepthPicture.Step::price);
        List<String> lines = new ArrayList<>();
        lines.add("Orderbuch bei " + venue.venue() + picture.at().map(time -> ", Stand " + QuoteText.moment(time, now, zone)).orElse("")
                + (VenueQuote.delayed(quality) ? ", verzögert" : "") + "." + VenueNow.closed(asked.instrument(), venue, now, zone).map(closed -> " " + closed).orElse(""));
        lines.add(best(bid, ask, currency));
        picture.demand().ifPresent(share -> lines.add(DepthText.demand(share) + ": Käufer wollen " + VenueText.pieces(picture.bids().getLast().sum()) + ", Verkäufer bieten "
                + VenueText.pieces(picture.asks().getLast().sum()) + " an."));
        UsualOrder order = order(asked, wanted);
        BigDecimal pieces = pieces(order, wanted.buy() ? ask.or(() -> bid) : bid.or(() -> ask), currency);
        lines.add(told(wanted, order, null) + ": " + DepthText.order(DepthFill.of(picture, wanted.side(), pieces), currency));
        List<DepthPicture.Step> large = Stream.concat(picture.bids().stream(), picture.asks().stream()).filter(DepthPicture.Step::large).toList();
        if (!large.isEmpty()) lines.add("Auffällig groß: " + String.join("; ", large.stream().map(step -> DepthText.standsOut(step, picture, currency)).toList()) + ".");
        side("Verkäufer", picture.asks(), currency, lines);
        side("Käufer", picture.bids(), currency, lines);
        return String.join("\n", lines);
    }

    private static void side(String who, List<DepthPicture.Step> steps, String currency, List<String> lines) {
        lines.add(steps.isEmpty() ? who + ": gerade niemand." : who + ", der beste Preis zuerst:");
        for (DepthPicture.Step step : steps) lines.add("- " + DepthText.step(step, currency));
    }

    /** Without a book the price of whoever trades there. */
    private String quoted(Asked asked, Wanted wanted, Listing venue) {
        VenueQuote quote = VenueQuote.of(venue, desk.market().marketData(venue), clock.instant());
        Instant now = clock.instant();
        String currency = currency(venue);
        VenueNow said = VenueNow.of(quote, asked.link(), desk.spreads(), now, zone);
        Optional<Quote> met = wanted.buy() ? quote.ask() : quote.bid();
        List<String> lines = new ArrayList<>();
        lines.add("Kurs bei " + venue.venue() + ". " + DepthText.bookless(said.direct(), asked.product(), venue.venue()));
        lines.add(best(quote.bid().map(Quote::price), quote.ask().map(Quote::price), currency) + quote.quoteTime().map(time -> " Kurs von " + QuoteText.moment(time, now, zone) + ".").orElse(""));
        String standing = (said.words() + " " + said.hint()).strip();
        if (!standing.isEmpty()) lines.add(standing);
        UsualOrder order = order(asked, wanted);
        BigDecimal pieces = pieces(order, met.or(quote::bid).or(quote::ask).map(Quote::price), currency);
        lines.add(told(wanted, order, null) + ": " + DepthText.quoted(wanted.side(), pieces, met, currency));
        quote.spread().filter(gap -> gap.signum() > 0).ifPresent(gap -> lines.add(DepthText.lost(pieces, gap, currency)));
        behind(asked, "venue_book").ifPresent(lines::add);
        return String.join("\n", lines);
    }

    // ── Single trades ───────────────────────────────────────────

    private String trades(Asked asked, TimeAndSalesWindow window, String words) {
        TimeAndSales source = desk.trades().get();
        if (source == null) return "Diese Datenquelle liefert keine einzelnen Umsätze.";
        List<Listing> listings = desk.market().listings(asked.instrument());
        if (listings.isEmpty()) return NOWHERE;
        List<Listing> venues = venues(asked, words, listings, true);
        List<String> lines = new ArrayList<>();
        for (Listing venue : venues) if (lines.isEmpty()) lines.addAll(trades(source, asked, window, venue));
        if (lines.isEmpty()) lines.add(nothing(asked, window, venues.getFirst()));
        behind(asked, "venue_trades").ifPresent(lines::add);
        return String.join("\n", lines);
    }

    /** What was traded at a venue; empty when nothing was, or nothing came in time. */
    private List<String> trades(TimeAndSales source, Asked asked, TimeAndSalesWindow window, Listing venue) {
        Optional<MarketDataSnapshot> quote = quote(venue);
        Instant last = quote.flatMap(MarketDataSnapshot::last).map(Quote::time).orElse(null);
        CompletableFuture<VenueHistory> usual = CompletableFuture.supplyAsync(() -> desk.histories().load(asked.instrument(), venue), worker);
        Optional<TickHistorySnapshot> sent = wait((trades, failure) -> source.follow(asked.instrument(), venue, window, last, worker, trades, failure), trades -> true);
        if (sent.isEmpty()) return List.of();
        TimeAndSalesView view = TimeAndSalesProjection.project(sent.get(), new QuoteTrail(), window, source.start(asked.instrument(), venue, window));
        if (view.rows().isEmpty()) return List.of();
        Instant now = clock.instant();
        String currency = currency(venue);
        List<String> lines = new ArrayList<>();
        lines.add("Umsätze bei " + venue.venue() + "." + VenueNow.closed(asked.instrument(), venue, now, zone).map(closed -> " " + closed).orElse("")
                + (quote.filter(value -> VenueQuote.delayed(value.quality())).isPresent() ? " Sie kommen hier verzögert an." : ""));
        boolean open = !VenueSession.at(asked.instrument(), venue, now).closed();
        Optional<TradeFlow> lately = TradeFlow.of(view, window, now, open, zone, null), whole = TradeFlow.of(view, window, now, false, zone, null);
        lately.ifPresent(flow -> lines.add(TradeText.told(flow, window, currency, now, zone)));
        whole.filter(flow -> !lately.map(TradeFlow::span).equals(Optional.of(flow.span()))).ifPresent(flow -> lines.add(TradeText.told(flow, window, currency, now, zone)));
        quote.flatMap(value -> pace(asked, value, usual, !window.minutes() && !view.cutOff(), now)).ifPresent(lines::add);
        if (view.cutOff()) {
            lines.add("Umsätze vor " + QuoteText.moment(view.rows().getLast().time(), now, zone) + " fehlen hier; mehr liefert der Broker nicht auf einmal.");
        }
        List<TimeAndSalesView.Row> large = view.rows(TradeFilter.LARGE);
        if (view.largeFrom().isPresent()) {
            lines.add(TradeText.large(view).orElseThrow() + " " + TradeText.largeOnes(large, currency) + (large.size() > LARGE ? " Die neuesten " + LARGE + ":" : ""));
            large.stream().limit(LARGE).forEach(row -> lines.add("- " + TradeText.told(row, currency, now, zone)));
        }
        lines.add("Die letzten Umsätze:");
        view.rows().stream().limit(LATEST).forEach(row -> lines.add("- " + TradeText.told(row, currency, now, zone)));
        lines.add("Ob Kauf oder Verkauf, ist aus dem Kurs geschätzt; gemeldet wird es nicht.");
        return lines;
    }

    private Optional<MarketDataSnapshot> quote(Listing venue) {
        try {
            return Optional.of(desk.market().marketData(venue));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    /**
     * How the day goes compared with others: "Heute insgesamt 99.751 Stück, doppelt so viel wie üblich."; empty while there is nothing to compare with.
     *
     * @param told whether the line before has just named all pieces of the day
     */
    private Optional<String> pace(Asked asked, MarketDataSnapshot quote, CompletableFuture<VenueHistory> usual, boolean told, Instant now) {
        VenueHistory history = usual.completeOnTimeout(VenueHistory.NONE, patience.toMillis(), TimeUnit.MILLISECONDS).exceptionally(unknown -> VenueHistory.NONE).join();
        QuoteFacts facts = QuoteFacts.of(asked.instrument(), quote, asked.product(), history, now, zone);
        if (facts.pace().isEmpty() || facts.pieces().isEmpty()) return Optional.empty();
        return Optional.of(told ? "Das ist " + facts.pace() + "." : facts.day().map(QuoteFacts.Span::name).orElse("Heute") + " insgesamt " + TradeText.pieces(facts.pieces().get()) + ", " + facts.pace() + ".");
    }

    /** Why there are no trades to tell, and when somebody traded there for the last time. */
    private String nothing(Asked asked, TimeAndSalesWindow window, Listing venue) {
        Instant now = clock.instant();
        Optional<Quote> last = quote(venue).flatMap(MarketDataSnapshot::last).filter(trade -> trade.time() != null && trade.price().signum() > 0);
        String why = asked.direct(venue) ? TradeText.unpublished(asked.product(), venue.venue()) : TradeText.nothing(window, last.map(Quote::time).orElse(null), now);
        return venue.venue() + ": " + why + last.map(trade -> " " + TradeText.lastTrade(trade.price(), currency(venue), trade.time(), now, zone) + ".").orElse("");
    }

    // ── Waiting ─────────────────────────────────────────────────

    /**
     * Listens to a source until it has sent something that will do, or until the patience is over; then the last it has sent counts.
     *
     * @throws RuntimeException when the source fails before it has sent anything
     */
    private <T> Optional<T> wait(BiFunction<Consumer<T>, Consumer<Throwable>, Subscription> source, Predicate<T> enough) {
        AtomicReference<T> latest = new AtomicReference<>();
        CompletableFuture<Void> done = new CompletableFuture<>();
        try (Subscription running = source.apply(value -> {
            latest.set(value);
            if (enough.test(value)) done.complete(null);
        }, done::completeExceptionally)) {
            done.get(patience.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException late) {
            // What has come until now is told.
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException failed) {
            if (latest.get() == null) throw new IllegalStateException(NamedSecurities.reason(failed.getCause()), failed.getCause());
        }
        return Optional.ofNullable(latest.get());
    }
}
