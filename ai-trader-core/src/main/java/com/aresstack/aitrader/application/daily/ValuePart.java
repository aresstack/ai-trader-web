package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The user's own securities: how they stand, which ones moved out of the ordinary and why. A warrant is told by
 * its underlying, because that is what moves it, together with the time it has left and what still separates it
 * from its levels.
 */
final class ValuePart {
    /** From this many days on a warrant loses time value fast, and moving into a longer one is due. */
    static final int CHANGE_DUE = 30;
    /** Half that again: time to look for the next one. */
    static final int CHANGE_AHEAD = 60;
    /** A distance to the knock-out that can be lost within days. */
    private static final double CLOSE = 5;
    /** A move below this is nothing to talk about, however quiet the share usually is. */
    private static final double NOTEWORTHY = 2;
    /** A day's loss of time value below this is nothing to talk about, in percent. */
    private static final double SMALL_LOSS = 1;
    private static final int MOVERS = 3;
    /** So many warrants are told at length; every other one with its underlying, its move and its time in two short sentences. */
    private static final int PRODUCTS = 2;

    private final DailyInputs in;
    private final Map<String, List<String>> names;
    private final PartDraft draft = new PartDraft(DailySection.MINE);
    private int weight = 100;

    private ValuePart(DailyInputs in, Map<String, List<String>> names) {
        this.in = in;
        this.names = names;
    }

    static PartDraft of(DailyInputs in) {
        return new ValuePart(in, names(in)).draft();
    }

    /** What every security of the report is called; a warrant's underlying is one of them. */
    static Map<String, List<String>> names(DailyInputs in) {
        Map<String, String> all = new LinkedHashMap<>();
        for (DailyInputs.Value value : in.values()) {
            if (!value.derivative()) all.put(value.key(), value.name());
            if (value.underlying() != null) all.putIfAbsent(value.underlying().key(), value.underlying().name());
        }
        return DailyNames.distinct(all);
    }

    static String spoken(Map<String, List<String>> names, DailyInputs.Value value) {
        return DailyNames.spoken(names.getOrDefault(value.key(), DailyNames.of(value.name())));
    }

    private PartDraft draft() {
        List<DailyInputs.Value> products = in.values().stream().filter(DailyInputs.Value::derivative)
                .sorted(Comparator.comparing((DailyInputs.Value value) -> !value.held()).thenComparing(value -> !pressing(value)).thenComparing(ValuePart::daysLeft)).toList();
        List<DailyInputs.Value> plain = in.values().stream().filter(value -> !value.derivative())
                .filter(value -> in.kind() != DailyKind.BEFORE_NEW_YORK || home(value).equals("US")).toList();
        if (in.kind() == DailyKind.BEFORE_NEW_YORK && plain.isEmpty()) plain = in.values().stream().filter(value -> !value.derivative()).toList();
        overview(plain);
        depot();
        Set<String> told = new LinkedHashSet<>();
        int read = 0;
        int atLength = 0;
        for (DailyInputs.Value product : products) {
            // Whatever the user holds is told, but only what asks for a decision with everything there is to it.
            boolean brief = atLength >= PRODUCTS || atLength > 0 && !pressing(product);
            product(product, product.held(), brief, told);
            if (!product.held()) continue;
            read++;
            if (!brief) atLength++;
        }
        List<DailyInputs.Value> movers = plain.stream().filter(value -> value.move(in.kind()) != null)
                .sorted(Comparator.comparingDouble(this::strength).reversed()).toList();
        int left = Math.max(1, MOVERS - Math.max(0, read - 1));
        for (DailyInputs.Value value : movers) {
            // The underlying of a warrant has been told with it.
            if (!told.add(value.key())) continue;
            boolean aloud = left > 0 && remarkable(value);
            share(value, aloud, value.held() ? 9 : 4 + left);
            if (aloud) left--;
        }
        if (draft.lines().isEmpty()) quiet(plain);
        return draft;
    }

