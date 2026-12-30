package demo.ui.fx.research.sources;

import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceStatus;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.setup.access.Access;
import demo.ui.fx.setup.access.AccessState;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.KeePassAccess;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * The one step that helps a source which gives nothing, as its row offers it. Keys, names and addresses are
 * entered where all accesses are set up ({@link Accesses}); from here the user is only led there.
 */
final class SourceSteps {
    /**
     * @param text what the click does, in one to three words
     * @param go   runs on the UI thread and returns at once; null while there is nothing to do but wait
     */
    record Step(String text, Runnable go) {
    }

    /** What is around the list. Everything here is called on the UI thread and returns at once. */
    interface Desk {
        /** Asks a source once more. */
        void ask(String id);

        /** Whether there is anything to ask it now; some are only asked for something particular. */
        boolean asks(String id);

        /** Asks KeePass once more, and with it every source that waits for it. */
        void keePass();

        /** Leads to where the access with this id is set up. */
        void access(String id);

        /** Lets the user choose the feeds that are read. */
        void feeds();

        /** Shows the standing news subscriptions. */
        void subscriptions();

        /** Does something that asks KeePass or a provider, away from the UI thread. */
        void work(Runnable doing);
    }

    private final Accesses accesses;
    private final ConnectionController broker;
    private final Consumer<Boolean> gdelt;
    private final Desk desk;

    /**
     * @param accesses null in a program without any, e.g. in a test
     * @param broker   null without a broker
     * @param gdelt    switches the one provider on or off that needs no access and can be done without; blocks
     */
    SourceSteps(Accesses accesses, ConnectionController broker, Consumer<Boolean> gdelt, Desk desk) {
        this.accesses = accesses;
        this.broker = broker;
        this.gdelt = gdelt;
        this.desk = desk;
    }

    /** What helps this source now; empty while it delivers, is being asked, or only time helps. */
    Optional<Step> of(SourceStatus status) {
        String id = status.source().id();
        return switch (status.state()) {
            case DELIVERS, EMPTY, ASKING -> Optional.empty();
            case UNTRIED -> ask(id, "Jetzt prüfen");
            case OFF, WAITS, FAILED, PARTLY -> Optional.ofNullable(switch (status.help()) {
                case SWITCHED_OFF -> optional(id) ? new Step("Einschalten", () -> use(id, true)) : null;
                case KEY -> new Step("Schlüssel eintragen", () -> desk.access(id));
                case CONTACT -> new Step("Kontakt eintragen", () -> desk.access(SourceCatalog.SEC.id()));
                // It is opened by the user; the program can only look again, which it also does by itself while the list is open.
                case KEEPASS -> coupled() ? new Step("Erneut prüfen", desk::keePass) : new Step("KeePass koppeln", () -> desk.access(KeePassAccess.ID));
                case LOGIN -> login();
                case SETUP -> setUp(id);
                case NOTHING -> usedUp(id) ? null : ask(id, "Erneut prüfen").orElse(null);
            });
        };
    }

    private Optional<Step> ask(String id, String text) {
        return desk.asks(id) ? Optional.of(new Step(text, () -> desk.ask(id))) : Optional.empty();
    }

    private Step setUp(String id) {
        if (id.equals(SourceCatalog.FEEDS.id())) return new Step("Feeds wählen", desk::feeds);
        if (id.equals(SourceCatalog.SUBSCRIPTIONS.id())) return new Step("Abo anlegen", desk::subscriptions);
        return new Step("Adresse eintragen", () -> desk.access(id));
    }

    private boolean coupled() {
        return accesses == null || accesses.keePass().coupled();
    }

    private Step login() {
        if (broker == null) return null;
        return switch (broker.state()) {
            case DISCONNECTED -> new Step("Anmelden", broker::connect);
            case CONNECTING -> new Step("Anmeldung läuft …", null);
            case RECONNECTING -> new Step("wird wieder verbunden …", null);
            case DISCONNECTING -> new Step("wird getrennt …", null);
            // The login has just come about; the source is about to hear of it.
            case CONNECTED -> null;
        };
    }

    /** What the provider gives in a day is spent: asking again brings nothing before tomorrow. */
    private boolean usedUp(String id) {
        return access(id).filter(access -> access.state().kind() == AccessState.Kind.USED_UP).isPresent();
    }

    /** Whether the user can do without this source and may switch it off. */
    boolean optional(String id) {
        return id.equals(SourceCatalog.GDELT.id()) ? gdelt != null : access(id).filter(access -> access.choice().isPresent()).isPresent();
    }

    /** Switches a source on or off; switched on, it is asked at once. */
    void use(String id, boolean on) {
        if (id.equals(SourceCatalog.GDELT.id())) {
            if (gdelt != null) desk.work(() -> gdelt.accept(on));
        } else {
            access(id).ifPresent(access -> desk.work(() -> access.use(on)));
        }
    }

    /** Whether something was entered for this source that can be changed: a key, a name or an address. */
    boolean entered(String id) {
        return access(id).filter(access -> access.entry().isPresent()).isPresent();
    }

    private Optional<Access> access(String id) {
        return accesses == null ? Optional.empty() : accesses.find(id);
    }

    /** Whether the source waits for the user to open KeePass, which nobody tells the program. */
    static boolean waitsForKeePass(SourceStatus status) {
        return status.state() == SourceStatus.State.WAITS && status.help() == SourceNeed.Kind.KEEPASS;
    }
}
