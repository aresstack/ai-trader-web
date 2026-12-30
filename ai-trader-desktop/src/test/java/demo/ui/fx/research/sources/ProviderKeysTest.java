package demo.ui.fx.research.sources;

import com.aresstack.aitrader.application.port.AccessKeyVault;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceTrouble;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** KeePass is asked rarely, and what is missing is named by the step that helps. */
class ProviderKeysTest {
    private AccessKeyVault.Finding finding = AccessKeyVault.Finding.of("DEMO-KEY");
    private int asked;
    private long millis = 1_000_000;
    private final ProviderKeys keys = new ProviderKeys(() -> new AccessKeyVault() {
        @Override public Optional<String> read(String entry) {
            return find(entry).key();
        }

        @Override public Finding find(String entry) {
            asked++;
            return finding;
        }

        @Override public void store(String entry, String location, String key) {
            throw new AssertionError("nothing is stored here");
        }
    }, () -> millis);

    @Test void aKeyIsReadOnceForAFewMinutes() {
        var key = keys.key("Finnhub");
        assertEquals("DEMO-KEY", key.get().orElseThrow());
        key.get();
        assertEquals(SourceNeed.NOTHING, keys.need("Finnhub"));
        assertEquals(1, asked);
        millis += ProviderKeys.KEEP_MILLIS;
        key.get();
        assertEquals(2, asked);
        keys.forget();
        key.get();
        assertEquals(3, asked, "after a change of the entry it is read at once");
    }

    @Test void aClosedKeePassIsNotAMissingKey() {
        finding = AccessKeyVault.Finding.none(AccessKeyVault.Missing.CLOSED);
        SourceTrouble closed = assertThrows(SourceTrouble.class, () -> keys.key("Finnhub").get());
        assertEquals(SourceNeed.Kind.KEEPASS, closed.help());
        assertFalse(closed.asked(), "the provider was not asked, so nothing is wrong with it");
        assertTrue(keys.optional("Argos").get().isEmpty(), "whoever goes on without a key gets none and no exception");
        // The user has just opened it: the question what is missing looks again at once.
        finding = AccessKeyVault.Finding.of("DEMO-KEY");
        assertEquals(SourceNeed.NOTHING, keys.need("Finnhub"));
        assertEquals("DEMO-KEY", keys.key("Finnhub").get().orElseThrow());
    }

    @Test void eachReasonNamesItsOwnStep() {
        finding = AccessKeyVault.Finding.none(AccessKeyVault.Missing.NO_ENTRY);
        SourceNeed entry = keys.need("Finnhub");
        assertEquals(SourceNeed.Kind.KEY, entry.kind());
        assertTrue(entry.text().contains("„Finnhub“"), entry.text());
        assertTrue(keys.key("Finnhub").get().isEmpty(), "without an entry the adapter says itself what it needs");
        finding = AccessKeyVault.Finding.none(AccessKeyVault.Missing.NOT_PAIRED);
        assertEquals(SourceNeed.Kind.KEEPASS, keys.need("Finnhub").kind());
        assertTrue(keys.need("Finnhub").text().contains("gekoppelt"));
    }
}
