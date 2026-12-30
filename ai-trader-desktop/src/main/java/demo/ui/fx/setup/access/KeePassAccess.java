package demo.ui.fx.setup.access;

import demo.ui.fx.setup.access.AccessState.Kind;

import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** The user's KeePass, where every key and the broker's login lie. Nothing else can keep a key, so it comes first. */
public final class KeePassAccess extends Access {
    public static final String ID = "keepass";

    /**
     * The coupling between the program and KeePass.
     *
     * @param there  whether there is one; asks nobody
     * @param begin  couples the two, asking the user for the code KeePass shows; answers with the titles of the entries
     * @param titles the titles of the entries, once coupled; fails while the database is not open
     * @param end    ends it
     */
    public record Coupling(BooleanSupplier there, Supplier<List<String>> begin, Supplier<List<String>> titles, Runnable end) {
    }

    private final Coupling coupling;
    private volatile List<String> titles = List.of();

    public KeePassAccess(Coupling coupling) {
        super(new Offer(ID, "KeePass", "bewahrt alle Schlüssel und die Anmeldung auf diesem Rechner auf", "kostenlos",
                "Ein Passwort-Safe, der nur auf deinem Rechner liegt. Das Programm speichert Schlüssel nirgends sonst. Du brauchst dazu "
                        + "KeePass 2 und das Plugin KeePassRPC: Lege die Datei KeePassRPC.plgx in den Ordner „Plugins“ von KeePass und starte "
                        + "KeePass neu. Beim Koppeln zeigt KeePass einen Code, den du hier einmal eingibst.",
                List.of(new Page("KeePass herunterladen", "https://keepass.info/download.html"),
                        new Page("KeePassRPC herunterladen", "https://github.com/kee-org/keepassrpc/releases/latest"))));
        this.coupling = coupling;
    }

    public boolean coupled() {
        return coupling.there().getAsBoolean();
    }

    /** The titles of the entries as KeePass told them last; empty until it has been asked, or without a coupling. */
    public List<String> titles() {
        return titles;
    }

    @Override protected AccessState known() {
        return coupled() ? super.known() : missing();
    }

    @Override protected AccessState ask() {
        if (!coupled()) return missing();
        try {
            titles = List.copyOf(coupling.titles().get());
            return AccessState.of(Kind.WORKS);
        } catch (RuntimeException closed) {
            return AccessState.of(Kind.CLOSED, "Öffne deine Datenbank in KeePass.").saying("geschlossen");
        }
    }

    private static AccessState missing() {
        return AccessState.of(Kind.MISSING).saying("nicht gekoppelt");
    }

    /** It is opened and closed all day, so what was known a moment ago says little. */
    @Override protected boolean worthAsking(Kind known) {
        return true;
    }

    @Override public Optional<Step> step() {
        return coupled() ? Optional.empty() : Optional.of(new Step("Koppeln", coupling.begin()::get));
    }

    @Override public List<Step> more() {
        return coupled() ? List.of(new Step("Entkoppeln", () -> {
            coupling.end().run();
            titles = List.of();
        })) : List.of();
    }
}
