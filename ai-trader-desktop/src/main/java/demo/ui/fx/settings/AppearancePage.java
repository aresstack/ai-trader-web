package demo.ui.fx.settings;

import com.aresstack.aitrader.application.workspace.SnapLayout;
import demo.ui.fx.Theme;
import demo.ui.fx.theme.PriceMovement;
import demo.ui.fx.theme.ProgramSize;
import demo.ui.fx.theme.RowHeight;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.window.SnapSettings;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.Spinner;

/** "Darstellung": the theme, how moving prices look, how large everything is drawn, and the grid windows snap into. */
final class AppearancePage extends SettingsPage {
    /** A screen on its stand. */
    private static final String SCREEN = "M3.5 5 H20.5 V16 H3.5 Z M8.5 20 H15.5 M12 16 V20";

    private final SnapSettings snap;
    private final ProgramSizeBox size = new ProgramSizeBox();
    private final ComboBox<SnapLayout> layout = new ComboBox<>();
    private final Spinner<Integer> rows;
    private final Spinner<Integer> columns;
    private final Spinner<Integer> gap;

    /** @param restart starts the program again, for what it takes over only then */
    AppearancePage(SnapSettings snap, Runnable restart) {
        super("appearance", "Darstellung", SCREEN);
        this.snap = snap;
        // Switches every open window at once and is remembered.
        ComboBox<Theme> theme = new ComboBox<>();
        theme.setId("theme");
        theme.getItems().setAll(Theme.values());
        Controls.named(theme, Theme::label);
        theme.setValue(ThemeManager.get().theme());
        theme.valueProperty().addListener((observable, before, chosen) -> ThemeManager.get().select(chosen));
        section("Farben").row("Thema", theme);

        ComboBox<PriceMovement.Colours> colours = new ComboBox<>();
        colours.setId("price-colours");
        colours.getItems().setAll(PriceMovement.Colours.values());
        Controls.named(colours, PriceMovement.Colours::label);
        colours.setValue(PriceMovement.get().colours());
        colours.valueProperty().addListener((observable, before, chosen) -> PriceMovement.get().select(chosen));
        ComboBox<PriceMovement.Glow> glow = new ComboBox<>();
        glow.setId("price-glow");
        glow.getItems().setAll(PriceMovement.Glow.values());
        Controls.named(glow, PriceMovement.Glow::label);
        glow.setValue(PriceMovement.get().glow());
        glow.valueProperty().addListener((observable, before, chosen) -> PriceMovement.get().select(chosen));
        section("Kurse")
                .row("Fallend und steigend", "Rot und Blau lassen sich auch mit einer Rotgrünschwäche unterscheiden.", colours)
                .row("Aufleuchten", "Ein neuer Kurs bekommt für einen Moment einen farbigen Hintergrund.", glow);

        // The present run cannot change its size any more; the way to the next one stands beside the choice.
        Label later = new Label("Gilt ab dem nächsten Start.");
        Hyperlink again = new Hyperlink("Neu starten");
        again.setId("size-restart");
        again.getStyleClass().add("settings-link");
        again.setOnAction(event -> leaveFor(restart));
        for (Labeled word : new Labeled[]{later, again}) {
            word.visibleProperty().bind(size.valueProperty().isNotEqualTo(ProgramSize.running()));
            word.managedProperty().bind(word.visibleProperty());
        }
        // Rows change at once and are remembered, like the theme.
        ComboBox<RowHeight> rowHeight = new ComboBox<>();
        rowHeight.setId("row-height");
        rowHeight.getItems().setAll(RowHeight.values());
        Controls.named(rowHeight, RowHeight::label);
        rowHeight.setValue(ThemeManager.get().rows());
        rowHeight.valueProperty().addListener((observable, before, chosen) -> ThemeManager.get().selectRows(chosen));
        section("Größe")
                .row("Schriftgröße", ProgramSize.possible()
                        ? "Vergrößert das ganze Programm mit Symbolen und Diagrammen, zusätzlich zur Vergrößerung in Windows. Gilt auf allen Bildschirmen."
                        : "Auf diesem Betriebssystem gibt es dafür nur die Einstellung des Systems.", size, later, again)
                .row("Zeilenabstand", "In Tabellen und Listen.", rowHeight);

        rows = Controls.number(1, 6, snap.customRows(), 1);
        rows.setId("snap-rows");
        columns = Controls.number(1, 6, snap.customColumns(), 1);
        columns.setId("snap-columns");
        gap = Controls.number(0, SnapSettings.MAX_GAP, snap.gap(), 1);
        gap.setId("snap-gap");
        layout.setId("snap-layout");
        layout.getItems().setAll(snap.layouts());
        Controls.named(layout, SnapLayout::name);
        layout.setValue(snap.layout(snap.defaultLayoutId()));
        rows.valueProperty().addListener((observable, before, value) -> nameOwnGrid());
        columns.valueProperty().addListener((observable, before, value) -> nameOwnGrid());
        section("Fensterraster")
                .help("Ein Fenster am Titel ziehen und dabei die zweite Maustaste klicken: Das Raster erscheint und bleibt, "
                        + "ein weiterer Klick blendet es aus. Die Zielzone wird hervorgehoben, beim Loslassen rastet das Fenster ein. "
                        + "Je Perspektive lässt sich ein anderes Raster im Menü ☰ → Fenster anordnen → Raster beim Ziehen wählen.")
                .row("Standardraster", layout)
                .row("Eigenes Raster", rows, new Label("Zeilen ×"), columns, new Label("Spalten"))
                .row("Abstand zwischen Fenstern", "Bei 0 berühren sich die Fenster.", gap, new Label("px"));
    }

    /** The own grid carries its size in its name; it follows the two numbers. */
    private void nameOwnGrid() {
        boolean chosen = layout.getValue() != null && SnapLayout.CUSTOM_ID.equals(layout.getValue().id());
        SnapLayout own = SnapLayout.custom(rows.getValue(), columns.getValue());
        layout.getItems().replaceAll(entry -> SnapLayout.CUSTOM_ID.equals(entry.id()) ? own : entry);
        if (chosen) layout.setValue(own);
    }

    @Override protected boolean told() {
        return true;
    }

    @Override protected void shown() {
        size.measure();
    }

    @Override protected void save() {
        size.save();
        snap.setDefault(layout.getValue() == null ? null : layout.getValue().id(),
                Controls.commit(rows), Controls.commit(columns), Controls.commit(gap));
    }
}
