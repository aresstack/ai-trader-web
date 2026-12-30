package demo.ui.fx.research.background;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.BackgroundRefusal;
import com.aresstack.aitrader.application.background.BackgroundTask;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ResearchViews;
import demo.ui.fx.whiteboard.WhiteboardDesk;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shared way to ask a language model is there for every feature, and the user learns when it begins and ends. */
class BackgroundFeatureTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T07:00:00Z"), ZoneOffset.UTC);

    @TempDir Path folder;

    @AfterEach void nobodyDraws() {
        WhiteboardDesk.artist(null);
    }

    @Test
    void withoutAChosenModelEveryQuestionIsAnsweredWithTheReason() {
        try (ResearchServices services = new ResearchServices()) {
            BackgroundFeature.install(new ResearchSetup(new TradingEnvironment(TradingMode.DEMO, CLOCK, Runnable::run), folder, null, null, services, new ResearchViews()));

            BackgroundModel background = services.find(BackgroundModel.class).orElseThrow();
            BackgroundRefusal refusal = assertThrows(BackgroundRefusal.class, () -> background.ask(BackgroundTask.of("Tagesbericht", "Fasse zusammen.", "Kurse")));
            assertEquals(BackgroundRefusal.Reason.NO_MODEL, refusal.reason());
            assertEquals("Es ist noch kein Sprachmodell eingerichtet. Über das Zahnrad oben im Assistenten wählst du Adresse und Modell.", refusal.getMessage());
            assertTrue(services.find(com.aresstack.aitrader.application.tools.DeskToolbox.class).orElseThrow().find("ai_costs").isPresent());
        }
    }

    @Test
    void theUserIsToldWhatItIsForWhatItMayCostAndWhereToChangeIt() {
        Notifications notifications = new Notifications();
        BackgroundNotices notices = new BackgroundNotices(notifications, CLOCK);
        List<String> opened = new java.util.ArrayList<>();

        notices.begins(new BackgroundModel.Limits(true, 10), "Nachrichten übersetzen");
        notices.limitReached(new BackgroundModel.Limits(true, 10), "Tagesbericht");
        // Named only once the window stands; the notices before work all the same.
        notices.settings(() -> opened.add("settings"));

        Notice limit = notifications.recent().get(0);
        assertEquals("Tagesgrenze der KI erreicht", limit.title());
        assertEquals("Für „Tagesbericht“ reichen die 10 US-Cent von heute nicht mehr. Deine Berater antworten weiter.", limit.text());
        Notice begin = notifications.recent().get(1);
        assertEquals("Die KI hilft jetzt im Hintergrund", begin.title());
        assertEquals("Gerade: Nachrichten übersetzen. Alles zusammen kostet höchstens 10 US-Cent am Tag.", begin.text());
        assertEquals(List.of("Ändern"), begin.actions().stream().map(Notice.Action::label).toList());
        begin.actions().getFirst().run().run();
        limit.open().run();
        assertEquals(List.of("settings", "settings"), opened);
    }
}
