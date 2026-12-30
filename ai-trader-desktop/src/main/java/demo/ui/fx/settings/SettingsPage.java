package demo.ui.fx.settings;

import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.Node;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * One page of the settings window, reached by its tab on the left. Every page derives from this class and gets
 * its frame here, so all of them look and behave the same: cards with a heading, rows with a common label
 * column, explanations behind an info sign, and a scroll container whose vertical bar appears only while the
 * window is too low. Nothing ever scrolls sideways; what is too wide wraps.
 *
 * <p>A page says what it offers with {@link #section} in its constructor and stores it in {@link #save}. Where
 * one sheet is not enough, {@link #sheet} starts another one; their titles then stand as tabs above the page.
 * Choices that hold at once (theme, sound device) may be stored when they are made; everything else waits for
 * {@code save()}, so that cancelling leaves it as it was.
 */
public abstract class SettingsPage {
    private final String id;
    private final String title;
    private final String icon;
    private final List<SettingsSheet> sheets = new ArrayList<>();
    private final ReadOnlyStringWrapper problem = new ReadOnlyStringWrapper(this, "problem", "");
    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(this, "busy", false);
    private final ReadOnlyBooleanWrapper done = new ReadOnlyBooleanWrapper(this, "done", false);
    private Region view;
    private TabPane tabs;
    private Consumer<String> turner = pageId -> { };
    private Consumer<Runnable> leaver = Runnable::run;

    /**
     * @param id    names the page for {@link SettingsWindow#show(javafx.stage.Window, String)} and for reopening it
     * @param title the caption of the page's tab
     * @param icon  the path of its icon, see {@link demo.ui.fx.toolwindow.Icons}
     */
    protected SettingsPage(String id, String title, String icon) {
        this.id = Objects.requireNonNull(id, "id");
        this.title = Objects.requireNonNull(title, "title");
        this.icon = Objects.requireNonNull(icon, "icon");
    }

    public final String id() {
        return id;
    }

    public final String title() {
        return title;
    }

    final String icon() {
        return icon;
    }

    /** Starts a sheet; the cards added from now on belong to it. Not needed on a page with a single sheet. */
    protected final void sheet(String title) {
        if (view != null) throw new IllegalStateException("A page is put together before it is shown.");
        sheets.add(new SettingsSheet(title));
    }

    /** Adds a card with this heading to the sheet started last. */
    protected final SettingsSection section(String heading) {
        if (sheets.isEmpty()) sheet(title);
        return sheets.get(sheets.size() - 1).section(heading);
    }

    /** Says what keeps the settings from being saved; the window shows it below the page. Empty or null: nothing. */
    protected final void problem(String text) {
        problem.set(text == null ? "" : text);
    }

    public final ReadOnlyStringProperty problemProperty() {
        return problem.getReadOnlyProperty();
    }

    /** While a page is busy, the window can neither be saved nor cancelled. */
    protected final void busy(boolean value) {
        busy.set(value);
    }

    public final ReadOnlyBooleanProperty busyProperty() {
        return busy.getReadOnlyProperty();
    }

    /** Whether the page has what the program needs from it; its tab in the setup shows a check mark then. */
    protected final void done(boolean value) {
        done.set(value);
    }

    public final ReadOnlyBooleanProperty doneProperty() {
        return done.getReadOnlyProperty();
    }

    /**
     * Brings another page to the front: where what this one lacks is set up.
     *
     * @param place the id of the page, with "/" and the id of one of its controls to go to exactly that one
     */
    protected final void turnTo(String place) {
        turner.accept(place);
    }

    /** @param turner opens the given place; set by whoever shows the pages */
    final void turnWith(Consumer<String> turner) {
        this.turner = Objects.requireNonNull(turner, "turner");
    }

    /** Stores and closes the settings and goes on with something else; with a problem on any page nothing happens. */
    protected final void leaveFor(Runnable next) {
        leaver.accept(next);
    }

    /** @param leaver stores and closes the window and then runs what it is given; set by whoever shows the pages */
    final void leaveWith(Consumer<Runnable> leaver) {
        this.leaver = Objects.requireNonNull(leaver, "leaver");
    }

    /** Called each time the page comes into view. */
    protected void shown() {
    }

    /** Called once when the window closes, saved or not: the place to end subscriptions. */
    protected void closed() {
    }

    /** Stores what is entered. Called on "Speichern", and only while no page reports a problem. */
    protected void save() {
    }

    /**
     * Whether the page is one long list that no window should be stretched for. The window opens as tall as its
     * tallest page needs, so that no scroll bar shows on a normal screen; a long list is left out of that and scrolls.
     */
    protected boolean longList() {
        return false;
    }

    /**
     * Whether an advisor may read what the switches, choices and numbers of this page stand on, e.g. to find out why no
     * alarm was heard. What is typed into a field is never read, on no page. A page with logins, keys, folders or the
     * user's devices keeps the no.
     */
    protected boolean told() {
        return false;
    }

    /** The finished page: its sheet, or its sheets below a row of tabs. */
    final Region view() {
        if (view != null) return view;
        if (sheets.isEmpty()) sheet(title);
        if (sheets.size() == 1) {
            view = sheets.get(0).view();
        } else {
            tabs = new TabPane();
            tabs.getStyleClass().add("settings-tabs");
            tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
            for (SettingsSheet sheet : sheets) {
                Tab tab = new Tab(sheet.title(), sheet.view());
                tab.setId(id + "-sheet-" + tabs.getTabs().size());
                tabs.getTabs().add(tab);
            }
            view = tabs;
        }
        return view;
    }

    final List<SettingsSheet> sheets() {
        return sheets;
    }

    /** Brings one of the page's sheets to the front, for example the one an error message is about. */
    final void select(int sheet) {
        if (tabs != null) tabs.getSelectionModel().select(sheet);
    }

    /** Brings the node with this id into sight and gives it the focus; nothing happens when the page has none. */
    final void point(String nodeId) {
        for (SettingsSheet sheet : sheets) {
            Node node = sheet.find(nodeId);
            if (node == null) continue;
            bring(sheet, node);
            node.requestFocus();
            return;
        }
    }

    /** Brings one of the page's sheets to the front and gives its tab; the whole page where there are no tabs. */
    final Node tab(SettingsSheet sheet) {
        int number = sheets.indexOf(sheet);
        select(number);
        Node tab = tabs == null ? null : tabs.lookup("#" + id + "-sheet-" + number);
        return tab == null ? view() : tab;
    }

    /** Brings something on one of the page's sheets into sight. */
    final void bring(SettingsSheet sheet, Node node) {
        select(sheets.indexOf(sheet));
        sheet.reveal(node);
    }

    /** The height at which the whole page is visible at this width; styles have to be applied before. */
    final double heightFor(double width) {
        double tallest = 0;
        for (SettingsSheet sheet : sheets) tallest = Math.max(tallest, sheet.heightFor(width));
        if (tabs != null && tabs.lookup(".tab-header-area") instanceof Region header) tallest += header.prefHeight(-1);
        return tallest;
    }
}
