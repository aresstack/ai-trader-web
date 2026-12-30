package com.aresstack.aitrader.application.subscriptions;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.ExternalNewsStore;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The standing news orders of the desk: feeds and searches that are read again and again, whoever ordered them.
 * The user and the advisors subscribe through the same door, so everything that runs stands in one list, with
 * who wanted it and what for, and can be cancelled there. A subscription only comes into being when its address
 * could be read once; what is read is kept per subscription, the same article once, so the headlines of the
 * last days stay although a feed itself only lists the newest.
 */
public final class NewsSubscriptions {
    /** Provider id of every headline that came through a subscription. */
    public static final String PROVIDER = "abo";
    public static final String LABEL = "Abos";
    static final int MOST = 40;
    static final int KEPT = 300;
    private static final int LONGEST_NAME = 40;
    /** Where the name of a publisher ends and its motto begins. */
    private static final Pattern MOTTO = Pattern.compile("\\s+[-–—|·•]\\s+|:\\s+");
    private static final Pattern NO_NAME = Pattern.compile("(?iu)\\W*(rss|feed|rss[- ]?feed|news|home|startseite|nachrichten)?\\W*");
    /** Asked again and again, e.g. by an impatient click, an address is still not read more often than this. */
    private static final Duration AT_ONCE_AGAIN = Duration.ofMinutes(1);

    /**
     * What is known about the reading of one subscription.
     *
     * @param lastRead when the address last answered; null when never
     * @param failure  why the last attempt gave nothing; empty when it worked
     * @param items    headlines kept
     */
    public record State(Instant lastRead, String failure, int items) {
    }

    /** The same address is read already, so there is nothing to order. */
    public static final class AlreadyOrdered extends IllegalStateException {
        private final transient NewsSubscription subscription;

        AlreadyOrdered(NewsSubscription subscription) {
            super("Das ist schon abonniert: „" + subscription.label() + "“ [" + subscription.id() + "].");
            this.subscription = subscription;
        }

        public NewsSubscription subscription() {
            return subscription;
        }
    }

    private final SubscriptionStore store;
    private final ExternalNewsStore archive;
    private final SubscriptionFeeds feeds;
    private final Clock clock;
    private final Duration every;
    private final List<NewsSubscription> subscriptions = new ArrayList<>();
    /** What the archive holds of every subscription, so that nobody who asks waits for a file. */
    private final Map<String, ExternalNewsStore.Listing> listings = new ConcurrentHashMap<>();
    private final Map<String, Instant> attempted = new ConcurrentHashMap<>();
    private final Map<String, String> failures = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Object reading = new Object();

    /** @param every a subscription is read again at the earliest after this time, so no publisher is asked needlessly */
    public NewsSubscriptions(SubscriptionStore store, ExternalNewsStore archive, SubscriptionFeeds feeds, Clock clock,
                             Duration every) {
        this.store = store == null ? SubscriptionStore.inMemory() : store;
        this.archive = archive == null ? ExternalNewsStore.inMemory() : archive;
        this.feeds = java.util.Objects.requireNonNull(feeds);
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.every = every == null ? Duration.ofMinutes(30) : every;
        subscriptions.addAll(this.store.load());
        // What was read before the restart counts: nothing is asked again before its time.
        for (NewsSubscription subscription : subscriptions) {
            this.archive.read(key(subscription.id())).ifPresent(listing -> {
                listings.put(subscription.id(), listing);
                attempted.put(subscription.id(), listing.fetchedAt());
            });
        }
    }

    public SubscriptionFeeds feeds() {
        return feeds;
    }

    public Duration every() {
        return every;
    }