    private static String home(DailyInputs.Value value) {
        return value.country();
    }

    private static long daysLeft(DailyInputs.Value value) {
        return value.end() == null ? Long.MAX_VALUE : value.end().toEpochDay();
    }

    /** Whether a product asks for a decision: it ends soon, its knock-out is close, or the trade ideas advise to sell. */
    private boolean pressing(DailyInputs.Value value) {
        return !value.advice().isEmpty() || endangered(value) || value.end() != null && ending(ChronoUnit.DAYS.between(in.today(), value.end()), value.type());
    }

    /** Whether the whole stake is at risk within days, or lost already. */
    private static boolean endangered(DailyInputs.Value value) {
        return value.product().knockedOut() || value.toKnockOut() != null && value.toKnockOut() < CLOSE;
    }

    /** How far out of the ordinary a move is: against the usual move where that is known. */
    private double strength(DailyInputs.Value value) {
        double move = Math.abs(value.move(in.kind()));
        double usual = value.usual() == null || value.usual() <= 0 ? 1.5 : value.usual();
        return move / usual + move / 10 + (value.held() ? 1.5 : 0) + (value.causes().isEmpty() ? 0 : 0.5);
    }

    private boolean remarkable(DailyInputs.Value value) {
        double move = Math.abs(value.move(in.kind()));
        return move >= NOTEWORTHY || !value.causes().isEmpty() && move >= 1 || value.held();
    }

    /** "Von deinen 12 Werten haben gestern 7 gewonnen und 5 verloren." */
    private void overview(List<DailyInputs.Value> values) {
        List<DailyInputs.Value> moved = values.stream().filter(value -> value.move(in.kind()) != null).toList();
        if (moved.size() < 4) return;
        long up = moved.stream().filter(value -> value.move(in.kind()) >= DailyText.STILL).count();
        long down = moved.stream().filter(value -> value.move(in.kind()) <= -DailyText.STILL).count();
        String whose = in.kind() == DailyKind.BEFORE_NEW_YORK && moved.stream().allMatch(value -> home(value).equals("US")) ? "US-Werten" : "Werten";
        boolean running = in.kind() != DailyKind.WEEK && moved.stream().anyMatch(value -> value.running() || value.early());
        String when = in.kind() == DailyKind.WEEK ? "in dieser Woche " : running ? "" : day(moved) + " ";
        String statement;
        if (up == 0 && down == 0) statement = "Deine " + moved.size() + " " + whose.replace("Werten", "Werte") + " haben sich " + when + "kaum bewegt.";
        else if (down == 0) statement = running ? "Von deinen " + moved.size() + " " + whose + " " + verb(up, "liegt", "liegen") + " " + up + " im Plus, keiner im Minus."
                : "Von deinen " + moved.size() + " " + whose + " " + verb(up, "hat", "haben") + " " + when + up + " gewonnen, keiner hat verloren.";
        else if (up == 0) statement = running ? "Von deinen " + moved.size() + " " + whose + " " + verb(down, "liegt", "liegen") + " " + down + " im Minus, keiner im Plus."
                : "Von deinen " + moved.size() + " " + whose + " " + verb(down, "hat", "haben") + " " + when + down + " verloren, keiner hat gewonnen.";
        else statement = running ? "Von deinen " + moved.size() + " " + whose + " " + verb(up, "liegt", "liegen") + " " + up + " im Plus und " + down + " im Minus."
                : "Von deinen " + moved.size() + " " + whose + " " + verb(up, "hat", "haben") + " " + when + up + " gewonnen und " + down + " verloren.";
        draft.say(DailyFact.of(DailySection.MINE, "Deine Werte", statement, weight--).named(List.of("Werte", "Werten")).from("eigene Auswertung", in.now(), ""), 5);
    }

    private static String verb(long count, String one, String many) {
        return count == 1 ? one : many;
    }

