package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.workspace.PanelKind;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    /**
     * A window the user works in, as an advisor needs it to find it: id, kind and the security it shows.
     *
     * @param kind      the entry that leads to what it shows
     * @param name      what the window is called
     * @param details   what the security is where its name does not say it, e.g. the terms of a warrant; else empty
     * @param questions what one asks about this security, besides what one asks about such a window
     */
    public record View(String panelId, PanelKind kind, String name, String instrument, String details, List<Suggestions.Suggestion> questions) {
        public View(String panelId, PanelKind kind, String instrument) {
            this(panelId, kind, kind.label(), instrument, "", List.of());
        }

        /** The window as an attachment, so that a question about "this window" says which one. */
        public AdvisorAttachment attachment() {
            boolean named = instrument != null && !instrument.isBlank();
            // A list shows many; the one meant is the one the user clicked.
            boolean one = kind.instrumentBound();
            String shown = !named ? "" : (one ? " · zeigt " : " · ausgewählt ist ") + instrument + (details.isEmpty() ? "" : " (" + details + ")");
            return new AdvisorAttachment("Fenster", named ? name + (one ? " " : " · ") + instrument : name, "Fenster " + panelId + " (" + name + ")" + shown
                    + " · das Fenster, in dem der Nutzer zuletzt gearbeitet hat; view_read liest, was es zeigt.");
        }
    }

    private final ObservableList<AdvisorAttachment> attached = FXCollections.observableArrayList();
    /** Questions that came with an attachment. */
    private final Map<AdvisorAttachment, List<Suggestions.Suggestion>> questions = new HashMap<>();
    private final List<Runnable> viewListeners = new CopyOnWriteArrayList<>();
    private final StringProperty asked = new SimpleStringProperty("");
    private Runnable opener = () -> { };
    private Function<String, Optional<View>> views = id -> Optional.empty();
    private String lastPanel;
    /** What the listeners were last told of. */
    private View told;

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

    /** The same with questions of its own, where those for its kind would not fit. */
    public void attach(AdvisorAttachment attachment, List<Suggestions.Suggestion> own) {
        questions.put(attachment, List.copyOf(own));
        attach(attachment);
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

    /** What to ask about what is attached: the questions of the one attached last. */
    public List<Suggestions.Suggestion> questions() {
        for (int at = attached.size() - 1; at >= 0; at--) {
            List<Suggestions.Suggestion> found = questions.getOrDefault(attached.get(at), Suggestions.about(List.of(attached.get(at))));
            if (!found.isEmpty()) return found;
        }
        return List.of();
    }

    /** Takes what is attached for a message that is being sent. */
    public List<AdvisorAttachment> take() {
        List<AdvisorAttachment> taken = new ArrayList<>(attached);
        attached.clear();
        questions.clear();
        return taken;
    }

    /** The user pressed the mouse in this window or brought it to the front. */
    public void worksIn(String panelId, PanelKind kind) {
        if (kind == PanelKind.ASSISTANT || panelId == null || panelId.equals(lastPanel)) return;
        lastPanel = panelId;
        tell();
    }

    /** Another security was chosen somewhere, or more is known of one: the window worked in last may be about something else now. */
    public void refresh() {
        if (!lastView().equals(Optional.ofNullable(told))) tell();
    }

    private void tell() {
        told = lastView().orElse(null);
        viewListeners.forEach(Runnable::run);
    }

    /** The window was closed; it is no longer what the user works in. */
    public void closed(String panelId) {
        if (panelId == null || !panelId.equals(lastPanel)) return;
        lastPanel = null;
        tell();
    }

    /** The window the user worked in last before turning to the advisor, if it is still there. */
    public Optional<View> lastView() {
        return lastPanel == null ? Optional.empty() : views.apply(lastPanel);
    }

    /** Called when another window became the one worked in last, or shows something else. */
    public AutoCloseable onViewChanged(Runnable listener) {
        viewListeners.add(listener);
        return () -> viewListeners.remove(listener);
    }

    /** Forgets attachments and the last window; for tests. */
    public void clear() {
        attached.clear();
        questions.clear();
        lastPanel = null;
        tell();
    }
}
