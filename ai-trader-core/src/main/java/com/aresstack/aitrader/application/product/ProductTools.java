package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.product.ProductSuccessors.Answer;
import com.aresstack.aitrader.application.product.ProductSuccessors.Successor;
import com.aresstack.aitrader.application.product.ProductWatch.Depot;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductFigures;
import com.aresstack.aitrader.domain.product.ProductFigures.Figure;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductSituation.Level;
import com.aresstack.aitrader.domain.product.ProductSwitch;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.product.ReportOutcome;
import com.aresstack.aitrader.domain.product.SwitchText;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Warrants, knock-outs and certificates for the advisors: how one stands, what becomes of it when its underlying moves,
 * and keeping, selling and changing it side by side. Every figure is the one the windows show; no tool here reaches an
 * order.
 */
public final class ProductTools {
    /** Reading the page of a product nobody has looked at yet takes some seconds. */
    private static final Duration LOOKUP = Duration.ofSeconds(15);
    /** A model waits this long for prices or a search; what came by then counts. */
    private static final Duration PATIENCE = Duration.ofSeconds(25);
    private static final int MOST = 8;
    /** Every one of them needs a search of its own. */
    private static final int MOST_SEARCHES = 3;
    /** The smallest price anybody writes down. */
    private static final BigDecimal LOWEST = new BigDecimal("0.0001");
    private static final String MODEL = "Gerechnet mit dem Modell, das zum Kurs jetzt passt, bei gleicher Schwankung und ohne Gebühren";

    /** Shows the user on a card how a product stands. */
    @FunctionalInterface
    public interface Card {
        /** @param successors whether it is about what could take its place */
        void show(Instrument product, boolean successors);
    }

    /**
     * One product somebody asks about.
     *
     * @param depot   names where it lies; empty for the depot of the bank
     * @param holding null when the user does not hold it
     */
    private record Asked(ProductLink link, String depot, Holding holding) {
        String key() {
            return InstrumentRef.of(link.instrument()).key();
        }
    }

    /** What the words of a call mean. @param problem why there is nothing; empty when there is */
    private record Meant(List<Asked> products, String problem) {
    }

    /** What the call asks to happen to the underlying: exactly one of the three, or none for the usual moves. */
    private record Move(BigDecimal percent, BigDecimal price, BigDecimal productPrice) {
        boolean none() {
            return percent == null && price == null && productPrice == null;
        }

        /** The price of the underlying it leads to; next to nothing is still a price. */
        BigDecimal underlying(BigDecimal now) {
            return percent == null ? price : AlertText.rounded(now.multiply(BigDecimal.ONE.add(percent.movePointLeft(2)))).max(LOWEST);
        }
    }

    private final Supplier<NamedSecurities> securities;
    private final ProductLinks links;
    private final ProductSituations situations;
    private final ProductSuccessors successors;
    private final Supplier<List<Depot>> depots;
    private final Supplier<UpcomingEvents> events;
    private final Card card;
    private final TradingEnvironment environment;

    /**
     * @param securities finds what a name means; asked every time like the events, for both may come later than this
     * @param depots     where the user's products lie, the one the user works with first
     * @param events     dates of the companies
     */
    public ProductTools(Supplier<NamedSecurities> securities, ProductLinks links, ProductSituations situations, ProductSuccessors successors, Supplier<List<Depot>> depots,
                        Supplier<UpcomingEvents> events, Card card, TradingEnvironment environment) {
        this.securities = Objects.requireNonNull(securities, "securities");
        this.links = Objects.requireNonNull(links, "links");
        this.situations = Objects.requireNonNull(situations, "situations");
        this.successors = Objects.requireNonNull(successors, "successors");
        this.depots = Objects.requireNonNull(depots, "depots");
        this.events = Objects.requireNonNull(events, "events");
        this.card = Objects.requireNonNull(card, "card");
        this.environment = Objects.requireNonNull(environment, "environment");
    }