    /** The day the moves belong to; with several markets the latest one. */
    private String day(List<DailyInputs.Value> values) {
        LocalDate latest = values.stream().map(DailyInputs.Value::session).filter(java.util.Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
        return latest == null ? DailyText.period(in.kind()) : DailyText.past(latest, in.today());
    }

    private void depot() {
        DailyInputs.Depot depot = in.depot();
        if (depot == null) return;
        String when = in.kind() == DailyKind.WEEK || depot.day() == null ? DailyText.period(in.kind()) : DailyText.past(depot.day(), in.today());
        String where = depot.practice() ? "Übungskonto" : "Depot";
        String amount = depot.amount() == null ? "" : ", das sind " + DailyText.price(depot.amount().abs(), depot.currency());
        String without = depot.without().isEmpty() ? "" : ", ohne " + DailyText.list(depot.without().stream().map(DailyNames::brief).toList());
        String statement = Math.abs(depot.percent()) < DailyText.STILL ? "Die Werte in deinem " + where + " haben sich " + when + " zusammen kaum bewegt" + without + "."
                : "Die Werte in deinem " + where + " haben " + when + " zusammen " + DailyText.percent(depot.percent()) + (depot.percent() > 0 ? " gewonnen" : " verloren") + amount + without + ".";
        DailyFact fact = draft.fact(DailyFact.of(DailySection.MINE, "Dein " + where, statement, weight--).named(List.of(where)).withFigures("", depot.percent())
                .from("Depot", in.now(), "").shownIn(DailyPlace.of(DailyPlace.Window.DEPOT)).kept());
        draft.must(statement, List.of(fact), fact);
    }

    private void share(DailyInputs.Value value, boolean aloud, int rank) {
        List<String> called = names.getOrDefault(value.key(), DailyNames.of(value.name()));
        String name = DailyNames.spoken(called);
        DailyFact move = draft.fact(fact(name, called, value, moved(name, value, true)));
        List<DailyFact> behind = new ArrayList<>(List.of(move));
        StringBuilder line = new StringBuilder(move.statement());
        DailyFact cause = cause(name, called, value);
        if (cause != null) {
            behind.add(cause);
            if (telling(value)) line.append(' ').append(cause.statement());
        }
        if (aloud) draft.line(line.toString(), behind, rank);
    }

    private DailyFact fact(String name, List<String> called, DailyInputs.Value value, String statement) {
        return DailyFact.of(DailySection.MINE, name, statement, weight--).named(called)
                .withFigures(DailyText.price(value.price(), value.currency()), value.move(in.kind())).from(value.source(), value.at(), "")
                .shownIn(new DailyPlace(DailyPlace.Window.CHART, value.isin().isEmpty() ? value.name() : value.isin()));
    }

    /** What a security did, e.g. "Demo Industrie hat gestern 4,2 % verloren, etwa dreimal so viel wie an einem normalen Tag." */
    private String moved(String name, DailyInputs.Value value, boolean withLevel) {
        double move = value.move(in.kind());
        boolean still = Math.abs(move) < DailyText.STILL;
        String price = withLevel && value.price() != null ? DailyText.at(value.price(), value.currency()) : "";
        String size = still ? "" : size(value, move);
        if (in.kind() == DailyKind.WEEK) {
            String at = price.isEmpty() ? "." : " und steht bei " + price + ".";
            return still ? name + " hat sich in dieser Woche kaum bewegt." : name + " hat in dieser Woche " + DailyText.percent(move) + (move > 0 ? " gewonnen" : " verloren") + at;
        }
        if (value.early() || value.running()) {
            String where = value.early() ? " in Deutschland" : "";
            String at = price.isEmpty() ? "" : " bei " + price;
            return still ? name + " steht" + where + " fast unverändert" + at + "."
                    : name + " liegt" + where + " " + DailyText.percent(move) + (move > 0 ? " im Plus" : " im Minus") + at + size + ".";
        }
        String day = value.session() == null ? DailyText.period(in.kind()) : DailyText.past(value.session(), in.today());
        if (still) return name + " hat sich " + day + " kaum bewegt.";
        return name + " hat " + day + " " + DailyText.percent(move) + (move > 0 ? " gewonnen" : " verloren") + (size.isEmpty() && !price.isEmpty() ? " und steht bei " + price : size) + ".";
    }

    /** ", etwa dreimal so viel wie an einem normalen Tag"; empty when the move is nothing special or the usual one unknown. */
    private String size(DailyInputs.Value value, double move) {
        if (in.kind() == DailyKind.WEEK || value.usual() == null || value.usual() <= 0) return "";
        double times = Math.abs(move) / value.usual();
        if (times < 1.75) return "";
        String much = times < 2.5 ? "doppelt" : times < 3.5 ? "dreimal" : times < 4.5 ? "viermal" : times < 5.5 ? "fünfmal" : "mehr als fünfmal";
        return ", " + (times < 5.5 ? "etwa " : "") + much + " so viel wie an einem normalen Tag";
    }

    /** What is reported about the security; a headline in another language is told by its topic, because a German voice cannot read it. */
    private DailyFact cause(String name, List<String> called, DailyInputs.Value value) {
        if (value.causes().isEmpty()) return null;
        DailyInputs.Cause cause = value.causes().getFirst();
        String text = cause.text().replaceAll("[.\\s]+$", "");
        String by = cause.source().isBlank() ? "" : " von " + cause.source();
        String statement;
        if (!cause.headline()) {
            statement = "Dazu passt: " + text + ".";
        } else if (NewsRanking.german(text)) {
            statement = "Dazu die Meldung" + by + ": „" + text + "“.";
        } else {
            NewsRanking.Topic topic = NewsRanking.topic(text);
            statement = topic == null ? "Dazu gibt es eine englische Meldung" + by + "." : "Dazu passt eine englische Meldung zum Thema " + topic.label() + ".";
        }
        return draft.fact(DailyFact.of(DailySection.MINE, name, statement, weight--).named(called).from(cause.source(), cause.at(), cause.url())
                .shownIn(new DailyPlace(DailyPlace.Window.NEWS, value.isin().isEmpty() ? value.name() : value.isin())));
    }

    /** That there is some English headline helps nobody who listens; its topic does. */
    private static boolean telling(DailyInputs.Value value) {
        DailyInputs.Cause cause = value.causes().getFirst();
        return !cause.headline() || NewsRanking.german(cause.text()) || NewsRanking.topic(cause.text()) != null;
    }

    /** A warrant: what its underlying did, how long it still runs, and whether it is time to move on. */
    private void product(DailyInputs.Value value, boolean aloud, boolean brief, Set<String> told) {
        ProductType type = value.type();
        DailyInputs.Value under = value.underlying();
        String on = under != null ? spoken(names, under) : value.product().link().underlying().map(subject -> DailyNames.brief(subject.name())).orElse("");
        String kind = kind(type);
        boolean female = type == ProductType.REVERSE_CONVERTIBLE;
        String mine = (value.held() ? female ? "Deine " : "Dein " : female ? "Die " : kind.endsWith("Zertifikat") ? "Das " : "Der ")
                + kind + (on.isEmpty() ? " " + DailyNames.brief(value.name()) : " auf " + on);
        List<String> called = new ArrayList<>(List.of(kind + (on.isEmpty() ? "" : " auf " + on), value.name()));
        if (under != null) called.addAll(names.getOrDefault(under.key(), List.of()));
        DailyPlace place = new DailyPlace(DailyPlace.Window.WARRANT, value.isin().isEmpty() ? value.name() : value.isin());
        List<DailyFact> behind = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        if (under != null && under.move(in.kind()) != null) {
            DailyFact moved = draft.fact(fact(on, names.getOrDefault(under.key(), List.of()), under, moved(on, under, !brief)));
            behind.add(moved);
            // Two warrants on one share tell its story once.
            if (told.add(under.key())) line.append(moved.statement());
            DailyFact cause = cause(on, names.getOrDefault(under.key(), List.of()), under);
            if (cause != null && !line.isEmpty()) {
                behind.add(cause);
                if (telling(under) && (!brief || Math.abs(under.move(in.kind())) >= NOTEWORTHY)) line.append(' ').append(cause.statement());
            }
        }
        StringBuilder state = new StringBuilder(mine);
        Double own = value.move(in.kind());
        if (own != null && Math.abs(own) >= DailyText.STILL) {
            state.append(value.running() || value.early() ? " liegt " + DailyText.percent(own) + (own > 0 ? " im Plus" : " im Minus")
                    : " hat " + (in.kind() == DailyKind.WEEK ? "in dieser Woche" : value.session() == null ? DailyText.period(in.kind()) : DailyText.past(value.session(), in.today()))
                    + " " + DailyText.percent(own) + (own > 0 ? " gewonnen" : " verloren"));
        } else {
            state.append(own == null ? value.price() == null ? " ist ohne aktuellen Kurs" : " steht bei " + DailyText.at(value.price(), value.currency()) : " hat sich kaum bewegt");
        }
        LocalDate end = value.end();
        long days = end == null ? Long.MAX_VALUE : ChronoUnit.DAYS.between(in.today(), end);
        if (end != null && days >= 0) {
            state.append(days == 0 ? " und läuft heute ab" : " und läuft " + DailyText.left(days) + (days > CHANGE_AHEAD ? "" : ", bis zum " + DailyText.date(end, in.today())));
        }
        state.append('.');
        DailyFact stateFact = draft.fact(DailyFact.of(DailySection.MINE, kind + (on.isEmpty() ? "" : " auf " + on), state.toString(), weight--).named(called)
                .withFigures(DailyText.price(value.price(), value.currency()), own).from(value.source(), value.at(), "").shownIn(place).on(end, null));
        behind.add(stateFact);
        line.append(line.isEmpty() ? "" : " ").append(state);
        String levels = levels(value, on);
        if (!levels.isEmpty()) {
            behind.add(draft.fact(DailyFact.of(DailySection.MINE, stateFact.subject(), levels, weight--).named(called).from(value.source(), value.at(), "").shownIn(place)));
            // The knock-out is to a product without an end what the time left is to the others.
            if (!brief || value.toKnockOut() != null) line.append(' ').append(levels);
        }
        // An advice brings its own reason; the loss per day is the reason for everything else.
        String due = value.advice().isEmpty() ? time(days, type, brief ? null : loss(value)) : sentence(value.advice());
        if (!due.isEmpty()) {
            behind.add(draft.fact(DailyFact.of(DailySection.MINE, stateFact.subject(), due, weight--).named(called).from("eigene Auswertung", in.now(), "").shownIn(place)));
            line.append(' ').append(due);
        }
        if (aloud) draft.must(line.toString(), behind, stateFact);
    }

    /** What still separates the product from a loss or a gain, in the words of the program's one calculation; an advice to sell says it in its own. */
    private String levels(DailyInputs.Value value, String on) {
        ProductSituation product = value.product();
        if (product.knockedOut()) return "Die Knock-out-Schwelle ist erreicht, der Schein ist verfallen.";
        Double knockOut = value.toKnockOut();
        if (knockOut != null) return knockOut < CLOSE ? "Vorsicht: Bis zum Knock-out fehlen nur noch " + DailyText.percent(knockOut) + "." : "Bis zum Knock-out sind es " + DailyText.percent(knockOut) + ".";
        if (!value.type().leveraged() || !value.advice().isEmpty()) return "";
        return toProfit(value, on).or(() -> toStrike(value)).orElse("");
    }

    /** What a day without a move takes from the value, in percent; null when it is unknown or not worth a sentence. */
    private static Double loss(DailyInputs.Value value) {
        if (!value.type().leveraged() || value.toKnockOut() != null) return null;
        return value.product().lossPerDayShare().map(share -> share.doubleValue() * 100).filter(loss -> loss >= SMALL_LOSS).orElse(null);
    }

    /** What the underlying has to do until the last day for the purchase to pay. */
    private static Optional<String> toProfit(DailyInputs.Value value, String on) {
        if (!value.held() || on.isEmpty() || value.end() == null) return Optional.empty();
        return value.product().breakEven().map(ProductSituation.Level::move).map(move -> {
            double percent = move.doubleValue() * 100;
            boolean rises = value.type().gainsWhenUnderlyingRises();
            if (Math.abs(percent) < DailyText.STILL) return "Bis zum letzten Tag darf " + on + " nicht " + (rises ? "fallen" : "steigen") + ", sonst machst du Verlust.";
            return percent > 0 == rises ? "Bis zum letzten Tag muss " + on + " noch " + DailyText.percent(percent) + (rises ? " steigen" : " fallen") + ", damit du im Plus bist."
                    : "Bis zum letzten Tag darf " + on + " noch " + DailyText.percent(percent) + (rises ? " fallen" : " steigen") + ", ohne dass du Verlust machst.";
        });
    }

    /** The same without a purchase price: where the strike is. */
    private static Optional<String> toStrike(DailyInputs.Value value) {
        return value.product().strike().map(ProductSituation.Level::move).map(BigDecimal::doubleValue).map(move -> {
            boolean rises = value.type().gainsWhenUnderlyingRises();
            return move > 0 == rises ? "Der Kurs muss noch " + DailyText.percent(move * 100) + (rises ? " steigen" : " fallen") + ", bis der Schein im Geld ist."
                    : "Er liegt im Geld, der Basispreis ist " + DailyText.percent(move * 100) + " entfernt.";
        });
    }

    /** Whether it is time to think about the next product; with a barrier only the last weeks count, a product without an end has none. */
    private static boolean ending(long daysLeft, ProductType type) {
        return type.leveraged() && daysLeft <= (type.hasBarrier() ? CHANGE_DUE : CHANGE_AHEAD);
    }

    /** What the time left costs and asks for, in one sentence; empty when it is nothing to talk about. */
    private static String time(long daysLeft, ProductType type, Double loss) {
        boolean ending = ending(daysLeft, type);
        if (ending && daysLeft < 0) return "Er ist abgelaufen.";
        String costs = loss == null ? "" : "Jeder Tag ohne Bewegung kostet etwa " + DailyText.percent(loss) + " vom Wert";
        if (ending && daysLeft <= CHANGE_DUE) {
            return costs.isEmpty() ? "Ein Wechsel in einen Schein mit längerer Laufzeit steht an, denn jetzt schmilzt der Zeitwert schnell."
                    : costs + ", deshalb steht ein Wechsel in einen Schein mit längerer Laufzeit an.";
        }
        if (ending) return (costs.isEmpty() ? "Der" : costs + ", der") + " Wechsel in einen Schein mit längerer Laufzeit rückt näher.";
        return costs.isEmpty() ? "" : costs + ".";
    }

    private void quiet(List<DailyInputs.Value> values) {
        if (values.isEmpty() && in.values().isEmpty()) {
            draft.say(DailyFact.of(DailySection.MINE, "Auf deiner Watchlist und im Depot steht noch kein Wert, über den es etwas zu berichten gäbe.", weight--), 5);
            return;
        }
        long known = values.stream().filter(value -> value.move(in.kind()) != null).count();
        draft.say(DailyFact.of(DailySection.MINE, "Deine Werte", known == 0 ? "Zu deinen Werten liegen gerade keine Kurse vor."
                : "Bei deinen Werten gab es nichts Auffälliges.", weight--), 5);
    }

    static String kind(ProductType type) {
        return type == ProductType.UNKNOWN ? "Schein" : type.label();
    }

    private static String sentence(String text) {
        String cut = text.strip();
        return cut.isEmpty() || ".!?".indexOf(cut.charAt(cut.length() - 1)) >= 0 ? cut : cut + ".";
    }
}
