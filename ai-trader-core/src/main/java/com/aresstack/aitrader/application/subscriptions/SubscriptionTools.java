package com.aresstack.aitrader.application.subscriptions;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * The news subscriptions as tools of the desk: an advisor orders the news it needs for the user, reads them and
 * cancels its own orders again. Every order needs its reason, and the user sees all of them in the news window, in the
 * drop-down at its upper left, the only place where the user's own orders are cancelled.
 */
public final class SubscriptionTools {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);
    private static final int MAX_ITEMS = 60;
    private static final String ADVISOR = "Berater";

    private SubscriptionTools() {
    }

    public static void register(DeskToolbox toolbox, NewsSubscriptions subscriptions) {
        toolbox.topic(ToolTopic.of("news", "standing news subscriptions: order, read or cancel feeds and searches that are read all day",
                "Brauchst du für den Nutzer laufend Nachrichten zu einem Thema, auch zum Weltgeschehen ohne Finanzbezug, "
                        + "abonnierst du sie mit news_subscribe (ein Feed oder eine Suche; news_feed_suggestions nennt Adressen) "
                        + "und gibst an, wofür. Sag ihm in einem Satz, was du abonniert hast und warum, und dass er es im "
                        + "Fenster „Nachrichten“ oben links auswählt und dort auch wieder abbestellt. news_subscriptions zeigt, was läuft, "
                        + "news_subscription_read liest ein Abo; bestell ab, was du nicht mehr brauchst.",
                "abo", "abos", "abonn", "feed", "rss", "auf dem laufenden", "laufend", "halt mich", "beobachte die nachrichten"));
        toolbox.register(DeskTool.of("news_subscriptions",
                "The standing news subscriptions of the desk: feeds and searches that are read again and again. For "
                        + "each its id, what it reads, what it is for, who ordered it, when it was last read and how "
                        + "many headlines are kept.",
                arguments -> DeskToolResult.text(list(subscriptions))));
        toolbox.register(DeskTool.of("news_feed_suggestions",
                "Feeds worth subscribing to for what goes on in the world beyond finance (world news, US politics, "
                        + "Germany), with address, language and conditions of use, and the search services a search "
                        + "subscription can use.",
                arguments -> DeskToolResult.text(suggestions(subscriptions))));
        toolbox.register(new DeskTool("news_subscribe",
                "Order news for the user that are read from now on about every half hour until cancelled. Either "
                        + "feed (the https address of an RSS or Atom feed, or of a normal web page that names its "
                        + "feed) or search (words for a news search that answers as a feed). Always give purpose: "
                        + "what the user gets from it. The address is read once before the order counts; one that "
                        + "leads to no feed is refused. Tell the user in "
                        + "one sentence what you subscribed and why, and that it stands in the drop-down at the upper left of "
                        + "the news window (Nachrichten), where it can also be cancelled.",
                List.of(text("feed", "The https address of an RSS or Atom feed or of the web page it belongs to. Not together with search.", false),
                        text("search", "Search words, e.g. US tariffs semiconductors. Not together with feed.", false),
                        text("engine", "Search service id from news_feed_suggestions; leave out for the first one.", false),
                        text("language", "Language of a search as ISO 639-1 code, e.g. en or de; default en.", false),
                        text("country", "Country edition of a search as ISO code, e.g. US or DE; default US.", false),
                        text("name", "Short name shown in the list; default: the search words or the feed's own title.", false),
                        text("purpose", "What the news are for, one sentence in the user's language.", true),
                        text("advisor", "Who orders: the advisor's name or id, e.g. politik.", false)),
                arguments -> DeskToolResult.text(subscribe(subscriptions, arguments))));
        toolbox.register(new DeskTool("news_unsubscribe",
                "Cancel a news subscription an advisor ordered; its kept headlines are dropped. What the user "
                        + "ordered is cancelled by the user only, in the drop-down at the upper left of the news window.",
                List.of(text("id", "Id of the subscription from news_subscriptions, e.g. abo-3.", true)),
                arguments -> DeskToolResult.text(unsubscribe(subscriptions, string(arguments, "id")))));
        toolbox.register(new DeskTool("news_subscription_read",
                "The headlines one subscription brought, newest first, each with time, publisher and link. With "
                        + "fresh the address is read again now instead of waiting for its turn.",
                List.of(text("id", "Id of the subscription from news_subscriptions, e.g. abo-3.", true),
                        new DeskTool.Parameter("limit", "Most headlines to return, default 25.", DeskTool.Kind.NUMBER, false),
                        new DeskTool.Parameter("fresh", "Read the address again now.", DeskTool.Kind.FLAG, false)),
                arguments -> DeskToolResult.text(read(subscriptions, string(arguments, "id"), number(arguments, "limit", 25),
                        flag(arguments, "fresh")))));
    }

    static String list(NewsSubscriptions subscriptions) {
        List<NewsSubscription> all = subscriptions.list();
        if (all.isEmpty()) return "Es läuft kein Abo.";
        StringBuilder text = new StringBuilder();
        for (NewsSubscription subscription : all) {
            NewsSubscriptions.State state = subscriptions.state(subscription.id());
            text.append(line(subscription)).append(" | zuletzt gelesen: ")
                    .append(state.lastRead() == null ? "noch nie" : TIME.format(state.lastRead()))
                    .append(" | ").append(state.items()).append(" Meldungen")
                    .append(state.failure().isEmpty() ? "" : " | letzter Abruf gescheitert: " + state.failure()).append('\n');
        }
        return text.toString().stripTrailing();
    }

    private static String line(NewsSubscription subscription) {
        return "[" + subscription.id() + "] " + subscription.label() + " | " + subscription.kind().label()
                + (subscription.query().isEmpty() ? "" : " „" + subscription.query() + "“ über " + subscription.engine())
                + " | " + subscription.address()
                + " | wofür: " + (subscription.purpose().isEmpty() ? "nicht angegeben" : subscription.purpose())
                + " | von: " + subscription.createdBy() + " seit " + TIME.format(subscription.createdAt());
    }

    static String suggestions(NewsSubscriptions subscriptions) {
        StringBuilder text = new StringBuilder("Suchdienste für ein Such-Abo\n");
        for (SubscriptionFeeds.Engine engine : subscriptions.feeds().engines()) {
            text.append("  ").append(engine.id()).append(": ").append(engine.label()).append(" | Bedingungen: ").append(engine.terms()).append('\n');
        }
        text.append("Feeds\n");
        for (SubscriptionFeeds.Suggestion suggestion : subscriptions.feeds().suggestions()) {
            text.append("  ").append(suggestion.label()).append(" | ").append(suggestion.topic()).append(" | ")
                    .append(suggestion.language()).append(" | ").append(suggestion.address())
                    .append(" | Bedingungen: ").append(suggestion.terms()).append('\n');
        }
        return text.toString().stripTrailing();
    }

    static String subscribe(NewsSubscriptions subscriptions, Map<String, Object> arguments) {
        String feed = string(arguments, "feed");
        String search = string(arguments, "search");
        if (feed.isEmpty() == search.isEmpty()) return "Nicht abonniert: Gib entweder feed oder search an.";
        String by = string(arguments, "advisor").isEmpty() ? ADVISOR : advisor(string(arguments, "advisor"));
        try {
            NewsSubscription made = feed.isEmpty()
                    ? subscriptions.subscribeSearch(string(arguments, "engine"), search, string(arguments, "language"),
                    string(arguments, "country"), string(arguments, "name"), string(arguments, "purpose"), by)
                    : subscriptions.subscribeFeed(feed, string(arguments, "name"), string(arguments, "purpose"), by);
            int items = subscriptions.state(made.id()).items();
            String terms = "";
            for (SubscriptionFeeds.Engine engine : subscriptions.feeds().engines()) {
                if (engine.id().equals(made.engine())) terms = "\nBedingungen des Suchdienstes: " + engine.terms();
            }
            return "Abonniert: " + line(made) + "\nDer erste Abruf brachte " + items + " Meldungen; gelesen wird etwa alle "
                    + subscriptions.every().toMinutes() + " Minuten." + terms
                    + "\nSag dem Nutzer, was du abonniert hast und wofür; es steht im Nachrichtenfenster in der Auswahl oben links und lässt sich dort abbestellen.";
        } catch (IllegalArgumentException | IllegalStateException refused) {
            return "Nicht abonniert: " + refused.getMessage();
        }
    }

    /** The name an advisor's order is listed under; an id like {@code politik} is shown as a word. */
    private static String advisor(String value) {
        String name = value.strip();
        if (name.equalsIgnoreCase(NewsSubscription.USER)) return ADVISOR;
        return name.isEmpty() ? ADVISOR : ADVISOR + " " + Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    static String unsubscribe(NewsSubscriptions subscriptions, String id) {
        try {
            String label = subscriptions.find(id).map(NewsSubscription::label).orElse(id);
            return subscriptions.unsubscribe(id, ADVISOR) ? "Abbestellt: " + label : "Kein Abo heißt „" + id + "“.";
        } catch (IllegalStateException refused) {
            return "Nicht abbestellt: " + refused.getMessage();
        }
    }

    static String read(NewsSubscriptions subscriptions, String id, int limit, boolean fresh) {
        NewsSubscription subscription = subscriptions.find(id).orElse(null);
        if (subscription == null) return "Kein Abo heißt „" + id + "“. news_subscriptions nennt die Abos.";
        StringBuilder text = new StringBuilder(subscription.label() + " [" + subscription.id() + "]");
        if (fresh) {
            try {
                text.append(" | eben gelesen, ").append(subscriptions.readNow(subscription.id())).append(" neue");
            } catch (RuntimeException failure) {
                text.append(" | Abruf gescheitert: ").append(failure.getMessage());
            }
        }
        NewsSubscriptions.State state = subscriptions.state(subscription.id());
        text.append(" | Stand: ").append(state.lastRead() == null ? "noch nie gelesen" : TIME.format(state.lastRead())).append('\n');
        List<ExternalNewsItem> items = subscriptions.items(subscription.id());
        if (items.isEmpty()) return text.append("keine Meldungen").toString();
        int shown = Math.max(1, Math.min(limit, MAX_ITEMS));
        int count = 0;
        for (ExternalNewsItem item : items) {
            if (count++ == shown) break;
            Instant when = item.publishedAt();
            text.append(when == null ? "Zeit unbekannt" : TIME.format(when)).append(" | ")
                    .append(item.publisher().isEmpty() ? subscription.label() : item.publisher()).append(" | ")
                    .append(item.title()).append(" | ").append(item.url())
                    .append(item.summary().isEmpty() ? "" : "\n    " + item.summary().replace('\n', ' ')).append('\n');
        }
        if (items.size() > shown) text.append("(").append(items.size() - shown).append(" weitere nicht gezeigt)\n");
        return text.toString().stripTrailing();
    }

    private static DeskTool.Parameter text(String name, String description, boolean required) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.TEXT, required);
    }

    private static String string(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : value.toString().strip();
    }

    private static boolean flag(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value != null && (Boolean.TRUE.equals(value) || value.toString().strip().equalsIgnoreCase("true"));
    }

    private static int number(Map<String, Object> arguments, String name, int fallback) {
        Object value = arguments.get(name);
        if (value == null || value.toString().isBlank()) return fallback;
        try {
            return (int) Double.parseDouble(value.toString().strip());
        } catch (NumberFormatException unreadable) {
            return fallback;
        }
    }
}