    /** Called after a subscription was added, cancelled or read; on whatever thread that happened. */
    public void onChange(Runnable listener) {
        listeners.add(listener);
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    public synchronized List<NewsSubscription> list() {
        return List.copyOf(subscriptions);
    }

    public synchronized Optional<NewsSubscription> find(String id) {
        String wanted = id == null ? "" : id.strip();
        return subscriptions.stream().filter(subscription -> subscription.id().equalsIgnoreCase(wanted)).findFirst();
    }

    public State state(String id) {
        Optional<ExternalNewsStore.Listing> listing = Optional.ofNullable(listings.get(id));
        String failure = failures.getOrDefault(id, "");
        return new State(listing.map(ExternalNewsStore.Listing::fetchedAt).orElse(null), failure,
                listing.map(value -> value.items().size()).orElse(0));
    }

    /** The headlines kept for one subscription, newest first. */
    public List<ExternalNewsItem> items(String id) {
        ExternalNewsStore.Listing listing = listings.get(id);
        return listing == null ? List.of() : listing.items();
    }

    /** When the headline was published that stands at this place of a subscription's list, or its last one; empty without any. */
    public Optional<Instant> published(String id, int place) {
        List<ExternalNewsItem> items = items(id);
        return items.isEmpty() ? Optional.empty() : Optional.of(time(items.get(Math.min(place, items.size()) - 1)));
    }

    /** The running subscription whose headlines name this {@link NewsSubscription#origin}. */
    public Optional<NewsSubscription> byOrigin(String origin) {
        return list().stream().filter(subscription -> subscription.origin().equals(origin)).findFirst();
    }

    /** {@link NewsSubscription#origin} of everything that runs. */
    public Set<String> origins() {
        return list().stream().map(NewsSubscription::origin).collect(Collectors.toSet());
    }

    /**
     * Subscribe to a feed by its address, or by that of a web page which names its feed.
     *
     * @param label name in the lists; empty takes the feed's own title
     * @param by {@link NewsSubscription#USER} or the advisor's name; an advisor has to say what the news are for
     * @throws IllegalArgumentException when something is missing or the address is not acceptable
     * @throws AlreadyOrdered           when the same address is subscribed already
     * @throws IllegalStateException    when the address could not be read
     */
    public NewsSubscription subscribeFeed(String address, String label, String purpose, String by) {
        return add(NewsSubscription.Kind.FEED, address, "", "", label, purpose, by);
    }

    /** Subscribe to a search; {@code engine} empty takes the first search service. */
    public NewsSubscription subscribeSearch(String engine, String query, String language, String country, String label,
                                            String purpose, String by) {
        if (query == null || query.isBlank()) throw new IllegalArgumentException("Wonach soll gesucht werden?");
        String chosen = engine == null || engine.isBlank() ? feeds.engines().get(0).id() : engine.strip().toLowerCase(java.util.Locale.ROOT);
        String address = feeds.searchAddress(chosen, query.strip(), language == null ? "" : language.strip(),
                country == null ? "" : country.strip());
        return add(NewsSubscription.Kind.SEARCH, address, query, chosen, label, purpose, by);
    }

    private NewsSubscription add(NewsSubscription.Kind kind, String address, String query, String engine, String label,
                                 String purpose, String by) {
        String who = by == null || by.isBlank() ? NewsSubscription.USER : by.strip();
        if (!NewsSubscription.USER.equals(who) && (purpose == null || purpose.isBlank())) {
            throw new IllegalArgumentException("Ein Abo eines Beraters braucht eine Angabe, wofür es gut ist.");
        }
        NewsSubscription wanted = order(kind, label, address, query, engine, purpose, who);
        // Read once before anything is stored: an address that gives no feed never becomes a subscription.
        List<ExternalNewsItem> first;
        synchronized (reading) {
            if (kind == NewsSubscription.Kind.FEED) {
                SubscriptionFeeds.Opened feed = feeds.open(wanted.address());
                String name = label == null || label.isBlank() ? brief(feed.title()) : label;
                wanted = order(kind, name, feed.address(), query, engine, purpose, who);
                first = feed.items(wanted, clock.instant());
            } else {
                first = feeds.read(wanted, clock.instant());
            }
        }
        synchronized (this) {
            subscriptions.add(wanted);
            store.save(subscriptions);
        }
        keep(wanted, first);
        changed();
        return wanted;
    }

    /** The order as it would stand in the list; refused when nothing more fits in or the address is read already. */
    private synchronized NewsSubscription order(NewsSubscription.Kind kind, String label, String address, String query, String engine,
                                                String purpose, String who) {
        if (subscriptions.size() >= MOST) {
            throw new IllegalStateException("Es laufen schon " + MOST + " Abos; erst eines abbestellen.");
        }
        NewsSubscription wanted = new NewsSubscription(nextId(), kind, label, address, query, engine, purpose, who, clock.instant());
        for (NewsSubscription existing : subscriptions) {
            if (existing.address().equalsIgnoreCase(wanted.address())) throw new AlreadyOrdered(existing);
        }
        return wanted;
    }

    /** A feed's title as a name in a list: without the motto many publishers add. Empty when it tells nothing, e.g. "RSS". */
    static String brief(String title) {
        String name = title.strip();
        if (NO_NAME.matcher(name).matches()) return "";
        if (name.length() <= LONGEST_NAME) return name;
        Matcher motto = MOTTO.matcher(name);
        if (motto.find() && motto.start() >= 3) name = name.substring(0, motto.start()).strip();
        if (name.length() <= LONGEST_NAME) return name;
        int end = name.lastIndexOf(' ', LONGEST_NAME);
        return name.substring(0, end < 3 ? LONGEST_NAME : end).strip() + "…";
    }

    /**
     * Cancel a subscription and forget its headlines.
     *
     * @param by who cancels; an advisor only cancels what an advisor ordered
     * @return false when there is no such subscription
     */
    public boolean unsubscribe(String id, String by) {
        NewsSubscription gone;
        synchronized (this) {
            gone = find(id).orElse(null);
            if (gone == null) return false;
            boolean user = by == null || by.isBlank() || NewsSubscription.USER.equals(by.strip());
            if (!user && gone.byUser()) {
                throw new IllegalStateException("„" + gone.label() + "“ hat der Nutzer selbst abonniert; nur er bestellt es ab.");
            }
            subscriptions.remove(gone);
            store.save(subscriptions);
        }
        archive.write(key(gone.id()), new ExternalNewsStore.Listing(clock.instant(), List.of()));
        listings.remove(gone.id());
        attempted.remove(gone.id());
        failures.remove(gone.id());
        changed();
        return true;
    }

    /** Read every subscription whose time has come. One that fails keeps what it had and does not stop the others. */
    public void readDue() {
        boolean any = false;
        for (NewsSubscription subscription : list()) {
            Instant last = attempted.get(subscription.id());
            if (last != null && last.plus(every).isAfter(clock.instant())) continue;
            read(subscription);
            any = true;
        }
        if (any) changed();
    }

    /**
     * Read one subscription now, before its time has come; the answer is the number of headlines not seen before. What
     * was read within the last minute counts as read now.
     */
    public int readNow(String id) {
        NewsSubscription subscription = find(id).orElseThrow(() -> new IllegalArgumentException("Kein Abo heißt „" + id + "“."));
        Instant last = attempted.get(subscription.id());
        if (last != null && last.plus(AT_ONCE_AGAIN).isAfter(clock.instant()) && !failures.containsKey(subscription.id())) return 0;
        int fresh = read(subscription);
        changed();
        String failure = failures.get(subscription.id());
        if (failure != null) throw new IllegalStateException(failure);
        return fresh;
    }

    private int read(NewsSubscription subscription) {
        synchronized (reading) {
            Instant now = clock.instant();
            attempted.put(subscription.id(), now);
            try {
                int fresh = keep(subscription, feeds.read(subscription, now));
                failures.remove(subscription.id());
                return fresh;
            } catch (RuntimeException failure) {
                failures.put(subscription.id(), failure.getMessage() == null || failure.getMessage().isBlank()
                        ? "nicht lesbar" : failure.getMessage());
                return 0;
            }
        }
    }

    /** New headlines go in front of the kept ones; the same article stays once, with its first observation. */
    private int keep(NewsSubscription subscription, List<ExternalNewsItem> read) {
        Map<String, ExternalNewsItem> all = new LinkedHashMap<>();
        for (ExternalNewsItem item : items(subscription.id())) all.put(item.canonicalUrl(), item);
        int fresh = 0;
        for (ExternalNewsItem item : read) {
            ExternalNewsItem earlier = all.get(item.canonicalUrl());
            if (earlier == null) fresh++;
            all.put(item.canonicalUrl(), earlier == null ? item : item.withFirstSeen(earlier.firstSeen()));
        }
        List<ExternalNewsItem> sorted = new ArrayList<>(all.values());
        sorted.sort(Comparator.comparing(NewsSubscriptions::time).reversed());
        Instant now = clock.instant();
        attempted.put(subscription.id(), now);
        ExternalNewsStore.Listing kept = new ExternalNewsStore.Listing(now, List.copyOf(sorted.size() > KEPT ? sorted.subList(0, KEPT) : sorted));
        archive.write(key(subscription.id()), kept);
        listings.put(subscription.id(), kept);
        return fresh;
    }

    static Instant time(ExternalNewsItem item) {
        if (item.publishedAt() != null) return item.publishedAt();
        if (item.publishedDay() != null) return item.publishedDay().atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
        return item.firstSeen();
    }

    private String nextId() {
        int highest = 0;
        for (NewsSubscription subscription : subscriptions) {
            try {
                highest = Math.max(highest, Integer.parseInt(subscription.id().substring(subscription.id().lastIndexOf('-') + 1)));
            } catch (NumberFormatException other) {
                // An id of another shape does not count.
            }
        }
        return "abo-" + (highest + 1);
    }

    private static String key(String id) {
        return PROVIDER + "/" + id;
    }

    private void changed() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException ignored) {
                // A window that fails to redraw does not stop the reading.
            }
        }
    }

    /**
     * All subscriptions as one more news source next to the others: their headlines appear among the general
     * news, each with the {@link NewsSubscription#origin} of the subscription that brought it; an article two of them
     * brought stands there for both. Asking never reads an address itself, so no window waits for a publisher; the
     * reading is done by whoever calls {@link #readDue()} in the background.
     */
    public ExternalNewsPort asSource() {
        return new ExternalNewsPort() {
            @Override public String provider() {
                return PROVIDER;
            }

            @Override public String label() {
                return LABEL;
            }

            @Override public String accessNote() {
                int count = list().size();
                return count == 0 ? "kein Abo eingerichtet" : count + (count == 1 ? " Abo" : " Abos") + ", gelesen höchstens alle "
                        + every.toMinutes() + " Minuten";
            }

            @Override public List<ExternalNewsItem> marketNews(Instant now) {
                List<NewsSubscription> all = list();
                if (all.isEmpty()) throw new SwitchedOff("Kein Abo eingerichtet.");
                List<ExternalNewsItem> items = new ArrayList<>();
                for (NewsSubscription subscription : all) {
                    for (ExternalNewsItem item : items(subscription.id())) items.add(item.withProvider(subscription.origin()));
                }
                items.sort(Comparator.comparing(NewsSubscriptions::time).reversed());
                return items;
            }

            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
                throw new SwitchedOff("Abos gehören zu keinem einzelnen Unternehmen.");
            }
        };
    }
}
