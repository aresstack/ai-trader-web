package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.control.MenuItem;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * "Im Forschungslabor fragen" in the right-click menu of every security: the ready questions about just this one. A window
 * that is open turns to it, one that opens for it begins with it. JavaFX thread.
 */
final class AskLab {
    /** Among the entries that ask somebody, in front of the advisors, see {@link InstrumentActions#register}. */
    private static final int ORDER = 550;

    /** The windows and what they are to begin with, by the id of the perspective they are in: each has at most one. */
    private final Map<String, Consumer<Instrument>> windows = new HashMap<>();
    private final Map<String, Instrument> first = new HashMap<>();

    void register(ResearchServices services) {
        services.find(InstrumentActions.class).ifPresent(actions -> actions.register("lab", ORDER, target -> {
            MenuItem ask = new MenuItem("Im Forschungslabor fragen");
            ask.setId("lab-about");
            ask.setOnAction(event -> services.find(ActiveDesk.class).ifPresent(front -> ask(front.get(), target.instrument())));
            return List.of(MenuTips.tip(ask, "Fragen, die das Programm aus früheren Kursen beantwortet, zum Beispiel wie tief der Kurs fällt, bevor er dreht"));
        }));
    }

    void ask(FxWorkspace workspace, Instrument instrument) {
        String perspective = workspace.state().perspectiveId();
        Consumer<Instrument> window = windows.get(perspective);
        if (window == null) first.put(perspective, instrument);
        else window.accept(instrument);
        workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.LAB));
    }

    /** @param window shows the questions about a security; called at once when it was opened for one */
    Subscription window(FxWorkspace workspace, Consumer<Instrument> window) {
        String perspective = workspace.state().perspectiveId();
        windows.put(perspective, window);
        Instrument asked = first.remove(perspective);
        if (asked != null) window.accept(asked);
        return () -> windows.remove(perspective, window);
    }
}
