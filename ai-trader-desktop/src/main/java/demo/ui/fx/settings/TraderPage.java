package demo.ui.fx.settings;

import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.research.trader.TraderFields;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Control;
import javafx.scene.control.MenuButton;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * "Mein Handel": what the user trades and how much one trade may cost. Everything that suggests, sizes or
 * explains a trade goes by it. Only what was changed here is stored, so that a change an advisor makes while the
 * window is open stays.
 */
final class TraderPage extends SettingsPage {
    /** The drop-downs stand below each other, all as wide as this; one that names several choices grows. */
    private static final double CHOICE_WIDTH = 150;

    private final TraderProfiles profiles;
    /** Whether passing the page without a change counts as agreeing with what stands there. */
    private final boolean step;
    private final List<UnaryOperator<TraderProfile>> changes = new ArrayList<>();

    TraderPage(TraderProfiles profiles) {
        this(profiles, false);
    }

    /** @param step as a step of the setup: whoever goes through it has seen what the program goes by, and agrees */
    TraderPage(TraderProfiles profiles, boolean step) {
        super("trader", "Mein Handel", Icons.TICKET);
        this.profiles = profiles;
        this.step = step;
        done(profiles.chosen());
        TraderFields fields = new TraderFields(profiles.current(), changes::add);
        SettingsSection card = section("Was und wie viel").help("Danach richten sich Ideen, Rücksetzer, Suchen, vorgeschlagene "
                + "Stückzahlen und die Erklärungen der Berater.");
        for (TraderFields.Field field : fields.all()) {
            if (field.control() instanceof ComboBoxBase<?> choice) choice.setPrefWidth(CHOICE_WIDTH);
            if (field.control() instanceof MenuButton choices) choices.setMinWidth(CHOICE_WIDTH);
            // Everything in this window can be reached with the Tab key.
            if (field.control() instanceof Control control) control.setFocusTraversable(true);
            if (field.control() instanceof CheckBox box) {
                box.setText(field.name());
                card.check(box, field.explanation());
            } else {
                card.row(field.name(), field.explanation(), field.control());
            }
        }
    }

    @Override protected void save() {
        if (changes.isEmpty() && !step) return;
        profiles.change(profile -> {
            TraderProfile result = profile;
            for (UnaryOperator<TraderProfile> change : changes) result = change.apply(result);
            return result;
        });
        changes.clear();
        done(true);
    }
}
