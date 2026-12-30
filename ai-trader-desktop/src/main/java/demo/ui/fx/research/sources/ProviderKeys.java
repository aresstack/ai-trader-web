package demo.ui.fx.research.sources;

import com.aresstack.aitrader.application.port.AccessKeyVault;
import com.aresstack.aitrader.application.port.AccessKeyVault.Finding;
import com.aresstack.aitrader.application.port.AccessKeyVault.Missing;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceTrouble;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The access keys of the data providers as KeePass holds them, asked for on a worker and again after a few
 * minutes only, not with every headline. When there is no key, it says which step of the user is missing:
 * pairing or opening KeePass, or the entry itself.
 */
public final class ProviderKeys {
    static final long KEEP_MILLIS = 300_000;
    /** The user may be opening KeePass right now, so a key that is not there is looked for again soon. */
    static final long KEEP_NOTHING_MILLIS = 45_000;

    private record Read(Finding finding, long at) {
    }

    private final Supplier<AccessKeyVault> vault;
    private final LongSupplier millis;
    private final Map<String, Read> kept = new ConcurrentHashMap<>();

    public ProviderKeys(Supplier<AccessKeyVault> vault) {
        this(vault, System::currentTimeMillis);
    }

    ProviderKeys(Supplier<AccessKeyVault> vault, LongSupplier millis) {
        this.vault = vault;
        this.millis = millis;
    }

    private synchronized Finding find(String entry) {
        long now = millis.getAsLong();
        Read before = kept.get(entry);
        if (before != null && now - before.at() < (before.finding().key().isPresent() ? KEEP_MILLIS : KEEP_NOTHING_MILLIS)) return before.finding();
        Finding finding = vault.get().find(entry);
        kept.put(entry, new Read(finding, now));
        return finding;
    }

    /** The key for an adapter: empty without an entry, and the reason as an exception while KeePass does not answer. */
    public Supplier<Optional<String>> key(String entry) {
        return () -> {
            Finding finding = find(entry);
            if (finding.key().isEmpty() && finding.missing() != Missing.NO_ENTRY) throw SourceTrouble.waiting(SourceNeed.Kind.KEEPASS, reason(finding, entry));
            return finding.key();
        };
    }

    /** The key for an adapter that goes on without one. */
    public Supplier<Optional<String>> optional(String entry) {
        return () -> find(entry).key();
    }

    /** What is missing before a provider with this key can be asked; looks again for a key that was not there. */
    public SourceNeed need(String entry) {
        kept.computeIfPresent(entry, (title, read) -> read.finding().key().isPresent() ? read : null);
        Finding finding = find(entry);
        if (finding.key().isPresent()) return SourceNeed.NOTHING;
        return new SourceNeed(finding.missing() == Missing.NO_ENTRY ? SourceNeed.Kind.KEY : SourceNeed.Kind.KEEPASS, reason(finding, entry));
    }

    /** The user changed an entry: every key is read again. */
    public void forget() {
        kept.clear();
    }

    private static String reason(Finding finding, String entry) {
        return switch (finding.missing()) {
            case NOT_PAIRED -> "KeePass ist noch nicht mit dem Programm gekoppelt";
            case CLOSED -> "KeePass antwortet nicht. Bitte die Datenbank öffnen";
            case NO_ENTRY -> "in KeePass fehlt der Eintrag „" + entry + "“ mit dem Schlüssel";
        };
    }
}
