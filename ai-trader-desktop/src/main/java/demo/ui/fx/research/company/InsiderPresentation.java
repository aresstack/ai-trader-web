package demo.ui.fx.research.company;

import demo.ui.fx.present.Presentable;

import java.util.List;
import java.util.Optional;

/** What the window about insiders says, row by row, for an advisor to name and to frame; a row that opens is opened. */
final class InsiderPresentation implements Presentable {
    private final InsiderWindow window;

    InsiderPresentation(InsiderWindow window) {
        this.window = window;
    }

    @Override public String heading() {
        return "Geschäfte der Insider";
    }

    @Override public List<Item> items() {
        return window.marks().stream().map(mark -> new Item(mark.id(), mark.text())).toList();
    }

    @Override public Optional<Spot> show(String id) {
        return window.marks().stream().filter(mark -> mark.id().equals(id)).findFirst().flatMap(mark -> mark.show().get());
    }

    @Override public void release() {
    }

    @Override public boolean loading() {
        return window.loading();
    }
}
