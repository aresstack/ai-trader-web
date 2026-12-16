package com.aresstack.aitrader.adapter.keepass;

import com.aresstack.aitrader.application.port.LoginCredentials;
import com.aresstack.aitrader.application.port.LoginCredentialSource;
import com.aresstack.enterpriseai.proasteion.platform.security.keepassrpc.*;
import com.aresstack.enterpriseai.adyton.SecretVault;
import java.net.URI;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

public final class KeePassLoginVault implements LoginCredentialSource {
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

    public void pair() {
        try {
            interactive.list();
        } catch (Exception failure) {
            throw new IllegalStateException("KeePass-Kopplung fehlgeschlagen. Prüfe KeePassRPC und die geöffnete Datenbank.");
        }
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
