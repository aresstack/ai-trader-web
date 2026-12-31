package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Place;
import demo.ui.fx.research.indexes.IndexesView.Show;
import demo.ui.fx.research.screener.DemoMarkets;
import demo.ui.fx.research.screener.StockChart.Range;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The index list of the market overview as somebody uses it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class IndexesViewTest extends IndexesOnScreen {
    private static final String GERMAN = DemoIndexes.baskets().getFirst().instrument().isin(), US = DemoIndexes.US_INSTRUMENT.isin();

    private static List<IndexRow> rows(IndexesView view) {
        return view.table().getItems().stream().filter(Line.Entry.class::isInstance).map(line -> ((Line.Entry) line).index()).toList();
    }

    private static List<String> names(IndexesView view) {
        return rows(view).stream().map(IndexRow::name).toList();
    }

    private static List<String> headings(IndexesView view) {
        return view.table().getItems().stream().filter(Line.Heading.class::isInstance).map(line -> ((Line.Heading) line).name()).toList();
    }

    private static List<Double> changes(IndexesView view) {
        return view.detailPart().table().getItems().stream().map(share -> share.price().get().change()).toList();
    }

    /** A click on the title of a column. */
    private static void title(ShareTable list, String column) throws Exception {
        fx(() -> {
            Node header = list.lookup(column);
            Point2D at = header.localToScene(header.getLayoutBounds().getCenterX(), header.getLayoutBounds().getCenterY());
            header.fireEvent(new MouseEvent(MouseEvent.MOUSE_RELEASED, at.getX(), at.getY(), at.getX(), at.getY(), MouseButton.PRIMARY, 1,
                    false, false, false, false, false, false, false, true, false, true, null));
            return null;
        });
    }

    private static String text(Node node) {
        return node instanceof Label label ? label.getText() : "";
    }

    private void awaitWinners(IndexesView view) throws Exception {
        await("the prices of all companies", () -> !changes(view).isEmpty() && changes(view).stream().noneMatch(change -> change.isNaN()));
        await("the winners first", () -> changes(view).equals(changes(view).stream().sorted(Comparator.reverseOrder()).toList()));
    }

    @Test void openingItIsEnoughToSeePricesWinnersAndLosers(@TempDir Path folder) throws Exception {
        IndexesView view = view(folder, 420);
        await("a price for every index", () -> rows(view).stream().allMatch(row -> row.price().get().price() > 0 && !Double.isNaN(row.price().get().change())));
        assertEquals(List.of("Deutschland", "USA", "Branchen Deutschland", "Branchen USA"), fx(() -> headings(view)));
        assertEquals(GERMAN, fx(() -> view.table().selected().orElseThrow().isin()), "the first one is taken without a click");
        await("its companies", () -> view.detailPart().table().getItems().size() == DemoIndexes.baskets().getFirst().companies().size());
        awaitWinners(view);
        List<Double> changes = fx(() -> changes(view));
        long up = changes.stream().filter(change -> Math.round(change * 100) > 0).count(), down = changes.stream().filter(change -> Math.round(change * 100) < 0).count();
        assertEquals(up + (up == 1 ? " steigt, " : " steigen, ") + down + (down == 1 ? " fällt" : " fallen"), fx(() -> view.detailPart().breadth().said()));
        assertTrue(fx(() -> view.detailPart().chart().isVisible()), "the course of the index stands above them");
        assertEquals("", fx(() -> DemoMarkets.picked(workspace)), "and no other window has changed");
    }

    @Test void oneClickMarksAndEnterGivesTheIndexToTheLinkedWindows(@TempDir Path folder) throws Exception {
        IndexesView view = view(folder, 420);
        fx(() -> view.table().select(US));
        await("the American companies", () -> view.detailPart().table().getItems().size() == DemoIndexes.basket(US).orElseThrow().companies().size());
        awaitWinners(view);
        assertEquals("", fx(() -> DemoMarkets.picked(workspace)));
        fx(() -> {
            press(view.table(), KeyCode.ENTER);
            return null;
        });
        await("the index in the linked windows", () -> US.equals(DemoMarkets.picked(workspace)));
        await("its companies for the lists", () -> workspace.scope().place() != null && US.equals(workspace.scope().place().index()));
        assertEquals(DemoIndexes.baskets().stream().mapToInt(basket -> 1 + basket.lines().size()).sum(), fx(() -> names(view).size()), "no other index disappears for it");

        String winner = fx(() -> view.detailPart().table().getItems().getFirst().isin());
        fx(() -> {
            view.detailPart().table().getSelectionModel().select(0);
            press(view.detailPart().table(), KeyCode.ENTER);
            return null;
        });
        await("the company in the linked windows", () -> winner.equals(DemoMarkets.picked(workspace)));
    }

    @Test void aClickOnTheirChangeTurnsWinnersAndLosersAround(@TempDir Path folder) throws Exception {
        IndexesView view = view(folder, 420);
        awaitWinners(view);
        ShareTable list = view.detailPart().table();
        title(list, "#share-change");
        assertEquals(fx(() -> changes(view).stream().sorted().toList()), fx(() -> changes(view)), "the losers first, with a single click");
        title(list, "#share-change");
        awaitWinners(view);
        for (int click = 1; click <= 2; click++) title(list, "#share-name");
        assertEquals(List.of("share-name"), fx(() -> list.getSortOrder().stream().map(TableColumn::getId).toList()));
        title(list, "#share-name");
        assertEquals(List.of("share-change"), fx(() -> list.getSortOrder().stream().map(TableColumn::getId).toList()), "never in no order at all");
        awaitWinners(view);
    }

    @Test void whatAnotherWindowIsNarrowedToHoldsHereAndIsTakenBackHere(@TempDir Path folder) throws Exception {
        IndexesView view = view(folder, 420);
        assertFalse(fx(() -> view.lookup("#index-filters").getPseudoClassStates().stream().anyMatch(state -> state.getPseudoClassName().equals("selected"))));
        assertTrue(fx(view::folded), "the choices are out of the way");
        elsewhere(view, Place.country("US", "USA"));
        await("the American indexes alone", () -> headings(view).equals(List.of("USA", "Branchen USA")));
        assertFalse(fx(view::folded), "what leaves something out is in sight");
        assertEquals("USA", fx(() -> view.filters().get(1).getValue()));
        fx(() -> {
            ((Button) view.lookup("#market-reset")).fire();
            return null;
        });
        await("all of them", () -> headings(view).contains("Deutschland"));
        await("the same for the other windows", () -> workspace.scope().place() == null);

        // A line of business chosen here holds there.
        fx(() -> {
            view.filters().get(2).setValue(view.filters().get(2).getItems().stream().filter(name -> name.startsWith("Industrie")).findFirst().orElseThrow());
            return null;
        });
        await("the indexes of that line of business", () -> !rows(view).isEmpty() && rows(view).stream().allMatch(row -> row.entry().sectors().contains("Industrie")));
        await("the same line of business in the other windows", () -> workspace.scope().branch() != null && "Industrie".equals(workspace.scope().branch().name()));
    }

    @Test void aWordNoIndexHasLeadsToTheCompanies(@TempDir Path folder) throws Exception {
        IndexesView view = view(folder, 420);
        IndexMember share = demo.indices.composition(US).orElseThrow().members().getFirst();
        fx(() -> {
            type(view, share.isin());
            return null;
        });
        await("the way to the company", () -> text(view.lookup("#index-catalog .empty-sentence")).equals("Kein Index heißt so, aber ein Unternehmen."));
        fx(() -> {
            ((Button) view.lookup("#index-catalog .empty-action")).fire();
            return null;
        });
        await("the company", () -> view.shown() == Show.COMPANIES && view.companies().getItems().stream().map(ShareRow::isin).toList().equals(List.of(share.isin())));
        fx(() -> {
            type(view, "");
            return null;
        });
        Set<String> all = DemoIndexes.baskets().stream().flatMap(basket -> demo.indices.composition(basket.instrument().isin()).orElseThrow().members().stream()).map(IndexMember::isin)
                .collect(Collectors.toSet());
        await("every company with its price", () -> view.companies().getItems().size() == all.size()
                && view.companies().getItems().stream().allMatch(row -> row.price().get().price() > 0));

        // An index somebody asks for comes into view although a word is still in the field that would hide it.
        fx(() -> {
            view.show(Show.PLACES);
            type(view, "Technologie");
            view.look(GERMAN);
            return null;
        });
        await("the index", () -> view.table().selected().orElseThrow().isin().equals(GERMAN));
    }

    @Test void theWindowComesBackAsItWasLeft(@TempDir Path folder) throws Exception {
        IndexesView view = view(folder, 420);
        fx(() -> {
            view.show(Show.SECTORS);
            view.detailPart().range().getItems().stream().filter(item -> Range.QUARTER.label().equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
        await("the lines of business", () -> view.branches().isVisible() && !view.branches().getItems().isEmpty());
        IndexesView again = window("another", 420);
        assertEquals(Show.SECTORS, fx(again::shown));
        assertEquals(Range.QUARTER, fx(() -> ((ChoiceMenu<?>) again.detailPart().range()).value()));
    }

    @Test void theRoomDecidesWhereThingsStand(@TempDir Path folder) throws Exception {
        IndexesView view = view(folder, 300);
        awaitWinners(view);
        fx(() -> {
            view.layout();
            Node list = view.table(), detail = view.detailPart();
            assertTrue(detail.localToScene(0, 0).getY() >= list.localToScene(0, 0).getY() + list.getLayoutBounds().getHeight() - 1, "below the list where there is little room");
            assertTrue(view.folded());
            return null;
        });
        fx(() -> {
            stage.setWidth(1000);
            return null;
        });
        await("the companies beside the indexes", () -> view.detailPart().localToScene(0, 0).getX() >= view.table().localToScene(0, 0).getX() + view.table().getWidth() - 1);
        fx(() -> {
            assertFalse(view.folded(), "the choices stand in the bar");
            assertTrue(view.filters().stream().allMatch(box -> box.getScene() != null && box.isVisible() && box.getWidth() > 60));
            return null;
        });
    }

    @Test void everyScopeAnswersWhatItCannotShow(@TempDir Path folder) throws Exception {
        IndexesView view = view(folder, 420);
        elsewhere(view, Place.country("JP", "Japan"));
        await("the reason", () -> view.gaps().containsKey(MarketScope.Part.PLACE));
        assertFalse(fx(() -> names(view).isEmpty()), "a country without an index hides nothing");
    }
}
