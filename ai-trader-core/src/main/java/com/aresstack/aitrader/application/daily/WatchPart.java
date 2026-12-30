package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.WatchPoint;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * What to keep an eye on. Every point says what would have to happen for it to come true, so the evening can
 * tell what became of it. Points and their wording come from rules, never from a guess about a price.
 */
final class WatchPart {
    /** An average move of the markets that traded before Frankfurt which is a hint for the day. */
    private static final double HINT = 0.4;
    /** A fall after which the question is whether buyers come back. */
    private static final double FALL = -4;
    private static final double NEAR_LOW = 3;
    private static final double NEAR_BARRIER = 5;
    private static final int POINTS = 4;

    /** The part and the points it names. */
    record Outlook(PartDraft draft, List<WatchPoint> points) {
    }

    private final DailyInputs in;
    private final HeadlinePlaces places;
    private final Map<String, List<String>> names;
    private final PartDraft draft = new PartDraft(DailySection.WATCH);
    private final List<WatchPoint> points = new ArrayList<>();
    private final LocalDate day;
    private int weight = 100;

    private WatchPart(DailyInputs in, HeadlinePlaces places) {
        this.in = in;
        this.places = places;
        names = ValuePart.names(in);
        day = DatePart.span(in.kind(), in.today())[0];
    }

    static Outlook of(DailyInputs in, HeadlinePlaces places) {
        WatchPart part = new WatchPart(in, places);
        part.draft();
        return new Outlook(part.draft, List.copyOf(part.points));
    }

    private void draft() {
        if (in.kind() == DailyKind.MORNING && MarketHours.germanyTrades(in.today())) direction();
        if (in.kind() == DailyKind.BEFORE_NEW_YORK) opening();
        barriers();
        dates();
        falls();
        lows();
        idea();
        if (draft.lines().isEmpty()) {
            draft.say(DailyFact.of(DailySection.WATCH, switch (in.kind()) {
                case MORNING, BEFORE_NEW_YORK -> "Heute drängt sich nichts auf: kein großer Termin, und keiner deiner Werte steht an einer wichtigen Marke.";
                case EVENING -> "Für den nächsten Handelstag drängt sich nichts auf: kein großer Termin, und keiner deiner Werte steht an einer wichtigen Marke.";
                case WEEK -> "Für die nächste Woche drängt sich nichts auf: kein großer Termin, und keiner deiner Werte steht an einer wichtigen Marke.";
            }, 1));
        }
    }

    private void add(DailyFact fact, WatchPoint point) {
        if (points.size() >= POINTS) return;
        draft.say(fact);
        points.add(point);
    }

    /** What New York and Asia say about the start in Frankfurt. */
    private void direction() {
        List<Double> moves = new ArrayList<>();
        boolean america = false;
        boolean asia = false;
        for (DailyInputs.Market market : in.markets()) {
            if (market.percent() == null || market.session() == null) continue;
            boolean us = market.country().equals("US") && !america;
            boolean east = (market.country().equals("JP") || market.country().equals("HK")) && market.session().equals(in.today());
            // One index speaks for New York, or its three would outvote Asia.
            if (us) america = true;
            if (east) asia = true;
            if (us || east) moves.add(market.percent());
        }
        DailyInputs.Market dax = first("DE");
        if (dax == null) return;
        if (dax.ahead() != null) moves.add(dax.ahead().percent());
        if (moves.isEmpty()) return;
        double average = moves.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        boolean oneWay = moves.stream().allMatch(move -> move > -HINT / 2) || moves.stream().allMatch(move -> move < HINT / 2);
        List<String> from = new ArrayList<>();
        if (america) from.add("New York");
        if (asia) from.add("Asien");
        if (dax.ahead() != null) from.add("dem Handel vor der Eröffnung");
        if (Math.abs(average) < HINT || !oneWay) return;
        market(dax, average > 0, "Die Vorgaben aus " + DailyText.list(from) + " sind ");
    }

