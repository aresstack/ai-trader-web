package com.aresstack.aitrader.application.background;

import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.background.BackgroundModel.Answer;
import com.aresstack.aitrader.application.background.BackgroundModel.Kept;
import com.aresstack.aitrader.application.background.BackgroundModel.Limits;
import com.aresstack.aitrader.application.background.BackgroundModel.State;
import com.aresstack.aitrader.application.background.BackgroundRefusal.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The program may ask a language model by itself, but never for more than the user allows for a day. */
class BackgroundModelTest {
    private static final Instant MORNING = Instant.parse("2026-12-30T07:00:00Z");

    /** Every answer costs a cent; the price list says at most two cents for the tasks below. */
    private static class Model implements PlainModel {
        final List<Question> asked = Collections.synchronizedList(new ArrayList<>());
        volatile Offer offer = new Offer("fast/one", new ModelPrice(0, 20), "");
        volatile Reply reply = new Reply("Fertig.", 100, 10, 0.01);
        volatile RuntimeException failure;
        volatile CountDownLatch hold;
        final CountDownLatch entered = new CountDownLatch(1);

        @Override public Offer offer(boolean thorough) {
            return offer;
        }

        @Override public Reply ask(Question question, BooleanSupplier cancelled) {
            asked.add(question);
            entered.countDown();
            try {
                if (hold != null) assertTrue(hold.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
            if (failure != null) throw failure;
            return reply;
        }
    }

    private static final class Time extends Clock {
        volatile Instant now = MORNING;

        @Override public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }

    private static final class Disk implements BackgroundModel.Store, BackgroundModel.Shelf {
        volatile State state = new State(new Limits(true, 4), false, List.of());
        final Map<String, Kept> answers = new HashMap<>();

        @Override public State load() {
            return state;
        }

        @Override public void save(State next) {
            state = next;
        }

        @Override public synchronized Optional<Kept> find(String question) {
            return Optional.ofNullable(answers.get(question));
        }

        @Override public synchronized void keep(String question, Kept answer) {
            answers.put(question, answer);
        }
    }

    private final Model model = new Model();
    private final Disk disk = new Disk();
    private final Time time = new Time();
    private final List<String> told = Collections.synchronizedList(new ArrayList<>());
    private BackgroundModel service = open();

    private BackgroundModel open() {
        return new BackgroundModel(model, disk, disk, new BackgroundModel.Teller() {
            @Override public void begins(Limits limits, String purpose) {
                told.add(purpose + " beginnt, höchstens " + limits.centsPerDay());
            }

            @Override public void limitReached(Limits limits, String purpose) {
                told.add(purpose + " an der Grenze " + limits.centsPerDay());
            }
        }, time);
    }

    @AfterEach
    void close() {
        service.close();
    }

    /** At most a thousand tokens of answer: two cents. */
    private static BackgroundTask task(String material) {
        return BackgroundTask.of("Nachrichten übersetzen", "Übersetze.", material).answer(1000);
    }

    @Test
    void theAnswerComesWithWhatItCostAndIsBookedUnderItsPurpose() {
        assertEquals(2, service.quote(task("eins")).cents(), 1e-9);
        assertTrue(service.quote(task("eins")).possible());

        Answer answer = service.ask(task("eins"));

        assertEquals("Fertig.", answer.text());
        assertEquals("fast/one", answer.model());
        assertEquals(1, answer.cents(), 1e-9);
        assertFalse(answer.estimated());
        assertEquals(new PlainModel.Question("Übersetze.", "eins", 1000, false), model.asked.getFirst());
        assertEquals(List.of(new Spending.Item("Nachrichten übersetzen", true, 1, 0.01, false)), service.today().items());
        assertEquals(service.today(), disk.state.days().getFirst(), "and it is still known after a restart");
    }

    @Test
    void theLimitStopsWhatCouldGoBeyondItAndTheUserIsToldOnceADay() {
        for (String each : List.of("eins", "zwei", "drei")) service.ask(task(each));
        // Three cents are spent; the next one could cost two and four are allowed.
        BackgroundRefusal refusal = assertThrows(BackgroundRefusal.class, () -> service.ask(task("vier")));
        assertEquals(Reason.LIMIT, refusal.reason());
        assertEquals("Die Tagesgrenze von 4 US-Cent für die KI im Hintergrund reicht für heute nicht mehr. Ändern kannst du sie in den Einstellungen unter „Berater“.",
                refusal.getMessage());
        assertThrows(BackgroundRefusal.class, () -> service.ask(task("fünf")));
        assertEquals(refusal.getMessage(), service.quote(task("vier")).obstacle());
        assertEquals(3, model.asked.size());
        assertEquals(List.of("Nachrichten übersetzen beginnt, höchstens 4", "Nachrichten übersetzen an der Grenze 4"), told);

        // A short answer still fits: at most half a cent.
        service.ask(task("sechs").answer(250));
        assertEquals(4, model.asked.size());

        time.now = MORNING.plus(Duration.ofDays(1));
        assertEquals(0, service.today().cents(), 1e-9);
        service.ask(task("vier"));
        assertEquals(List.of(LocalDate.of(2026, 12, 31), LocalDate.of(2026, 12, 30)), service.recent(10).stream().map(Spending::day).toList());
    }

    @Test
    void twoQuestionsAtTheSameTimeDoNotPassTheLimitTogether() throws Exception {
        disk.state = new State(new Limits(true, 3), true, List.of());
        service.close();
        service = open();
        model.hold = new CountDownLatch(1);

        CompletableFuture<Answer> running = service.later(task("eins"));
        assertTrue(model.entered.await(10, TimeUnit.SECONDS));
        // Nothing is booked yet, but the running question may still cost two of the three cents.
        assertEquals(0, service.today().cents(), 1e-9);
        assertEquals(Reason.LIMIT, assertThrows(BackgroundRefusal.class, () -> service.ask(task("zwei"))).reason());

        model.hold.countDown();
        running.get(10, TimeUnit.SECONDS);
        model.hold = null;
        // It cost only one, so there is room again.
        service.ask(task("zwei"));
        assertEquals(2, service.today().cents(), 1e-9);
    }

    @Test
    void aFailedQuestionGivesItsShareOfTheLimitBack() {
        model.failure = new AdvisorModelException("Der Dienst bremst gerade.");
        for (int attempt = 0; attempt < 5; attempt++) {
            BackgroundRefusal refusal = assertThrows(BackgroundRefusal.class, () -> service.ask(task("eins")));
            assertEquals(Reason.FAILED, refusal.reason());
            assertEquals("Der Dienst bremst gerade.", refusal.getMessage());
        }
        assertEquals(0, service.today().cents(), 1e-9);
        model.failure = null;
        assertEquals("Fertig.", service.ask(task("eins")).text());
        model.reply = new PlainModel.Reply("  ", 10, 0, 0);
        assertEquals(Reason.FAILED, assertThrows(BackgroundRefusal.class, () -> service.ask(task("leer"))).reason());
    }

    @Test
    void theSameQuestionIsPaidForOnceAsLongAsTheTaskKeepsItsAnswer() {
        service.ask(task("eins"));
        Answer again = service.ask(task("eins"));
        assertTrue(again.remembered());
        assertEquals("Fertig.", again.text());
        assertEquals(0, again.cents(), 1e-9);
        assertEquals(0, service.quote(task("eins")).cents(), 1e-9);
        assertEquals(1, model.asked.size());

        time.now = MORNING.plus(Duration.ofHours(25));
        service.ask(task("eins"));
        assertEquals(2, model.asked.size(), "a day later the answer is no longer used");
        service.ask(task("eins").keepFor(Duration.ZERO));
        assertEquals(3, model.asked.size(), "a task that must be fresh asks every time");
    }

    @Test
    void aSecondCallerWithTheSameQuestionWaitsForTheFirst() throws Exception {
        model.hold = new CountDownLatch(1);
        CompletableFuture<Answer> first = service.later(task("eins"));
        assertTrue(model.entered.await(10, TimeUnit.SECONDS));
        CompletableFuture<Answer> second = CompletableFuture.supplyAsync(() -> service.ask(task("eins")));
        model.hold.countDown();

        assertEquals("Fertig.", first.get(10, TimeUnit.SECONDS).text());
        assertEquals("Fertig.", second.get(10, TimeUnit.SECONDS).text());
        assertEquals(1, model.asked.size());
        assertEquals(1, service.today().cents(), 1e-9);
    }

    @Test
    void whatTheUserAskedForIsCountedButNotStopped() {
        service.limit(new Limits(false, 0));
        BackgroundRefusal off = assertThrows(BackgroundRefusal.class, () -> service.ask(task("eins")));
        assertEquals(Reason.OFF, off.reason());
        assertEquals("Das Programm fragt von selbst keine KI, so ist es eingestellt. Ändern kannst du das in den Einstellungen unter „Berater“.", off.getMessage());
        assertEquals(off.getMessage(), service.quote(task("eins")).obstacle());

        assertEquals("Fertig.", service.ask(task("eins").wishedByUser()).text());
        service.note("Gespräche mit den Beratern", 0.02, false);

        assertEquals(3, service.today().cents(false), 1e-9);
        assertEquals(0, service.today().cents(true), 1e-9);
        assertEquals(List.of("Gespräche mit den Beratern", "Nachrichten übersetzen"), service.today().dearestFirst().stream().map(Spending.Item::purpose).toList());
        assertTrue(told.isEmpty(), "the user knows what they asked for: " + told);

        // What the user spent themselves leaves the program's own share alone.
        service.limit(new Limits(true, 4));
        service.ask(task("zwei"));
        assertEquals(1, service.today().cents(true), 1e-9);
        assertEquals(List.of("Nachrichten übersetzen beginnt, höchstens 4"), told);
    }

    @Test
    void theUserHearsOnlyOnceEverThatTheProgramAsksByItself() {
        service.ask(task("eins"));
        service.ask(task("zwei"));
        service.close();
        service = open();
        service.ask(task("drei").answer(250));
        assertEquals(List.of("Nachrichten übersetzen beginnt, höchstens 4"), told);
    }

    @Test
    void withoutAPriceACallCountsAsFiveCentsAndWithAPriceItIsWorkedOutFromTheTokens() {
        service.limit(new Limits(true, 10));
        model.offer = new PlainModel.Offer("own/one", ModelPrice.UNKNOWN, "");
        model.reply = new PlainModel.Reply("Fertig.", -1, -1, Double.NaN);
        assertEquals(5, service.ask(task("eins")).cents(), 1e-9);
        assertTrue(service.ask(task("zwei")).estimated());
        assertEquals(Reason.LIMIT, assertThrows(BackgroundRefusal.class, () -> service.ask(task("drei"))).reason());

        service.limit(new Limits(true, 100));
        model.offer = new PlainModel.Offer("priced/one", new ModelPrice(10, 20), "");
        model.reply = new PlainModel.Reply("Fertig.", 1000, 500, Double.NaN);
        assertEquals(2, service.ask(task("vier")).cents(), 1e-9);

        service.limit(new Limits(true, 0));
        model.offer = new PlainModel.Offer("home/one", ModelPrice.FREE, "");
        Answer gift = service.ask(task("fünf"));
        assertEquals(0, gift.cents(), 1e-9);
    }

    @Test
    void whenNobodyCanBeAskedTheReasonIsPassedOn() {
        model.offer = PlainModel.Offer.none("Es ist noch kein Sprachmodell eingerichtet.");
        BackgroundRefusal refusal = assertThrows(BackgroundRefusal.class, () -> service.ask(task("eins")));
        assertEquals(Reason.NO_MODEL, refusal.reason());
        assertEquals("Es ist noch kein Sprachmodell eingerichtet.", refusal.getMessage());
        assertEquals("Es ist noch kein Sprachmodell eingerichtet.", service.quote(task("eins")).obstacle());
        CompletionException later = assertThrows(CompletionException.class, () -> service.later(task("eins")).join());
        assertTrue(later.getCause() instanceof BackgroundRefusal);
        service.close();
        CompletionException closed = assertThrows(CompletionException.class, () -> service.later(task("eins")).join());
        assertEquals("Das Programm wird beendet.", closed.getCause().getMessage());
    }

    @Test
    void listenersHearOfEveryChange() {
        List<String> heard = new ArrayList<>();
        var subscription = service.onChange(() -> heard.add(service.limits().centsPerDay() + " " + Math.round(service.today().cents())));
        service.limit(new Limits(true, 20));
        service.limit(new Limits(true, 20));
        service.ask(task("eins"));
        subscription.close();
        service.limit(new Limits(true, 5));
        assertEquals(List.of("20 0", "20 1"), heard);
    }

    @Test
    void anAdvisorCanSayWhatItCost() {
        assertEquals("Von selbst darf das Programm höchstens 4 US-Cent am Tag ausgeben, heute sind es bisher 0 US-Cent. "
                + "Was der Nutzer selbst fragt, zählt mit, wird aber nie gestoppt.\nIn dieser Zeit wurde kein Sprachmodell gefragt.", BackgroundTools.report(service, 7));
        service.ask(task("eins"));
        service.note("Gespräche mit den Beratern", 1.234, true);
        service.note("Gespräche mit den Beratern", 0.0001, false);

        assertEquals("""
                Von selbst darf das Programm höchstens 4 US-Cent am Tag ausgeben, heute sind es bisher 1 US-Cent. Was der Nutzer selbst fragt, zählt mit, wird aber nie gestoppt.

                Mittwoch, 30. Dezember: 1,24 $
                - Gespräche mit den Beratern: etwa 1,23 $, 2 Anfragen
                - Nachrichten übersetzen: 1 US-Cent, eine Anfrage, von selbst""", BackgroundTools.report(service, 7));

        time.now = MORNING.plus(Duration.ofDays(7));
        assertTrue(BackgroundTools.report(service, 7).endsWith("In dieser Zeit wurde kein Sprachmodell gefragt."));
        service.limit(new Limits(false, 4));
        assertTrue(BackgroundTools.report(service, 8).startsWith("Das Programm fragt von selbst keine KI, so ist es eingestellt."));
    }

    @Test
    void amountsAreWordedForTheirSize() {
        assertEquals(List.of("0 US-Cent", "unter 0,1 US-Cent", "0,3 US-Cent", "2 US-Cent", "12 US-Cent", "1,20 $"),
                java.util.stream.DoubleStream.of(0, 0.04, 0.32, 2, 12.4, 120).mapToObj(Spending::words).toList());
        assertEquals("höchstens 2 US-Cent", service.quote(task("eins")).words());
        model.offer = new PlainModel.Offer("home/one", ModelPrice.FREE, "");
        assertEquals("kostenlos", service.quote(task("eins")).words());
    }
}
