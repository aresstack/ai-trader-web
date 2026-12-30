package demo.ui.fx.settings;

import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.setup.access.Access;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.ModelAccess;
import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;

/** The third step of the setup: the key of the advisors' models, the models themselves, and who speaks in which voice. */
final class AdvisorsStep extends SettingsPage {
    private final AccessRows rows;
    private final ModelRows models;
    private final VoiceRows voices;
    private final Access access;
    private final Subscription following;
    private boolean usable;

    AdvisorsStep(AdvisorChoices advisors, Accesses accesses) {
        super("advisors", "Berater", Icons.CHAT);
        access = accesses.find(ModelAccess.ID).orElseThrow();
        rows = new AccessRows(accesses, this::tell);
        models = new ModelRows(advisors, accesses.worker());
        voices = new VoiceRows(advisors, accesses.worker(), true);
        SettingsSection card = section("Sprachmodell");
        rows.needKeePass(card, () -> turnTo(LoginStep.KEEPASS));
        rows.add(card, access);
        models.addTo(card);
        voices.addTo(section("Wer spricht").help("Wer angehakt ist, liest seine neuen Antworten von selbst vor. Weitere Stimmen lädst du "
                + "in den Einstellungen unter „Berater“."));
        voices.onChange(this::tell);
        // A key that works brings the models with it.
        following = access.observe(() -> Platform.runLater(this::follow));
        models.usable(false);
        follow();
        tell();
    }

    private void follow() {
        boolean works = access.state().works();
        if (works == usable) return;
        usable = works;
        models.usable(works);
        if (works) models.load();
    }

    private void tell() {
        done(rows.anyWorks() || voices.unsaved());
        busy(rows.keeping());
        problem(rows.problem());
    }

    @Override protected void shown() {
        rows.look();
        voices.look();
    }

    @Override protected void save() {
        voices.save();
        if (usable) models.save();
    }

    @Override protected void closed() {
        following.close();
        voices.close();
        rows.close();
    }
}
