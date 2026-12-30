package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.workspace.CompanyTab;
import demo.ui.fx.present.Presentable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What the window says, row by row, for an advisor to name and to frame. What stands in another tab than the one in
 * front is found as well, and by the same name; pointing at it brings that tab to the front, as a click on its name
 * would. A name that more than one tab uses, such as "Umsatz", means the tab in front; in the others it is said with
 * the name of the tab.
 */
final class CompanyPresentation implements Presentable {
    /** A row, the tab it stands in and the name it is found by in the whole window. */
    private record Place(CompanyTab tab, String id, TabContent.Mark mark) {
    }

    private final CompanyWindow window;

    CompanyPresentation(CompanyWindow window) {
        this.window = window;
    }

    @Override public String heading() {
        return "Im Reiter " + window.front().label();
    }

    @Override public List<Item> items() {
        return places().stream().filter(place -> place.tab() == window.front()).map(place -> new Item(place.id(), place.mark().text())).toList();
    }

    @Override public List<Item> all() {
        return places().stream().map(place -> new Item(place.id(), (place.tab() == window.front() ? "" : "Im Reiter " + place.tab().label() + ": ") + place.mark().text())).toList();
    }

    /** Every row of the window, those of the tab in front first. */
    private List<Place> places() {
        List<CompanyTab> tabs = new ArrayList<>(List.of(CompanyTab.values()));
        tabs.remove(window.front());
        tabs.addFirst(window.front());
        List<Place> places = new ArrayList<>();
        Set<String> taken = new HashSet<>();
        for (CompanyTab tab : tabs) {
            for (TabContent.Mark mark : window.marks(tab)) places.add(new Place(tab, taken.add(mark.id()) ? mark.id() : tab.label() + "/" + mark.id(), mark));
        }
        return places;
    }

    @Override public Optional<Spot> show(String id) {
        release();
        Optional<Place> found = places().stream().filter(place -> place.id().equals(id)).findFirst();
        if (found.isEmpty()) return Optional.empty();
        window.bring(found.get().tab());
        return found.get().mark().show().get();
    }

    @Override public void release() {
        window.release();
    }

    @Override public boolean loading() {
        return window.loading();
    }
}
