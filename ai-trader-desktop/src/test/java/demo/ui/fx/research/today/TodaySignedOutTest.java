package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.cards.DepotCard;
import com.aresstack.aitrader.application.today.cards.EventsCard;
import com.aresstack.aitrader.application.today.cards.MarketsCard;
import com.aresstack.aitrader.application.today.cards.NewsCard;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.DemoMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The start page of somebody who has not signed in yet, on a computer that never was; and what the login adds to it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TodaySignedOutTest {
    @TempDir Path home;

    /** The very first start, so the start page is what stands there. */
    private DemoDesk signedOut() throws Exception {
        System.setProperty(DemoMode.LOGIN_PROPERTY, "later");
        try {
            return DemoDesk.start(home, "2026-03-02T11:30:00Z");
        } finally {
            System.clearProperty(DemoMode.LOGIN_PROPERTY);
        }
    }

    private static TodayPage page(DemoDesk desk) {
        return desk.stage().getScene().getRoot().lookup(".today") instanceof TodayPage page ? page : null;
    }

    private static List<String> filled(DemoDesk desk) {
        TodayPage page = page(desk);
        return page == null ? List.of() : page.frames().stream().filter(card -> card.shown().content().visible()).map(CardFrame::key).toList();
    }

    @Test void thePageTellsWhatIsThereWithoutTheBankAndTheLoginFillsTheRest() throws Exception {
        System.setProperty("aitrader.speech", "off");
        try (DemoDesk desk = signedOut()) {
            await("news, dates, markets and the practice account are there",
                    () -> onFx(() -> filled(desk).containsAll(List.of(MarketsCard.KEY, NewsCard.KEY, EventsCard.KEY, DepotCard.PRACTICE))));
            assertFalse(onFx(() -> filled(desk).contains(DepotCard.KEY)), "the depot of the bank can only be read there");
            await("nothing waits for the login", () -> onFx(() -> page(desk).frames().stream().noneMatch(card -> card.shown().loading())));
            List<String> before = onFx(() -> filled(desk));
            desk.login();
            await("the login adds the depot and takes nothing away",
                    () -> onFx(() -> filled(desk).contains(DepotCard.KEY) && filled(desk).containsAll(before)));
            await("the markets have their course", () -> onFx(() -> page(desk).frames().stream().filter(card -> card.key().equals(MarketsCard.KEY))
                    .anyMatch(card -> card.shown().content().lines().stream().anyMatch(line -> line.course() != null && line.text().contains("Index")))));
        }
    }
}
