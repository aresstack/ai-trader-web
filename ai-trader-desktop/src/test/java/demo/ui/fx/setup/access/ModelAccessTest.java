package demo.ui.fx.setup.access;

import com.aresstack.aitrader.adapter.models.OpenRouterCredits;
import com.aresstack.aitrader.adapter.models.OpenRouterKey;
import com.aresstack.aitrader.adapter.models.OpenRouterKey.Reading;
import com.aresstack.aitrader.adapter.models.OpenRouterKey.State;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.setup.access.AccessState.Kind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelAccessTest {
    @TempDir Path folder;
    private final TestVault vault = new TestVault();
    private ModelSettings settings;
    private Reading answer = new Reading(State.WORKS, null, true);
    private List<String> offered = List.of("other/model", ModelSettings.RECOMMENDED_WORK.getFirst(), ModelSettings.RECOMMENDED_TALK.getLast());

    private final ModelAccess.Services services = new ModelAccess.Services() {
        @Override public OpenRouterKey.Reading key(String address, String key) {
            return answer;
        }

        @Override public List<String> models(String address, String key) {
            if (offered == null) throw new IllegalStateException("Der Dienst ist nicht erreichbar.");
            return offered;
        }
    };

    @BeforeEach void settings() {
        settings = new ModelSettings(folder.resolve("models.json"), vault);
    }

    private ModelAccess access() {
        return new ModelAccess(settings, services);
    }

    @Test void theFirstKeyAlsoChoosesTheRecommendedModels() throws Exception {
        ModelAccess access = access();
        assertEquals("OpenRouter", access.offer().name());
        assertEquals(Kind.MISSING, access.check().kind());

        assertTrue(access.enter(" DEMO-SCHLUESSEL ", () -> { }).works());
        assertEquals("DEMO-SCHLUESSEL", vault.keys.get("OpenRouter"));
        assertEquals(ModelSettings.RECOMMENDED_TALK.getLast(), settings.get().model());
        assertEquals(ModelSettings.RECOMMENDED_WORK.getFirst(), settings.get().workModel());
        assertFalse(Files.readString(folder.resolve("models.json")).contains("DEMO-SCHLUESSEL"), "the key is in KeePass only");
    }

    @Test void whatTheUserChoseStays() {
        settings.save("", "", "my/model", "", false, "");
        access().enter("DEMO-SCHLUESSEL", () -> { });
        assertEquals("my/model", settings.get().model());
        assertEquals("", settings.get().workModel(), "one model for everything is a choice as well");
    }

    @Test void theKeyIsKeptEvenWhenTheServiceIsNotThere() {
        offered = null;
        answer = Reading.of(State.UNREACHABLE);
        assertEquals(Kind.SILENT, access().enter("DEMO-SCHLUESSEL", () -> { }).kind());
        assertEquals("DEMO-SCHLUESSEL", vault.keys.get("OpenRouter"));

        answer = new Reading(State.WORKS, null, true);
        assertEquals("Es ist noch kein Modell gewählt.", access().check().reason());
    }

    @Test void aRefusedKeySaysWhy() {
        vault.keys.put("OpenRouter", "DEMO-SCHLUESSEL");
        settings.save("", "", "my/model", "", false, "");
        answer = Reading.of(State.REFUSED);
        assertEquals("Schlüssel abgelehnt", access().check().text());
        answer = Reading.of(State.MANAGEMENT);
        assertTrue(access().check().reason().contains("Verwaltungsschlüssel"));
        answer = new Reading(State.USED_UP, 0.0, true);
        assertEquals("Limit erreicht", access().check().text());
        answer = new Reading(State.WORKS, 1234.5, true);
        assertTrue(access().check().reason().contains("1.234,50 $"));
        answer = new Reading(State.WORKS, null, false);
        assertTrue(access().check().reason().contains("kostenlosen Modelle"));
    }

    @Test void aClosedOrUncoupledKeePassIsToldApart() {
        vault.closed();
        assertEquals(Kind.CLOSED, access().check().kind());
        vault.uncoupled();
        assertEquals(Kind.MISSING, access().check().kind());
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> access().enter("DEMO-SCHLUESSEL", () -> { }));
        assertTrue(refused.getMessage().contains("nicht gekoppelt"));
    }

    @Test void aServiceOfOnesOwnNeedsNoKey() {
        settings.save("http://localhost:11434/v1", "", "local-model", "", false, "");
        ModelAccess access = access();
        assertEquals("Eigener Dienst", access.offer().name());
        assertEquals(List.of(), access.offer().pages());
        assertTrue(access.check().works());
        offered = null;
        assertEquals(AccessState.of(Kind.SILENT, "Der Dienst ist nicht erreichbar."), access.check());
    }

    @Test void theCreditTellsWhatIsLeft() {
        CreditAccess credit = new CreditAccess(settings);
        settings.creditsFrom((address, key) -> key.isBlank() ? OpenRouterCredits.Reading.of(OpenRouterCredits.State.NO_KEY)
                : key.equals("DEMO-NUR-MODELLE") ? OpenRouterCredits.Reading.of(OpenRouterCredits.State.NOT_ALLOWED)
                : new OpenRouterCredits.Reading(OpenRouterCredits.State.KNOWN, 20, 7.6));
        assertTrue(credit.offered());
        assertEquals("fehlt", credit.check().text());

        assertThrows(IllegalStateException.class, () -> credit.enter("DEMO-NUR-MODELLE", () -> { }));
        assertTrue(vault.keys.isEmpty(), "a key that tells nothing is not kept");
        assertEquals("noch 12,40 $", credit.enter("DEMO-VERWALTUNG", () -> { }).text());

        settings.creditsFrom((address, key) -> new OpenRouterCredits.Reading(OpenRouterCredits.State.KNOWN, 20, 20));
        assertEquals("aufgebraucht", credit.check().text());

        settings.save("http://localhost:11434/v1", "", "local-model", "", false, "");
        assertFalse(credit.offered(), "only OpenRouter tells its credit");
    }
}
