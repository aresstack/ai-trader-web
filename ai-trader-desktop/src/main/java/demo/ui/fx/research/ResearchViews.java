package demo.ui.fx.research;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What the research features contribute to the desktop: whole panels and sections of the stock
 * briefing. A feature registers here when it is installed; the shell asks here when a window is
 * opened. Nothing else in the shell has to change for a new view.
 *
 * <p>A panel registered for {@link #OVERVIEW_TABS one of the overview kinds} is also offered as
 * a tab of the market overview, built by the same builder.
 */
public final class ResearchViews {
    /** Kinds that appear as tabs of the market overview, in this order. */
    public static final List<PanelKind> OVERVIEW_TABS = List.of(PanelKind.SCREENER, PanelKind.SECTORS,
            PanelKind.MARKET_MAP, PanelKind.EVENT_CALENDAR);

    @FunctionalInterface
    public interface PanelBuilder {
        WorkspacePanel create(PanelState state, DesktopContext context, FxWorkspace workspace);
    }

    /** One block of the stock briefing, e.g. the events or the sector environment of the stock. */
    public interface Section extends AutoCloseable {
        Node node();

        /** Show the given stock; {@code null} clears the section. Called on the FX thread. */
        void show(Selection selection);

        @Override default void close() {
        }
    }

    @FunctionalInterface
    public interface SectionBuilder {
        Section create(DesktopContext context, FxWorkspace workspace);
    }

    /**
     * @param id    stable identifier, e.g. {@code "events"}
     * @param order position in the briefing; lower comes first (news 100, events 200, sector 300,
     *              insider trades 400, quote sources 500)
     */
    public record SectionEntry(String id, String title, int order, SectionBuilder builder) {
    }

    private final Map<PanelKind, PanelBuilder> panels = new ConcurrentHashMap<>();
    private final List<SectionEntry> sections = new CopyOnWriteArrayList<>();

    /** Register the panel of a kind; the kinds are fixed in {@link PanelKind}. */
    public void panel(PanelKind kind, PanelBuilder builder) {
        panels.put(Objects.requireNonNull(kind, "kind"), Objects.requireNonNull(builder, "builder"));
    }

    public Optional<PanelBuilder> panel(PanelKind kind) {
        return Optional.ofNullable(panels.get(kind));
    }

    /** Register a section of the stock briefing; an entry with the same id is replaced. */
    public void section(String id, String title, int order, SectionBuilder builder) {
        sections.removeIf(entry -> entry.id().equals(id));
        sections.add(new SectionEntry(id, title, order, Objects.requireNonNull(builder, "builder")));
    }

    public List<SectionEntry> sections() {
        List<SectionEntry> sorted = new ArrayList<>(sections);
        sorted.sort(Comparator.comparingInt(SectionEntry::order).thenComparing(SectionEntry::id));
        return sorted;
    }

    /** The overview kinds that have a panel, in tab order. */
    public List<PanelKind> overviewTabs() {
        return OVERVIEW_TABS.stream().filter(panels::containsKey).toList();
    }
}
