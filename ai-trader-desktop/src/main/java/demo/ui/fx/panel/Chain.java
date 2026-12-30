package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.ColourGroup;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.WindowTitle;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * The chain that says what a window ({@link WindowChain}) or a tab ({@link TabChain}) has in common with the others:
 * plain, in the colour of a group, or crossed out. Its look and the entries of its menu are the same wherever it stands.
 */
abstract class Chain extends IconButton {
    static final String FOLLOW = "Verknüpft mit dem aktiven Fenster";
    static final String LINKED = "Verknüpft";
    static final String UNLINKED = "Unverknüpft";
    static final String GROUP = "Gruppe ";
    /** Style class of a chain that wears a colour, together with {@link #colourStyle}. */
    private static final String IN_GROUP = "in-group";

    final FxWorkspace workspace;
    /** The instrument by the name people know it by. */
    private final UnaryOperator<Instrument> known;
    private String group = WorkspaceState.FOCUS_GROUP;

    Chain(FxWorkspace workspace, UnaryOperator<Instrument> known) {
        super(Icons.LINK, FOLLOW);
        this.workspace = workspace;
        this.known = known;
        getStyleClass().add("window-link");
        // Which window leads changes without this one: ask when the tooltip opens.
        getTooltip().setOnShowing(event -> setTooltipText(explanation()));
    }

    /** The state of the chain in a few words. */
    abstract String explanation();

    /** Every link there can be, each with the chain it has then and what is shown with it. */
    abstract List<MenuItem> menuItems();

    /** The user chose this link in the menu; null for none. */
    abstract void link(String group);

    /** Looks as the link says: a group, or null for none. */
    final void wear(String link) {
        group = link;
        setIcon(linked() ? Icons.LINK : Icons.LINK_OFF);
        getStyleClass().removeIf(style -> style.equals(IN_GROUP) || style.startsWith("link-"));
        colour().ifPresent(colour -> getStyleClass().addAll(IN_GROUP, colourStyle(colour)));
        setTooltipText(explanation());
        setAccessibleHelp(explanation());
    }

    final boolean linked() {
        return group != null;
    }

    final boolean followsFocus() {
        return WorkspaceState.FOCUS_GROUP.equals(group);
    }

    final Optional<ColourGroup> colour() {
        return ColourGroup.of(group);
    }

    final boolean wears(ColourGroup colour) {
        return colour.id().equals(group);
    }

    private static String colourStyle(ColourGroup colour) {
        return "link-" + colour.name().toLowerCase(Locale.ROOT);
    }

    // ── The menu ───────────────────────────────────────────────

    /**
     * The entries with a link; those without one come behind them.
     *
     * @param plain what the plain chain is called here
     * @param shown what is shown with a colour; empty for nothing yet
     */
    final List<MenuItem> links(String plain, Function<ColourGroup, String> shown) {
        List<MenuItem> items = new ArrayList<>();
        items.add(item(plain, null, true, followsFocus(), () -> link(WorkspaceState.FOCUS_GROUP)));
        items.add(new SeparatorMenuItem());
        for (ColourGroup colour : ColourGroup.values()) {
            items.add(item(with(GROUP + colour.label(), shown.apply(colour)), colour, true, wears(colour), () -> link(colour.id())));
        }
        items.add(new SeparatorMenuItem());
        return items;
    }

    /** @param shown what stays when it is crossed out; empty for nothing yet */
    final MenuItem unlinked(String shown, boolean selected, Runnable chosen) {
        return item(with(UNLINKED, shown), null, false, selected, chosen);
    }

    private static MenuItem item(String text, ColourGroup colour, boolean linked, boolean selected, Runnable chosen) {
        RadioMenuItem item = new RadioMenuItem(text);
        item.setGraphic(sample(colour, linked));
        item.setSelected(selected);
        item.setOnAction(event -> {
            if (!selected) chosen.run();
        });
        return item;
    }

    /** The chain as it stands in the title, for the menu. */
    private static Node sample(ColourGroup colour, boolean linked) {
        StackPane icon = new StackPane(Icons.of(linked ? Icons.LINK : Icons.LINK_OFF, SMALL_ICON));
        icon.getStyleClass().add("window-link-sample");
        if (colour != null) icon.getStyleClass().addAll(IN_GROUP, colourStyle(colour));
        return icon;
    }

    private static String with(String text, String shown) {
        return shown.isEmpty() ? text : text + " " + WindowTitle.DASH + " " + shown;
    }

    final String name(Optional<Instrument> instrument) {
        return instrument.map(known).map(Instrument::name).orElse("");
    }
}
