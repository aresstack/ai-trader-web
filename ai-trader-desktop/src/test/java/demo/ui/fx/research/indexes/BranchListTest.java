package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.application.indexes.BranchGuide;
import com.aresstack.aitrader.domain.MarketScope.Place;
import demo.ui.fx.research.indexes.IndexesView.Show;
import demo.ui.fx.research.screener.DemoMarkets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The lines of business of the market overview as somebody uses them, each with its course and its percentages. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class BranchListTest extends IndexesOnScreen {
    /** Of these the invented market has an index; of "Software" it has only four companies. */
    private static final String BANKS = "Banken", TECHNOLOGY = "Technologie", SOFTWARE = "Software";

    /** The list with all its numbers; nobody has clicked anything but the view. */
    private IndexesView lines(Path folder, double width) throws Exception {
        IndexesView view = view(folder, width);
        fx(() -> {
            view.show(Show.SECTORS);
            return null;
        });
        awaitNumbers(view);
        return view;
    }

    private static void awaitNumbers(IndexesView view) throws Exception {
        await("a course for every line that can have one", () -> {
            List<BranchRow> rows = rows(view);
            return rows.stream().anyMatch(BranchRow::computed) && rows.stream().filter(row -> !row.without())
                    .allMatch(row -> !Double.isNaN(row.price().get().change()) && row.stored().get().line(LineSpan.MONTHS).length > 40);
        });
    }

    private static List<BranchRow> rows(IndexesView view) {
        return view.branches().getItems().stream().filter(Line.Business.class::isInstance).map(line -> ((Line.Business) line).branch()).toList();
    }

    private static List<String> names(IndexesView view) {
        return rows(view).stream().map(BranchRow::name).toList();
    }

    private static BranchRow row(IndexesView view, String name) {
        return rows(view).stream().filter(row -> row.name().equals(name)).findFirst().orElseThrow();
    }

    private static String place(IndexesView view) {
        return view.branches().getItems().isEmpty() ? "" : ((Line.Heading) view.branches().getItems().getFirst()).name();
    }

    /** The indexes that stand below a line of business now. */
    private static List<String> below(IndexesView view, String branch) {
        List<Line> lines = view.branches().getItems();
        int from = view.branches().at(BranchRow.key(branch)) + 1;
        return lines.subList(from, lines.size()).stream().takeWhile(Line.Entry.class::isInstance).map(line -> ((Line.Entry) line).name()).toList();
    }

    /** The cell with the name of a line, as it is on screen after scrolling to it. */
    private static Node cell(IndexesView view, String branch) throws Exception {
        fx(() -> {
            view.branches().scrollTo(view.branches().at(BranchRow.key(branch)));
            return null;
        });
        await(branch + " on screen", () -> shown(view, branch).isPresent());
        return fx(() -> shown(view, branch).orElseThrow());
    }

    private static Optional<Node> shown(IndexesView view, String branch) {
        return view.branches().lookupAll(".index-title").stream()
                .filter(node -> node instanceof TableCell<?, ?> cell && cell.getItem() instanceof Line.Business line && line.branch().name().equals(branch)).findFirst();
    }

    private static List<String> said(Node cell) throws Exception {
        return fx(() -> Stream.of(".branch-title", ".branch-basis").map(cell::lookup).map(Label.class::cast).map(Label::getText).toList());
    }

    private static MouseEvent press() {
        return new MouseEvent(MouseEvent.MOUSE_PRESSED, 1, 1, 1, 1, MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, true, null);
    }

    @Test void everyLineOfBusinessHasACourseAndSaysWhereItComesFrom(@TempDir Path folder) throws Exception {
        IndexesView view = lines(folder, 480);
        assertEquals("USA", fx(() -> place(view)), "nobody has chosen a place, so it is the one with the most companies");
        List<String> names = fx(() -> names(view));
        assertEquals(names.stream().sorted(java.text.Collator.getInstance(java.util.Locale.GERMAN)).toList(), names);
        assertTrue(names.containsAll(List.of(BANKS, "Halbleiter", "Lebensmittel und Getränke", SOFTWARE, TECHNOLOGY)), names.toString());

        // An official index stands for its line of business with its own numbers.
        assertEquals(List.of(BANKS, "Index Demo US Banken"), said(cell(view, BANKS)));
        IndexRow index = fx(() -> row(view, BANKS).index());
        assertEquals(index.price().get(), fx(() -> row(view, BANKS).price().get()));
        assertEquals(index.stored().get(), fx(() -> row(view, BANKS).stored().get()));

        // Without one the course is computed from the companies, which is said in the list, above the companies and in the tooltip.
        BranchRow computed = fx(() -> row(view, SOFTWARE));
        assertTrue(computed.computed());
        assertEquals("berechnet aus 4 Aktien", computed.basis());
        fx(() -> view.branches().select(computed.isin()));
        await("its companies", () -> view.detailPart().table().getItems().size() == 4);
        assertEquals("berechnet, kein offizieller Index", fx(() -> view.detailPart().note()));
        assertTrue(computed.about().contains("comdirect hat hier keinen Index dafür. Deshalb ist die Linie berechnet"), computed.about());
        await("the prices of its companies", () -> view.detailPart().table().getItems().stream().noneMatch(share -> Double.isNaN(share.price().get().change())));
        List<Double> changes = fx(() -> view.detailPart().table().getItems().stream().map(share -> share.price().get().change()).sorted().toList());
        double change = fx(() -> computed.price().get().change());
        assertTrue(change > changes.getFirst() && change < changes.getLast(), change + " is no average of " + changes);
        assertFalse(fx(() -> view.detailPart().star().getParent().isVisible()), "no watchlist can be made of it");

        // Those with neither an index nor enough companies stand apart and are not hidden.
        Line.More more = fx(() -> (Line.More) view.branches().getItems().getLast());
        fx(() -> {
            view.branches().fold(more.heading());
            return null;
        });
        List<BranchRow> without = fx(() -> rows(view).stream().filter(BranchRow::without).toList());
        assertEquals(more.count(), without.size());
        assertTrue(without.stream().allMatch(row -> List.of("zu wenige Unternehmen", "hier kein Unternehmen").contains(row.basis()) && !row.price().get().known()), "no number is made up");
    }

    /** Four weeks as in the watchlist, or three months. What is chosen holds for all lists of the window and stays. */
    @Test void theSmallLinesShowThreeMonthsOrFourWeeks(@TempDir Path folder) throws Exception {
        IndexesView view = lines(folder, 900);
        assertEquals(List.of("3 Monate", "3 Monate"), fx(() -> titles(view)));
        await("three months", () -> points(view, BANKS) == 63);
        fx(() -> {
            choice(view, "Kurslinie der letzten vier Wochen").fire();
            return null;
        });
        assertEquals(List.of("4 Wochen", "4 Wochen"), fx(() -> titles(view)));
        await("four weeks", () -> points(view, BANKS) == 20);
        assertTrue(view.branches().isVisible(), "the view itself stays");
        fx(() -> {
            type(view, "Technologie");
            view.show(Show.PLACES);
            return null;
        });
        assertEquals("4 Wochen", fx(() -> title(view.table(), "index-line")));

        IndexesView again = window("window", 900);
        assertEquals(List.of("4 Wochen", "4 Wochen"), fx(() -> titles(again)), "another window finds it as it was left");
        assertTrue(fx(() -> ((RadioMenuItem) choice(again, "Kurslinie der letzten vier Wochen")).isSelected()));
    }

    private static MenuItem choice(IndexesView view, String label) {
        return ((MenuButton) view.lookup("#index-show")).getItems().stream().filter(item -> label.equals(item.getText())).findFirst().orElseThrow();
    }

    /** What stands above the small lines of the list and of the companies beside it. */
    private static List<String> titles(IndexesView view) {
        return List.of(title(view.branches(), "branch-line"), title(view.detailPart().table(), "share-line"));
    }

    private static String title(TableView<?> list, String column) {
        return list.getColumns().stream().filter(one -> column.equals(one.getId())).findFirst().orElseThrow().getText();
    }

    /** From how many closes the small line of a line of business is drawn. */
    private static int points(IndexesView view, String branch) {
        return view.branches().lookupAll(".table-cell").stream().map(node -> (TableCell<?, ?>) node)
                .filter(cell -> "branch-line".equals(cell.getTableColumn().getId()) && cell.getTableRow().getItem() instanceof Line.Business line && line.branch().name().equals(branch))
                .map(cell -> (javafx.scene.shape.Path) cell.lookup(".line")).mapToInt(drawn -> drawn.getElements().size()).findFirst().orElse(0);
    }

    @Test void theArrowUnfoldsTheIndexesAndSelectsNothing(@TempDir Path folder) throws Exception {
        IndexesView view = lines(folder, 480);
        assertEquals(BANKS, fx(() -> view.branches().selected().orElseThrow().name()), "the first one is taken without a click");
        Node software = cell(view, SOFTWARE), technology = cell(view, TECHNOLOGY);
        assertFalse(fx(() -> software.lookup(".tree-disclosure-node").isVisible()), "it has none");
        fx(() -> {
            technology.lookup(".tree-disclosure-node").fireEvent(press());
            return null;
        });
        assertEquals(List.of("Demo US Technologie", "Demo Technologie"), fx(() -> below(view, TECHNOLOGY)), "that of the place first, then those of others");
        assertEquals(BANKS, fx(() -> view.branches().selected().orElseThrow().name()));
        fx(() -> {
            view.branches().getSelectionModel().clearAndSelect(view.branches().at(BranchRow.key(TECHNOLOGY)));
            press(view.branches(), KeyCode.LEFT);
            return null;
        });
        assertEquals(List.of(), fx(() -> below(view, TECHNOLOGY)));
        fx(() -> {
            press(view.branches(), KeyCode.RIGHT);
            return null;
        });
        assertEquals(2, fx(() -> below(view, TECHNOLOGY).size()));

        // Another window finds the list as it was left.
        IndexesView again = window("window", 480);
        await("the same line, unfolded", () -> again.branches().selected().filter(row -> row.name().equals(TECHNOLOGY)).isPresent() && below(again, TECHNOLOGY).size() == 2);
    }

    @Test void enterGivesTheLineAndItsIndexToTheLinkedWindows(@TempDir Path folder) throws Exception {
        IndexesView view = lines(folder, 480);
        int all = fx(() -> rows(view).size());
        String index = fx(() -> row(view, BANKS).index().isin());
        assertEquals("", fx(() -> DemoMarkets.picked(workspace)), "a mere look changes nothing elsewhere");
        fx(() -> {
            press(view.branches(), KeyCode.ENTER);
            return null;
        });
        await("the index for the chart", () -> index.equals(DemoMarkets.picked(workspace)));
        await("the line of business for the lists", () -> workspace.scope().branch() != null && BANKS.equals(workspace.scope().branch().name()));
        assertEquals(all, fx(() -> rows(view).size()), "no other line disappears for it");

        // A computed line is no security, so the chart keeps what it has.
        fx(() -> {
            view.branches().select(BranchRow.key(SOFTWARE));
            press(view.branches(), KeyCode.ENTER);
            return null;
        });
        await("the other line of business", () -> SOFTWARE.equals(workspace.scope().branch().name()));
        assertEquals(index, fx(() -> DemoMarkets.picked(workspace)));
        passOn(view);
        assertEquals(SOFTWARE, fx(() -> view.branches().selected().orElseThrow().name()));
    }

    @Test void aChosenCountryMeasuresEveryLineThere(@TempDir Path folder) throws Exception {
        IndexesView view = lines(folder, 480);
        elsewhere(view, Place.country("DE", "Deutschland"));
        await("the German lines", () -> place(view).equals("Deutschland") && !rows(view).isEmpty());
        awaitGerman(view);
        assertEquals("Demo Technologie", fx(() -> row(view, TECHNOLOGY).index().name()));
        assertEquals(List.of("Demo Technologie"), fx(() -> row(view, TECHNOLOGY).shelf().indexes().stream().map(entry -> entry.name()).toList()), "the American one is not mixed in");
        // An index chosen in another window stands below its line and is not taken for the line of another country.
        fx(() -> {
            view.look(DemoIndexes.baskets().getFirst().instrument().isin());
            return null;
        });
        assertFalse(fx(() -> rows(view).isEmpty()));
    }

    private static void awaitGerman(IndexesView view) throws Exception {
        await("their courses", () -> rows(view).stream().filter(row -> row.index() != null).filter(row -> !Double.isNaN(row.price().get().change())).count() >= 4);
    }

    @Test void aWordFindsTheLineByWhatPeopleCallIt(@TempDir Path folder) throws Exception {
        IndexesView view = lines(folder, 480);
        // Comdirect calls it "Essen & Trinken"; with this word the overview once had companies and no index (#636).
        for (String word : List.of("Essen und Trinken", "bier")) {
            fx(() -> {
                type(view, word);
                return null;
            });
            await("the line for " + word, () -> names(view).equals(List.of("Lebensmittel und Getränke")));
        }
        assertEquals(1, fx(() -> rows(view).getFirst().shelf().own().size()), "with its index");
        // No line of business is called that, but indexes are found by it.
        fx(() -> {
            type(view, "Demo-Index");
            return null;
        });
        await("the indexes instead", () -> view.table().isVisible() && !view.table().getItems().isEmpty());
        fx(() -> {
            type(view, "");
            return null;
        });
        await("all lines again", () -> view.branches().isVisible() && names(view).size() > 10);
    }

    @Test void whatAnotherWindowChoosesIsSelectedAmongAllOthers(@TempDir Path folder) throws Exception {
        IndexesView view = lines(folder, 480);
        int all = fx(() -> rows(view).size());
        String hidden = "Chemie";
        assertFalse(fx(() -> names(view).contains(hidden)), "it has too few companies here");
        fx(() -> workspace.showBranch(BranchGuide.bundled().branch(hidden).orElseThrow()));
        await("the choice in the workspace", () -> workspace.scope().branch() != null);
        passOn(view);
        await("the line", () -> view.branches().selected().filter(row -> row.name().equals(hidden)).isPresent());
        assertTrue(fx(() -> rows(view).size()) > all, "the others are still there");
        await("in sight", () -> view.branches().lookupAll(".table-row-cell").stream().map(node -> (javafx.scene.control.TableRow<?>) node)
                .anyMatch(row -> row.isSelected() && row.getItem() instanceof Line.Business line && line.branch().name().equals(hidden)
                        && row.getBoundsInParent().getMinY() >= 0 && row.getBoundsInParent().getMaxY() <= view.branches().getHeight()));
        assertEquals("zu wenige Unternehmen", fx(() -> view.detailPart().note()));
    }

    /** The names are what the list is about: other columns leave first, and none of them comes and goes while one scrolls. */
    @Test void noNameIsCutWhereThereIsRoomForTheChange(@TempDir Path folder) throws Exception {
        IndexesView view = lines(folder, 480);
        for (double width : List.of(480.0, 380.0, 330.0)) {
            fx(() -> {
                stage.setWidth(width);
                return null;
            });
            await("the columns at " + width, () -> Math.abs(view.branches().getWidth() - width) < 40
                    && view.branches().getVisibleLeafColumns().stream().mapToDouble(column -> column.getWidth()).sum() <= view.branches().getWidth());
            fx(() -> {
                view.layout();
                double name = view.branches().getVisibleLeafColumns().getFirst().getWidth();
                assertTrue(name >= 195, "\"Lebensmittel und Getränke\" needs more than " + name + " at " + width);
                assertTrue(view.branches().getVisibleLeafColumns().stream().anyMatch(column -> column.getId().equals("branch-change")));
                return null;
            });
        }
        assertTrue(fx(() -> view.branches().getVisibleLeafColumns().stream().map(column -> column.getId()).filter(Objects::nonNull).toList()).size() >= 2);
    }
}
