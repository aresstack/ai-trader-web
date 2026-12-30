package demo.ui.fx.settings;

import demo.ui.fx.setup.access.Access;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.toolwindow.Icons;
import javafx.beans.InvalidationListener;

import java.util.ArrayList;
import java.util.List;

/**
 * "Zugänge": every login and every key the program can use, each with what it is good for, what it costs and
 * whether it works. The states load by themselves when the page is looked at; what is entered holds at once.
 */
final class AccessPage extends SettingsPage {
    static final String ID = "access";

    private final Accesses accesses;
    private final List<AccessRow> rows = new ArrayList<>();

    AccessPage(Accesses accesses) {
        this(ID, "Zugänge", accesses, accesses.groups());
    }

    /** Only some of the groups, as the setup goes through them. */
    AccessPage(String id, String title, Accesses accesses, List<Accesses.Group> groups) {
        super(id, title, Icons.PLUG);
        this.accesses = accesses;
        InvalidationListener follow = observable -> tell();
        for (Accesses.Group group : groups) {
            SettingsSection card = section(group.title());
            for (Access access : group.accesses()) {
                if (!access.offered()) continue;
                AccessRow row = new AccessRow(access, accesses);
                row.keepingProperty().addListener(follow);
                row.refusalProperty().addListener(follow);
                rows.add(row);
                card.wide(row);
            }
        }
    }

    /** The window waits for what is being kept, and does not close over a key that lies nowhere yet. */
    private void tell() {
        busy(rows.stream().anyMatch(row -> row.keepingProperty().get()));
        problem(rows.stream().filter(row -> !row.refusalProperty().get().isEmpty()).findFirst()
                .map(row -> row.title() + " ist noch nicht gespeichert.").orElse(""));
    }

    @Override protected void shown() {
        accesses.look();
    }

    @Override protected void closed() {
        rows.forEach(AccessRow::close);
    }
}
