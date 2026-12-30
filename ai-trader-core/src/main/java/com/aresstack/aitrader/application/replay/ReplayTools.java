package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.replay.CourseFigures;
import com.aresstack.aitrader.domain.replay.OfferCourse;
import com.aresstack.aitrader.domain.replay.ReplayBalance;
import com.aresstack.aitrader.domain.replay.ReplayChoice;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayHappening;
import com.aresstack.aitrader.domain.replay.ReplayResult;
import com.aresstack.aitrader.domain.replay.ReplayReveal;
import com.aresstack.aitrader.domain.replay.ReplaySession;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import com.aresstack.aitrader.domain.replay.ReplayWarrant;
import com.aresstack.aitrader.domain.replay.SeenBar;
import com.aresstack.aitrader.domain.replay.SeenWarrant;

import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static com.aresstack.aitrader.domain.replay.ReplayWords.euros;
import static com.aresstack.aitrader.domain.replay.ReplayWords.percent;
import static com.aresstack.aitrader.domain.replay.ReplayWords.piece;
import static com.aresstack.aitrader.domain.replay.ReplayWords.price;
import static com.aresstack.aitrader.domain.replay.ReplayWords.risk;
import static com.aresstack.aitrader.domain.replay.ReplayWords.signed;

/**
 * What advisors can do with the exercises on old prices: begin one and see what the user sees.
 * Everything they are told comes from {@link ReplaySnapshot}, which holds neither the name nor the
 * date nor a later price while a case runs, so an advisor cannot give away what it does not know.
 */
