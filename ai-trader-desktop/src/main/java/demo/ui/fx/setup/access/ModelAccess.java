package demo.ui.fx.setup.access;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel;
import com.aresstack.aitrader.adapter.models.OpenRouterCredits;
import com.aresstack.aitrader.adapter.models.OpenRouterKey;
import com.aresstack.aitrader.application.port.AccessKeyVault.Finding;
import com.aresstack.aitrader.application.port.AccessKeyVault.Missing;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.setup.access.AccessState.Kind;
import demo.ui.fx.ui.KeyPage;

import java.net.URI;
import java.util.List;
import java.util.Optional;

/**
 * The key of the service whose language models speak for the advisors: OpenRouter unless the user chose another
 * one. A first key also chooses the recommended models, so the advisors answer without any further step.
 */
public final class ModelAccess extends Access {
    public static final String ID = "models";
    private static final String PURPOSE = "Sprachmodelle, mit denen die Berater antworten";

    /** The services themselves, so that a test needs none. */
    public interface Services {
        OpenRouterKey.Reading key(String address, String key);

        /** The names of the models a service offers; refuses with a message for the user. */
        List<String> models(String address, String key);

        static Services outside() {
            return new Services() {
                @Override public OpenRouterKey.Reading key(String address, String key) {
                    return OpenRouterKey.read(address, key);
                }

                @Override public List<String> models(String address, String key) {
                    return OpenAiCompatibleAdvisorModel.models(new OpenAiCompatibleAdvisorModel.Access(address, "", key));
                }
            };
        }
    }

    private static final AccessState NO_MODEL = AccessState.of(Kind.MISSING, "Es ist noch kein Modell gewählt.").saying("Modell fehlt");

    private final ModelSettings settings;
    private final Services services;

    public ModelAccess(ModelSettings settings, Services services) {
        super(offer(settings.get().address()));
        this.settings = settings;
        this.services = services;
    }

    /** Follows the service the user chose. */
    @Override public Offer offer() {
        return offer(settings.get().address());
    }

    static Offer offer(String address) {
        Optional<KeyPage.Page> page = KeyPage.ofService(address);
        List<Page> pages = page.map(known -> List.of(new Page("Schlüssel bei " + known.provider() + " anlegen", known.address()))).orElse(List.of());
        if (OpenRouterCredits.offeredBy(address)) {
            return new Offer(ID, "OpenRouter", PURPOSE, "nach Verbrauch",
                    "Ein Schlüssel für die Modelle vieler Anbieter. Du kaufst Guthaben, abgerechnet wird jede Antwort; beim Aufladen nimmt "
                            + "OpenRouter 5,5 % Gebühr. Ohne Guthaben gehen nur die kostenlosen Modelle, höchstens 50 Fragen am Tag. "
                            + "Ein anderer Dienst oder ein eigenes Modell lässt sich im Menü „…“ der Berater unter „Einstellungen“ wählen.", pages);
        }
        return new Offer(ID, page.map(KeyPage.Page::provider).orElse("Eigener Dienst"), PURPOSE,
                page.isPresent() ? "nach Verbrauch" : "eigener Rechner",
                "Der Dienst unter " + host(address) + ". Gewählt wird er im Menü „…“ der Berater unter „Einstellungen“.", pages);
    }

    private static String host(String address) {
        try {
            String host = URI.create(address).getHost();
            return host == null ? address : host;
        } catch (IllegalArgumentException malformed) {
            return address;
        }
    }

    @Override protected AccessState ask() {
        ModelSettings.Choice choice = settings.get();
        Finding found = settings.find(choice.entry());
        String key = found.key().orElse("");
        boolean known = KeyPage.ofService(choice.address()).isPresent();
        if (key.isBlank() && known) return missing(found.missing());
        AccessState state = OpenRouterCredits.offeredBy(choice.address()) ? state(services.key(choice.address(), key))
                : models(choice.address(), key);
        return state.works() && choice.model().isBlank() ? NO_MODEL : state;
    }

    private AccessState models(String address, String key) {
        try {
            services.models(address, key);
            return AccessState.of(Kind.WORKS);
        } catch (RuntimeException failure) {
            return AccessState.of(Kind.SILENT, failure.getMessage());
        }
    }

    static AccessState missing(Missing why) {
        return AccessState.of(why == Missing.CLOSED ? Kind.CLOSED : Kind.MISSING,
                why == Missing.NOT_PAIRED ? "KeePass ist noch nicht mit dem Programm gekoppelt." : "");
    }

    private static AccessState state(OpenRouterKey.Reading reading) {
        return switch (reading.state()) {
            case WORKS -> AccessState.of(Kind.WORKS, reading.left() != null ? "Von dem Limit dieses Schlüssels sind noch "
                    + CreditAccess.dollars(reading.left()) + " übrig."
                    : reading.paid() ? "" : "Ohne gekauftes Guthaben antworten nur die kostenlosen Modelle.");
            case USED_UP -> AccessState.of(Kind.USED_UP, "Das Limit, das du diesem Schlüssel gegeben hast, ist aufgebraucht.").saying("Limit erreicht");
            case NO_KEY -> AccessState.of(Kind.MISSING);
            case REFUSED -> AccessState.of(Kind.REFUSED, "OpenRouter kennt diesen Schlüssel nicht (mehr).");
            case MANAGEMENT -> AccessState.of(Kind.REFUSED, "Das ist ein Verwaltungsschlüssel, mit ihm antworten keine Modelle.");
            case UNREACHABLE -> AccessState.of(Kind.SILENT, "OpenRouter ist gerade nicht erreichbar.");
        };
    }

    /** The key is there, only nobody chose a model: the recommended ones are one click away. */
    @Override public Optional<Step> step() {
        return known() == NO_MODEL ? Optional.of(new Step("Modell wählen", this::chooseModels)) : Optional.empty();
    }

    private void chooseModels() {
        ModelSettings.Choice now = settings.get();
        settings.chooseRecommended(services.models(now.address(), settings.find(now.entry()).key().orElse("")));
        if (settings.get().model().isBlank()) {
            throw new IllegalStateException("Dieser Dienst bietet keines der empfohlenen Modelle an. Wähle eines im Menü „…“ der Berater unter „Einstellungen“.");
        }
    }

    @Override public Optional<Entry> entry() {
        return Optional.of(Entry.key(this::keep));
    }

    private void keep(String key) {
        ModelSettings.Choice now = settings.get();
        settings.save(now.address(), now.entry(), now.model(), now.workModel(), now.outsideResearch(), key);
        if (!now.model().isBlank()) return;
        try {
            settings.chooseRecommended(services.models(now.address(), key));
        } catch (RuntimeException unreachable) {
            // The key is kept; the check that follows says what is wrong with the service.
        }
    }
}
