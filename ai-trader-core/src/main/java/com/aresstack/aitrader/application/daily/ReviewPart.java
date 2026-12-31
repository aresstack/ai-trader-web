package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;
import com.aresstack.aitrader.domain.briefing.daily.WatchPoint;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.MarketPhase;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What became of the points earlier reports named, looked up in the data of now. */
final class ReviewPart {
    private static final int READ = 4;

    /** The part and the outcomes it tells. */
    record Review(PartDraft draft, List<WatchOutcome> outcomes) {
    }

    private ReviewPart() {
    }

    /**
     * @param points  what earlier reports said to keep an eye on and what is due by now
     * @param settled outcomes earlier reports already found, for the week's balance
     */
    static Review of(DailyInputs in, List<WatchPoint> points, List<WatchOutcome> settled) {
        PartDraft draft = new PartDraft(DailySection.REVIEW);
        List<WatchOutcome> outcomes = points.stream().filter(point -> known(in, point)).map(point -> outcome(in, point)).toList();
        int weight = 100;
        List<WatchOutcome> all = new ArrayList<>(settled);
        all.addAll(outcomes);
        if (in.kind() == DailyKind.WEEK) weight = balance(in, draft, all, weight);
        List<WatchOutcome> shown = in.kind() == DailyKind.WEEK ? all : outcomes;
        int read = 0;
        for (WatchOutcome outcome : shown.stream().sorted(Comparator.comparingInt(ReviewPart::order)).toList()) {
            DailyFact fact = draft.fact(DailyFact.of(DailySection.REVIEW, outcome.point().subject(), in.kind() == DailyKind.WEEK ? withDay(outcome) : outcome.text(), weight--)
                    .named(outcome.point().names()).withFigures(outcome.state().label(), null).from("Vergleich mit dem früheren Bericht", in.now(), ""));
            if (read++ < (in.kind() == DailyKind.WEEK ? READ - 1 : READ)) draft.line(fact.statement(), List.of(fact), outcome.state() == WatchOutcome.State.OPEN ? 6 : 9 - read);
        }
        if (in.kind() == DailyKind.EVENING) published(in, draft, points);
        ideas(in, draft, weight);
        return new Review(draft, outcomes);
    }

    /** Results of the day no report had pointed to; whoever only reads the evening wants to know them too. */
    private static void published(DailyInputs in, PartDraft draft, List<WatchPoint> points) {
        Set<String> told = points.stream().map(WatchPoint::key).collect(Collectors.toSet());
        int left = Math.max(1, READ - 1 - draft.lines().size());
        for (DailyFact fact : Published.facts(in, ValuePart.names(in), DailySection.REVIEW, told)) {
            draft.fact(fact);
            if (left-- > 0) draft.line(fact.statement(), List.of(fact), Published.rank(fact));
        }
    }

    /** Looking back at a week, a point belongs to its day, and a price of that day is no longer the present one. */
    private static String withDay(WatchOutcome outcome) {
        return "Am " + DailyText.weekday(outcome.point().day()) + ": " + outcome.text().replace(" und steht bei ", " und stand bei ");
    }

    /** What came differently teaches more than what came true, and an open point is told last. */
    static int order(WatchOutcome outcome) {
        return switch (outcome.state()) {
            case CAME_DIFFERENTLY -> 0;
            case CAME_TRUE -> 1;
            case OPEN -> 2;
        };
    }

    private static int balance(DailyInputs in, PartDraft draft, List<WatchOutcome> all, int weight) {
        if (all.size() < 2) return weight;
        long came = all.stream().filter(outcome -> outcome.state() == WatchOutcome.State.CAME_TRUE).count();
        long other = all.stream().filter(outcome -> outcome.state() == WatchOutcome.State.CAME_DIFFERENTLY).count();
        long open = all.size() - came - other;
        List<String> pieces = new ArrayList<>();
        if (came > 0) pieces.add(came + (came == 1 ? " ist" : " sind") + " eingetreten");
        if (other > 0) pieces.add(other + (other == 1 ? " kam" : " kamen") + " anders");
        if (open > 0) pieces.add(open + (open == 1 ? " ist" : " sind") + " offen");
        String text = came == all.size() || other == all.size() || open == all.size()
                ? (all.size() == 2 ? "Beide" : "Alle " + all.size()) + " Punkte, auf die wir geachtet haben, " + (came > 0 ? "sind eingetreten." : other > 0 ? "kamen anders." : "sind noch offen.")
                : "Von " + all.size() + " Punkten, auf die wir geachtet haben: " + DailyText.list(pieces) + ".";
        draft.say(DailyFact.of(DailySection.REVIEW, "Die Woche", text, weight).from("Vergleich mit den früheren Berichten", in.now(), ""), 9);
        return weight - 1;
    }

