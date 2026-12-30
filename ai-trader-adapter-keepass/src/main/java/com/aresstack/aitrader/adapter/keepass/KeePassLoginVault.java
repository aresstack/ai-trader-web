package com.aresstack.aitrader.adapter.keepass;

import com.aresstack.aitrader.application.port.LoginCredentials;
import com.aresstack.aitrader.application.port.LoginCredentialSource;
import com.aresstack.enterpriseai.proasteion.platform.security.keepassrpc.*;
import com.aresstack.enterpriseai.adyton.SecretUnavailableException;
import com.aresstack.enterpriseai.adyton.SecretVault;
import java.net.URI;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.logging.Logger;

public final class KeePassLoginVault implements LoginCredentialSource {
    private static final Logger LOG = Logger.getLogger(KeePassLoginVault.class.getName());

    private final BrokerLoginSettings settings;
    private final OwnerOnlyPairingStore keys;
    private final SecretVault interactive;
    private final SecretVault silent;

    public KeePassLoginVault(Path directory, BrokerLoginSettings settings, KeePassPairingCallback callback) {
        this.settings = settings;
        keys = new OwnerOnlyPairingStore(directory);
        var config = KeePassRpcConfig.builder().origin("chrome-extension://aitrader")
                .clientId("AiTrader").clientDisplayName("AiTrader").build();
        interactive = new KeePassRpcSecretProvider(config, keys, callback);
        silent = new KeePassRpcSecretProvider(config, keys, KeePassPairingCallback.unavailable());
    }

    public boolean paired() { return keys.paired(); }

    public java.util.List<String> pairAndListTitles() {
        try {
            return titles(interactive);
        } catch (SecretUnavailableException failure) {
            // Its message never names a secret.
            LOG.info("KeePass was not coupled: " + failure.getMessage());
            throw new IllegalStateException(nextStep(failure.reason()));
        } catch (RuntimeException failure) {
            LOG.info("KeePass was not coupled: " + failure.getClass().getSimpleName());
            throw new IllegalStateException("Das Koppeln hat nicht geklappt. Starte KeePass neu und versuche es noch einmal.");
        }
    }

    /** Why coupling did not work, as something the user can do; KeePass itself says no more than the reason. */
    static String nextStep(SecretUnavailableException.Reason reason) {
        return switch (reason) {
            case NOT_AVAILABLE -> "KeePass antwortet nicht. Starte KeePass, öffne deine Datenbank und versuche es noch einmal. "
                    + "Kommt wieder nichts, fehlt das Plugin KeePassRPC.";
            case ACCESS_DENIED -> "Der Code stimmte nicht. Versuche es noch einmal, KeePass zeigt dann einen neuen.";
            case CANCELLED -> "Das Koppeln wurde abgebrochen.";
            case NOT_FOUND, ALREADY_EXISTS -> "Das Koppeln hat nicht geklappt. Starte KeePass neu und versuche es noch einmal.";
        };
    }

    public java.util.List<String> listTitles() {
        if (!paired()) throw new IllegalStateException("KeePass ist nicht gekoppelt.");
        try {
            return titles(silent);
        } catch (Exception failure) {
            throw new IllegalStateException("KeePass-Einträge konnten nicht geladen werden.");
        }
    }

    private java.util.List<String> titles(SecretVault vault) throws SecretUnavailableException {
        return vault.list().stream().map(com.aresstack.enterpriseai.adyton.VaultEntry::title)
                .filter(title -> !title.isBlank()).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    public void unpair() {
        keys.clear();
        settings.save(false, settings.entryTitle());
    }

    @Override public Optional<LoginCredentials> load() {
        if (!settings.automatic() || !paired() || settings.entryTitle().isBlank()) return Optional.empty();
        try (var entry = silent.read(settings.entryTitle())) {
            if (!entry.title().equals(settings.entryTitle()) || !isComdirectLocation(entry.location())
                    || entry.userName().isBlank()) return Optional.empty();
            char[] pin = entry.copyPassword();
            try {
                if (pin.length == 0) return Optional.empty();
                return Optional.of(new LoginCredentials(entry.userName(), pin));
            } finally { Arrays.fill(pin, '\0'); }
        } catch (Exception failure) {
            // Fall back to the ordinary visible login without exposing vault details.
            return Optional.empty();
        }
    }

    static boolean isComdirectLocation(String location) {
        try {
            URI uri = URI.create(location);
            String host = uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443)
                    && host != null && (host.equalsIgnoreCase("comdirect.de")
                    || host.equalsIgnoreCase("www.comdirect.de")
                    || host.equalsIgnoreCase("kunde.comdirect.de"));
        } catch (IllegalArgumentException | NullPointerException failure) {
            return false;
        }
    }
}