    public void register(DeskToolbox toolbox) {
        toolbox.topic(ToolTopic.of("product", "a warrant, knock-out or certificate: what is behind it, how much time and movement it still needs, what becomes "
                        + "of it when the share moves, whether to keep, sell or change it",
                "Bei einem Optionsschein, Knock-out oder Zertifikat zählt die Aktie dahinter. product_read sagt, worauf es sich bezieht, wie viel "
                        + "Zeit und Bewegung es noch braucht und was ein Tag kostet. Was daraus wird, wenn die Aktie steigt oder fällt, rechnet "
                        + "product_what_if, auch für alle Scheine des Nutzers auf einmal; rechne das nie selbst. Vor Quartalszahlen sagt "
                        + "product_read, wie weit die Aktie danach steigen muss, damit der Schein nicht verliert. Auf „Halten, verkaufen oder "
                        + "wechseln?“ stellt product_switch die drei Wege nebeneinander, und ob die Aktie selbst noch etwas verspricht, sagt "
                        + "ideas_explain. Sag dann, was du tun würdest, warum, und was dagegen spricht. Mit show legst du dem Nutzer die Karte "
                        + "dazu auf den Bildschirm. Sprich von Schein und Aktie, nicht von Delta oder Theta.",
                "optionsschein", "knock out", "knockout", "turbo", "zertifikat", "=schein", "=scheine", "=scheinen", "=scheins", "=call", "=calls", "=put",
                "=puts", "derivat", "optionen auf", "basiswert", "basispreis", "zeitwert", "restlaufzeit", "läuft aus", "abläuft", "verfall", "verfällt", "hebel", "gewinnschwelle",
                "nachfolger", "wechseln", "umsteigen", "emittent"));
        DeskTool.Parameter show = new DeskTool.Parameter("show", "true also shows the user the card with it, when one product is meant.", DeskTool.Kind.FLAG, false);
        toolbox.register(new DeskTool("product_read",
                "How a warrant, knock-out or certificate stands: the share or index behind it, its terms, the user's pieces with gain or loss, how far the "
                        + "share still has to move and until when, what a day without movement costs, strike, knock-out, break-even and leverage, and what a sale "
                        + "brings after moves of 5 and 10 percent and after the company's next figures. Without a security all products the user holds, each "
                        + "in a line or two.",
                List.of(parameter("security", "Name, WKN or ISIN of the product, or of the share for the user's products on it. Left out: all the user holds.",
                        DeskTool.Kind.TEXT), show),
                arguments -> DeskToolResult.text(read(ToolArguments.of(arguments)))));
        toolbox.register(new DeskTool("product_what_if",
                "What a warrant, knock-out or certificate is worth when its share or index moves, today and later, for one piece and for the user's pieces, "
                        + "against now and against the purchase. Give one of change_percent, price and product_price; with none the usual moves are told. "
                        + "product_price asks the other way round: where the share has to stand for the product to cost that. Never work this out yourself.",
                List.of(parameter("security", "Name, WKN or ISIN of the product, or of the share for the user's products on it. Left out: all the user holds, "
                                + "each with a move of its own share.", DeskTool.Kind.TEXT),
                        parameter("change_percent", "How far the share moves, in percent; -5 when it falls by 5 percent.", DeskTool.Kind.NUMBER),
                        parameter("price", "Instead: the price the share then has, in the currency of the strike.", DeskTool.Kind.NUMBER),
                        parameter("product_price", "Instead: the price of one piece of the product that is to be reached.", DeskTool.Kind.NUMBER),
                        parameter("day", "The day it is about; left out, today, in two weeks and the last day. " + ToolArguments.DAY, DeskTool.Kind.TEXT)),
                arguments -> DeskToolResult.text(whatIf(ToolArguments.of(arguments)))));
        toolbox.register(new DeskTool("product_switch",
                "Keep, sell or change a warrant, knock-out or certificate, side by side: what has to happen until its last day, what a sale brings now, and up "
                        + "to three successors on the same share with a later end or a barrier further away, each with what the change costs and at which price of "
                        + "the share keeping would have been better. Without a security the user's products whose time runs out. It orders nothing.",
                List.of(parameter("security", "Name, WKN or ISIN of the product, or of the share for the user's products on it.", DeskTool.Kind.TEXT), show),
                arguments -> DeskToolResult.text(change(ToolArguments.of(arguments)))));
    }

    private static DeskTool.Parameter parameter(String name, String description, DeskTool.Kind kind) {
        return new DeskTool.Parameter(name, description, kind, false);
    }

    // ── How it stands ───────────────────────────────────────────

    String read(ToolArguments given) {
        Meant meant = meant(given.text("security"));
        if (meant.products().isEmpty()) return meant.problem();
        List<List<Asked>> each = each(meant.products());
        if (each.size() == 1) {
            List<Asked> one = each.getFirst();
            return full(one, answers(one, this::situation)) + shown(given, one.getFirst(), false);
        }
        List<Asked> told = meant.products().stream().limit(MOST).toList();
        List<Optional<ProductSituation>> found = answers(told, this::situation);
        List<String> lines = new ArrayList<>(List.of(meant.products().size() + " Scheine und Zertifikate des Nutzers:"));
        for (int i = 0; i < told.size(); i++) lines.add("- " + line(told.get(i), found.get(i)));
        more(meant, lines);
        lines.add("Alles zu einem, auch die Karte dazu, gibt product_read mit security.");
        return String.join("\n", lines);
    }