    private static void ideas(DailyInputs in, PartDraft draft, int weight) {
        int left = in.kind() == DailyKind.WEEK ? 3 : 2;
        for (DailyInputs.Idea idea : in.ideas()) {
            if (idea.state() == DailyInputs.Idea.State.NEW || idea.state() == DailyInputs.Idea.State.HELD) continue;
            DailyFact fact = draft.fact(DailyFact.of(DailySection.REVIEW, idea.name(), idea.sentence(), weight--).named(DailyNames.of(idea.name())).from("Handelsideen", in.now(), ""));
            if (left-- > 0) draft.line(fact.statement(), List.of(fact), idea.state() == DailyInputs.Idea.State.EXPIRED ? 3 : 6);
        }
    }

    static WatchOutcome outcome(DailyInputs in, WatchPoint point) {
        return switch (point.kind()) {
            case RELEASE -> release(in, point);
            case RESULTS -> results(in, point);
            case MARKET_UP, MARKET_DOWN -> market(in, point);
            case HOLDS_ABOVE -> level(in, point);
            case RECOVERS -> recovery(in, point);
        };
    }

    private static WatchOutcome open(WatchPoint point, String text) {
        return new WatchOutcome(point, WatchOutcome.State.OPEN, text);
    }

    private static Optional<CalendarItem> date(DailyInputs in, WatchPoint point) {
        return in.dates().stream().map(DailyInputs.Appointment::item).filter(item -> item.key().equals(point.key())).findFirst();
    }

    /**
     * Whether the calendar can say at all what came of it. Nobody publishes a figure for a summit or an election, and some
     * sources name the day of a release and nothing more: where the news about those point is told with the world's affairs.
     */
    private static boolean known(DailyInputs in, WatchPoint point) {
        return point.kind() != WatchPoint.Kind.RELEASE || point.mark() != null || date(in, point).map(CalendarText::keyFigure).isPresent();
    }

    private static WatchOutcome release(DailyInputs in, WatchPoint point) {
        CalendarItem item = date(in, point).orElse(null);
        EventDetails.Economic figure = item == null ? null : CalendarText.keyFigure(item);
        EventDetails.Reading actual = figure == null ? null : figure.actual();
        if (actual == null) return open(point, point.subject() + ": Im Kalender steht noch kein Ergebnis.");
        EventDetails.Reading expected = figure.consensus();
        String value = DatePart.value(actual);
        if (point.mark() == null && expected == null) return new WatchOutcome(point, WatchOutcome.State.CAME_TRUE, DailyText.ended(point.subject() + ": Gemeldet wurden " + value));
        String wanted = expected != null ? DatePart.value(expected) : point.expected();
        int side = actual.value().compareTo(expected != null ? expected.value() : point.mark());
        if (side == 0) return new WatchOutcome(point, WatchOutcome.State.CAME_TRUE, DailyText.ended(point.subject() + ": Es kam wie erwartet, gemeldet wurden " + value));
        return new WatchOutcome(point, WatchOutcome.State.CAME_DIFFERENTLY, DailyText.ended(point.subject() + ": Gemeldet wurden " + value + ", " + (side > 0 ? "mehr" : "weniger")
                + " als die erwarteten " + wanted) + Published.meaning(item));
    }

    private static WatchOutcome results(DailyInputs in, WatchPoint point) {
        LocalDate answer = answer(in, point);
        Double move = value(in, point.names()).filter(value -> answer.equals(value.session())).map(DailyInputs.Value::percent).orElse(null);
        String share = move == null ? "" : Math.abs(move) < DailyText.STILL ? " Die Aktie hat sich kaum bewegt."
                : " Die Aktie hat " + DailyText.percent(move) + (move > 0 ? " gewonnen." : " verloren.");
        EventDetails.Earnings earnings = date(in, point).map(CalendarText::earnings).orElse(null);
        if (earnings == null || earnings.epsActual() == null) return open(point, "Zu den Zahlen von " + point.subject() + " steht noch kein Ergebnis im Kalender." + share);
        String text = point.subject() + " hat " + DailyText.price(earnings.epsActual(), earnings.currency()) + " je Aktie verdient";
        if (earnings.epsEstimate() == null) return new WatchOutcome(point, WatchOutcome.State.CAME_TRUE, text + "." + share);
        int side = earnings.epsActual().compareTo(earnings.epsEstimate());
        return new WatchOutcome(point, side == 0 ? WatchOutcome.State.CAME_TRUE : WatchOutcome.State.CAME_DIFFERENTLY,
                text + (side == 0 ? ", genau wie erwartet." : ", erwartet waren " + DailyText.price(earnings.epsEstimate(), earnings.currency()) + ".") + share);
    }

