package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.domain.NewsPeriod;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Which stories a window shows. Empty sets narrow nothing.
 *
 * @param scope      whose stories
 * @param themes     themes as {@link NewsStory#themes()} names them, and categories of the broker's site as {@link #category} writes them
 * @param publishers publishers as the sources name them
 * @param text       words that all have to occur in a story
 */
public record StoryFilter(Scope scope, Set<String> themes, Set<StoryRegion> regions, Set<String> publishers, NewsPeriod period, String text) {
    private static final String CATEGORY = "comdirect: ";

    /** Whose stories are shown. */
    public enum Scope {
        IMPORTANT("Wichtiges"), ALL("Alles"), MINE("Meine Werte"), THIS("Dieser Wert"),
        /** What the user's subscriptions brought, one of them or all. */
        FOLLOWED("Alle Abos");

        private final String label;

        Scope(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * What "Dieser Wert", "Meine Werte" and "Abos" stand for right now.
     *
     * @param instrumentId id of the security in the window; empty when there is none
     * @param isin         ISIN of the share the news are about, for a warrant that of its underlying; may be empty
     * @param name         everyday name of a security that is no company, e.g. "DAX" or "Gold"; empty for a share
     * @param country      home country of an index, whose news are those of its market; empty otherwise
     * @param own          ISINs of the shares in the depot and on the watchlists
     * @param label        what the user calls the security, e.g. "SAP"; empty when there is none
     * @param followed     the subscriptions whose news are wanted, each as {@code NewsSubscription.origin} writes it
     */
    public record Focus(String instrumentId, String isin, String name, String country, Set<String> own, String label, Set<String> followed) {
        public Focus(String instrumentId, String isin, String name, String country, Set<String> own, String label) {
            this(instrumentId, isin, name, country, own, label, Set.of());
        }

        public Focus {
            instrumentId = instrumentId == null ? "" : instrumentId;
            isin = isin == null ? "" : isin;
            name = name == null ? "" : name.strip();
            country = country == null ? "" : country;
            own = own == null ? Set.of() : Set.copyOf(own);
            label = label == null ? "" : label.strip();
            followed = followed == null ? Set.of() : Set.copyOf(followed);
        }

        /** The same with these subscriptions. */
        public Focus following(Set<String> origins) {
            return new Focus(instrumentId, isin, name, country, own, label, origins);
        }

        public static Focus none() {
            return none(Set.of());
        }

        /** No security, but the user's own shares. */
        public static Focus none(Set<String> own) {
            return new Focus("", "", "", "", own, "");
        }

        /** Whether there is a security to narrow the news to. */
        public boolean set() {
            return !instrumentId.isEmpty() || !isin.isEmpty() || !name.isEmpty();
        }

        /** Whether the story belongs to the news of the security. */
        public boolean holds(NewsStory story) {
            if (story.concerns(instrumentId, isin) || named(story)) return true;
            return !country.isEmpty() && story.companies().isEmpty() && story.countries().contains(country);
        }

        /** Whether the story is about the security itself and does not only mention it beside others. */
        boolean isAbout(NewsStory story) {
            return story.about(instrumentId, isin) || named(story);
        }

        private boolean named(NewsStory story) {
            return !name.isEmpty() && story.reports().stream().anyMatch(report -> says(report.title(), name));
        }

        private static boolean says(String title, String name) {
            String text = title.toLowerCase(Locale.ROOT);
            String wanted = name.toLowerCase(Locale.ROOT);
            for (int at = text.indexOf(wanted); at >= 0; at = text.indexOf(wanted, at + 1)) {
                int end = at + wanted.length();
                if ((at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1))) && (end == text.length() || !Character.isLetterOrDigit(text.charAt(end)))) return true;
            }
            return false;
        }
    }

    public StoryFilter {
        scope = scope == null ? Scope.ALL : scope;
        themes = themes == null ? Set.of() : Set.copyOf(themes);
        regions = regions == null ? Set.of() : Set.copyOf(regions);
        publishers = publishers == null ? Set.of() : Set.copyOf(publishers);
        period = period == null ? NewsPeriod.ALL : period;
        text = text == null ? "" : text.strip();
    }

    /** A category of the broker's site among the {@link #themes}, told apart from a theme that has the same name. */
    public static String category(String name) {
        return CATEGORY + name;
    }

    /** The name of a category {@link #category} wrote; empty for a theme. */
    public static Optional<String> categoryIn(String theme) {
        return theme.startsWith(CATEGORY) ? Optional.of(theme.substring(CATEGORY.length())) : Optional.empty();
    }

    public static StoryFilter of(Scope scope) {
        return new StoryFilter(scope, Set.of(), Set.of(), Set.of(), NewsPeriod.ALL, "");
    }

    public StoryFilter with(Scope value) {
        return new StoryFilter(value, themes, regions, publishers, period, text);
    }

    public StoryFilter withThemes(Collection<String> value) {
        return new StoryFilter(scope, Set.copyOf(value), regions, publishers, period, text);
    }

    public StoryFilter withRegions(Collection<StoryRegion> value) {
        return new StoryFilter(scope, themes, Set.copyOf(value), publishers, period, text);
    }

    public StoryFilter withPublishers(Collection<String> value) {
        return new StoryFilter(scope, themes, regions, Set.copyOf(value), period, text);
    }

    public StoryFilter withPeriod(NewsPeriod value) {
        return new StoryFilter(scope, themes, regions, publishers, value, text);
    }

    public StoryFilter withText(String value) {
        return new StoryFilter(scope, themes, regions, publishers, period, value);
    }

    /** True when something besides scope and period narrows the list. */
    public boolean narrows() {
        return !themes.isEmpty() || !regions.isEmpty() || !publishers.isEmpty() || !text.isEmpty();
    }

    /**
     * The stories that pass, the most important first under "Wichtiges" and the newest first everywhere else.
     *
     * @param german German versions of foreign headlines, so a German word finds an English story
     */
    public List<NewsStory> apply(Collection<NewsStory> stories, Focus focus, NewsInGerman german, Instant now, ZoneId zone) {
        Instant start = period.start(now, zone).orElse(Instant.MIN);
        List<Predicate<String>> words = words();
        List<NewsStory> found = new ArrayList<>();
        for (NewsStory story : stories) {
            if (story.time().isBefore(start) || !inScope(story, focus)) continue;
            if (!themes.isEmpty() && themes.stream().noneMatch(theme -> has(story, theme))) continue;
            if (!regions.isEmpty() && story.regions().stream().noneMatch(regions::contains)) continue;
            if (!publishers.isEmpty() && story.publishers().stream().noneMatch(publishers::contains)) continue;
            if (!words.isEmpty() && !says(story, words, german)) continue;
            found.add(story);
        }
        Comparator<NewsStory> newest = Comparator.comparing(NewsStory::time).reversed();
        found.sort(scope == Scope.IMPORTANT ? Comparator.comparingDouble((NewsStory story) -> standing(story, now)).reversed().thenComparing(newest) : newest);
        return found;
    }

    private static boolean has(NewsStory story, String theme) {
        return categoryIn(theme).map(story.categories()::contains).orElseGet(() -> story.themes().contains(theme));
    }

    private boolean inScope(NewsStory story, Focus focus) {
        return switch (scope) {
            case ALL -> true;
            case IMPORTANT -> story.important();
            case MINE -> story.concernsAny(focus.own());
            // Without a security there is nothing to narrow to; an empty window would only look broken.
            case THIS -> !focus.set() || focus.holds(story);
            case FOLLOWED -> story.orders().stream().anyMatch(focus.followed()::contains);
        };
    }

    /** Weight without what time took from it: the first day counts in full, then it fades. */
    static double standing(NewsStory story, Instant now) {
        double days = Math.max(0, Duration.between(story.time(), now).toMinutes() / 1440.0);
        return story.weight() - (days <= 1 ? 0 : Math.min(9, (days - 1) * 1.5));
    }

    private List<Predicate<String>> words() {
        if (text.isEmpty()) return List.of();
        List<Predicate<String>> words = new ArrayList<>();
        String wanted = text.toLowerCase(Locale.ROOT);
        if (wanted.length() > 2 && wanted.startsWith("\"") && wanted.endsWith("\"")) {
            String phrase = wanted.substring(1, wanted.length() - 1);
            return List.of(said -> said.contains(phrase));
        }
        Arrays.stream(wanted.split("\\s+")).filter(word -> !word.isBlank()).forEach(word -> words.add(said -> said.contains(word)));
        return words;
    }

    private static boolean says(NewsStory story, List<Predicate<String>> words, NewsInGerman german) {
        StringBuilder said = new StringBuilder(story.label()).append(' ').append(String.join(" ", story.publishers()));
        for (NewsReport report : story.reports()) {
            said.append(' ').append(report.title()).append(' ').append(report.teaser());
            german.headline(report.title()).ifPresent(title -> said.append(' ').append(title));
        }
        String all = said.toString().toLowerCase(Locale.ROOT);
        return words.stream().allMatch(word -> word.test(all));
    }
}