    private String full(List<Asked> places, List<Optional<ProductSituation>> found) {
        Asked one = places.getFirst();
        List<String> lines = new ArrayList<>(List.of(title(one.link().instrument())));
        Optional<ProductSituation> first = found.getFirst();
        if (first.isEmpty()) {
            lines.add(late());
            return String.join("\n", lines);
        }
        ProductSituation situation = first.get();
        ProductLink link = situation.link();
        lines.add(ProductText.describe(link));
        if (!link.known()) {
            lines.add(unknown(link));
            return String.join("\n", lines);
        }
        lines.add("Dahinter: " + title(link.subject()) + situation.underlying().map(price -> ", " + ProductFigures.underlying(price, situation)).orElse(""));
        for (int i = 0; i < places.size(); i++) if (found.get(i).isPresent()) lines.add(capital(held(places.get(i), found.get(i).get())));
        String sentence = ProductText.sentence(situation);
        if (!sentence.isEmpty()) lines.add(sentence);
        report(situation).ifPresent(lines::add);
        String figures = figures(situation);
        if (!figures.isEmpty()) lines.add(figures);
        if (!situation.gap().isEmpty()) lines.add("Mehr lässt sich gerade nicht sagen: " + situation.gap());
        lines.addAll(usualMoves(situation));
        if (!basis(situation).isEmpty()) lines.add(basis(situation));
        if (ProductSuccessors.due(situation)) lines.add("Seine Zeit läuft ab. Halten, Verkaufen und Wechseln stellt product_switch nebeneinander.");
        return String.join("\n", lines);
    }

    /** One of several: what it is, what it is worth and what it still needs. */
    private String line(Asked one, Optional<ProductSituation> found) {
        String name = title(one.link().instrument());
        if (found.isEmpty()) return name + ": " + late();
        ProductSituation situation = found.get();
        ProductLink link = situation.link();
        if (!link.known()) return name + ": " + unknown(link);
        return name + ", " + ProductText.describe(link) + "; " + held(one, situation) + ". " + (ProductText.sentence(situation) + " " + situation.gap()).strip();
    }

    /** "im Depot 400 Stück, gekauft zu 1,30 €, jetzt 392,00 € wert, −128,00 € (−24,6 %)". */
    private static String held(Asked one, ProductSituation situation) {
        if (one.holding() == null) {
            BigDecimal bid = situation.prices().bid(), ask = situation.prices().ask();
            return "nicht im Depot" + (ask == null ? "" : ", ein Stück kostet " + ProductFigures.quoted(ask, situation))
                    + (bid == null ? "" : (ask == null ? ", ein Stück bringt " : " und bringt ") + ProductFigures.quoted(bid, situation));
        }
        List<String> parts = new ArrayList<>(List.of(place(one) + " " + AlertText.number(one.holding().quantity()) + " Stück"));
        one.holding().cost().ifPresent(cost -> parts.add("gekauft zu " + ProductFigures.quoted(cost, situation)));
        situation.value().ifPresentOrElse(value -> parts.add("jetzt " + ProductFigures.money(value) + " wert"),
                () -> Optional.ofNullable(situation.prices().ask()).ifPresent(ask -> parts.add("gerade ohne Geldkurs, also ohne Käufer")));
        profit(situation).ifPresent(parts::add);
        return String.join(", ", parts);
    }

    private static String place(Asked one) {
        return one.depot().isEmpty() ? "im Depot" : "im Depot „" + one.depot() + "“ (Spielgeld)";
    }

    private static Optional<String> profit(ProductSituation situation) {
        return situation.profit().map(gain -> ProductFigures.signed(gain)
                + situation.profitShare().map(share -> " (" + AlertText.signedPercent(share.doubleValue() * 100) + ")").orElse(""));
    }

    private static String figures(ProductSituation situation) {
        List<String> parts = new ArrayList<>();
        // What the user has and the price of the share stand above already.
        List<String> told = List.of("Wert", "Gewinn", "Verlust", "Preis", ProductText.underlying(situation.link().subject()).substring(4));
        for (Figure figure : ProductFigures.of(situation)) {
            if (!figure.missing() && !told.contains(figure.name())) parts.add(figure.name() + " " + figure.text());
        }
        situation.daysLeft().ifPresent(days -> parts.add(days == 1 ? "noch ein Tag" : "noch " + days + " Tage"));
        return String.join(" · ", parts);
    }

