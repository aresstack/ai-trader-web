package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.adapter.demo.app.DemoPullback;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.ModelPrice;
import com.aresstack.aitrader.application.background.PlainModel;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.KnockOutCondition;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.theme.ThemeManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the card of an alarm says beyond the price: the user's own position, the share behind a warrant, the report behind a fall. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AlertCardTest {
    @TempDir static Path home;
    private static DemoDesk program;
    private static Cards cards;

    @BeforeAll static void open() throws Exception {
        program = DemoDesk.open(home);
        cards = new Cards(program);
    }

    @AfterAll static void close() throws Exception {
        theme(Theme.METAL);
        program.close();
    }

    private static void theme(Theme theme) throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(theme);
            return null;
        });
    }

    @BeforeEach void nothingIsWatched() throws Exception {
        desk().all().stream().map(Alert::id).forEach(desk()::remove);
        await("no card is up", () -> cards.all().isEmpty());
    }

    private static AlertDesk desk() {
        return program.services().find(AlertDesk.class).orElseThrow();
    }

    /** Sets an alarm a little below the price and lets the price fall through it. */
    private static void falls(Instrument security, String to) throws Exception {
        BigDecimal price = program.price(security);
        Alert alert = desk().add(AlertRequest.below(security, null, price.multiply(new BigDecimal("0.995")).setScale(2, RoundingMode.HALF_UP)));
        await("the price is followed", () -> desk().view(alert.id()).orElseThrow().spot() != null);
        // On the venue the alarm watches, for a warrant its issuer.
        String fallen = price.multiply(new BigDecimal(to)).setScale(2, RoundingMode.HALF_UP).toPlainString();
        program.price(security, fallen);
        program.quote(desk().view(alert.id()).orElseThrow().follows(), fallen, fallen);
        cards.saying(security.name() + " unter ");
    }

    /** What the card of this security says once it says this too. */
    private static String card(Instrument security, String words) throws Exception {
        await(security.name() + " says: " + words, () -> cards.saying(security.name() + " unter ").contains(words));
        return cards.saying(security.name() + " unter ");
    }

    /** Puts another service in the place of the program's own while something is tried. */
    private static <T> void with(Class<T> type, T service, Trial trial) throws Exception {
        T own = program.services().find(type).orElseThrow();
        program.services().provide(type, service);
        try {
            trial.run();
        } finally {
            program.services().provide(type, own);
        }
    }

    private interface Trial {
        void run() throws Exception;
    }

    @Test void theAlarmOfAShareTellsHowTheOwnWarrantsStand() throws Exception {
        Instrument share = program.instrument("DEMO-A");
        falls(share, "0.98");
        String card = card(share, "Deine Positionen seit dem Kauf:");
        assertTrue(card.contains("Discount-Call 78,00 €: ") && card.contains("Discount-Call 78,00 € (Übung): "), card);
        assertTrue(card.contains(" gemeldet: "), card);
        cards.shot("alerts-card-own.png");
        theme(Theme.DARK);
        cards.shot("alerts-card-own-dark.png");
        theme(Theme.METAL);
    }

    @Test void theAlarmOfAWarrantTellsWhatItsShareDoes() throws Exception {
        Instrument warrant = program.instrument("DEMO-DC1"), share = program.instrument("DEMO-A");
        falls(warrant, "0.95");
        String card = card(warrant, "Deine Positionen seit dem Kauf:");
        assertTrue(card.contains(share.name() + ": " + AlertText.price(program.price(share), "EUR") + ", "), card);
        cards.shot("alerts-card-warrant.png");
    }

    @Test void aBarrierThatComesNearTellsWhatTheProductBrings() throws Exception {
        Instrument turbo = program.instrument("DEMO-TL1");
        Alert alert = desk().add(AlertRequest.of(turbo, null, desk().kinds().create(KnockOutCondition.KIND, Map.of("percent", "15"))));
        await(turbo.name() + " says what it brings", () -> cards.saying(" bis Knock-out").contains("Dein Turbo Long 90,00 €: "));
        String card = cards.saying(" bis Knock-out");
        assertTrue(card.matches("(?s)" + turbo.name() + " nur noch .* bis Knock-out.*Schwelle 90,00 €\\R\\R(\\d\\d:\\d\\d gemeldet: [^\\r\\n]*\\R\\R)?Dein Turbo Long 90,00 €: \\d,\\d\\d €, [+−][\\d,]+ % seit dem Kauf.*"), card);
        assertTrue(desk().find(alert.id()).orElseThrow().unseen());
        assertFalse(cards.any("Alarm gesetzt"), "that it was set is no news any more: " + cards.all());
        cards.shot("alerts-card-knockout.png");
    }

    @Test void aFallComesWithTheReportOfTheDay() throws Exception {
        Instrument share = program.instrument(DemoPullback.INSTRUMENT_ID);
        falls(share, "0.98");
        String card = card(share, "Deine Positionen seit dem Kauf:");
        assertTrue(card.matches("(?s).* heute\\R\\R06:35 gemeldet: .*" + share.name() + ".*\\R\\RDeine Positionen.*"), card);
        cards.shot("alerts-card-report.png");
        theme(Theme.DARK);
        cards.shot("alerts-card-report-dark.png");
        theme(Theme.METAL);
    }

    @Test void aForeignHeadlineBecomesGermanOnTheCard() throws Exception {
        Instrument share = program.instrument("DEMO-A");
        BackgroundModel model = new BackgroundModel(new PlainModel() {
            @Override public Offer offer(boolean thorough) {
                return new Offer("Demo-Modell", ModelPrice.FREE, "");
            }

            @Override public Reply ask(Question question, BooleanSupplier cancelled) {
                return new Reply("1|Demo Industrie AG legt Zahlen vor", 10, 10, 0);
            }
        }, new BackgroundModel.Store() {
            @Override public BackgroundModel.State load() {
                return BackgroundModel.State.fresh();
            }

            @Override public void save(BackgroundModel.State state) {
            }
        }, BackgroundModel.Shelf.none(), BackgroundModel.Teller.silent(), Clock.systemUTC());
        NewsInGerman german = new NewsInGerman(() -> model, NewsInGerman.Store.none(), Clock.systemUTC());
        with(NewsInGerman.class, german, () -> {
            falls(share, "0.97");
            assertTrue(card(share, "gemeldet: Demo Industrie AG legt Zahlen vor").contains(" heute"));
        });
        german.close();
        model.close();
    }

    @Test void aFallWithoutAReportGetsTheReasonThePullbackRadarFinds() throws Exception {
        Instrument share = program.instrument("DEMO-T1");
        LocalDate[] day = {LocalDate.of(2026, 2, 27)};
        PullbackRadar own = program.services().find(PullbackRadar.class).orElseThrow();
        PullbackRadar radar = (PullbackRadar) Proxy.newProxyInstance(PullbackRadar.class.getClassLoader(), new Class<?>[] {PullbackRadar.class}, (proxy, method, arguments) ->
                method.getName().equals("explain") ? Optional.of(explained(share, day[0])) : method.invoke(own, arguments));
        with(PullbackRadar.class, radar, () -> {
            falls(share, "0.95");
            Thread.sleep(1500);
            assertFalse(cards.any("Grund: "), "that was the day before");
            nothingIsWatched();
            day[0] = LocalDate.of(2026, 3, 2);
            falls(share, "0.98");
            card(share, "Grund: Die ganze Branche gibt nach.");
        });
    }

    private static PullbackCase explained(Instrument share, LocalDate day) {
        CauseFinding finding = CauseFinding.of(List.of(new PullbackCause(CauseKind.SECTOR, "Die ganze Branche gibt nach.", List.of(), 0.9)), List.of(), List.of(), Instant.now());
        PullbackStock stock = new PullbackStock("DEMO00000009", share.name(), share, program.context().overview().listings(share).getFirst(), "", "de");
        PullbackDrop drop = new PullbackDrop(-5, 40, null, 42, day.minusDays(3), day, day, -5);
        return new PullbackCase(new Pullback(stock, PullbackSpan.TODAY, drop, List.of(), null, null, finding, null, null, null, null), List.of(), null, null, List.of(), List.of(), Instant.now());
    }
}
