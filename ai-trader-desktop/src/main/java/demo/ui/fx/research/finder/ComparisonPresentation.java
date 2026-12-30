package demo.ui.fx.research.finder;

import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.finder.ComparisonSheet.Cell;
import demo.ui.fx.research.finder.ComparisonSheet.Line;
import demo.ui.fx.research.finder.ComparisonTable.Column;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The comparison for the advisors: every product, every question with the answers of all products, and the picture. A
 * question is called by its name, a product by its number, and the answer of one to the other by both.
 */
final class ComparisonPresentation implements Presentable {
    private static final String OF = " · ";

    private final ComparisonView view;
    private boolean opened;

    ComparisonPresentation(ComparisonView view) {
        this.view = view;
    }

    @Override public String heading() {
        return "Die Produkte nebeneinander, Zeile für Zeile, und ihr Auszahlungsbild";
    }

    @Override public List<Choice> choices() {
        return view.payoff().choices();
    }

    @Override public List<Item> items() {
        List<Item> items = new ArrayList<>();
        for (Column column : view.table().columns()) items.add(new Item(column.key(), product(column)));
        for (Line line : view.table().sheet().lines()) if (!line.heading()) items.add(new Item(line.name(), line.name() + ": " + answers(line)));
        items.addAll(view.payoff().items());
        return items;
    }

    @Override public List<Item> all() {
        List<Item> items = new ArrayList<>(items());
        for (Line line : view.table().sheet().lines()) {
            for (Column column : view.table().columns()) {
                Cell cell = line.cells().get(column.key());
                if (cell != null) items.add(new Item(line.name() + OF + column.key(), line.name() + " bei " + column.name() + ": " + cell.whole()));
            }
        }
        return items;
    }

    private static String product(Column column) {
        return String.join(OF, java.util.stream.Stream.of(column.name(), column.number(), column.how(), column.note(), column.doubts().replace("\n", " ")).filter(text -> !text.isBlank()).toList());
    }

    private String answers(Line line) {
        List<String> answers = new ArrayList<>();
        for (Column column : view.table().columns()) {
            Cell cell = line.cells().get(column.key());
            if (cell != null) answers.add(column.name() + " " + cell.whole() + (cell.best() ? " (am besten)" : ""));
        }
        return String.join("; ", answers);
    }

    @Override public Optional<Spot> show(String id) {
        Optional<Spot> painted = view.payoff().point(id);
        if (painted.isPresent()) {
            opened |= view.reveal();
            return painted;
        }
        ComparisonTable table = view.table();
        for (Column column : table.columns()) {
            if (id.equals(column.key())) return spot(column.key(), "");
            for (Line line : table.sheet().lines()) if (id.equals(line.name() + OF + column.key())) return spot(column.key(), line.name());
        }
        for (Line line : table.sheet().lines()) if (id.equals(line.name())) return spot("", line.name());
        return Optional.empty();
    }

    private Optional<Spot> spot(String product, String question) {
        ComparisonTable table = view.table();
        table.reveal(product, question);
        return Optional.of(new Spot(table, () -> table.area(product, question)));
    }

    @Override public void release() {
        view.payoff().release();
        if (opened) view.conceal();
        opened = false;
    }

    @Override public boolean loading() {
        return view.loading();
    }
}