    /** The company's next report as long as the product lives: it can move the share more than all the time before. */
    private Optional<String> report(ProductSituation situation) {
        LocalDate last = situation.lastDay().orElse(LocalDate.MAX);
        return events.get().nextReport(situation.link().subject()).filter(report -> !report.day().isBefore(situation.today()) && !report.day().isAfter(last))
                .map(report -> (situation.lastDay().isPresent() ? "Vor dem letzten Tag: " : "Als Nächstes: ") + report.sentence()
                        + report.outcome(situation).map(ProductTools::outcome).orElse(""));
    }

    private static String outcome(ReportOutcome outcome) {
        return (" " + (outcome.held() ? "Ein Verkauf" : "Ein Stück") + " bringt " + outcome.amounts() + ". " + outcome.sentence() + " " + outcome.reason())
                .replaceAll(" +", " ").stripTrailing();
    }

    private static String unknown(ProductLink link) {
        String product = ProductText.product(link);
        return switch (link.state()) {
            case AMBIGUOUS -> "Worauf sich " + product + " bezieht, steht nicht fest. In Frage kommen " + String.join(", ", link.candidates().stream().map(Instrument::name).toList())
                    + "; der Nutzer wählt es in einem Fenster, das " + ProductText.productAsObject(link) + " zeigt.";
            case SEARCHING -> "Worauf sich " + product + " bezieht, wird noch gesucht. Frag gleich noch einmal.";
            default -> "Worauf sich " + product + " bezieht, ist nicht bekannt.";
        };
    }

    // ── What if ─────────────────────────────────────────────────