    /** What the trade ahead of the opening says about the day in New York. */
    private void opening() {
        DailyInputs.Market index = first("US");
        if (index == null || index.ahead() == null || Math.abs(index.ahead().percent()) < HINT) return;
        market(index, index.ahead().percent() > 0, "Die Vorgaben vor der Eröffnung sind ");
    }

    private DailyInputs.Market first(String country) {
        return in.markets().stream().filter(market -> market.country().equals(country)).findFirst().orElse(null);
    }

    private void market(DailyInputs.Market index, boolean up, String hints) {
        String statement = "Auf den " + index.name() + ": " + hints + (up ? "freundlich, ein Tag im Plus liegt nahe." : "schwach, ein Tag im Minus liegt nahe.");
        add(DailyFact.of(DailySection.WATCH, index.name(), statement, weight--).named(MarketPart.names(index.name())).from("eigene Auswertung", in.now(), "")
                        .shownIn(new DailyPlace(DailyPlace.Window.CHART, index.isin().isEmpty() ? index.name() : index.isin())),
                new WatchPoint(up ? WatchPoint.Kind.MARKET_UP : WatchPoint.Kind.MARKET_DOWN, index.name(), MarketPart.names(index.name()), index.country(), null, statement,
                        up ? "ein Tag im Plus" : "ein Tag im Minus", day));
    }

    /** The heaviest dates ahead with what a surprise would mean. */
    private void dates() {
        int most = in.kind() == DailyKind.WEEK ? 3 : 2;
        int told = 0;
        for (DatePart.Due due : DatePart.due(in, places)) {
            if (told == most) break;
            String when = due.day().equals(in.today()) ? "" : " " + DailyText.coming(due.day(), in.today());
            String hour = due.time() == null ? "" : " um " + DailyText.time(due.time());
            if (due.name() != null && due.weight() >= 6) {
                EventDetails.Economic economic = (EventDetails.Economic) due.entry().details();
                String meaning = due.name().sort().meaning(due.name().form());
                if (meaning.isEmpty()) continue;
                String statement = "Auf " + accusative(due.name()) + when + hour + ": " + meaning;
                add(DailyFact.of(DailySection.WATCH, due.name().name(), statement, weight--).named(DatePart.words(due.name().name())).on(due.day(), due.time())
                                .from(due.entry().source().name(), due.entry().source().observedAt(), "").shownIn(DailyPlace.of(DailyPlace.Window.CALENDAR)),
                        new WatchPoint(WatchPoint.Kind.RELEASE, due.name().name(), DatePart.words(due.name().name()), due.entry().id(),
                                economic.consensus() == null ? null : economic.consensus().value(), statement,
                                economic.consensus() == null ? "" : EconomicNames.value(economic.consensus()), due.day()));
                told++;
            } else if (due.own() != null && due.entry().kind() == EventKind.EARNINGS_RELEASE) {
                String name = ValuePart.spoken(names, due.own());
                boolean product = in.values().stream().anyMatch(value -> value.derivative() && value.held() && value.underlying() != null && value.underlying().key().equals(due.own().key()));
                String statement = "Auf die Zahlen von " + name + when + ": Danach sind Sprünge von mehreren Prozent üblich, nach oben wie nach unten"
                        + (product ? ", und dein Schein darauf bewegt sich um ein Vielfaches." : ".");
                add(DailyFact.of(DailySection.WATCH, name, statement, weight--).named(names.getOrDefault(due.own().key(), List.of(name))).on(due.day(), due.time())
                                .from(due.entry().source().name(), due.entry().source().observedAt(), "").shownIn(DailyPlace.of(DailyPlace.Window.CALENDAR)),
                        new WatchPoint(WatchPoint.Kind.RESULTS, name, names.getOrDefault(due.own().key(), List.of(name)), due.entry().id(), null, statement, "Zahlen", due.day()));
                told++;
            }
        }
    }

    /** "die US-Verbraucherpreise", "den US-Arbeitsmarktbericht", "das Protokoll …". */
    private static String accusative(EconomicNames.Name name) {
        return (name.form() == EconomicNames.Form.MALE ? "den" : name.form().article()) + " " + name.name();
    }

