package demo.ui.fx.setup.access;

import com.aresstack.aitrader.adapter.models.OpenRouterCredits;
import com.aresstack.aitrader.adapter.models.OpenRouterCredits.Reading;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.setup.access.AccessState.Kind;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** The key that may read the credit at OpenRouter, and nothing else. */
public final class CreditAccess extends Access {
    public static final String ID = "credit";

    private final ModelSettings settings;

    public CreditAccess(ModelSettings settings) {
        super(offer(ID));
        this.settings = settings;
    }

    static Offer offer(String id) {
        return new Offer(id, "OpenRouter-Guthaben", "zeigt bei den Beratern, wie viel Geld noch da ist", "kostenlos",
                "Der normale Schlüssel darf das Guthaben nicht abfragen. Wähle auf der Seite „New key“, stelle „Access level“ auf „Custom“ "
                        + "und nur „Billing“ auf „Read Only“. Mit diesem Schlüssel lässt sich nichts kaufen und kein Modell nutzen.",
                List.of(new Page("Verwaltungsschlüssel bei OpenRouter anlegen", OpenRouterCredits.KEY_PAGE),
                        new Page("Guthaben aufladen", OpenRouterCredits.TOP_UP_PAGE)));
    }

    /** Only OpenRouter tells its credit. */
    @Override public boolean offered() {
        return settings.creditsOffered();
    }

    @Override protected AccessState ask() {
        Reading reading = settings.credits();
        return reading.state() == OpenRouterCredits.State.NO_KEY
                ? ModelAccess.missing(settings.find(ModelSettings.CREDIT_ENTRY).missing()) : state(reading);
    }

    static AccessState state(Reading reading) {
        return switch (reading.state()) {
            case KNOWN -> reading.remaining() > 0
                    ? AccessState.of(Kind.WORKS, "Gekauft " + dollars(reading.bought()) + ", verbraucht " + dollars(reading.used()) + ".")
                            .saying("noch " + dollars(reading.remaining()))
                    : AccessState.of(Kind.USED_UP, "Lade es bei OpenRouter auf, dann antworten auch die bezahlten Modelle wieder.").saying("aufgebraucht");
            case NO_KEY -> AccessState.of(Kind.MISSING);
            case NOT_ALLOWED -> AccessState.of(Kind.REFUSED, "Dieser Schlüssel darf das Guthaben nicht lesen. Es muss ein eigener mit "
                    + "„Billing: Read Only“ sein.");
            case REFUSED -> AccessState.of(Kind.REFUSED, "OpenRouter kennt diesen Schlüssel nicht (mehr).");
            case UNREACHABLE -> AccessState.of(Kind.SILENT, "OpenRouter ist gerade nicht erreichbar.");
        };
    }

    /** US dollars as OpenRouter counts them, written the German way. */
    static String dollars(double amount) {
        return String.format(Locale.GERMANY, "%,.2f $", amount);
    }

    @Override public Optional<Entry> entry() {
        return Optional.of(Entry.key(key -> {
            AccessState tried = state(settings.storeCreditKey(key));
            // It is kept only once it told the credit, so a wrong one never replaces one that works.
            if (tried.kind() != Kind.WORKS && tried.kind() != Kind.USED_UP) throw new IllegalStateException(tried.reason());
        }));
    }
}
