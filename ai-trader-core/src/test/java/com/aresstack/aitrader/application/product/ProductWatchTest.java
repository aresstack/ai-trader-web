package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.events.GuessedReport;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

import static com.aresstack.aitrader.application.product.ProductWorld.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductWatchTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** The last day of the warrant in the world. */
    private static final LocalDate END = LocalDate.of(2026, 6, 19);

    private final ProductWorld world = new ProductWorld();
    private final ProductMemory memory = ProductMemory.forgetful();
    private final List<ProductHint> hints = new ArrayList<>();
    private final List<String> settled = new ArrayList<>();
    private final List<String> prepared = new ArrayList<>();
    private UpcomingEvent report;
    private boolean online = true;
    private Instant now = NOW;
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return BERLIN; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final UpcomingEvents events = new UpcomingEvents() {
        @Override public List<UpcomingEvent> between(Instrument instrument, LocalDate from, LocalDate to) { return List.of(); }
        @Override public Optional<UpcomingEvent> nextReport(Instrument instrument) { return Optional.ofNullable(report).filter(any -> instrument.id().equals(SHARE.id())); }
        @Override public boolean reportsKnown(Instrument instrument, LocalDate to) { return true; }
        @Override public List<UpcomingEvent> market(LocalDate from, LocalDate to) { return List.of(); }
        @Override public void prepare(Instrument instrument) { prepared.add(instrument.name()); }
        @Override public AutoCloseable onChange(Runnable listener) { return () -> { }; }
    };
    /** Products of the user in another place. */
    private final List<Holdings.Held> practised = new ArrayList<>();
    private ProductWatch watch;

    @BeforeEach void trading() {
        world.tradedNow();
        world.curve = straight(world.links.get("DEMO-W").terms().orElseThrow());
        world.calendar = TradingCalendar.weekdays(BERLIN, LocalTime.of(8, 0), LocalTime.of(22, 0), Set.of());
        started();
    }

    /** The program begins, with what it kept from the time before. */
    private void started() {
        Holdings practice = new Holdings() {
            @Override public List<Held> all() { return practised; }
            @Override public Optional<String> account() { return Optional.of("practice"); }
            @Override public Subscription onChange(Runnable listener) { return () -> { }; }
        };
        watch = new ProductWatch(world.service, world.situations(clock), List.of(new ProductWatch.Depot("", Holdings.of(world.data)), new ProductWatch.Depot("Übung", practice)),
                () -> events, world.data, () -> online, new KnockOutAlarms(Optional::empty, memory), memory, world.environment(clock), new ProductWatch.Voice() {
                    @Override public void tell(ProductHint hint) { hints.add(hint); }
                    @Override public void settle(String id) { settled.add(id); }
                });
    }

    private void on(LocalDate day) {
        now = day.atTime(10, 0).atZone(BERLIN).toInstant();
        world.tradedNow();
        watch.look();
    }

    private void minutes(int count) {
        for (int minute = 0; minute < count; minute++) {
            now = now.plus(Duration.ofMinutes(1));
            watch.look();
        }
    }

    private List<String> titles() {
        List<String> titles = hints.stream().map(ProductHint::title).toList();
        hints.clear();
        return titles;
    }

    private void onAnother(String id, ProductType type, String barrier, LocalDate end) {
        Instrument product = product(id, id, id.replace("-", ""));
        world.links.put(id, link(product, terms(product, type, "110", barrier, end)));
    }

    private void quoted(String bid, String ask) {
        world.quotes.put("STU", quote(WARRANT_VENUE, bid, ask, "1.21", DataQuality.LIVE, now));
        watch.look();
    }

    // ── The last day ────────────────────────────────────────────

    @Test void theLastDayIsAnnouncedThreeTimes() {
        world.holds("DEMO-W", "300", "1.00");
        on(END.minusDays(31));
        assertEquals(List.of(), titles());
        on(END.minusDays(30));
        assertEquals(ProductHint.Topic.EXPIRY, hints.getFirst().topic());
        assertEquals("Die Aktie muss bis 19. Juni noch 20 % steigen, damit du im Plus bist.", hints.getFirst().text(), "how it stands");
        assertEquals("Dein Call auf Demo Corp läuft in 30 Tagen aus.", hints.getFirst().spoken());
        assertEquals(List.of("Noch 30 Tage: Call auf Demo Corp"), titles());
        minutes(20);
        on(END.minusDays(11));
        assertEquals(List.of(), titles(), "once is enough");
        on(END.minusDays(10));
        assertEquals(List.of("Noch 10 Tage: Call auf Demo Corp"), titles());
        started();
        on(END.minusDays(9));
        assertEquals(List.of(), titles(), "a restart changes nothing");
        on(END.minusDays(3));
        on(END);
        on(END.plusDays(1));
        assertEquals(List.of("Noch 3 Tage: Call auf Demo Corp"), titles());
    }

    @Test void whatWasMissedComesOnceAndNotThreeTimes() {
        world.holds("DEMO-W", "300", "1.00");
        on(END.minusDays(1));
        assertEquals("Dein Call auf Demo Corp läuft morgen aus.", hints.getFirst().spoken());
        assertEquals(List.of("Noch 1 Tag: Call auf Demo Corp"), titles());
        on(END);
        assertEquals(List.of(), titles());
        world.links.put("DEMO-W", call(WARRANT, "120").withTerms(terms(WARRANT, ProductType.CLASSIC_CALL, "110", null, END.plusDays(4)), Optional.empty(), NOW));
        on(END.plusDays(4));
        assertEquals(List.of("Heute letzter Tag: Call auf Demo Corp"), titles());
    }

    @Test void theUserDecidesHowEarly() {
        world.holds("DEMO-W", "300", "1.00");
        memory.change(state -> state.with(new ProductReminders(3, 0, 0, 0, false)));
        on(END.minusDays(10));
        assertEquals(List.of(), titles());
        on(END.minusDays(3));
        assertEquals(List.of("Noch 3 Tage: Call auf Demo Corp"), titles());
        memory.change(state -> state.with(new ProductReminders(10, 0, 0, 0, false)));
        minutes(1);
        assertEquals(List.of(), titles(), "a later wish does not repeat what is over");
    }

    @Test void aNewWishCountsAtOnce() {
        world.holds("DEMO-W", "300", "1.00");
        memory.change(state -> state.with(new ProductReminders(3, 0, 0, 0, false)));
        on(END.minusDays(10));
        memory.change(state -> state.with(new ProductReminders(10, 0, 0, 0, false)));
        minutes(1);
        assertEquals(List.of("Noch 10 Tage: Call auf Demo Corp"), titles());
    }

    @Test void manyAtOnceShareOneHint() {
        for (String id : List.of("DEMO-1", "DEMO-2", "DEMO-3")) {
            onAnother(id, ProductType.CLASSIC_CALL, null, END.minusDays(id.endsWith("1") ? 1 : 0));
            world.holds(id, "100", "1.00");
        }
        on(END.minusDays(2));
        assertEquals("""
                Call 110,00 $, bis 18.06.2026 (DEMO1): noch 1 Tag
                Call 110,00 $, bis 19.06.2026 (DEMO2): noch 2 Tage
                Call 110,00 $, bis 19.06.2026 (DEMO3): noch 2 Tage""", hints.getFirst().text());
        assertEquals(3, hints.getFirst().products().size());
        assertEquals(List.of("3 Scheine laufen bald aus"), titles());
    }

    @Test void aProductInTheBankAndInThePracticeAccountCountsOnce() {
        onAnother("DEMO-X", ProductType.CLASSIC_PUT, null, END);
        world.holds("DEMO-W", "300", "1.00");
        for (String id : List.of("DEMO-W", "DEMO-X")) {
            practised.add(new Holdings.Held(InstrumentRef.of(world.links.get(id).instrument()), new Holding(BigDecimal.TEN, Optional.of(BigDecimal.ONE))));
        }
        on(END.minusDays(10));
        assertEquals(List.of("Noch 10 Tage: Call auf Demo Corp", "Noch 10 Tage: Put auf Demo Corp (Übung)"), titles());
    }

    @Test void nothingIsLookedAtWhileOffline() {
        world.holds("DEMO-W", "300", "1.00");
        online = false;
        on(END.minusDays(10));
        assertEquals(List.of(), titles());
        online = true;
        on(END.minusDays(10));
        assertEquals(1, titles().size());
    }

    // ── Time value ──────────────────────────────────────────────

    @Test void timeValueThatMeltsIsToldOnceUntilItCalmsDown() {
        world.holds("DEMO-W", "300", "1.00");
        world.curve = melting(world.links.get("DEMO-W").terms().orElseThrow(), 0.014);
        on(LocalDate.of(2026, 3, 3));
        assertEquals(List.of(), titles());
        world.curve = melting(world.curve.terms(), 0.02);
        on(LocalDate.of(2026, 3, 4));
        assertEquals("Jeder Tag ohne Bewegung kostet dich etwa 6,00 €, das sind 2 % vom Wert. Der Schein läuft noch 107 Tage.", hints.getFirst().text());
        assertEquals(List.of("Zeitwert schmilzt: Call auf Demo Corp"), titles());
        world.curve = melting(world.curve.terms(), 0.014);
        on(LocalDate.of(2026, 3, 5));
        world.curve = melting(world.curve.terms(), 0.02);
        on(LocalDate.of(2026, 3, 6));
        assertEquals(List.of(), titles(), "swinging around the limit is no news");
        world.curve = melting(world.curve.terms(), 0.01);
        on(LocalDate.of(2026, 3, 9));
        world.curve = melting(world.curve.terms(), 0.02);
        on(LocalDate.of(2026, 3, 10));
        assertEquals(List.of("Zeitwert schmilzt: Call auf Demo Corp"), titles());
    }

    @Test void theNearEndAlreadySaysWhatEachDayCosts() {
        world.holds("DEMO-W", "300", "1.00");
        world.curve = melting(world.links.get("DEMO-W").terms().orElseThrow(), 0.05);
        on(END.minusDays(30));
        assertEquals(List.of("Noch 30 Tage: Call auf Demo Corp"), titles());
        on(END.minusDays(29));
        assertEquals(List.of(), titles());
    }

    @Test void theCostsOfAnEndlessProductAreNoTimeValue() {
        onAnother("DEMO-T", ProductType.TURBO_LONG, "80", null);
        world.holds("DEMO-T", "100", "1.00");
        world.curve = melting(world.links.get("DEMO-T").terms().orElseThrow(), 0.05);
        on(LocalDate.of(2026, 3, 3));
        assertEquals(List.of(), titles());
    }

    // ── Reports ─────────────────────────────────────────────────

    private static UpcomingEvent figures(LocalDate day, Double usual) {
        return new UpcomingEvent(UpcomingEvent.Type.REPORT, day, Optional.empty(), false, "Quartalszahlen", "Quartalszahlen am Donnerstag.",
                usual == null ? OptionalDouble.empty() : OptionalDouble.of(usual), Optional.empty());
    }

    @Test void figuresBeforeTheEndShowWhatTheirUsualMoveDoes() {
        onAnother("DEMO-T", ProductType.TURBO_LONG, "95", null);
        world.holds("DEMO-W", "300", "1.00");
        world.holds("DEMO-T", "100", "1.00");
        memory.change(state -> state.with(new ProductReminders(0, 0, 0, 3, false)));
        report = figures(LocalDate.of(2026, 3, 12), null);
        on(LocalDate.of(2026, 3, 8));
        assertEquals(List.of(), titles(), "four days are too early");
        on(LocalDate.of(2026, 3, 9));
        assertEquals(List.of(), titles());
        assertEquals(List.of("Demo Corp"), prepared, "how far the price usually goes is read first");
        report = figures(LocalDate.of(2026, 3, 12), 6.0);
        world.quotes.put("STU", quote(WARRANT_VENUE, "2.00", "2.02", null, DataQuality.LIVE, now));
        minutes(1);
        assertEquals("""
                Quartalszahlen am Donnerstag.
                Call 110,00 $, bis 19.06.2026 (DEMOW1): jetzt 600 €, danach bei +6 % etwa 780 €, ohne Bewegung etwa 600 €, bei −6 % etwa 420 €
                Turbo Long 95,00 $ (DEMOT): jetzt 200 €, danach bei +6 % etwa 260 €, ohne Bewegung etwa 200 €, bei −6 % Knock-out""", hints.getFirst().text());
        assertEquals(List.of("Quartalszahlen in 3 Tagen: Demo Corp"), titles());
        minutes(20);
        on(LocalDate.of(2026, 3, 11));
        assertEquals(List.of(), titles());
    }

    @Test void ofASingleProductItIsSaidHowFarTheShareHasToRise() {
        world.holds("DEMO-W", "300", "1.00");
        world.curve = melting(world.links.get("DEMO-W").terms().orElseThrow(), 0.005);
        memory.change(state -> state.with(new ProductReminders(0, 0, 0, 3, false)));
        report = figures(LocalDate.of(2026, 3, 12), null);
        on(LocalDate.of(2026, 3, 9));
        world.quotes.put("STU", quote(WARRANT_VENUE, "1.00", "1.02", null, DataQuality.LIVE, now));
        report = figures(LocalDate.of(2026, 3, 12), 6.0);
        minutes(1);
        assertEquals("""
                Quartalszahlen am Donnerstag.
                Call 110,00 $, bis 19.06.2026 (DEMOW1): jetzt 300 €, danach bei +6 % etwa 314 €, ohne Bewegung etwa 296 €, bei −6 % etwa 278 €
                Erst wenn die Aktie danach um etwa 1,5 % steigt, ist der Schein mehr wert als jetzt.""", hints.getFirst().text());
    }

    @Test void figuresAfterTheEndOrWithoutAUsualMove() {
        world.holds("DEMO-W", "300", "1.00");
        memory.change(state -> state.with(new ProductReminders(0, 0, 0, 3, false)));
        report = figures(END.plusDays(1), 6.0);
        on(END.minusDays(1));
        assertEquals(List.of(), titles(), "the product no longer lives to see them");
        report = figures(END, null);
        minutes(20);
        assertEquals("Quartalszahlen am Donnerstag.", hints.getFirst().text(), "nobody knows the usual move");
        assertEquals(List.of("Quartalszahlen morgen: Demo Corp"), titles());
    }

    @Test void figuresNobodyHasAnnouncedAreToldOnceEvenWhenTheyAreLate() {
        world.holds("DEMO-W", "300", "1.00");
        memory.change(state -> state.with(new ProductReminders(0, 0, 0, 7, false)));
        LocalDate reckoned = LocalDate.of(2026, 3, 12);
        report = GuessedReport.of(reckoned, reckoned, 6);
        on(LocalDate.of(2026, 3, 6));
        assertEquals(List.of("Quartalszahlen voraussichtlich um den 12. März: Demo Corp"), titles());
        // The day has passed without figures: they can come any day now, and that is no news.
        for (LocalDate today = reckoned.plusDays(1); today.isBefore(reckoned.plusDays(5)); today = today.plusDays(1)) {
            report = GuessedReport.of(today, reckoned, 6);
            on(today);
        }
        assertEquals(List.of(), titles());
    }

    // ── Quotes ──────────────────────────────────────────────────

    @Test void anIssuerWhoStopsBuyingIsReported() {
        world.holds("DEMO-W", "300", "1.00");
        memory.change(state -> state.with(new ProductReminders(0, 0, 0, 0, true)));
        quoted("1.20", "1.22");
        quoted(null, "1.22");
        minutes(4);
        assertEquals(List.of(), titles());
        minutes(1);
        assertEquals("Seit 09:30 Uhr gibt es bei STU keinen Geldkurs. Verkaufen geht dort gerade nicht.", hints.getFirst().text());
        assertEquals(ProductHint.Topic.QUOTES, hints.getFirst().topic());
        assertEquals(List.of("Kein Geldkurs: Call auf Demo Corp"), titles());
        minutes(60);
        assertEquals(List.of(), titles());
        assertEquals(List.of(), settled);
        quoted("1.18", "1.22");
        assertEquals(1, settled.size(), "it can be sold again");
        minutes(10);
        assertEquals(1, settled.size());
    }

    @Test void anIssuerWhoBeginsLateGetsAnHour() {
        world.holds("DEMO-W", "300", "1.00");
        quoted("0", null);
        minutes(59);
        assertEquals(List.of(), titles());
        minutes(1);
        assertEquals(List.of("Kein Geldkurs: Call auf Demo Corp"), titles());
    }

    @Test void aClosedVenueOrOneThatSaysNothingIsNoNews() {
        world.holds("DEMO-W", "300", "1.00");
        world.quotes.remove("STU");
        watch.look();
        minutes(90);
        assertEquals(List.of(), titles(), "the venue does not answer");
        now = LocalDate.of(2026, 3, 2).atTime(21, 50).atZone(BERLIN).toInstant();
        quoted("1.20", "1.22");
        quoted(null, null);
        minutes(6);
        assertEquals(1, titles().size());
        minutes(10);
        assertEquals(1, settled.size(), "nobody sells after the close anyway");
    }

    @Test void whatWasSoldNeedsNoQuotes() {
        world.holds("DEMO-W", "300", "1.00");
        quoted("1.20", "1.22");
        quoted(null, null);
        minutes(6);
        assertEquals(1, titles().size());
        world.positions = List.of();
        minutes(1);
        assertEquals(1, settled.size());
    }
}
