package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.application.replay.ReplayDesk;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.replay.ReplayChoice;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayReveal;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.school.SchoolDesk;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.Terms;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The exercises in the whole program in demo mode: the way in through the school and through an advisor. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ReplayInProgramTest {
    @TempDir static Path home;
    private static DemoDesk desk;

    @BeforeAll static void open() throws Exception {
        System.setProperty("aitrader.speech", "off");
        desk = DemoDesk.open(home);
    }

    @AfterAll static void close() throws Exception {
        if (desk != null) desk.close();
    }

    private static ReplayDesk table() {
        return desk.services().find(ReplayDesk.class).orElseThrow();
    }

    @Test void anAdvisorOpensAnExerciseAndKnowsNoMoreThanTheUser() throws Exception {
        onFx(() -> {
            desk.stage().setWidth(1920);
            desk.stage().setHeight(1080);
            return null;
        });
        desk.services().find(SchoolDesk.class).orElseThrow().showReplay(null);
        await("the school opens", () -> Stagehand.get().window("school").isPresent());
        await("the exercises are there", () -> onFx(() -> lookup(".replay-tile") != null));
        desk.shot("replay-program-1-start.png");

        String told = desk.call("replay_start", Map.of("exercise", "ausbruch"));
        assertTrue(told.contains("Ausbruch echt oder falsch?"), told);
        await("the case is in the picture", () -> onFx(() -> lookup(".replay-main") instanceof Button main && main.isVisible() && main.getText().equals("Kaufen")));
        desk.shot("replay-program-2-case.png");
        // "Mein Handel" says whether warrants are any of the user's business.
        TraderProfiles trader = desk.services().find(TraderProfiles.class).orElseThrow();
        await("what a warrant would do stands beside the share", () -> onFx(this::besideTheShare));
        trader.change(profile -> profile.withProducts(Set.of(TraderProfile.Product.SHARE)));
        await("only the share is left", () -> !onFx(this::besideTheShare));
        trader.change(profile -> profile.withPreferred(TraderProfile.Product.WARRANT));
        await("and back again", () -> onFx(this::besideTheShare));
        onFx(() -> {
            ((Button) lookup(".replay-main")).fire();
            return null;
        });
        String running = desk.call("replay_state", Map.of());
        assertTrue(running.contains("Gekauft an Tag 0"), running);
        onFx(() -> {
            while (table().day()) { }
            return null;
        });
        ReplayReveal reveal = onFx(() -> table().table().snapshot().reveal());
        assertFalse(told.contains(reveal.name()) || running.contains(reveal.name()), "the name stays hidden until the end");
        assertTrue(desk.call("replay_state", Map.of()).contains(reveal.name()));
        Thread.sleep(4000);
        desk.shot("replay-program-3-over.png");
        onFx(() -> {
            desk.stage().setWidth(1366);
            desk.stage().setHeight(768);
            ThemeManager.get().preview(ThemeManager.get().dark() ? Theme.METAL : Theme.DARK);
            return null;
        });
        Thread.sleep(500);
        desk.shot("replay-program-4-small.png");
        onFx(() -> {
            table().open(ReplayExercise.PATTERN);
            return null;
        });
        await("a case", () -> onFx(() -> table().table().snapshot() != null));
        Thread.sleep(500);
        desk.shot("replay-program-5-small-pattern.png");

        String asked = desk.call("replay_start", Map.of("exercise", "schein-waehlen"));
        assertTrue(asked.contains("A: Basispreis"), asked);
        await("three warrants to choose from", () -> onFx(() -> lookup(".replay-offer") != null));
        desk.shot("replay-program-6-small-warrants.png");
        assertTrue(desk.call("view_read", Map.of("panel", "school")).contains("Restlaufzeit"), "an advisor reads the table the user looks at");
        onFx(() -> {
            ((Button) lookup(".replay-offer")).fire();
            return null;
        });
        await("the race is over", () -> onFx(() -> lookup(".replay-verdict") != null));
        desk.shot("replay-program-7-small-raced.png");
    }

    @Test void theLessonAgainstAWeaknessIsOneClickAway() throws Exception {
        onFx(() -> {
            desk.stage().setWidth(1920);
            desk.stage().setHeight(1080);
            return null;
        });
        desk.services().find(SchoolDesk.class).orElseThrow().showReplay(ReplayExercise.PATTERN.id());
        await("the first round", () -> onFx(() -> table().table().snapshot() != null));
        for (int i = 0; i < 10; i++) {
            for (ReplayChoice choice : onFx(() -> table().table().snapshot().choices())) {
                assertTrue(choice.equals(ReplayChoice.NONE) || Terms.of(choice.label()).isPresent(), "the lexicon does not know " + choice.label());
            }
            onFx(() -> {
                table().answer(ReplayChoice.NONE.id());
                table().next();
                return null;
            });
            await("the next case", () -> onFx(() -> table().table().snapshot() != null && !table().table().snapshot().over()));
        }
        onFx(() -> {
            table().open(null);
            return null;
        });
        await("the balance", () -> onFx(() -> link("Lektion") != null));
        assertTrue(desk.call("replay_state", Map.of()).contains("Du übersiehst Muster"));
        Thread.sleep(300);
        desk.shot("replay-program-8-weakness.png");
        onFx(() -> {
            link("Lektion").fire();
            return null;
        });
        await("the lesson begins", () -> desk.call("school_control", Map.of()).startsWith("Lektion chart/muster der Trading-Schule, läuft"));
        Thread.sleep(1500);
        desk.shot("replay-program-9-lesson.png");
        desk.call("school_control", Map.of("action", "beenden"));
    }

    private static Hyperlink link(String text) {
        return desk.stage().getScene().getRoot().lookupAll(".replay-links .hyperlink").stream().map(Hyperlink.class::cast)
                .filter(link -> link.getText().equals(text)).findFirst().orElse(null);
    }

    private boolean besideTheShare() {
        return desk.stage().getScene().getRoot().lookupAll(".replay-figures .caption").stream()
                .anyMatch(node -> node.isVisible() && node instanceof Label label && label.getText().equals("Schein"));
    }

    private static Node lookup(String style) {
        return desk.stage().getScene().getRoot().lookup(style);
    }
}