    /** The day of trade that answers results: the next one when they come after the close. What a share did on any other day is no answer to them. */
    private static LocalDate answer(DailyInputs in, WatchPoint point) {
        boolean late = date(in, point).map(item -> item.moment().timing().phase() == MarketPhase.AFTER_CLOSE).orElse(false);
        return late ? MarketHours.next(point.day()) : point.day();
    }

    private static WatchOutcome market(DailyInputs in, WatchPoint point) {
        Optional<DailyInputs.Market> market = in.markets().stream().filter(each -> each.name().equals(point.subject()) || each.country().equals(point.key())).findFirst();
        Double move = market.filter(each -> point.day().equals(each.session())).map(DailyInputs.Market::percent).orElse(null);
        String wanted = "Erwartet war für den " + point.subject() + " " + point.expected();
        if (move == null) return open(point, wanted + ", ein Kurs von heute fehlt noch.");
        if (Math.abs(move) < DailyText.STILL) return new WatchOutcome(point, WatchOutcome.State.CAME_DIFFERENTLY, wanted + ", tatsächlich hat er sich kaum bewegt.");
        boolean up = move > 0;
        boolean right = up == (point.kind() == WatchPoint.Kind.MARKET_UP);
        String did = "Er hat " + DailyText.percent(move) + (up ? " gewonnen" : " verloren");
        return new WatchOutcome(point, right ? WatchOutcome.State.CAME_TRUE : WatchOutcome.State.CAME_DIFFERENTLY, wanted + (right ? ", und so kam es: " : ", es kam anders: ") + did + ".");
    }

    private static Optional<DailyInputs.Value> value(DailyInputs in, List<String> names) {
        return in.values().stream().map(value -> value.derivative() ? value.underlying() : value).filter(java.util.Objects::nonNull)
                .filter(value -> names.contains(value.name()) || DailyNames.of(value.name()).stream().anyMatch(names::contains)).findFirst();
    }

    private static Optional<DailyInputs.Value> byKey(DailyInputs in, WatchPoint point) {
        return in.values().stream().map(value -> value.derivative() ? value.underlying() : value).filter(java.util.Objects::nonNull)
                .filter(value -> value.key().equals(point.key())).findFirst();
    }

    private static WatchOutcome level(DailyInputs in, WatchPoint point) {
        Price now = price(in, point).orElse(null);
        if (now == null) return open(point, point.subject() + ": Zum Vergleich fehlt ein Kurs.");
        String mark = DailyText.price(point.mark(), now.currency());
        String price = DailyText.at(now.amount(), now.currency());
        return now.amount().compareTo(point.mark()) > 0
                ? new WatchOutcome(point, WatchOutcome.State.CAME_TRUE, point.subject() + " hat die Marke von " + mark + " gehalten und steht bei " + price + ".")
                : new WatchOutcome(point, WatchOutcome.State.CAME_DIFFERENTLY, point.subject() + " ist unter die Marke von " + mark + " gefallen und steht bei " + price + ".");
    }

    private record Price(BigDecimal amount, String currency) {
    }

    /**
     * What a security costs in the currency its mark is in. A barrier is in the one of the product's terms, which need
     * not be the one of the home market; the product then knows the price in it.
     */
    private static Optional<Price> price(DailyInputs in, WatchPoint point) {
        if (point.mark() == null) return Optional.empty();
        Stream<Price> home = byKey(in, point).stream().map(value -> new Price(value.price(), value.currency()));
        Stream<Price> products = in.values().stream().filter(value -> value.derivative() && value.underlying() != null && value.underlying().key().equals(point.key()))
                .map(value -> new Price(value.product().underlying().orElse(null), value.product().underlyingCurrency()));
        return Stream.concat(home, products)
                .filter(price -> price.amount() != null && point.expected().contains(DailyText.price(point.mark(), price.currency()))).findFirst();
    }

    private static WatchOutcome recovery(DailyInputs in, WatchPoint point) {
        DailyInputs.Value value = byKey(in, point).orElse(null);
        Double move = value == null || !point.day().equals(value.session()) ? null : value.percent();
        if (move == null) return open(point, point.subject() + ": Zum Vergleich fehlt ein Kurs von heute.");
        if (Math.abs(move) < DailyText.STILL) return open(point, point.subject() + " hat sich nach dem Rückgang kaum bewegt.");
        return move > 0 ? new WatchOutcome(point, WatchOutcome.State.CAME_TRUE, point.subject() + " hat sich erholt und " + DailyText.percent(move) + " gewonnen.")
                : new WatchOutcome(point, WatchOutcome.State.CAME_DIFFERENTLY, point.subject() + " hat sich nicht erholt und weitere " + DailyText.percent(move) + " verloren.");
    }
}
