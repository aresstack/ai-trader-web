package demo.ui.fx.research.school;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.school.Goal;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.chart.DrawingLayer;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.present.Stagehand;
import javafx.event.Event;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** What the school does while the user simply works with the program: it notices what they can do, and offers a lesson when it helps. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SchoolOutsideLessonsTest {
    @TempDir static Path home;
    private static DemoDesk desk;

    @BeforeAll static void open() throws Exception {
        System.setProperty("aitrader.speech", "off");
        desk = DemoDesk.open(home);
        player().setAloud(false);
    }

    @AfterAll static void close() throws Exception {
        if (desk != null) desk.close();
    }

    private static School school() {
        return (School) SchoolHelp.desk().orElseThrow();
    }

    private static LessonPlayer player() {
        return (LessonPlayer) school().player().get();
    }

    private static boolean knows(Goal goal) {
        return school().schooling().progress().skills().contains(com.aresstack.aitrader.application.school.Skills.name(goal).orElseThrow());
    }

    private static List<Notice> offered(String occasion) {
        return desk.services().find(Notifications.class).orElseThrow().recent().stream().filter(notice -> notice.id().equals("school-" + occasion)).toList();
    }

    /** The user presses a key somewhere in the window; what the test does next counts as what came of it. */
    private static void touch() throws Exception {
        onFx(() -> {
            Event.fireEvent(desk.stage().getScene().getRoot(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.SHIFT, true, false, false, false));
            return null;
        });
    }

    /** Longer than the school waits after a key before it looks. */
    private static void rest() throws Exception {
        Thread.sleep(3_600);
    }

    private static HistoricalChartView chart() {
        return Stagehand.get().window("chart").flatMap(Stagehand.get()::chart).orElseThrow();
    }

    @Order(1)
    @Test void whatTheUserDoesByThemselvesIsKnown() throws Exception {
        Goal line = new Goal.Drawn(""), rsi = new Goal.IndicatorShown("rsi");
        assertFalse(knows(line));
        // An advisor draws and shows something while the user looks on.
        desk.call("chart_draw", Map.of("panel", "chart", "tool", "horizontal-line", "points", chart().chart().visibleCandles().getFirst().close().toPlainString()));
        rest();
        assertFalse(knows(line), "nothing without a click");
        touch();
        onFx(() -> {
            var candle = chart().chart().visibleCandles().getFirst();
            chart().drawings().add(Drawing.create("horizontal-line", List.of(new ChartPoint(candle.time(), candle.close().doubleValue())), DrawingStyle.DEFAULT));
            chart().showIndicator(new IndicatorSpec(IndicatorType.RSI, Map.of()));
            return null;
        });
        await("both are known", () -> knows(line) && knows(rsi));
        assertTrue(onFx(() -> chart().drawings().drawings().stream().noneMatch(DrawingLayer::passing)));
    }

    @Order(2)
    @Test void theSearchForWarrantsComesWithOneOffer() throws Exception {
        assertTrue(offered(SchoolOffers.SEARCH).isEmpty());
        touch();
        String window = Stagehand.get().open("warrants", null);
        await("the lesson is offered", () -> !offered(SchoolOffers.SEARCH).isEmpty());
        Notice offer = offered(SchoolOffers.SEARCH).getFirst();
        assertEquals("In sechs Minuten: den richtigen Optionsschein finden", offer.title());
        desk.shot("offer-search.png");
        offer.actions().getFirst().run().run();
        await("it begins", () -> player().running().isPresent());
        player().running().ifPresent(LessonRun::end);
        await("it is over", () -> player().running().isEmpty());
        Stagehand.get().close(window);
        var told = offer.time();
        touch();
        String again = Stagehand.get().open("warrants", null);
        rest();
        assertEquals(told, offered(SchoolOffers.SEARCH).getFirst().time(), "each offer comes once");
        Stagehand.get().close(again);
    }

    @Order(3)
    @Test void theFirstLossIsExplained() throws Exception {
        PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
        AccountId account = practice.broker().ownAccounts().getFirst();
        Instrument bank = desk.context().overview().search("Demo Bank").getFirst();
        Listing xetra = desk.context().overview().listings(bank).stream().filter(listing -> listing.exchangeId().equals("XETRA")).findFirst().orElseThrow();
        desk.quote(xetra, "19.98", "20.00");
        order(practice, account, xetra, OrderDraft.Side.BUY);
        await("it is bought", () -> practice.broker().held(account, bank.id()).signum() > 0);
        assertTrue(offered(SchoolOffers.LOSS).isEmpty(), "a purchase is no loss");
        desk.quote(xetra, "19.40", "19.42");
        order(practice, account, xetra, OrderDraft.Side.SELL);
        await("the loss is explained", () -> !offered(SchoolOffers.LOSS).isEmpty());
        Notice offer = offered(SchoolOffers.LOSS).getFirst();
        assertEquals("Was ist hier passiert?", offer.title());
        assertTrue(offer.text().startsWith(bank.name() + ": −") || offer.text().startsWith(bank.name() + ": -"), offer.text());
        assertEquals(Optional.of(bank.id()), Optional.ofNullable(offer.instrument()).map(Instrument::id));
        desk.shot("offer-loss.png");
    }

    private static void order(PracticeDesk practice, AccountId account, Listing listing, OrderDraft.Side side) {
        practice.broker().place(account, UUID.randomUUID().toString(), new OrderDraft(listing, side, OrderDraft.Type.MARKET, new BigDecimal("50"), null, null, null));
    }
}