public final class ReplayTools {
    private static final int BARS = 40;
    private static final long PATIENCE_SECONDS = 20;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);

    private ReplayTools() {
    }

    /**
     * @param ui   the thread the desk belongs to
     * @param show brings the exercises on screen, at this exercise or, with null, at their start page
     */
    public static void register(DeskToolbox toolbox, ReplayDesk desk, Executor ui, Consumer<String> show) {
        String ids = Arrays.stream(ReplayExercise.values()).map(exercise -> exercise.id() + " (" + exercise.title() + ")").collect(Collectors.joining(", "));
        toolbox.topic(ToolTopic.of("replay", "exercises on real courses of the past with the name hidden, for the user to practise deciding", "",
                "zeitreise", "übung", "üben", "trainier", "training", "alte kurse", "alten kursen"));
        toolbox.register(new DeskTool("replay_start",
                        "Begin an exercise on old prices for the user: a real course from the past with name and date hidden. The user "
                                + "decides, lets the days pass and sees how it went. Opens the trading school's window at the exercise; a case "
                                + "the user left in the middle continues. The user plays, not you: never decide for them. Series: " + ids + ".",
                        List.of(new DeskTool.Parameter("exercise", "Which series, by its id. Leave out to show all of them with the results so far.",
                                DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(start(desk, ui, show, text(arguments, "exercise")))))
                .register(DeskTool.of("replay_state",
                        "What the exercise on old prices shows right now: the case and its candles up to the day the user has reached, stop, "
                                + "target and position, and the results so far with one strength and one weakness. While a case runs neither "
                                + "you nor the user know the name, the date or what came next; say so if asked and never guess. Afterwards it "
                                + "tells name, date and how it went. Read it before you talk about the exercise.",
                        arguments -> DeskToolResult.text(on(ui, () -> state(desk)))));
    }

    private static String start(ReplayDesk desk, Executor ui, Consumer<String> show, String wanted) throws Exception {
        if (wanted.isBlank()) {
            show.accept(null);
            return "Die Übungen sind zu sehen.\n" + on(ui, () -> overview(desk));
        }
        ReplayExercise exercise = ReplayExercise.of(wanted).or(() -> Arrays.stream(ReplayExercise.values())
                .filter(each -> each.title().equalsIgnoreCase(wanted.strip())).findFirst())
                .orElseThrow(() -> new IllegalArgumentException("Diese Übung gibt es nicht: " + wanted + ". Es gibt "
                        + Arrays.stream(ReplayExercise.values()).map(ReplayExercise::id).collect(Collectors.joining(", ")) + "."));
        show.accept(exercise.id());
        // The first case has to be found among many courses; that takes a moment.
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(PATIENCE_SECONDS);
        while (System.nanoTime() < until) {
            String ready = on(ui, () -> {
                ReplayDesk.Table table = desk.table();
                return table.exercise() == exercise && (table.snapshot() != null || !table.problem().isEmpty()) ? state(desk) : null;
            });
            if (ready != null) return ready;
            Thread.sleep(120);
        }
        return "Die Übung „" + exercise.title() + "“ ist geöffnet, ein Verlauf wird noch gesucht. Lies gleich noch einmal mit replay_state.";
    }

    // ---- in words

    /** The table and the results as an advisor reads them. */
    static String state(ReplayDesk desk) {
        ReplayDesk.Table table = desk.table();
        if (table.exercise() == null) return "Gerade läuft kein Fall.\n" + overview(desk);
        StringBuilder text = new StringBuilder("Übung „" + table.exercise().title() + "“ (" + table.exercise().id() + "), Runde " + table.round()
                + ", Fall " + table.number() + " von " + ReplayDesk.ROUND + ".\n");
        if (table.snapshot() == null) {
            return text + (table.problem().isEmpty() ? "Der nächste Verlauf wird gerade gesucht." : table.problem()) + "\n" + results(desk.balance());
        }
        describe(table.snapshot(), text);
        if (table.experience() != null && table.snapshot().over()) text.append(table.experience().sentence(table.exercise())).append('\n');
        return text + results(desk.balance());
    }

    /** One case, from what can be seen of it and nothing else. */
    static void describe(ReplaySnapshot seen, StringBuilder text) {
        List<SeenBar> bars = seen.bars().subList(0, seen.first(seen.today()) + 1);
        CourseFigures figures = CourseFigures.ofSeen(bars);
        int now = figures.size() - 1;
        text.append("Frage: ").append(seen.question()).append('\n');
        text.append("Kurse sind umgerechnet: 100 ist der Schluss am Stichtag (Tag 0). Umsatz in Prozent des Üblichen.\n");
        text.append(seen.over() ? "Der Fall ist vorbei.\n" : seen.phase() == ReplaySession.Phase.ASKING && seen.today() == 0
                ? "Der Nutzer ist am Stichtag und hat noch nicht entschieden.\n"
                : "Heute ist Tag " + seen.today() + " von " + seen.days() + ", Schluss " + price(seen.now().close()) + ".\n");
        if (seen.span() > 0) text.append("Gefragt ist nach den letzten ").append(seen.span()).append(" Tagen vor dem Stichtag, im Chart markiert.\n");
        if (!Double.isNaN(seen.level())) text.append("Eingezeichnet ist das alte Hoch bei ").append(price(seen.level())).append(".\n");
        if (!seen.offers().isEmpty()) {
            text.append("Zur Wahl stehen drei Optionsscheine auf diese Aktie (gerechnet, keine echten):\n");
            for (SeenWarrant offer : seen.offers()) text.append(offered(offer)).append('\n');
            text.append("Gekauft wird sofort, verkauft an Tag ").append(seen.days()).append(". Richtig ist der Schein, der die Faustregeln einhält: ")
                    .append(Arrays.stream(new ProductRules.Rule[] {ProductRules.Rule.TERM, ProductRules.Rule.DELTA, ProductRules.Rule.VOLATILITY, ProductRules.Rule.SPREAD})
                            .map(rule -> rule.label() + " (" + rule.reason() + ")").collect(Collectors.joining(" ")));
            text.append(seen.over() ? "\n" : " Erkläre auf Wunsch, worauf es ankommt; wählen soll der Nutzer selbst.\n");
        } else if (!seen.choices().isEmpty()) {
            text.append("Zur Wahl: ").append(seen.choices().stream().map(ReplayChoice::label).collect(Collectors.joining(", "))).append(".\n");
        }
        if (seen.position() != null) {
            text.append("Gekauft an Tag ").append(seen.position().day()).append(" zu ").append(price(seen.position().entry()));
            if (!seen.over()) text.append(", jetzt ").append(signed(seen.position().percent())).append(" nach Gebühren (").append(risk(seen.position().risk())).append(")");
            text.append(".\n");
        }
        if (!Double.isNaN(seen.stop()) && !seen.over()) {
            text.append("Stopp ").append(price(seen.stop()));
            if (!Double.isNaN(seen.target())) text.append(", Ziel ").append(price(seen.target()));
            text.append(seen.position() == null ? " (noch Vorschlag, der Nutzer kann beides verschieben).\n" : ".\n");
        }
        if (seen.stake() != null && !seen.over()) {
            text.append("Einsatz ").append(euros(seen.stake().amount()));
            if (!Double.isNaN(seen.stake().stop())) text.append(", am Stopp ").append(signed(seen.stake().atStop()));
            if (!Double.isNaN(seen.stake().target())) text.append(", am Ziel ").append(signed(seen.stake().atTarget()));
            text.append(Double.isNaN(seen.stake().stop()) ? ".\n" : " nach Gebühren.\n");
            if (seen.stake().warrant() != null) warrant(seen, text);
        }
        if (!seen.event().isEmpty()) text.append("Heute: ").append(seen.event()).append(".\n");
        text.append("Übliche Tagesschwankung ").append(percent(figures.usualRange(now) / figures.close(now) * 100));
        for (int days : new int[] {20, 50, 200}) {
            double line = figures.average(now, days);
            if (!Double.isNaN(line)) text.append(", ").append(days).append("-Tage-Linie ").append(price(line));
        }
        text.append(", Hoch und Tief von 60 Tagen ").append(price(figures.highest(now, 60))).append(" und ").append(price(figures.lowest(now, 60))).append(".\n");
        text.append("Letzte Kerzen (Tag: Eröffnung Hoch Tief Schluss Umsatz):\n");
        for (SeenBar bar : bars.subList(Math.max(0, bars.size() - BARS), bars.size())) {
            text.append(bar.day()).append(": ").append(price(bar.open())).append(' ').append(price(bar.high())).append(' ').append(price(bar.low()))
                    .append(' ').append(price(bar.close())).append(' ').append(Math.round(bar.volume())).append('\n');
        }
        if (seen.over()) reveal(seen, text);
        else text.append("Name, Datum und der weitere Verlauf sind noch verdeckt, auch für dich. Rate nicht und tu nicht so, als wüsstest du es.\n");
    }

    /** What the window says beside the figures of the share: the same amount in a common warrant. */
    private static void warrant(ReplaySnapshot seen, StringBuilder text) {
        ReplaySnapshot.Stake stake = seen.stake();
        text.append("Dasselbe Geld in einem üblichen Optionsschein (Modellwert, ").append(kind(stake.warrant())).append("): ");
        if (seen.position() != null) text.append("jetzt ").append(signed(stake.warrant().percent())).append(", ");
        text.append("am Stopp ").append(signed(stake.warrantAt(stake.stop())));
        if (!Double.isNaN(stake.target())) text.append(", am Ziel ").append(signed(stake.warrantAt(stake.target())));
        text.append(", wenn der Kurs in ").append(stake.ahead()).append(" Tagen dort steht.\n");
    }

    private static String kind(ReplayWarrant warrant) {
        return "Basispreis " + price(warrant.strike()) + ", " + warrant.weeks() + " Wochen Restlaufzeit, Omega " + price(warrant.leverage());
    }

    private static String offered(SeenWarrant offer) {
        return offer.name() + ": Basispreis " + price(offer.strike()) + ", noch " + offer.weeks() + " Wochen, Geld " + piece(offer.bid()) + ", Brief " + piece(offer.ask())
                + " (Spanne " + percent(offer.spread()) + "), Delta " + String.format(Locale.GERMANY, "%.2f", offer.delta()) + ", Omega " + price(offer.omega())
                + ", erwartete Schwankung " + percent(offer.fluctuation());
    }

    private static void reveal(ReplaySnapshot seen, StringBuilder text) {
        ReplayReveal reveal = seen.reveal();
        ReplayResult result = reveal.result();
        text.append("Aufgelöst: ").append(reveal.name()).append(reveal.invented() ? " (erfundenes Unternehmen, erfundene Kurse)" : ", " + reveal.marketName())
                .append(", Stichtag ").append(DAY.format(reveal.days().get(seen.first(0)))).append(".\n");
        if (!reveal.offers().isEmpty()) {
            text.append("Gewählt hat der Nutzer ").append(name(seen.chosen())).append(", gepasst hätte ").append(name(reveal.answer().id())).append(". Die Aktie: ")
                    .append(signed(result.exit() / result.entry() * 100 - 100)).append(". Nach Gebühren und Spanne:\n");
            for (OfferCourse offer : reveal.offers()) {
                text.append(name(offer.id())).append(' ').append(signed(offer.percent())).append(offer.broken().isEmpty() ? ", hält alle Regeln ein" : ", verstößt gegen: "
                        + offer.broken().stream().map(ProductRules.Rule::label).collect(Collectors.joining(", "))).append('\n');
            }
        } else if (reveal.answer() != null) {
            text.append("Richtig war: ").append(reveal.answer().label()).append(". Geantwortet: ")
                    .append(seen.choices().stream().filter(choice -> choice.id().equals(seen.chosen())).map(ReplayChoice::label).findFirst().orElse("nichts")).append(".\n");
        } else if (result.bought()) {
            text.append("Ergebnis nach Gebühren ").append(signed(result.percent())).append(" (").append(risk(result.risk())).append("), ")
                    .append(switch (result.ending()) {
                        case STOPPED -> "ausgestoppt";
                        case TARGET -> "Ziel erreicht";
                        case SOLD -> "selbst verkauft";
                        default -> "bis zum letzten Tag gehalten";
                    }).append(" an Tag ").append(result.exitDay()).append(" zu ").append(price(result.exit()))
                    .append(". Einfach gehalten: ").append(signed(result.held())).append(".\n");
        } else {
            text.append("Der Nutzer hat nicht gekauft. Kaufen und halten hätte ").append(signed(result.held())).append(" gebracht.\n");
        }
        text.append(result.right() ? "Die Entscheidung war richtig" : "Die Entscheidung war nicht richtig").append(": ").append(reveal.verdict()).append(".\n");
        if (reveal.warrant() != null) {
            ReplayWarrant warrant = reveal.warrant();
            text.append("Derselbe Handel mit einem üblichen Optionsschein (Modellwert, kein echter Schein: ").append(kind(warrant)).append("): ")
                    .append(signed(warrant.percent())).append(".\n");
        }
        if (reveal.market() != null) {
            text.append("Der Markt insgesamt: ").append(signed(reveal.market().before())).append(" in den 20 Tagen davor, ")
                    .append(signed(reveal.market().after())).append(" danach.\n");
        }
        for (ReplayHappening happening : reveal.happenings()) text.append(DAY.format(happening.day())).append(": ").append(happening.text()).append('\n');
        text.append("Dazu steht im Fenster: ").append(String.join(" ", reveal.remarks())).append('\n');
    }

    private static String name(String id) {
        return id.toUpperCase(Locale.ROOT);
    }

    private static String overview(ReplayDesk desk) {
        StringBuilder text = new StringBuilder("Reihen mit je zehn Fällen:\n");
        for (ReplayExercise exercise : ReplayExercise.values()) {
            var round = desk.latestRound(exercise);
            text.append("- ").append(exercise.id()).append(", „").append(exercise.title()).append("“: ").append(exercise.summary());
            if (!round.isEmpty()) {
                text.append(" Letzte Runde: ").append(round.stream().filter(record -> record.result().right()).count()).append(" von ").append(round.size()).append(" richtig.");
            }
            text.append('\n');
        }
        return text + results(desk.balance());
    }

    private static String results(ReplayBalance balance) {
        if (balance.cases() == 0) return "Bisher ist kein Fall gespielt.";
        StringBuilder text = new StringBuilder("Bilanz über " + balance.cases() + (balance.cases() == 1 ? " Fall" : " Fälle") + ": "
                + percent(balance.right() * 100) + " richtig, per Zufall wären es " + percent(balance.chanceRight() * 100) + ".");
        if (balance.trades() > 0) {
            text.append(" Mittleres Ergebnis ").append(signed(balance.mean())).append(" je Fall, per Zufall ").append(signed(balance.chance()))
                    .append(", immer kaufen und halten ").append(signed(balance.always())).append('.');
        }
        balance.warrants().ifPresent(warrants -> text.append(" Gewählte Optionsscheine: ").append(signed(warrants.mean())).append(" je Schein, die passenden ")
                .append(signed(warrants.fitting())).append("; mehr als die Hälfte verloren bei ").append(Math.round(warrants.halved() * 100))
                .append(" %, mit den passenden bei ").append(Math.round(warrants.fittingHalved() * 100)).append(" %."));
        balance.strength().ifPresent(sentence -> text.append("\nStärke: ").append(sentence));
        balance.weakness().ifPresent(sentence -> text.append("\nSchwäche: ").append(sentence));
        balance.practise().ifPresent(exercise -> text.append(" Dazu passen die Übung „").append(exercise.title()).append("“ (replay_start mit ")
                .append(exercise.id()).append(") und die Lektion ").append(exercise.lesson()).append(" (school_start)."));
        return text.toString();
    }

    // ---- threads and arguments

    private static <T> T on(Executor ui, Supplier<T> question) throws Exception {
        CompletableFuture<T> answer = new CompletableFuture<>();
        ui.execute(() -> {
            try {
                answer.complete(question.get());
            } catch (RuntimeException failure) {
                answer.completeExceptionally(failure);
            }
        });
        return answer.get(PATIENCE_SECONDS, TimeUnit.SECONDS);
    }

    private static String text(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : String.valueOf(value).strip();
    }
}
