package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.BranchMeasure;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import com.aresstack.aitrader.application.today.TodayText;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.TextWidths;
import demo.ui.fx.workspace.DesktopContext;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * The lines of business of one place, each with its course: that of the index that stands for it there, else one computed from
 * its companies. Which of the two it is stands below the name. An arrow unfolds the indexes of a line, those of other places too.
 */
final class BranchTable extends LineTable {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** The heights of the two lines of a row, the room for the arrow before them, and how far an index is moved in. */
    private static final double UPPER = 18, LOWER = 15, ARROW = 16, INDENT = 14;
    private static final PseudoClass INDEX = PseudoClass.getPseudoClass("index"), NARROW = PseudoClass.getPseudoClass("narrow");
    /** Up to this width a name is worth more than another column: the longest has "Lebensmittel und Getränke". */
    private static final double WHOLE = 220;
    /** Up to so many lines without any numbers are shown at once: nobody should have to ask for one or two more. */
    private static final int FEW = 2;

    private final Clock clock;
    private final IndexRows indexes;
    private final TableColumns columns;
    private final Map<String, BranchRow> rows = new HashMap<>();
    private String place = "", why = "";
    private List<BranchRow> found = List.of();
    private boolean whole;

    BranchTable(DesktopContext context, Clock clock, IndexRows indexes) {
        super(context, clock, "branch-catalog", "Branchen", UPPER + LOWER + 5, UPPER + LOWER + 1);
        this.clock = clock;
        this.indexes = indexes;
        sorts();
        getStyleClass().add("branch-table");
        TableColumn<Line, Line> name = names("branch-name", "Branche");
        name.setCellFactory(cells -> new Name());
        TableColumn<Line, ?> change = quotes.change("branch-change"), course = quotes.line("branch-line"),
                week = quotes.percent("branch-week", "1 Woche", Stored::week, true), month = quotes.percent("branch-month", "1 Monat", Stored::month, true),
                year = quotes.percent("branch-year", "1 Jahr", Stored::year, true), high = quotes.percent("branch-high", "Zum Hoch", Stored::belowHigh, false),
                companies = quotes.text("branch-companies", "Unternehmen", row -> row instanceof IndexRow index ? IndexTable.count(index.entry())
                        : String.format(Locale.GERMANY, "%,d", companies(row)), BranchTable::companies),
                count = quotes.text("branch-indexes", "Indizes", row -> row instanceof BranchRow branch ? String.valueOf(branch.shelf().indexes().size()) : "", BranchTable::indexes),
                time = quotes.time("branch-time");
        getColumns().setAll(List.of(name, change, course, week, month, year, high, companies, count, time));
        columns = quotes.filledByName(TableColumns.of(this, "branch-list"), name, WHOLE).always(name, change)
                .optional(course, month, year, companies, count, week, high, time)
                .numbers(change, week, month, year, high, companies, count, time)
                .offAtFirst(time)
                .explain(name, "Darunter steht, woher die Zahlen kommen: von einem Index oder berechnet aus den Aktien der Branche.")
                .explain(change, "Veränderung am letzten Handelstag. Steht neben der Überschrift ein Tag, ist er gemeint, weil es heute noch keine Kurse gibt.")
                .explain(course, "Verlauf der letzten drei Monate. Grün heißt höher als am Anfang, rot tiefer.")
                .explain(high, "So weit steht die Branche unter ihrem höchsten Stand der letzten zwölf Monate.")
                .explain(companies, "So viele Unternehmen der Branche kennt das Programm hier.")
                .explain(count, "So viele Indizes hat comdirect für die Branche. Der Pfeil vor dem Namen zeigt sie.")
                .explain(time, "Von wann die Kurse sind.")
                .install();
        // Bold names need more room, which a narrow list does not have.
        widthProperty().addListener((observable, before, width) -> pseudoClassStateChanged(NARROW, width.doubleValue() < QuoteColumns.NARROW));
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.RIGHT && event.getCode() != KeyCode.LEFT) return;
            if (!(getSelectionModel().getSelectedItem() instanceof Line.Business line) || line.branch().shelf().indexes().isEmpty()) return;
            if (line.open() != (event.getCode() == KeyCode.RIGHT)) fold(line.branch().name());
            event.consume();
        });
    }

    private static int companies(Quoted row) {
        return row instanceof BranchRow branch ? branch.shelf().companies().size() : IndexTable.size(((IndexRow) row).entry());
    }

    private static int indexes(Quoted row) {
        return row instanceof BranchRow branch ? branch.shelf().indexes().size() : 0;
    }

    @Override TableColumns columns() {
        return columns;
    }

    // ── What is in the list ─────────────────────────────────────

    /**
     * Shows these lines of business; the selected one stays selected as long as it is among them, else the first one is.
     *
     * @param place    where all numbers come from
     * @param why      why it is this place, in a sentence
     * @param unknown  which companies there are in none of them; empty when all are
     * @param measures in alphabetical order
     * @param whole    whether nothing is left out, because somebody looks for a word
     * @param reading  whether further prices are about to arrive
     * @param prices   the stored days of the indexes; null while nobody has read any
     */
    void show(String place, String why, String unknown, List<BranchMeasure> measures, boolean whole, boolean reading, MarketFacts prices) {
        List<BranchRow> next = new ArrayList<>();
        for (BranchMeasure measure : measures) {
            for (IndexEntry index : measure.shelf().indexes()) indexes.of(index, prices);
            BranchRow row = rows.computeIfAbsent(measure.shelf().name(), BranchRow::new);
            row.measured(measure, measure.index() == null ? null : indexes.get(measure.index().index().isin()), place, unknown, reading);
            next.add(row);
        }
        boolean other = found.isEmpty() || !place.equals(this.place);
        this.place = place;
        this.why = unknown.isEmpty() ? why : why + " " + unknown;
        this.whole = whole;
        found = next;
        arrange();
        arrived();
        columns.refresh();
        if (other) reveal();
    }

    @Override List<Line> lines() {
        List<Line> next = new ArrayList<>();
        if (found.isEmpty()) return next;
        List<BranchRow> first = found.stream().filter(row -> !row.without()).toList(), rest = found.stream().filter(BranchRow::without).toList();
        if (whole || rest.size() <= FEW || first.isEmpty()) {
            first = found;
            rest = List.of();
        }
        Comparator<Quoted> order = quotes.order();
        LocalDate newest = newest();
        next.add(new Line.Heading(place));
        add(order == null ? first : first.stream().sorted(order).toList(), newest, next);
        if (rest.isEmpty()) return next;
        if (isOpen(place)) add(order == null ? rest : rest.stream().sorted(order).toList(), newest, next);
        next.add(new Line.More(place, rest.size(), isOpen(place)));
        return next;
    }

    /** The indexes stay below their line of business, however the lines are sorted. */
    private void add(List<BranchRow> branches, LocalDate newest, List<Line> next) {
        for (BranchRow row : branches) {
            next.add(new Line.Business(row, told(row, newest), isOpen(row.name())));
            if (isOpen(row.name())) for (IndexEntry index : row.shelf().indexes()) next.add(new Line.Entry(indexes.get(index.index().isin()), index.name()));
        }
    }

    /** What a line is measured by, and of which day its numbers are when others have newer ones. */
    private String told(BranchRow row, LocalDate newest) {
        LocalDate day = row.price().get().day();
        return row.basis() + (day == null || newest == null || !day.isBefore(newest) ? "" : ", " + TodayText.ago(day, LocalDate.now(clock.withZone(BERLIN))));
    }

    private LocalDate newest() {
        return found.stream().map(row -> row.price().get().day()).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
    }

    @Override Map<String, Collection<BranchRow>> dated() {
        return found.isEmpty() ? Map.of() : Map.of(place, List.copyOf(found));
    }

    @Override void arrived() {
        super.arrived();
        LocalDate newest = newest();
        if (getItems().stream().anyMatch(line -> line instanceof Line.Business one && !told(one.branch(), newest).equals(one.told()))) arrange();
    }

    /** An index that a line is measured by is that line, unless it stands there itself. */
    @Override boolean select(String isin) {
        if (selected().filter(row -> row instanceof BranchRow branch && branch.index() != null && branch.index().isin().equalsIgnoreCase(isin)).isPresent()) return true;
        return super.select(isin);
    }

    @Override boolean bringIn(String isin) {
        for (BranchRow row : found) {
            boolean itself = row.isin().equalsIgnoreCase(isin);
            if (!itself && row.shelf().indexes().stream().noneMatch(index -> index.index().isin().equalsIgnoreCase(isin))) continue;
            // It is among the "9 weitere".
            if (at(row.isin()) < 0) fold(place);
            if (!itself && !isOpen(row.name())) fold(row.name());
            return true;
        }
        return false;
    }

    // ── The first column ────────────────────────────────────────

    /** The name above what its numbers come from; an index stands further in, with what comdirect calls it. */
    private final class Name extends NameCell {
        private final Label name = new Label(), below = new Label(), arrow = new Label();
        private final Region sign = new Region();
        private final Pane both = new Pane() {
            /** Every name asks for the room of the longest, else columns would leave when that one is scrolled into view. */
            @Override protected double computePrefWidth(double height) {
                double longest = found.stream().mapToDouble(row -> TextWidths.of(row.name(), name.getFont())).max().orElse(0);
                return Math.ceil(indent() + Math.max(longest + 1, Math.max(name.prefWidth(-1), below.prefWidth(-1))));
            }

            @Override protected double computeMinWidth(double height) {
                return 0;
            }

            @Override protected double computePrefHeight(double width) {
                return UPPER + LOWER;
            }

            @Override protected void layoutChildren() {
                double from = indent(), room = Math.max(0, getWidth() - from);
                arrow.resizeRelocate(0, 0, ARROW, UPPER + LOWER);
                layoutInArea(name, from, 0, room, below.getText().isEmpty() ? UPPER + LOWER : UPPER, 0, HPos.LEFT, VPos.CENTER);
                layoutInArea(below, from, UPPER, room, LOWER, 0, HPos.LEFT, VPos.CENTER);
            }
        };

        Name() {
            name.getStyleClass().add("branch-title");
            name.setMinWidth(0);
            below.getStyleClass().addAll("caption", "branch-basis");
            below.setMinWidth(0);
            sign.getStyleClass().add("arrow");
            // Beside no text it would grow to the size of its label.
            sign.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            arrow.getStyleClass().add("tree-disclosure-node");
            arrow.setGraphic(sign);
            tips.on(arrow, () -> getItem() instanceof Line.Business line ? line.open() ? "Indizes ausblenden" : "Indizes zeigen" : "");
            // The arrow unfolds the line and does not select it.
            arrow.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
                if (event.getButton() != MouseButton.PRIMARY || !(getItem() instanceof Line.Business line)) return;
                event.consume();
                fold(line.branch().name());
            });
            both.getChildren().addAll(arrow, name, below);
        }

        private double indent() {
            return ARROW + (getItem() instanceof Line.Entry ? INDENT : 0);
        }

        @Override String about(Line line) {
            return switch (line) {
                case Line.Heading heading -> why;
                case Line.Business business -> business.branch().about();
                case Line.Entry entry -> IndexTable.about(entry.index());
                case Line.More more -> "Dafür hat comdirect hier keinen Index, und es sind zu wenige Aktien mit Kursen für eine berechnete Linie.";
            };
        }

        @Override String said(Line line) {
            return null;
        }

        @Override Node drawn(Line line) {
            if (line instanceof Line.Business business) {
                name.setText(business.branch().name());
                below.setText(business.told());
                arrow.setVisible(!business.branch().shelf().indexes().isEmpty());
                sign.setRotate(business.open() ? 90 : 0);
            } else if (line instanceof Line.Entry entry) {
                String listed = entry.index().entry().index().name();
                name.setText(entry.name());
                below.setText(listed.equals(entry.name()) ? "" : listed);
                arrow.setVisible(false);
            }
            name.pseudoClassStateChanged(INDEX, line instanceof Line.Entry);
            // For the advisors two things and not one long name.
            AdvisorMay.read(below, below.getText().isEmpty() ? null : "(" + below.getText() + ")");
            both.requestLayout();
            return both;
        }
    }
}
