package demo.ui.fx.setup.access;

import com.aresstack.aitrader.adapter.models.OpenRouterKey;
import com.aresstack.aitrader.application.port.AccessKeyVault;
import demo.ui.fx.assistant.ModelSettings;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The language models of the demo: an invented service that offers the recommended ones and takes every key. Nothing
 * is asked, and what is chosen stays in the demo's own folder.
 */
public final class DemoModels {
    private DemoModels() {
    }

    /** Set up from the beginning, as with somebody who has used the program for a while. */
    public static ModelSettings settings(Path home) {
        ModelSettings settings = new ModelSettings(home.resolve("assistant").resolve("models.json"), new Keys());
        settings.chooseRecommended(offered());
        return settings;
    }

    public static ModelAccess.Services services() {
        return new ModelAccess.Services() {
            @Override public OpenRouterKey.Reading key(String address, String key) {
                return new OpenRouterKey.Reading(OpenRouterKey.State.WORKS, null, true);
            }

            @Override public List<String> models(String address, String key) {
                return offered();
            }
        };
    }

    private static List<String> offered() {
        List<String> names = new ArrayList<>(ModelSettings.RECOMMENDED_TALK);
        names.addAll(ModelSettings.RECOMMENDED_WORK);
        names.sort(null);
        return names;
    }

    /** Invented entries of a KeePass nobody has to own. */
    private static final class Keys implements AccessKeyVault {
        private final Map<String, String> keys = new ConcurrentHashMap<>(Map.of(ModelSettings.DEFAULT_ENTRY, "demo"));

        @Override public Optional<String> read(String entry) {
            return Optional.ofNullable(keys.get(entry));
        }

        @Override public void store(String entry, String location, String key) {
            keys.put(entry, key);
        }

        @Override public List<String> titles() {
            return keys.keySet().stream().sorted().toList();
        }
    }
}
