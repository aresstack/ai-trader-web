package demo.ui.fx.connection;

import com.aresstack.aitrader.adapter.keepass.KeePassSecrets;
import com.aresstack.aitrader.application.port.AccessKeyVault;

import java.nio.file.Path;

/**
 * The application's central store for access keys of outside services: the KeePass database the
 * login settings are paired with. Every feature that needs a key (an export token, an API key)
 * takes it from here and stores only the title of the KeePass entry in its own settings.
 */
public final class AccessKeys {
    private static AccessKeyVault shared;

    private AccessKeys() {
    }

    public static synchronized AccessKeyVault shared() {
        if (shared == null) shared = new KeePassSecrets(Path.of(System.getProperty("user.home"), ".ai-trader", "keepass"));
        return shared;
    }

    /** Replace the store, e.g. in tests. */
    public static synchronized void use(AccessKeyVault vault) {
        shared = vault;
    }
}