    /** Knock-outs that a few days could end. */
    private void barriers() {
        for (DailyInputs.Value value : in.values()) {
            if (!value.derivative() || !value.held() || value.underlying() == null) continue;
            Double distance = value.toKnockOut();
            if (distance == null || distance <= 0 || distance >= NEAR_BARRIER || !value.type().gainsWhenUnderlyingRises()) continue;
            String name = ValuePart.spoken(names, value.underlying());
            BigDecimal barrier = value.product().barrier().orElseThrow().price();
            String mark = DailyText.price(barrier, value.product().underlyingCurrency());
            String statement = "Auf " + name + ": Fällt der Kurs auf " + mark + ", ist dein " + ValuePart.kind(value.type()) + " wertlos. Es fehlen nur noch "
                    + DailyText.percent(distance) + ".";
            add(fact(name, value.underlying(), statement), new WatchPoint(WatchPoint.Kind.HOLDS_ABOVE, name, names.getOrDefault(value.underlying().key(), List.of(name)),
                    value.underlying().key(), barrier, statement, "die Marke von " + mark, day));
        }
    }

    /** A value that fell hard: do buyers come back? */
    private void falls() {
        List<DailyInputs.Value> fallen = in.values().stream().map(value -> value.derivative() ? value.underlying() : value).filter(java.util.Objects::nonNull)
                .filter(value -> value.move(in.kind()) != null && value.move(in.kind()) <= FALL).distinct()
                .sorted(Comparator.comparingDouble(value -> value.move(in.kind()))).limit(1).toList();
        for (DailyInputs.Value value : fallen) {
            String name = ValuePart.spoken(names, value);
            String statement = "Auf " + name + ": Nach dem Rückgang um " + DailyText.percent(value.move(in.kind())) + " zeigt sich, ob Käufer zurückkommen.";
            add(fact(name, value, statement).withFigures(DailyText.price(value.price(), value.currency()), value.move(in.kind())),
                    new WatchPoint(WatchPoint.Kind.RECOVERS, name, names.getOrDefault(value.key(), List.of(name)), value.key(), value.price(), statement, "eine Erholung", day));
        }
    }

    /** A value close above its lowest price of a year. */
    private void lows() {
        for (DailyInputs.Value each : in.values()) {
            DailyInputs.Value value = each.derivative() ? each.underlying() : each;
            if (value == null || value.low() == null || value.price() == null || value.low().signum() <= 0) continue;
            double above = value.price().subtract(value.low()).doubleValue() / value.low().doubleValue() * 100;
            if (above <= 0 || above > NEAR_LOW || points.stream().anyMatch(point -> point.key().equals(value.key()))) continue;
            String name = ValuePart.spoken(names, value);
            String mark = DailyText.price(value.low(), value.currency());
            String statement = "Auf " + name + ": Der Kurs liegt nur noch " + DailyText.percent(above) + " über dem tiefsten Stand seit einem Jahr. Entscheidend ist, ob " + mark + " halten.";
            add(fact(name, value, statement), new WatchPoint(WatchPoint.Kind.HOLDS_ABOVE, name, names.getOrDefault(value.key(), List.of(name)), value.key(), value.low(), statement,
                    "die Marke von " + mark, day));
            return;
        }
    }

    private void idea() {
        in.ideas().stream().filter(idea -> idea.state() == DailyInputs.Idea.State.NEW).limit(1).forEach(idea -> draft.say(
                DailyFact.of(DailySection.WATCH, idea.name(), idea.sentence(), weight--).named(DailyNames.of(idea.name())).from("Handelsideen", in.now(), "")
                        .shownIn(DailyPlace.of(DailyPlace.Window.IDEAS))));
    }

    private DailyFact fact(String name, DailyInputs.Value value, String statement) {
        return DailyFact.of(DailySection.WATCH, name, statement, weight--).named(names.getOrDefault(value.key(), List.of(name))).from(value.source(), value.at(), "")
                .shownIn(new DailyPlace(DailyPlace.Window.CHART, value.isin().isEmpty() ? value.name() : value.isin()));
    }
}
