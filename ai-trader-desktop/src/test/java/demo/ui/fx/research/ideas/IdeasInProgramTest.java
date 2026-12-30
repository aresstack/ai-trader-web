package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;

/** The window "Handelsideen" in the whole running program with the invented prices. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class IdeasInProgramTest {
    @TempDir Path home;
    private DemoDesk program;

    @AfterEach void close() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        if (program != null) program.close();
    }

    private IdeasDesk desk() {
        return program.services().find(IdeasDesk.class).orElseThrow();
    }

    private void size(double width, double height) throws Exception {
        onFx(() -> {
            program.stage().setWidth(width);
            program.stage().setHeight(height);
            return null;
        });
        Thread.sleep(600);
    }

    @Test void look() throws Exception {
        program = DemoDesk.open(home);
        await("ideas", () -> !desk().ideas().board().buy().isEmpty() && !desk().ideas().progress().running());
        IdeaBoard board = desk().ideas().board();
        System.out.println("BOARD looked=" + board.looked() + " candidates=" + board.candidates() + " session=" + board.session());
        board.buy().forEach(entry -> System.out.println("BUY " + entry.idea().security().name() + " " + entry.idea().levels() + " " + entry.idea().sources() + " points=" + entry.idea().points()
                + " products=" + entry.idea().products().size() + "\n   " + entry.idea().summary() + "\n   pro=" + entry.idea().reasons().stream().map(r -> r.origin() + ":" + r.text()).toList()
                + "\n   contra=" + entry.idea().objections().stream().map(r -> r.origin() + ":" + r.text()).toList() + "\n   score=" + entry.idea().score() + "\n   checks=" + entry.idea().checks()));
        board.positions().forEach(advice -> System.out.println("HELD " + advice.position().label() + " " + advice.action() + " " + advice.sentence() + " price=" + advice.price() + " stop=" + advice.stop()));
        board.watch().forEach(watch -> System.out.println("WATCH " + watch.security().name() + " " + watch.above() + " " + watch.mark() + " " + watch.summary()));
        board.refused().forEach(refused -> System.out.println("REFUSED " + refused.security().name() + " | " + refused.rule() + " | " + refused.reason()));
        System.out.println("NOTES " + board.notes());
        String window = Stagehand.get().open(PanelKind.IDEAS, null);
        Stagehand.get().maximise(window, true);
        Thread.sleep(1500);
        size(1366, 768);
        program.shot("ideas-metal-small.png");
        size(1920, 1080);
        program.shot("ideas-metal-large.png");
        onFx(() -> {
            ThemeManager.get().preview(Theme.DARK);
            return null;
        });
        Thread.sleep(400);
        program.shot("ideas-dark-large.png");
        System.out.println(Stagehand.get().read(window, 40, 0, ""));
    }
}
