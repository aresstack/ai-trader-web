package demo.ui.fx.settings;

import demo.ui.fx.setup.access.Access;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.toolwindow.Icons;

/**
 * "Zugänge": every login and every key the program can use, each with what it is good for, what it costs and
 * whether it works. The states load by themselves when the page is looked at; what is entered holds at once.
 */
final class AccessPage extends SettingsPage {
    static final String ID = "access";

    private final AccessRows rows;

    AccessPage(Accesses accesses) {
        super(ID, "Zugänge", Icons.PLUG);
        rows = new AccessRows(accesses, this::tell);
        for (Accesses.Group group : accesses.groups()) {
            SettingsSection card = section(group.title());
            for (Access access : group.accesses()) rows.add(card, access);
        }
    }

    private void tell() {
        busy(rows.keeping());
        problem(rows.problem());
    }

    @Override protected void shown() {
        rows.look();
    }

    @Override protected void closed() {
        rows.close();
    }
}
