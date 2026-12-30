package demo.ui.fx.setup.access;

import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceStatus;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.setup.access.AccessState.Kind;
import javafx.application.Platform;

import java.util.List;
import java.util.Optional;

/** The user's login at the broker, as the connection of the running program has it. */
public final class BrokerAccess extends Access {
    public static final String ID = "comdirect";

    private final DataSources sources;
    private final Runnable login;
    private volatile AccessState connection;
    /** What the last check found although the login stands; null when there was nothing. */
    private volatile AccessState fault;

    /** Made on the UI thread, where the connection lives. */
    public BrokerAccess(ConnectionController broker, DataSources sources) {
        super(new Offer(ID, "comdirect", "Kurse, Depot, Orderbuch und Schlagzeilen", "mit deinem Depot",
                "Die Anmeldung geschieht im Browser auf der Seite von comdirect, die photoTAN gibst du wie gewohnt am Handy frei. "
                        + "Das Programm kann sie aus KeePass ausfüllen, das stellst du unter „Anmeldung / KeePass“ ein.", List.of()));
        this.sources = sources;
        login = () -> Platform.runLater(broker::connect);
        connection = state(broker);
        broker.stateProperty().addListener((observable, before, state) -> {
            fault = null;
            connection = state(broker);
            changed();
        });
        broker.messageProperty().addListener((observable, before, message) -> {
            connection = state(broker);
            changed();
        });
    }

    private static AccessState state(ConnectionController broker) {
        String message = broker.messageProperty().get();
        return switch (broker.state()) {
            case CONNECTED -> AccessState.of(Kind.WORKS).saying("angemeldet");
            case CONNECTING -> AccessState.of(Kind.CHECKING, message).saying("Anmeldung läuft …");
            case RECONNECTING -> AccessState.of(Kind.CHECKING, message).saying("wird wieder verbunden …");
            case DISCONNECTING, DISCONNECTED -> AccessState.of(Kind.SIGNED_OUT, message);
        };
    }

    @Override protected AccessState known() {
        AccessState found = fault;
        return found != null && connection.works() ? found : connection;
    }

    /** Asks for a price while logged in; the login itself is never begun by a check. */
    @Override protected AccessState ask() {
        if (connection.works()) {
            fault = sources.check(ID).filter(status -> status.state() == SourceStatus.State.FAILED)
                    .map(SourceAccess::state).orElse(null);
        }
        return known();
    }

    @Override protected boolean worthAsking(Kind known) {
        return false;
    }

    @Override public Optional<Step> step() {
        return connection.kind() == Kind.SIGNED_OUT ? Optional.of(new Step("Anmelden", login)) : Optional.empty();
    }
}
