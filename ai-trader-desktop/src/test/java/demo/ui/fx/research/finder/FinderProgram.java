package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.DemoDesk;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;

/** The running program with a user in front of the two finder windows, for the tests of these windows. */
abstract class FinderProgram {
    static final String SHARE = "DEMO-ARVX";
    @TempDir static Path home;
    static DemoDesk desk;
    final List<String> opened = new ArrayList<>();

    @BeforeAll static void start() throws Exception {
        desk = DemoDesk.open(home, "2026-03-02T15:00:00Z");
        onFx(() -> {
            desk.stage().setWidth(1920);
            desk.stage().setHeight(1080);
            return null;
        });
        suggestions(true);
    }

    @AfterAll static void stop() throws Exception {
        desk.close();
    }

    @AfterEach void closeWindows() throws Exception {
        for (String panel : opened) desk.run(new WorkspaceCommand.ClosePanel(panel));
        onFx(() -> {
            FinderDesk shared = desk.services().find(FinderDesk.class).orElseThrow();
            Instrument share = desk.instrument(SHARE);
            shared.endErrand(share);
            shared.say(share, com.aresstack.aitrader.application.finder.Opinion.usual(View.RISES));
            shared.kinds(FinderKind.WARRANTS, share, Kinds.offered(FinderKind.WARRANTS).getFirst());
            shared.kinds(FinderKind.CERTIFICATES, share, Kinds.offered(FinderKind.CERTIFICATES).getFirst());
            return null;
        });
    }

    // ── The user ──────────────────────────────────────────────

    /** The tests of the suggestions turn to them once; the window itself begins with the whole list. */
    static void suggestions(boolean wanted) throws Exception {
        onFx(() -> {
            FinderDesk shared = desk.services().find(FinderDesk.class).orElseThrow();
            for (FinderKind kind : FinderKind.values()) shared.criteria(kind, !wanted);
            return null;
        });
    }

    String open(PanelKind kind, Instrument instrument) throws Exception {
        String panel = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(kind, instrument, null));
        opened.add(panel);
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        return panel;
    }

    static ProductFinderView view(String panel) {
        return (ProductFinderView) desk.stage().getScene().getRoot().lookup("#finder-" + panel);
    }

    /** Waits until the search has answered what was said last, and gives what the window shows. */
    static List<ProductRow> found(String panel) throws Exception {
        await("the search has finished", () -> onFx(() -> view(panel) != null && view(panel).settled()));
        return onFx(() -> view(panel).table().lines());
    }

    static <T> T in(String panel, java.util.function.Function<ProductFinderView, T> question) throws Exception {
        return onFx(() -> question.apply(view(panel)));
    }

    static boolean is(String panel, java.util.function.Predicate<ProductFinderView> question) throws Exception {
        return onFx(() -> question.test(view(panel)));
    }

    static void type(String panel, String field, String text) throws Exception {
        onFx(() -> {
            TextField target = (TextField) view(panel).lookup("#" + field);
            target.requestFocus();
            target.setText(text);
            target.fireEvent(new javafx.event.ActionEvent());
            return null;
        });
    }

    static String text(String panel, String field) throws Exception {
        return onFx(() -> view(panel).lookup("#" + field) instanceof SayField said ? said.says() : view(panel).lookup("#" + field) instanceof TextField input ? input.getText() : ((Label) view(panel).lookup("#" + field)).getText());
    }

    static void press(String panel, String button) throws Exception {
        await(button + " can be pressed", () -> onFx(() -> !view(panel).lookup("#" + button).isDisabled()));
        onFx(() -> {
            ((ButtonBase) view(panel).lookup("#" + button)).fire();
            return null;
        });
    }

    static void mouse(Node node, javafx.event.EventType<MouseEvent> kind, Point2D inside) {
        Point2D at = node.localToScene(inside);
        node.fireEvent(new MouseEvent(kind, at.getX(), at.getY(), at.getX(), at.getY(), MouseButton.PRIMARY, 1, false, false, false, false, kind != MouseEvent.MOUSE_RELEASED, false, false, false, false, false, null));
    }

    static List<String> labels(Parent parent) {
        List<String> texts = new ArrayList<>();
        for (Node child : parent.getChildrenUnmodifiable()) {
            if (!child.isVisible()) continue;
            if (child instanceof javafx.scene.control.Labeled label && label.getText() != null && !label.getText().isBlank()) texts.add(label.getText());
            if (child instanceof Parent more) texts.addAll(labels(more));
        }
        return texts;
    }
}
