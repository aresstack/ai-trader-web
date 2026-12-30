package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.beans.property.StringProperty;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The title bar of every window, in the centre, in a side column and in a window of its own: the title
 * ({@link WindowTitle}), what the window puts beside it and in the middle, and the window's buttons at the right.
 *
 * <p>Nothing ever sticks out of a narrow window. What has no room leaves the bar, always in this order, and is
 * found in the menu "⋯" instead ({@link ControlMenu}):
 * <ol>
 * <li>the window's buttons but the last two, from left to right; they go while there is still some air in the bar,</li>
 * <li>choices get narrower,</li>
 * <li>what the window's name says about its content is cut, e.g. the share behind a warrant,</li>
 * <li>the window's own controls, the last one first,</li>
 * <li>the window's name is cut and goes at last,</li>
 * <li>figures, e.g. the price of a chart. No menu can stand in for them, so the card of the instrument's code
 *     has them ({@link #orInCard}).</li>
 * </ol>
 * The instrument's code, the menu, minimizing and closing always stay, and a window gets no narrower than these need
 * ({@link #leastWidth}). A right click on the bar opens the same menu.
 */
public final class PanelHeader extends Region {
    /** Whether a button of the window stays in the bar when the window gets narrow. */
    public enum Stays { WITH_ROOM, ALWAYS }

    /** Free room between what the window shows in its bar and its buttons, as long as some of these can leave. */
    private static final double AIR = 24;
    /** Between the parts of the bar, between the window's own controls, between its buttons, around the middle. */
    private static final double GAP = 4, OWN_GAP = 6, BUTTON_GAP = 2, CENTRE_GAP = 8;
    /** As narrow as a choice may get: it still shows the beginning of its value. */
    private static final double LEAST_CHOICE = 90;
    /**
     * What a window with a middle grants its name, however short it is: there the name changes with the middle, e.g.
     * with the chosen advisor, and the buttons are not to come and go with its length.
     */
    private static final double NAME_ROOM = 112;
    private static final String IN_MENU = "aitrader.panel-header.in-menu", COPY = "aitrader.panel-header.copy";

    private final WindowTitle title;
    private final List<Slot> beside = new ArrayList<>(), own = new ArrayList<>(), buttons = new ArrayList<>();
    /** Sets the window's own controls apart from its buttons where they stand next to them. */
    private final Region line = new Region();
    private final IconButton options = new IconButton(Icons.MORE, "Optionen");
    private final ContextMenu menu = new ContextMenu();
    private Supplier<List<MenuItem>> entries = List::of;
    /** The menu has entries of its own; without any its button is only there while something left the bar. */
    private boolean offers;
    private Node centre;

    public PanelHeader(String text) {
        getStyleClass().add("panel-header");
        setMinHeight(Ui.HEADER_HEIGHT);
        setPrefHeight(Ui.HEADER_HEIGHT);
        setMaxHeight(Ui.HEADER_HEIGHT);
        title = new WindowTitle(text);
        line.getStyleClass().add("header-separator");
        getChildren().addAll(title, line);
        // Out of the way unless somebody asks for it: the bar places everything itself.
        line.setVisible(false);
        addButton(options, Stays.ALWAYS);
        options.setOnAction(event -> {
            menu.getItems().setAll(menuItems());
            menu.show(options, Side.BOTTOM, 0, 0);
        });
        setOnContextMenuRequested(event -> {
            menu.getItems().setAll(menuItems());
            if (!menu.getItems().isEmpty()) menu.show(this, event.getScreenX(), event.getScreenY());
            event.consume();
        });
    }

    /** The label with the window's name, without what stands before it. */
    public Label titleLabel() {
        return title.name();
    }

    public void setTitle(String text) {
        title.nameProperty().set(text);
    }

    /** The window's name, for one that changes with what the window shows. */
    public StringProperty titleProperty() {
        return title.nameProperty();
    }

    /** What stands before the name in a window that shows an instrument, see {@link WindowTitle}. */
    public void setTitleLead(Node lead) {
        title.setLead(lead);
    }

    public boolean hasTitleLead() {
        return title.lead() != null;
    }

    /** What opens below the name while the mouse rests on it, see {@link WindowTitle#setCard}. */
    public void setTitleCard(Supplier<? extends Node> card) {
        title.setCard(card);
    }

    /** A button of the window itself, at the right end; the first one added stands leftmost and is the first to leave. */
    public void addButton(IconButton button, Stays stays) {
        buttons.add(slot(button, stays));
    }

    /**
     * What the window puts into its bar.
     *
     * @param centre       a node for the middle, or null. It may be higher than the bar; it then hangs out below it,
     *                     over the upper edge of the content. It takes the mouse only where it draws something, so the
     *                     bar around it still moves the window.
     * @param besideTitle  what stands directly after the title of a window with a centre, e.g. its main action
     * @param ownControls  the window's own controls: after the title, or before its buttons when there is a centre.
     *                     An empty region that grows ({@link HBox#setHgrow}) takes the room that is left
     */
    public void setContent(Node centre, List<Node> besideTitle, List<Node> ownControls) {
        Stream.concat(beside.stream(), own.stream()).forEach(slot -> {
            slot.getChildren().clear();
            getChildren().remove(slot);
        });
        if (this.centre != null) getChildren().remove(this.centre);
        beside.clear();
        own.clear();
        this.centre = centre;
        for (Node control : besideTitle) beside.add(slot(control, null));
        for (Node control : ownControls) own.add(slot(control, null));
        if (centre != null) {
            // A window of this kind lists its controls in its menu itself.
            Stream.concat(besideTitle.stream(), ownControls.stream()).forEach(PanelHeader::alsoInMenu);
            if (centre.getParent() instanceof Pane old) old.getChildren().remove(centre);
            getChildren().add(centre);
            // The bar lies above the content, so what hangs out of it is not painted over.
            setViewOrder(-1);
        }
    }

    /** Marks a control the window's menu offers anyway, so that it does not stand there twice when it leaves the bar. */
    public static <N extends Node> N alsoInMenu(N control) {
        control.getProperties().put(IN_MENU, true);
        return control;
    }

    /**
     * Marks something that only shows and that no menu can stand in for, e.g. a price. While the bar has no room for it,
     * the card of the instrument's code has it instead ({@link InstrumentCard}).
     *
     * @param copy the same once more, for the card
     */
    public static <N extends Node> N orInCard(N figures, Supplier<? extends Node> copy) {
        figures.getProperties().put(COPY, copy);
        return figures;
    }

    /** What the bar around this node has no room for and what therefore belongs into the card of the instrument's code. */
    static List<Node> leftOut(Node inside) {
        Node at = inside;
        while (at != null && !(at instanceof PanelHeader)) at = at.getParent();
        if (!(at instanceof PanelHeader bar)) return List.of();
        List<Node> copies = new ArrayList<>();
        for (Slot slot : bar.own) if (slot.out && slot.control.getProperties().get(COPY) instanceof Supplier<?> copy) copies.add((Node) copy.get());
        return copies;
    }

    /** What the menu "⋯" offers; asked every time it opens, because it depends on what the window shows. */
    public void setOptions(Supplier<List<MenuItem>> entries) {
        this.entries = entries;
        offers = !entries.get().isEmpty();
        requestLayout();
    }

    /** The window's own entries of the menu "⋯", without what is only there because it has no room in the bar. */
    public List<MenuItem> options() {
        return entries.get();
    }

    /** The menu as it opens now: first what has no room in the bar, so that nobody has to look for it, then the window's own entries. */
    List<MenuItem> menuItems() {
        List<MenuItem> items = new ArrayList<>();
        for (Slot slot : own) if (slot.out && !slot.control.getProperties().containsKey(IN_MENU)) items.addAll(ControlMenu.items(slot.control));
        items.add(new SeparatorMenuItem());
        for (Slot slot : buttons) if (slot.out) items.addAll(ControlMenu.items(slot.control));
        items.add(new SeparatorMenuItem());
        items.addAll(entries.get());
        return MenuDividers.tidy(items);
    }

    /** Where a control is found right now: the control itself, or the menu button of the bar that has no room for it. */
    public static Node whereToFind(Node control) {
        for (Node at = control; at != null; at = at.getParent()) {
            if (at instanceof Slot slot && slot.out && slot.getParent() instanceof PanelHeader bar) return bar.options;
        }
        return control;
    }

    /** The window's buttons for which this bar has no room right now; its menu has them. Nothing for any other node. */
    public static List<Node> buttonsInMenu(Node bar) {
        return bar instanceof PanelHeader header ? header.buttons.stream().filter(slot -> slot.out).map(slot -> slot.control).toList() : List.of();
    }

    /** Whether the mouse is on something that takes clicks itself, so that they are not meant for the window. */
    public static boolean onControl(Object target) {
        for (Node at = target instanceof Node node ? node : null; at != null && !(at instanceof PanelHeader); at = at.getParent()) {
            if (at instanceof ButtonBase || at instanceof ComboBoxBase || at instanceof ChoiceBox || at instanceof ToggleSwitch
                    || at instanceof TextInputControl || at instanceof InstrumentCodeLink) return true;
        }
        return false;
    }

    // ── Layout ─────────────────────────────────────────────────

    private Slot slot(Node control, Stays stays) {
        Slot slot = new Slot(control, stays);
        getChildren().add(slot);
        return slot;
    }

    @Override protected double computePrefWidth(double height) {
        double width = snappedLeftInset() + title.prefWidth(-1) + GAP + snappedRightInset();
        for (Slot slot : beside) if (slot.wanted()) width += GAP + slot.wantedWidth();
        for (Slot slot : own) if (slot.wanted()) width += OWN_GAP + slot.wantedWidth();
        for (Slot slot : buttons) if (slot.wanted()) width += BUTTON_GAP + slot.wantedWidth();
        return width + (centre == null ? 0 : 2 * CENTRE_GAP + centre.prefWidth(-1));
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    /** The room for what always stays in the bar; a narrower window could not be recognized, moved or closed any more. */
    public double leastWidth() {
        double width = snappedLeftInset() + (title.lead() == null ? title.leastNameWidth() : title.leadWidth()) + GAP + snappedRightInset();
        for (Slot slot : buttons) if (slot.stays == Stays.ALWAYS && slot.control.isManaged()) width += BUTTON_GAP + slot.wantedWidth();
        return width + (centre == null ? 0 : 2 * CENTRE_GAP + centre.prefWidth(-1));
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), right = getWidth() - snappedRightInset();
        double top = snappedTopInset(), height = Math.max(0, getHeight() - top - snappedBottomInset());
        BarFit.Part lead = new BarFit.Part(title.leadWidth(), title.leastLeadWidth(), 0);
        double nameWidth = title.nameWidth(), plainWidth = centre == null ? title.plainNameWidth() : Math.max(NAME_ROOM, nameWidth);
        BarFit.Part name = new BarFit.Part(plainWidth, title.lead() == null && centre == null ? title.leastNameWidth() : 0, 0);
        BarFit.Part about = new BarFit.Part(Math.max(0, nameWidth - plainWidth), 0, 0);
        double spare = fit(right - left, lead, name, about);

        double x = left + lead.width() + Math.min(nameWidth, name.width() + about.width());
        title.resizeRelocate(left, top, x - left, height);
        for (Slot slot : beside) if (slot.shown()) x = place(slot, x + GAP, top, height);
        double end = right;
        for (Slot slot : buttons.reversed()) if (slot.shown()) end = placeBefore(slot, end, top, height) - BUTTON_GAP;
        end += BUTTON_GAP - GAP;
        line.setVisible(centre != null && own.stream().anyMatch(Slot::shown));
        if (centre == null) {
            long growing = own.stream().filter(slot -> slot.grows && slot.wanted()).count();
            for (Slot slot : own) {
                if (slot.grows) x += slot.wanted() ? Math.floor(spare / growing) : 0;
                else if (slot.shown()) x = place(slot, x + OWN_GAP, top, height);
            }
            return;
        }
        if (line.isVisible()) {
            line.resizeRelocate(end - 1, top + Math.round((height - LINE) / 2), 1, LINE);
            end -= 1 + GAP;
        }
        for (Slot slot : own.reversed()) if (slot.shown()) end = placeBefore(slot, end, top, height) - OWN_GAP;
        // In the exact middle of the window as long as nothing is in the way.
        double width = centre.prefWidth(-1), tall = centre.prefHeight(-1);
        double at = Math.max(0, Math.min(Math.max((getWidth() - width) / 2, x + CENTRE_GAP), end - CENTRE_GAP - width));
        centre.resizeRelocate(Math.round(at), Math.max(1, Math.floor((getHeight() - tall) / 2)), width, tall);
    }

    private static final double LINE = 14;

    /** Decides what has room, see the class; returns the room that is left. */
    private double fit(double room, BarFit.Part lead, BarFit.Part name, BarFit.Part about) {
        Slot menuButton = buttons.getFirst();
        menuButton.needless = !offers;
        double spare = decide(room, lead, name, about);
        if (offers || Stream.of(own, buttons).flatMap(List::stream).noneMatch(slot -> slot.out && slot.inMenu())) return spare;
        menuButton.needless = false;
        Stream.of(lead, name, about).forEach(BarFit.Part::reset);
        return decide(room, lead, name, about);
    }

    private double decide(double room, BarFit.Part lead, BarFit.Part name, BarFit.Part about) {
        List<BarFit.Part> parts = new ArrayList<>(List.of(lead, name, about));
        for (Slot slot : beside) parts.add(slot.measure(GAP));
        for (Slot slot : own) parts.add(slot.measure(OWN_GAP));
        for (Slot slot : buttons) parts.add(slot.measure(BUTTON_GAP));
        // The gap between the controls and the buttons, and what the middle and the line before the buttons need.
        double fixed = GAP - BUTTON_GAP + (centre == null ? 0 : 2 * CENTRE_GAP + centre.prefWidth(-1) + 1 + GAP);
        BarFit fit = new BarFit(Math.max(0, room - fixed) - AIR, parts);
        for (Slot slot : buttons) if (slot.stays == Stays.WITH_ROOM) fit.leave(slot.part);
        fit.more(AIR);
        fit.narrow(own.stream().map(slot -> slot.part).toList());
        fit.narrow(List.of(about));
        for (Slot slot : own.reversed()) if (slot.inMenu()) fit.leave(slot.part);
        fit.narrow(List.of(name));
        if (title.lead() != null && name.width() < title.leastNameWidth()) fit.drop(name).drop(about);
        for (Slot slot : own.reversed()) fit.leave(slot.part);
        for (Slot slot : beside.reversed()) fit.leave(slot.part);
        fit.narrow(List.of(lead));
        double spare = fit.spare();
        Stream.of(beside, own, buttons).flatMap(List::stream).forEach(Slot::decide);
        return spare;
    }

    private static double place(Slot slot, double x, double top, double height) {
        slot.resizeRelocate(x, top, slot.part.width(), height);
        return x + slot.part.width();
    }

    private static double placeBefore(Slot slot, double end, double top, double height) {
        return place(slot, end - slot.part.width(), top, height) - slot.part.width();
    }

    /**
     * The place of a control in the bar. The bar decides about the place alone, so the owner of the control stays
     * free to show or hide the control for reasons of its own.
     */
    private static final class Slot extends StackPane {
        private final Node control;
        /** Null for a control that is not one of the window's buttons. */
        private final Stays stays;
        private final boolean grows, choice;
        private BarFit.Part part;
        /** The control has no room in the bar right now. */
        private boolean out;
        /** There is nothing to do for the control right now. */
        private boolean needless;

        Slot(Node control, Stays stays) {
            super(control);
            this.control = control;
            this.stays = stays;
            setAlignment(Pos.CENTER_LEFT);
            grows = HBox.getHgrow(control) == Priority.ALWAYS && control instanceof Region region && region.getChildrenUnmodifiable().isEmpty();
            choice = control instanceof ComboBoxBase || control instanceof ChoiceBox;
            if (choice) ((Region) control).setMinWidth(0);
        }

        boolean wanted() {
            return control.isManaged() && !needless;
        }

        double wantedWidth() {
            return grows ? 0 : snapSizeX(control.prefWidth(-1));
        }

        boolean inMenu() {
            return ControlMenu.knows(control) || control.getProperties().containsKey(IN_MENU);
        }

        BarFit.Part measure(double gap) {
            double width = wanted() ? wantedWidth() : 0;
            part = new BarFit.Part(width, choice ? Math.min(LEAST_CHOICE, width) : width, wanted() && !grows ? gap : 0);
            return part;
        }

        void decide() {
            out = wanted() && !part.in();
            setVisible(wanted() && part.in());
        }

        boolean shown() {
            return isVisible();
        }
    }
}
