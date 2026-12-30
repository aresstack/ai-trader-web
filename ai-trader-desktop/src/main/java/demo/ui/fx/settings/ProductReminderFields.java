package demo.ui.fx.settings;

import com.aresstack.aitrader.application.product.ProductMemory;
import com.aresstack.aitrader.application.product.ProductReminders;
import com.aresstack.aitrader.domain.product.ProductText;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;

import java.util.List;
import java.util.function.Function;

/** When the user wants to hear of the warrants, knock-outs and certificates they hold. */
final class ProductReminderFields {
    private static final String NEVER = "Nie";

    private final ProductMemory memory;
    private final ComboBox<Integer> expiry;
    private final ComboBox<Double> decay;
    private final ComboBox<Double> barrier;
    private final ComboBox<Integer> report;
    private final CheckBox quotes = new CheckBox("Wenn niemand einen Geldkurs stellt");

    ProductReminderFields(ProductMemory memory) {
        this.memory = memory;
        ProductReminders now = memory.current().reminders();
        expiry = choice("product-expiry", List.of(30, 10, 3), 0, now.expiryDays(), ProductReminderFields::days);
        decay = choice("product-decay", List.of(0.5, 1.0, 1.5, 2.0, 3.0, 5.0), 0.0, now.decay(), limit -> "Ab " + percent(limit) + " Verlust am Tag");
        barrier = choice("product-barrier", List.of(10.0, 8.0, 5.0, 3.0, 2.0), 0.0, now.barrier(), limit -> "Ab " + percent(limit) + " Abstand");
        report = choice("product-report", List.of(1, 3, 5, 10), 0, now.reportDays(), days -> days == 1 ? "1 Tag vorher" : days + " Tage vorher");
        quotes.setId("product-quotes");
        quotes.setSelected(now.quotes());
    }

    void addTo(SettingsSection section) {
        section.row("Letzter Tag", "Ein Schein, der ausläuft, meldet sich in diesen Abständen, auch einer im Übungskonto.", expiry)
                .row("Zeitwert", "So viel verliert ein Schein, während sich die Aktie nicht bewegt. Gegen Ende wird es immer mehr.", decay)
                .row("Knock-out", "Jeder Knock-out-Schein in deinem Depot bekommt einen Alarm. Löschst du ihn, kommt er nicht wieder.", barrier)
                .row("Quartalszahlen", "Termine vor dem letzten Tag deiner Scheine, mit dem Wert nach dem üblichen Kurssprung.", report)
                .check(quotes, "Ohne Geldkurs kannst du nicht verkaufen. Die Meldung kommt nach fünf Minuten während der Handelszeit.");
    }

    void save() {
        ProductReminders wanted = new ProductReminders(expiry.getValue(), decay.getValue(), barrier.getValue(), report.getValue(), quotes.isSelected());
        memory.change(state -> state.with(wanted));
    }

    /** The offered values and the one in force, which may come from another version; never stands last. */
    private static <T extends Comparable<T>> ComboBox<T> choice(String id, List<T> offered, T never, T now, Function<T, String> name) {
        ComboBox<T> choice = new ComboBox<>();
        choice.setId(id);
        choice.getItems().addAll(offered);
        choice.getItems().add(never);
        if (!choice.getItems().contains(now)) choice.getItems().addFirst(now);
        Controls.named(choice, value -> value.equals(never) ? NEVER : name.apply(value));
        choice.setValue(now);
        return choice;
    }

    /** "30, 10 und 3 Tage vorher". */
    private static String days(int first) {
        List<Integer> days = ProductReminders.EXPIRY.stream().filter(day -> day <= first).toList();
        if (days.isEmpty()) return first + " Tage vorher";
        String last = days.getLast() + " Tage vorher";
        return days.size() == 1 ? last : String.join(", ", days.subList(0, days.size() - 1).stream().map(String::valueOf).toList()) + " und " + last;
    }

    private static String percent(double value) {
        return ProductText.percent(value / 100);
    }
}
