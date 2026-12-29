package demo.ui.fx.ui;

import javafx.scene.control.Hyperlink;
import javafx.scene.control.Tooltip;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Where the user gets an access key: the page of the provider on which a key is created. Every place that needs
 * a key shows the link to this page for as long as the key is missing, so nobody has to search for it.
 */
public final class KeyPage {
    /**
     * @param provider name of the provider as the user knows it
     * @param address  the page on which one signs up or creates the key
     */
    public record Page(String provider, String address) {
    }

    public static final Page FINNHUB = new Page("Finnhub", "https://finnhub.io/register");
    public static final Page MARKETAUX = new Page("Marketaux", "https://www.marketaux.com/register");
    public static final Page FINVIZ = new Page("Finviz Elite", "https://finviz.com/elite");

    /** Services that speak the OpenAI protocol, by the host of their address. */
    private static final Map<String, Page> MODEL_SERVICES = new LinkedHashMap<>();

    static {
        MODEL_SERVICES.put("openrouter.ai", new Page("OpenRouter", "https://openrouter.ai/keys"));
        MODEL_SERVICES.put("api.openai.com", new Page("OpenAI", "https://platform.openai.com/api-keys"));
        MODEL_SERVICES.put("api.anthropic.com", new Page("Anthropic", "https://console.anthropic.com/settings/keys"));
        MODEL_SERVICES.put("api.groq.com", new Page("Groq", "https://console.groq.com/keys"));
        MODEL_SERVICES.put("api.mistral.ai", new Page("Mistral", "https://console.mistral.ai/api-keys"));
        MODEL_SERVICES.put("generativelanguage.googleapis.com", new Page("Google AI Studio", "https://aistudio.google.com/apikey"));
    }

    private static volatile Consumer<String> opener = KeyPage::browse;

    private KeyPage() {
    }

    /** The key page of the service behind an address; empty for a local service, which needs no key, and for an unknown one. */
    public static Optional<Page> ofService(String address) {
        String host;
        try {
            host = URI.create(address == null ? "" : address.strip()).getHost();
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
        if (host == null) return Optional.empty();
        String name = host.toLowerCase(Locale.ROOT);
        return MODEL_SERVICES.entrySet().stream()
                .filter(known -> name.equals(known.getKey()) || name.endsWith("." + known.getKey()))
                .map(Map.Entry::getValue).findFirst();
    }

    /** A link that is not shown until {@link #show} gives it a page. */
    public static Hyperlink link() {
        Hyperlink link = new Hyperlink();
        link.getStyleClass().add("key-page-link");
        link.setWrapText(true);
        link.setVisible(false);
        link.setManaged(false);
        link.setOnAction(event -> {
            Object address = link.getProperties().get("url");
            if (address != null) opener.accept(address.toString());
        });
        return link;
    }

    /** Shows the link to this page, or hides it when there is none, e.g. because the key is there. */
    public static void show(Hyperlink link, Optional<Page> page) {
        link.setVisible(page.isPresent());
        link.setManaged(page.isPresent());
        if (page.isEmpty()) {
            link.getProperties().remove("url");
            return;
        }
        link.setText("Schlüssel bei " + page.get().provider() + " anlegen: " + page.get().address());
        link.setTooltip(new Tooltip("Öffnet die Seite im Standardbrowser"));
        link.getProperties().put("url", page.get().address());
    }

    /** Opens a page in the standard browser. */
    public static void open(String address) {
        opener.accept(address);
    }

    /** Replace what a click does, for tests. */
    public static void openWith(Consumer<String> other) {
        opener = other == null ? KeyPage::browse : other;
    }

    private static void browse(String address) {
        Thread thread = new Thread(() -> {
            try {
                if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().browse(URI.create(address));
            } catch (Exception ignored) {
                // The address stands in the link's text and can be copied by hand.
            }
        }, "key-page-browse");
        thread.setDaemon(true);
        thread.start();
    }
}