    String whatIf(ToolArguments given) {
        Meant meant = meant(given.text("security"));
        if (meant.products().isEmpty()) return meant.problem();
        LocalDate today = LocalDate.now(environment.clock());
        LocalDate day = given.dayFrom("day", today, today).orElse(null);
        if (day != null && day.isBefore(today)) throw new IllegalArgumentException("Der Tag liegt in der Vergangenheit.");
        Move move = new Move(given.number("change_percent").orElse(null), positive(given, "price"), positive(given, "product_price"));
        if (move.percent() != null && move.percent().doubleValue() <= -100) throw new IllegalArgumentException("Um 100 % oder mehr kann eine Aktie nicht fallen.");
        long meantShares = meant.products().stream().map(one -> one.link().subject().id()).distinct().count();
        if (move.price() != null && meantShares > 1) {
            throw new IllegalArgumentException("Ein Kurs gilt nur für eine Aktie, und die Scheine des Nutzers beziehen sich auf " + meantShares
                    + ". Nenn bei security einen davon, oder rechne für alle mit change_percent.");
        }
        List<Asked> told = meant.products().stream().limit(MOST).toList();
        List<Optional<ProductSituation>> found = answers(told, this::situation);
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < told.size(); i++) texts.add(whatIf(told.get(i), found.get(i), move, day));
        List<String> after = new ArrayList<>();
        more(meant, after);
        found.stream().flatMap(Optional::stream).findFirst().ifPresent(any -> after.add(basis(any)));
        texts.add(String.join("\n", after));
        return String.join("\n\n", texts).strip();
    }

    private String whatIf(Asked one, Optional<ProductSituation> found, Move move, LocalDate day) {
        List<String> lines = new ArrayList<>(List.of(title(one.link().instrument())));
        if (found.isEmpty()) {
            lines.add(late());
            return String.join("\n", lines);
        }
        ProductSituation situation = found.get();
        ProductLink link = situation.link();
        if (!link.known()) {
            lines.add(unknown(link));
            return String.join("\n", lines);
        }
        lines.add(ProductText.describe(link) + "; " + held(one, situation));
        if (situation.outlook().isEmpty()) lines.add("Das lässt sich gerade nicht ausrechnen: " + situation.gap());
        else if (situation.knockedOut()) lines.add(ProductText.sentence(situation));
        else if (move.none()) lines.addAll(usualMoves(situation));
        else if (move.productPrice() != null) lines.addAll(reaching(move.productPrice(), situation, day));
        else lines.addAll(moved(move.underlying(situation.underlying().orElseThrow()), situation, day));
        return String.join("\n", lines);
    }

    /** What a sale brings when the underlying stands at a price. */
    private static List<String> moved(BigDecimal level, ProductSituation situation, LocalDate day) {
        BigDecimal now = situation.underlying().orElseThrow();
        String share = ProductText.underlying(situation.link().subject());
        List<String> lines = new ArrayList<>();
        lines.add("Kurs " + ProductText.possessive(share) + " " + AlertText.price(level, situation.underlyingCurrency()) + " statt "
                + ProductFigures.underlying(now, situation) + " (" + AlertText.signedPercent((level.doubleValue() / now.doubleValue() - 1) * 100)
                + "). Ein Verkauf bringt dann");
        for (LocalDate one : days(situation, day)) lines.add("- " + when(one, situation) + " " + outcome(level, one, situation));
        barrier(level, situation).ifPresent(lines::add);
        return lines;
    }

    private static String outcome(BigDecimal level, LocalDate day, ProductSituation situation) {
        BigDecimal piece = situation.priceAt(level, day).orElseThrow();
        Money value = situation.valueAt(level, day).orElseThrow();
        List<String> parts = new ArrayList<>(List.of(ProductFigures.quoted(piece, situation) + " je Stück"));
        situation.holding().ifPresent(holding -> {
            parts.add(ProductFigures.money(value) + " für " + AlertText.number(holding.quantity()) + " Stück");
            situation.price().filter(price -> price.signum() > 0).ifPresent(price ->
                    parts.add(AlertText.signedPercent((piece.doubleValue() / price.doubleValue() - 1) * 100) + " gegenüber jetzt"));
        });
        String against = ProductFigures.outcome(value, situation).explanation();
        if (!against.isEmpty()) parts.add(against);
        return String.join(", ", parts);
    }

    /** Where the underlying has to stand for one piece to bring a price. */
    private static List<String> reaching(BigDecimal price, ProductSituation situation, LocalDate day) {
        BigDecimal now = situation.underlying().orElseThrow();
        String share = ProductText.underlying(situation.link().subject());
        List<String> lines = new ArrayList<>(List.of(capital(ProductText.product(situation.link())) + " bringt " + ProductFigures.quoted(price, situation)
                + " je Stück, wenn " + share + " so steht"));
        for (LocalDate one : days(situation, day)) {
            lines.add("- " + when(one, situation) + " " + situation.underlyingAt(price, one).map(level -> "bei " + AlertText.price(level, situation.underlyingCurrency())
                            + " (" + AlertText.signedPercent((level.doubleValue() / now.doubleValue() - 1) * 100) + " von jetzt)")
                    .orElseGet(() -> situation.priceAt(now, one).filter(then -> then.compareTo(price) >= 0).isPresent() ? "bei jedem Kurs" : "bei keinem Kurs"));
        }
        return lines;
    }

    /** What the move does to a product with a barrier; empty when it does not get there. */
    private static Optional<String> barrier(BigDecimal level, ProductSituation situation) {
        ProductLink link = situation.link();
        return situation.barrier().map(Level::price).filter(barrier -> link.type().gainsWhenUnderlyingRises() ? level.compareTo(barrier) <= 0 : level.compareTo(barrier) >= 0)
                .map(barrier -> AlertText.price(barrier, situation.underlyingCurrency())).map(barrier -> link.type().hasBarrier()
                        ? "Auf dem Weg dorthin ist die Knock-out-Schwelle bei " + barrier + " erreicht: " + capital(ProductText.product(link)) + " endet dann sofort."
                        : "Auf dem Weg dorthin ist die Barriere bei " + barrier + " erreicht: Schutz oder Bonus gelten dann nicht mehr.");
    }

    /** What a sale brings after the usual moves, a line for each. */
    private static List<String> usualMoves(ProductSituation situation) {
        List<ProductSituation.Outlook> outlook = situation.outlook();
        if (outlook.isEmpty()) return List.of();
        List<LocalDate> days = situation.outlookDays();
        List<String> lines = new ArrayList<>(List.of("Ein Verkauf bringt, wenn " + ProductText.underlying(situation.link().subject()) + " sich so bewegt:"));
        for (ProductSituation.Outlook row : outlook) {
            List<String> values = new ArrayList<>();
            for (int i = 0; i < days.size(); i++) values.add(when(days.get(i), situation) + " " + ProductFigures.outcome(row.values().get(i), situation).text());
            lines.add("- " + (row.percent() == 0 ? "wie jetzt" : AlertText.signedPercent(row.percent()).replace(",0", "")) + ", " + ProductFigures.underlying(row.underlying(), situation)
                    + ": " + String.join(", ", values));
        }
        return lines;
    }

    /** The day somebody asks about, else those a card tells of; never one after the last. */
    private static List<LocalDate> days(ProductSituation situation, LocalDate day) {
        if (day == null) return situation.outlookDays();
        return List.of(situation.lastDay().filter(day::isAfter).orElse(day));
    }

    private static String when(LocalDate day, ProductSituation situation) {
        if (day.equals(situation.today())) return "heute";
        String said = BriefingText.day(day, situation.today());
        return situation.lastDay().filter(day::equals).isPresent() ? "am letzten Tag, dem " + said + "," : "am " + said;
    }

    private static BigDecimal positive(ToolArguments given, String name) {
        BigDecimal value = given.number(name).orElse(null);
        if (value != null && value.signum() <= 0) throw new IllegalArgumentException(name + " ist ein Kurs und größer als null.");
        return value;
    }

    // ── Keep, sell or change ────────────────────────────────────

    private record Ways(ProductSituation situation, Answer answer) {
    }

    String change(ToolArguments given) {
        String words = given.text("security");
        Meant meant = meant(words);
        if (meant.products().isEmpty()) return meant.problem();
        // Of the same product in several depots the one in the depot the user works with counts.
        List<Asked> told = each(meant.products()).stream().map(List::getFirst).toList();
        if (told.size() > 1) {
            List<Optional<ProductSituation>> found = answers(told, this::situation);
            List<Asked> due = new ArrayList<>();
            for (int i = 0; i < told.size(); i++) if (found.get(i).filter(ProductSuccessors::due).isPresent()) due.add(told.get(i));
            // The user's own choice of one share narrows it down as well as time does.
            if (due.isEmpty() && (words.isEmpty() || told.size() > MOST_SEARCHES)) return nothingDue(told, found);
            if (!due.isEmpty()) told = due;
        }
        List<Asked> compared = told.stream().limit(MOST_SEARCHES).toList();
        List<Optional<Ways>> ways = answers(compared, this::ways);
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < compared.size(); i++) texts.add(ways(compared.get(i), ways.get(i)));
        List<String> after = new ArrayList<>();
        if (told.size() > compared.size()) after.add("Auch bei diesen ist es Zeit: " + String.join("; ", told.stream().skip(MOST_SEARCHES).map(one -> title(one.link().instrument())).toList()) + ".");
        ways.stream().flatMap(Optional::stream).findFirst().ifPresent(any -> after.add(basis(any.situation())
                + (compared.getFirst().holding() == null ? "" : " Verkauf und Kauf füllt der Nutzer auf der Karte mit einem Klick aus, gesendet wird dabei nichts.")));
        texts.add(String.join("\n", after));
        return String.join("\n\n", texts).strip() + (compared.size() == 1 ? shown(given, compared.getFirst(), true) : "");
    }

    private Ways ways(Asked one) {
        ProductSituation situation = situation(one);
        return new Ways(situation, successors.await(situation, PATIENCE.minusSeconds(5)));
    }

    private String nothingDue(List<Asked> told, List<Optional<ProductSituation>> found) {
        List<String> lines = new ArrayList<>(List.of("Bei keinem der " + told.size() + " Scheine und Zertifikate drängt die Zeit:"));
        for (int i = 0; i < Math.min(MOST, told.size()); i++) lines.add("- " + line(told.get(i), found.get(i)));
        lines.add("Nenn einen bei security, wenn der Nutzer ihn trotzdem vergleichen will.");
        return String.join("\n", lines);
    }

    private String ways(Asked one, Optional<Ways> found) {
        List<String> lines = new ArrayList<>(List.of(title(one.link().instrument())));
        if (found.isEmpty()) {
            lines.add(late());
            return String.join("\n", lines);
        }
        ProductSituation situation = found.get().situation();
        ProductLink link = situation.link();
        lines.add(ProductText.describe(link));
        if (!link.known()) {
            lines.add(unknown(link));
            return String.join("\n", lines);
        }
        List<Successor> candidates = found.get().answer().successors();
        boolean held = one.holding() != null;
        lines.add((held ? "Halten: " : "Nicht im Depot. ") + (ProductText.sentence(situation) + " " + standingStill(situation).orElse("") + " " + report(situation).orElse("") + " " + situation.gap()).strip().replaceAll(" +", " "));
        if (held) lines.add("Verkaufen: " + sale(one, situation, candidates));
        String instead = held ? "Wechseln" : "Stattdessen";
        lines.add(candidates.isEmpty() ? instead + ": " + found.get().answer().message()
                : instead + ", " + (candidates.size() == 1 ? "ein Nachfolger" : candidates.size() + " Nachfolger, der beste zuerst")
                + (found.get().answer().finished() ? ":" : "; die Suche läuft noch, es kann bessere geben:"));
        for (int i = 0; i < candidates.size(); i++) lines.add((i + 1) + ". " + successor(candidates.get(i)));
        return String.join("\n", lines);
    }

    /** What is left on the last day when nothing happens, for a product that has one. */
    private static Optional<String> standingStill(ProductSituation situation) {
        LocalDate last = situation.outlookDays().getLast();
        if (situation.knockedOut() || !last.isAfter(situation.today()) || situation.lastDay().filter(last::equals).isEmpty()) return Optional.empty();
        String share = ProductText.underlying(situation.link().subject());
        return situation.underlying().flatMap(now -> situation.valueAt(now, last)).map(value -> "Bleibt " + share + ", wo " + (share.startsWith("die ") ? "sie" : "er")
                + " ist, bringt der Verkauf am " + BriefingText.day(last, situation.today()) + " " + ProductFigures.outcome(value, situation).text() + ".");
    }

    private static String sale(Asked one, ProductSituation situation, List<Successor> candidates) {
        String now = situation.value().map(value -> "bringt jetzt " + ProductFigures.money(value) + " für " + AlertText.number(one.holding().quantity()) + " Stück "
                + place(one)).orElse("geht gerade nicht, es gibt keinen " + (situation.prices().ask() == null ? "Kurs" : "Geldkurs, also keinen Käufer"));
        String fee = candidates.stream().map(Successor::change).flatMap(Optional::stream).findFirst().map(ProductSwitch::fees)
                .map(fees -> ", vor etwa " + ProductText.about(fees.sale()) + " Gebühr").orElse("");
        return now + profit(situation).map(gain -> ", " + gain + " gegenüber dem Kauf").orElse("") + fee + ".";
    }

    /** What it is, what it costs to change to it and when keeping would have been better. */
    private static String successor(Successor one) {
        ProductSituation situation = one.situation();
        List<String> parts = new ArrayList<>(List.of(ProductText.brief(situation.link())));
        if (situation.prices().ask() != null) parts.add("kostet " + ProductFigures.quoted(situation.prices().ask(), situation));
        for (Figure figure : ProductFigures.of(situation)) {
            if (!figure.missing() && List.of("Zeitwert je Tag", "Knock-out", "Gewinnschwelle", "Hebel").contains(figure.name())) parts.add(figure.name() + " " + figure.text());
        }
        String change = one.change().map(made -> " " + AlertText.number(made.next().holding().orElseThrow().quantity()) + " Stück für das Geld aus dem Verkauf. "
                + SwitchText.cost(made) + " " + SwitchText.keepOrChange(made)).orElse(one.gap().isEmpty() ? "" : " " + one.gap());
        String broken = String.join("; ", one.product().broken().stream().map(ProductRules.Check::text).toList());
        return String.join(", ", parts) + "." + change.stripTrailing() + (broken.isEmpty() ? "" : " Dagegen: " + broken + ".");
    }

    // ── What is meant ───────────────────────────────────────────

    private Meant meant(String words) {
        List<Asked> own = own();
        if (words.isEmpty()) return new Meant(own, own.isEmpty() ? "Im Depot liegt kein Schein und kein Zertifikat. Nenn bei security ein Papier." : "");
        List<Asked> called = own.stream().filter(one -> called(one.link().instrument(), words)).toList();
        if (!called.isEmpty()) return new Meant(called, "");
        NamedSecurities.Found found = securities.get().find(words);
        String problem = found.known() ? "" : "„" + words + "“: " + found.problem();
        if (found.known()) {
            ProductLink link = links.await(found.instrument(), LOOKUP);
            InstrumentRef meant = InstrumentRef.of(link.instrument());
            if (link.product()) {
                List<Asked> held = own.stream().filter(one -> InstrumentRef.of(one.link().instrument()).sameInstrument(meant)).toList();
                return new Meant(held.isEmpty() ? List.of(new Asked(link, "", null)) : held, "");
            }
            List<Asked> on = own.stream().filter(one -> one.link().known() && InstrumentRef.of(one.link().subject()).sameInstrument(meant)).toList();
            if (!on.isEmpty()) return new Meant(on, "");
            problem = notHeld(link.instrument());
        }
        // A part of the name is enough for one the user holds.
        List<Asked> similar = words.length() < 3 ? List.of() : own.stream()
                .filter(one -> one.link().instrument().name().toLowerCase(Locale.GERMAN).contains(words.toLowerCase(Locale.GERMAN))).toList();
        return new Meant(similar, similar.isEmpty() ? problem : "");
    }

    /** The user holds nothing on this share; the products looked at before are named, so that one can be asked about. */
    private String notHeld(Instrument share) {
        LocalDate today = LocalDate.now(environment.clock());
        List<String> known = links.on(share).stream().filter(link -> !link.ended(today)).limit(MOST).map(ProductText::brief).toList();
        return "Auf " + title(share) + " hält der Nutzer keinen Schein und kein Zertifikat."
                + (known.isEmpty() ? "" : " Schon angesehen hat er: " + String.join("; ", known) + ".");
    }

    private static boolean called(Instrument product, String words) {
        return words.equalsIgnoreCase(product.wkn()) || words.equalsIgnoreCase(product.isin()) || words.equalsIgnoreCase(product.id()) || words.equalsIgnoreCase(product.name());
    }

    /** Every product in the user's depots that has not run out; the lookups of those nobody knows yet run side by side. */
    private List<Asked> own() {
        List<Asked> held = depots.get().stream().flatMap(depot -> depot.holdings().all().stream()
                .map(one -> new Asked(links.find(one.security()), depot.name(), one.holding()))).toList();
        LocalDate today = LocalDate.now(environment.clock());
        List<Optional<Asked>> looked = answers(held, one -> one.link().state() != ProductLink.State.SEARCHING ? one
                : new Asked(links.await(one.link().instrument(), LOOKUP), one.depot(), one.holding()));
        List<Asked> products = new ArrayList<>();
        for (int i = 0; i < held.size(); i++) {
            Asked one = looked.get(i).orElse(held.get(i));
            if (one.link().product() && !one.link().ended(today)) products.add(one);
        }
        return products;
    }

    /** The same product in several depots belongs together. */
    private static List<List<Asked>> each(List<Asked> products) {
        List<List<Asked>> each = new ArrayList<>();
        for (Asked one : products) {
            each.stream().filter(group -> group.getFirst().key().equals(one.key())).findFirst().orElseGet(() -> {
                List<Asked> group = new ArrayList<>();
                each.add(group);
                return group;
            }).add(one);
        }
        return each;
    }

    // ── Asking ──────────────────────────────────────────────────

    private ProductSituation situation(Asked one) {
        return situations.now(one.link().instrument(), one.holding());
    }

    /** Asks for all of them side by side; empty for what did not come in time or failed. */
    private <A, B> List<Optional<B>> answers(List<A> asked, Function<A, B> question) {
        List<CompletableFuture<B>> asking = asked.stream().map(one -> CompletableFuture.supplyAsync(() -> question.apply(one), environment.worker())).toList();
        long end = System.nanoTime() + PATIENCE.toNanos();
        return asking.stream().map(answer -> arrived(answer, end)).toList();
    }

    private static <B> Optional<B> arrived(CompletableFuture<B> answer, long end) {
        try {
            return Optional.of(answer.get(Math.max(1, end - System.nanoTime()), TimeUnit.NANOSECONDS));
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException lateOrFailed) {
            answer.cancel(true);
        }
        return Optional.empty();
    }

    private String shown(ToolArguments given, Asked one, boolean successors) {
        if (!given.flag("show")) return "";
        card.show(one.link().instrument(), successors);
        return "\nDie Karte dazu steht jetzt auf dem Bildschirm des Nutzers.";
    }

    // ── Words ───────────────────────────────────────────────────

    /** The name people know it by, with the number they order it with. */
    private String title(Instrument instrument) {
        return securities.get().title(instrument);
    }

    private static void more(Meant meant, List<String> lines) {
        if (meant.products().size() > MOST) {
            lines.add("Dazu " + (meant.products().size() - MOST) + " weitere: " + String.join("; ", meant.products().stream().skip(MOST).map(one -> ProductText.brief(one.link())).toList()) + ".");
        }
    }

    /** How sure the figures are and how old. */
    private static String basis(ProductSituation situation) {
        String age = ProductFigures.age(situation).orElse("");
        return situation.outlook().isEmpty() ? age.isEmpty() ? "" : age + "." : MODEL + (age.isEmpty() ? "" : "; " + age) + ".";
    }

    private static String late() {
        return "Die Kurse kamen nicht rechtzeitig. Frag gleich noch einmal.";
    }

    private static String capital(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
