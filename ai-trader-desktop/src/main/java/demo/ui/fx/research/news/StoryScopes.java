package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.story.NewsLook;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import com.aresstack.aitrader.application.news.story.StoryTimes;
import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.subscriptions.SubscriptionFeeds.Engine;
import com.aresstack.aitrader.application.workspace.PanelSettings.NewsSettings;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.scene.control.MenuItem;

import java.text.Collator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Which news the window shows, in the drop-down at its upper left: what matters, everything, the user's own shares, the
 * security of the window, and below them each topic the user or an advisor follows, with how much of it is new. There
 * also stands what else can be done with topics, and from here comes what is to be said about the ones on screen.
 *
 * <p>A window with the news of its security makes room for a place or a line of business the user chooses later
 * ({@link #turn}): it then shows what matters there, until they turn to a security again.
 */
final class StoryScopes {
    /** @param followed {@link NewsSubscription#origin} of the one topic on screen; empty for all of them and for every other scope */
    record Choice(Scope scope, String followed) {
        static final Choice MATTERS = new Choice(Scope.IMPORTANT, "");

        static Choice of(NewsSettings settings) {
            return new Choice(settings.scope(), settings.followed());
        }

        static Choice of(NewsSubscription order) {
            return new Choice(Scope.FOLLOWED, order.origin());
        }
    }

    private static final Choice EVERY = new Choice(Scope.FOLLOWED, "");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);

    private final ChoiceMenu<Choice> menu = new ChoiceMenu<>("Welche Nachrichten");
    /** Null where nothing can be followed. */
    private final NewsSubscriptions orders;
    private final Clock clock;
    private final ZoneId zone;
    private final MenuItem follow = new MenuItem("Thema verfolgen …");
    private final MenuItem cancel = new MenuItem();
    private final AtomicBoolean reading = new AtomicBoolean();
    private Map<String, Integer> fresh = Map.of();
    private Choice current;
    /** The user chose a place or a line of business after the security. */
    private boolean turned;
    /** What the one topic on screen is called, or was before it went. */
    private String name = "";
    private boolean security;

    /** @param orders null where nothing can be followed */
    StoryScopes(NewsSubscriptions orders, Clock clock, ZoneId zone, Choice first) {
        this.orders = orders;
        this.clock = clock;
        this.zone = zone;
        menu.setId("news-scope");
        for (Scope scope : Scope.values()) if (scope != Scope.FOLLOWED) menu.add(new Choice(scope, ""), scope.label());
        menu.setOnShowing(event -> tell());
        // Another window may have chosen while the list was open.
        menu.showingProperty().addListener((observable, before, showing) -> {
            if (!showing) menu.setWanted(asked());
        });
        available(false);
        show(first);
    }

    ChoiceMenu<Choice> menu() {
        return menu;
    }

    /** What the user's choice does, and what the entries below the topics do. */
    void setOnChosen(Consumer<Choice> chosen, Runnable follows, Runnable cancels) {
        menu.setOnChosen(value -> {
            current = menu.wanted();
            turned = false;
            tell();
            chosen.accept(current);
        });
        follow.setOnAction(event -> follows.run());
        cancel.setOnAction(event -> cancels.run());
    }

    /** Shows this choice without telling anybody; one whose topic is not followed any more becomes {@link #instead}. */
    Choice show(Choice wished) {
        Choice next = gone(wished) ? instead() : wished;
        if (!next.equals(current)) turned = false;
        current = next;
        tell();
        menu.setWanted(asked());
        return current;
    }

    /**
     * Has the news of the security make room for what matters at a place or in a line of business, or takes them back.
     * The choice in the drop-down stays what it was for the next security.
     *
     * @return whether other news are on screen from now on
     */
    boolean turn(boolean away) {
        if (turned == away) return false;
        turned = away;
        menu.setWanted(asked());
        return current.scope() == Scope.THIS;
    }

    /** The choice that counts right now. */
    Choice asked() {
        return turned && current.scope() == Scope.THIS ? Choice.MATTERS : current;
    }

    /** Whether the one topic of this choice is not followed any more. */
    boolean gone(Choice choice) {
        return choice.scope() == Scope.FOLLOWED && (orders == null || !choice.followed().isEmpty() && orders.byOrigin(choice.followed()).isEmpty());
    }

    /** The name of the topic that was on screen alone last, also when it is not followed any more. */
    String name() {
        return name;
    }

    /** What to show once the topic on screen has gone: the others, or what matters. */
    Choice instead() {
        return orders == null || orders.list().isEmpty() ? Choice.MATTERS : EVERY;
    }

    /** @param chosen whether the window has a security whose news can be shown */
    void available(boolean chosen) {
        security = chosen;
        menu.setAvailable(new Choice(Scope.THIS, ""), security, Scope.THIS.label(), "kein Wert gewählt");
    }

    /** What is on screen; without a security that is what matters, whatever the user chose for later. */
    Scope scope() {
        Scope asked = asked().scope();
        return asked == Scope.THIS && !security ? Scope.IMPORTANT : asked;
    }

    /** The one topic on screen; empty when there are several or something else. */
    Optional<NewsSubscription> one() {
        return orders == null || current.followed().isEmpty() ? Optional.empty() : orders.byOrigin(current.followed());
    }

    /** The topics on screen, one or all; none when something else is. */
    List<NewsSubscription> followed() {
        if (orders == null || scope() != Scope.FOLLOWED) return List.of();
        return one().map(List::of).orElseGet(orders::list);
    }

    Set<String> origins() {
        return followed().stream().map(NewsSubscription::origin).collect(Collectors.toSet());
    }

    /** How many new stories each topic brought, and under the empty name how many all of them did. */
    static Map<String, Integer> fresh(Collection<NewsStory> stories, NewsLook look) {
        Map<String, Integer> counts = new HashMap<>();
        for (NewsStory story : stories) {
            Set<String> brought = story.orders();
            if (brought.isEmpty() || !look.isNew(story)) continue;
            counts.merge("", 1, Integer::sum);
            for (String origin : brought) counts.merge(origin, 1, Integer::sum);
        }
        return counts;
    }

    void fresh(Map<String, Integer> counts) {
        if (counts.equals(fresh)) return;
        fresh = counts;
        tell();
    }

    /** Brings the entries up to date: which topics there are, what is new and which one can be cancelled. */
    void tell() {
        if (orders == null) return;
        Confidential.mark(!current.followed().isEmpty(), menu);
        Collator german = Collator.getInstance(Locale.GERMAN);
        List<ChoiceMenu.Entry<Choice>> entries = new ArrayList<>();
        entries.add(new ChoiceMenu.Entry<>(EVERY, Scope.FOLLOWED.label(), count(""), ""));
        orders.list().stream().sorted(Comparator.comparing(NewsSubscription::label, german)).forEach(order ->
                entries.add(new ChoiceMenu.Entry<>(Choice.of(order), order.label(), count(order.origin()), describe(order))));
        menu.entries(entries);
        List<MenuItem> commands = new ArrayList<>(List.of(follow));
        one().ifPresent(order -> {
            name = order.label();
            cancel.setText("„" + order.label() + "“ abbestellen …");
            commands.add(cancel);
        });
        menu.commands(commands);
    }

    private String count(String origin) {
        int count = fresh.getOrDefault(origin, 0);
        return count == 0 ? "" : count + " neu";
    }

    /** What is read for a topic, what for and for whom, and when it was read last. */
    private String describe(NewsSubscription order) {
        List<String> lines = new ArrayList<>();
        if (order.query().isEmpty()) lines.add(order.address());
        else lines.add("Suche nach „" + order.query() + "“" + orders.feeds().engines().stream().filter(engine -> engine.id().equals(order.engine()))
                .map(Engine::label).findFirst().map(name -> " bei " + name).orElse(""));
        if (!order.purpose().isEmpty()) lines.add("Wofür: " + order.purpose());
        lines.add((order.byUser() ? "Seit " : "Von " + order.createdBy() + " seit ") + DAY.format(order.createdAt().atZone(zone)));
        lines.add(delivered(order));
        lines.add("Wird etwa alle " + orders.every().toMinutes() + " Minuten gelesen");
        return String.join("\n", lines);
    }

    /** "12 Meldungen, Stand 08:12", or why the last attempt gave nothing. */
    private String delivered(NewsSubscription order) {
        NewsSubscriptions.State state = orders.state(order.id());
        String headlines = state.items() + (state.items() == 1 ? " Meldung" : " Meldungen") + (state.lastRead() == null ? "" : ", Stand " + brief(state.lastRead()));
        return state.failure().isEmpty() ? headlines : withoutStop(state.failure()) + "; " + headlines;
    }

    private String brief(Instant time) {
        return StoryTimes.brief(time, NewsTimePrecision.EXACT, clock.instant(), zone);
    }

    // --- What is said about the topics on screen ---------------------------------------------------

    /**
     * How the topics on screen stand.
     *
     * @param asOf     when the one read longest ago was read; null while none was
     * @param trouble  what is wrong in a few words; empty when nothing is
     * @param outdated true when the news are older than they should be
     * @param details  one line per topic
     */
    record Standing(Instant asOf, String trouble, boolean outdated, String details) {
    }

    /** Empty while something else is on screen. */
    Optional<Standing> standing() {
        List<NewsSubscription> shown = followed();
        if (shown.isEmpty()) return Optional.empty();
        List<NewsSubscriptions.State> states = shown.stream().map(order -> orders.state(order.id())).toList();
        List<String> failures = states.stream().map(NewsSubscriptions.State::failure).filter(failure -> !failure.isEmpty()).toList();
        Instant asOf = states.stream().filter(state -> state.failure().isEmpty() || shown.size() == 1).map(NewsSubscriptions.State::lastRead)
                .filter(Objects::nonNull).min(Instant::compareTo).orElse(null);
        // Two rounds of reading missed: then something keeps it from being read.
        Duration late = orders.every().multipliedBy(2).plusMinutes(10);
        boolean outdated = asOf != null && Duration.between(asOf, clock.instant()).compareTo(late) > 0;
        String trouble = failures.isEmpty() ? "" : shown.size() == 1 ? withoutStop(failures.getFirst())
                : failures.size() == 1 ? "1 Abo fehlt gerade" : failures.size() + " Abos fehlen gerade";
        String details = shown.size() == 1 ? describe(shown.getFirst())
                : shown.stream().map(order -> order.label() + ": " + delivered(order)).collect(Collectors.joining("\n"));
        return Optional.of(new Standing(asOf, trouble, outdated, details));
    }

    private static String withoutStop(String sentence) {
        return sentence.endsWith(".") ? sentence.substring(0, sentence.length() - 1) : sentence;
    }

    /** Whether the topics on screen are being read because the user asked for it. */
    boolean reading() {
        return reading.get();
    }

    /** Reads the topics on screen again, in the background; what comes of it is told by the subscriptions themselves. */
    void read(Runnable done) {
        List<NewsSubscription> shown = followed();
        if (shown.isEmpty() || reading.getAndSet(true)) return;
        Thread.ofVirtual().name("news-topics").start(() -> {
            try {
                for (NewsSubscription order : shown) readOne(order);
            } finally {
                reading.set(false);
                done.run();
            }
        });
    }

    private void readOne(NewsSubscription order) {
        try {
            orders.readNow(order.id());
        } catch (IllegalArgumentException | IllegalStateException failure) {
            // Cancelled meanwhile, or the reason stands in the state of the topic, which the window shows.
        }
    }
}
