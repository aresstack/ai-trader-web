package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import demo.ui.fx.setup.access.Access;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.KeePassAccess;

/** The first step of the setup: KeePass, which keeps everything secret, comdirect, and whether it logs in by itself. */
final class LoginStep extends SettingsPage {
    private static final String ID = "login";
    /** Where KeePass is coupled, see {@link #turnTo}. */
    static final String KEEPASS = ID + "/access-" + KeePassAccess.ID;

    private final BrokerLoginSettings settings;
    private final AccessRows rows;
    private final AutomaticLogin login;

    LoginStep(BrokerLoginSettings settings, Accesses accesses) {
        super(ID, "Anmelden", LoginPage.KEY);
        this.settings = settings;
        rows = new AccessRows(accesses, this::tell);
        login = new AutomaticLogin(settings, accesses, () -> point("access-" + KeePassAccess.ID), this::tell);
        for (Accesses.Group group : accesses.groups()) {
            if (!group.id().equals(Accesses.LOGIN)) continue;
            SettingsSection card = section(group.title());
            for (Access access : group.accesses()) rows.add(card, access);
        }
        login.addTo(section("Automatische Anmeldung"));
        tell();
    }

    private void tell() {
        done(rows.anyWorks());
        problem(login.problem());
    }

    @Override protected void shown() {
        rows.look();
    }

    @Override protected void save() {
        login.save(settings.headless());
    }

    @Override protected void closed() {
        login.close();
        rows.close();
    }
}
