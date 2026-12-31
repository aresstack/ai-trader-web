package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarText;
import demo.ui.fx.present.Presentable;
import javafx.scene.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The dates on the board as an advisor may name and point at them, and the span of days, the country and the line of business as settings of the window. */
final class EventPresentation implements Presentable {
    /** Weeks or months ahead an advisor can turn to in one step. */
    private static final int AHEAD = 5;

    private final EventCalendarView view;
    private CalendarItem before;
    private boolean pointing;

    EventPresentation(EventCalendarView view) {
        this.view = view;
    }

    @Override public String heading() {
        return "Termine";
    }

    @Override public List<Item> items() {
        return view.visibleItems().stream().map(this::item).toList();
    }

    @Override public List<Item> all() {
        return view.page() == null ? List.of() : view.page().chosen().stream().map(this::item).toList();
    }

    private Item item(CalendarItem item) {
        return new Item(item.key(), CalendarText.line(item, view.page().today()));
    }

    @Override public Optional<Spot> show(String id) {
        if (view.page() == null) return Optional.empty();
        CalendarItem wanted = view.page().all().stream().filter(item -> item.key().equals(id)).findFirst().orElse(null);
        if (wanted == null) return Optional.empty();
        if (!pointing) before = view.chosen();
        pointing = true;
        Node node = view.point(wanted);
        return Optional.of(new Spot(node, () -> node.getScene() == null || !node.isVisible() ? null : node.getBoundsInLocal()));
    }

    @Override public void release() {
        if (!pointing) return;
        pointing = false;
        view.back(before);
        before = null;
    }

    @Override public List<Choice> choices() {
        boolean month = view.shape() == EventChoices.Layout.MONTH;
        List<String> names = new ArrayList<>(List.of(month ? "Dieser Monat" : "Diese Woche", month ? "Nächster Monat" : "Nächste Woche"));
        for (int steps = 2; steps <= AHEAD; steps++) names.add("In " + steps + (month ? " Monaten" : " Wochen"));
        List<Choice> choices = new ArrayList<>(List.of(new Choice("Zeitraum", view.periodText(), names, name -> view.ahead(names.indexOf(name)), "events-period")));
        choices.addAll(view.scope().choices());
        return choices;
    }

    @Override public boolean loading() {
        return view.loading();
    }
}
