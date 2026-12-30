package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import demo.ui.fx.DemoDesk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The radar in the running program: what stands there right after the start and what an advisor gets to know. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PullbackInTheDemoTest {
    private static final Duration LONG = Duration.ofSeconds(40);

    @TempDir Path home;

    @Test void rightAfterTheStartTheFallsStandThereWithTheirReasons() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            PullbackRadar radar = desk.services().find(PullbackRadar.class).orElseThrow();
            PullbackList today = radar.await(PullbackUniverse.USA, PullbackSpan.TODAY, 15, LONG);
            assertEquals(PullbackList.State.READY, today.progress().state());
            assertEquals(60, today.progress().read(), "nobody may see an empty list and be told that this is all");

            Set<CauseKind> kinds = EnumSet.noneOf(CauseKind.class);
            int reasons = 0;
            for (PullbackSpan span : List.of(PullbackSpan.THREE_DAYS, PullbackSpan.WEEK, PullbackSpan.MONTH)) {
                for (Pullback row : radar.await(PullbackUniverse.USA, span, 15, LONG).rows()) {
                    if (row.finding().state() != CauseFinding.State.FOUND) continue;
                    reasons++;
                    kinds.add(row.finding().causes().getFirst().kind());
                }
            }
            assertTrue(reasons >= 8 && kinds.size() >= 6, reasons + " reasons of the kinds " + kinds);

            // At half past eleven Germany is open, and one of its shares has just lowered its outlook.
            String list = desk.call("pullback_list", Map.of());
            assertTrue(list.startsWith("Rücksetzer Deutschland, heute (Kurse vom Mo 02.03.)"), list);
            assertTrue(list.contains("1. Demo Chemie AG") && list.contains("Grund: Ausblick gesenkt; „"), list);

            String why = desk.call("pullback_explain", Map.of("security", "Demo Chemie"));
            for (String part : List.of("−4,1 % heute", "Zerlegung in Prozentpunkten", "(Demo-Nachrichten, 02.03., 07:35 Uhr)", "Dafür spricht:", "Dagegen spricht:", "Einstiegszone", "Einschätzung: ")) {
                assertTrue(why.contains(part), part + "\n---\n" + why);
            }

            // A warrant does not fall for reasons of its own.
            String warrant = desk.call("pullback_explain", Map.of("security", "DEMO01"));
            assertTrue(warrant.contains("; betrachtet wird diese Aktie."), warrant);
            assertTrue(assertThrows(IllegalArgumentException.class, () -> desk.call("pullback_explain", Map.of("security", "Gibt es nicht"))).getMessage().contains("Gibt es nicht"));
            assertTrue(desk.call("pullback_review", Map.of()).startsWith("Der Nutzer hat noch keinen Rücksetzer"));
        }
    }
}
