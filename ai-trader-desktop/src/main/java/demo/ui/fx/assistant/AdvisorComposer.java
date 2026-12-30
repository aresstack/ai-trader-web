package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.workspace.PanelKind;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * What the next question to an advisor is about, gathered from the whole program: the things the user attached
 * (a right-click in a chart: ask the advisor) and the window the user worked in last. The advisor window shows
 * the attachments at its input field and offers questions that fit; any window can attach something here
 * without knowing the advisor window. All on the UI thread.
 *
 * <p>The window worked in last is never the advisor window itself: a click into the input field or on a
 * suggestion must not change what the suggestions are about.</p>
 */
public final class AdvisorComposer {
    private static final AdvisorComposer SHARED = new AdvisorComposer();

    /** A window the user works in, as an advisor needs it to find it: id, kind and the security it shows. */
    public record View(String panelId, PanelKind kind, String instrument) {
        /** The window as an attachment, so that a question about "this window" says which one. */
        public AdvisorAttachment attachment() {
            boolean named = instrument != null && !instrument.isBlank();
            return new AdvisorAttachment("Fenster", named ? kind.label() + " " + instrument : kind.label(),
                    "Fenster " + panelId + " (" + kind.label() + ")" + (named ? " · zeigt " + instrument : "")
                            + " · das Fenster, in dem der Nutzer zuletzt gearbeitet hat; view_read liest, was es zeigt.");
        }
    }

    private final ObservableList<AdvisorAttachment> attached = FXCollections.observableArrayList();
    private final List<Runnable> viewListeners = new CopyOnWriteArrayList<>();
    private final StringProperty asked = new SimpleStringProperty("");
    private Runnable opener = () -> { };
    private Function<String, Optional<View>> views = id -> Optional.empty();
    private String lastPanel;

    public static AdvisorComposer get() {
        return SHARED;
    }

    /** @param opener brings the advisor window on screen, wherever the user keeps it */
    public void setOpener(Runnable opener) {
        this.opener = opener == null ? () -> { } : opener;
    }

    /** @param views what a window id stands for right now; empty once the window is gone */
    public void setViews(Function<String, Optional<View>> views) {
        this.views = views == null ? id -> Optional.empty() : views;
    }

    /**
     * Hands something to the advisor in front: it lies at the input field until the question is sent or the
     * user takes it away, and the advisor window comes on screen. The same thing is attached once.
     */
    public void attach(AdvisorAttachment attachment) {
        attach(attachment, "");
    }

    /** The same for a certain advisor, e.g. the one who gives the lesson the question is about: they come to the front. */
    public void attach(AdvisorAttachment attachment, String advisorId) {
        if (!attached.contains(attachment)) attached.add(attachment);
        asked.set("");
        asked.set(advisorId);
        opener.run();
    }

    /** Id of the advisor something was attached for last; empty when it is for whoever is in front. */
    public ReadOnlyStringProperty asked() {
        return asked;
    }

    /** Brings the advisor window on screen without attaching anything; its questions fit the window worked in last. */
    public void open() {
        opener.run();
    }

    /** What is attached to the next question; the advisor windows show it and empty it when it is sent. */
    public ObservableList<AdvisorAttachment> attached() {
        return attached;
    }

    /** Takes what is attached for a message that is being sent. */
    public List<AdvisorAttachment> take() {
        List<AdvisorAttachment> taken = new ArrayList<>(attached);
        attached.clear();
        return taken;
    }

    /** The user pressed the mouse in this window or brought it to the front. */
    public void worksIn(String panelId, PanelKind kind) {
        if (kind == PanelKind.ASSISTANT || panelId == null || panelId.equals(lastPanel)) return;
        lastPanel = panelId;
        viewListeners.forEach(Runnable::run);
    }

    /** The window was closed; it is no longer what the user works in. */
    public void closed(String panelId) {
        if (panelId == null || !panelId.equals(lastPanel)) return;
        lastPanel = null;
        viewListeners.forEach(Runnable::run);
    }

    /** The window the user worked in last before turning to the advisor, if it is still there. */
    public Optional<View> lastView() {
        return lastPanel == null ? Optional.empty() : views.apply(lastPanel);
    }

    /** Called when another window became the one worked in last. */
    public AutoCloseable onViewChanged(Runnable listener) {
        viewListeners.add(listener);
        return () -> viewListeners.remove(listener);
    }

    /** Forgets attachments and the last window; for tests. */
    public void clear() {
        attached.clear();
        lastPanel = null;
        viewListeners.forEach(Runnable::run);
    }
}
