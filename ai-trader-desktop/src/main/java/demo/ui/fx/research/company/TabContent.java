package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import demo.ui.fx.present.Presentable;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/** One tab of the window: its content, what it says when there is none, and where it comes from. FX thread only. */
abstract class TabContent {
    /**
     * Where the content comes from.
     *
     * @param at  when it was read; null when unknown
     * @param url address of the page it stands on; empty without one
     */
    record Origin(Instant at, String source, String url) {
        static final Origin NONE = new Origin(null, "", "");
    }

    /**
     * Something an advisor can name and point at.
     *
     * @param id   stays the same while the same security is shown, e.g. "Umsatz"
     * @param text what it says
     * @param show brings it into view and says where it is; asked for only while the tab is in front
     */
    record Mark(String id, String text, Supplier<Optional<Presentable.Spot>> show) {
        /** A row of a list; one that opens is opened, because what explains it stands inside. */
        static Mark row(String id, String text, FoldList<?> list, Object key) {
            return new Mark(id, text, () -> list.point(key).map(Mark::spot));
        }

        static Presentable.Spot spot(Node node) {
            return new Presentable.Spot(node, node::getLayoutBounds);
        }
    }

    private final CompanyTab tab;
    final CompanyPage page;

    TabContent(CompanyTab tab, CompanyPage page) {
        this.tab = tab;
        this.page = page;
    }

    final CompanyTab tab() {
        return tab;
    }

    abstract Region node();

    /**
     * Puts the answers into the tab. Called again whenever something has changed while the tab is in front.
     *
     * @return whether there is something to see
     */
    abstract boolean show(CompanyAnswers answers);

    /** What stands here, as the user calls it, e.g. "Geschäftszahlen". */
    abstract String what();

    /** Said when the sources know nothing, e.g. "Zu dieser Firma sind keine Dividenden bekannt.". */
    abstract String none(CompanyAnswers answers);

    /** The part of what is known about the security this tab lives on. */
    abstract BriefingFacts.Part<?> part();

    abstract Origin origin(CompanyAnswers answers);

    List<MenuItem> options() {
        return List.of();
    }

    /** What an advisor can name here. It is worked out from the answers, so it is found while another tab is in front. */
    List<Mark> marks(CompanyAnswers answers) {
        return List.of();
    }

    /** Takes back what a {@link Mark} has marked. */
    void release() {
    }

    /** Rolls as little as needed to see a part of the sheet whole; of one that is higher than the window its beginning. */
    static void reveal(Region part) {
        Platform.runLater(() -> {
            ScrollPane scroll = null;
            for (Node at = part.getParent(); at != null && scroll == null; at = at.getParent()) if (at instanceof ScrollPane found) scroll = found;
            if (scroll == null || scroll.getContent() == null || scroll.getScene() == null) return;
            // From the top: a tab that has just come to the front has no size yet.
            scroll.getScene().getRoot().applyCss();
            scroll.getScene().getRoot().layout();
            Bounds at = scroll.getContent().sceneToLocal(part.localToScene(part.getLayoutBounds()));
            double window = scroll.getViewportBounds().getHeight(), whole = scroll.getContent().getLayoutBounds().getHeight();
            if (whole <= window) return;
            double top = scroll.getVvalue() * (whole - window), wanted = top;
            if (at.getMaxY() > top + window) wanted = at.getMaxY() - window;
            if (at.getMinY() < wanted) wanted = at.getMinY();
            if (Math.abs(wanted - top) > 0.5) scroll.setVvalue(Math.max(0, Math.min(1, wanted / (whole - window))));
        });
    }

    /** The user wants everything read anew; the window reads its own part itself. */
    void refresh() {
    }

    void close() {
    }

    /** A sheet that is as wide as the window and rolls when it is higher. */
    static ScrollPane sheet(Region content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinSize(0, 0);
        scroll.getStyleClass().add("sheet");
        return scroll;
    }
}
