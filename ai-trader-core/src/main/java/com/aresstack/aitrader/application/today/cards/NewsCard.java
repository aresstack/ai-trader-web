package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.news.NewsEntry;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A few headlines in German: first those about what the user holds or watches, then those that move the markets. The news
 * of the program need no login, so the card does not either.
 */
public final class NewsCard implements TodayCard {
    public static final String KEY = "news";
    private static final int PER_COMPANY = 2;

    private final Headlines headlines;
    private final OwnValues values;
    private Subscription watching;

    public NewsCard(Headlines headlines, OwnValues values) {
        this.headlines = Objects.requireNonNull(headlines, "headlines");
        this.values = Objects.requireNonNull(values, "values");
    }

    @Override public String key() { return KEY; }
    @Override public String title() { return "Nachrichten für mich"; }
    @Override public String meaning() { return "Zuerst Meldungen zu deinem Depot und deinen Watchlisten, danach, was die Märkte bewegt."; }
    @Override public TodayTarget target() { return TodayTarget.window(PanelKind.NEWS); }
    @Override public Duration every(DayPhase phase) { return Duration.ofSeconds(20); }

    @Override public synchronized void watched(boolean open) {
        if (watching != null) watching.close();
        watching = open ? headlines.watch() : null;
    }

    @Override public int rank(DayPhase phase) {
        return switch (phase) {
            case MORNING -> 30;
            case TRADING -> 40;
            case EVENING -> 40;
            case WEEKEND -> 50;
        };
    }

    /** A headline with the reason it is here. */
    private record Picked(NewsEntry entry, OwnValues.Own own, double score) {
    }

    @Override public TodayContent load(TodayMoment moment) {
        List<NewsEntry> all = headlines.recent();
        if (all.isEmpty()) return headlines.pending() ? TodayContent.PENDING : TodayContent.NOTHING;
        OwnValues.Values own = values.values();
        // What stood here two days ago is no news; over a weekend Friday still is.
        Instant since = moment.now().minus(moment.weekend() ? Headlines.BACK : Duration.ofHours(40));
        List<NewsEntry> recent = all.stream().filter(entry -> !entry.headline().time().isBefore(since)).filter(Headlines::german).toList();
        List<Picked> mine = mine(recent, own.subjects(), moment.now());
        // At least so many places stay for the markets, if there is news about them.
        int places = moment.lines() * 2 / 5;
        List<Picked> market = market(recent, mine, moment.now(), places);

        // The weightiest are chosen, and then read as a list of news is read: the user's own first, each part from the newest down.
        List<Picked> chosen = new ArrayList<>(newestFirst(mine, moment.lines() - Math.min(places, market.size())));
        chosen.addAll(newestFirst(market, moment.lines() - chosen.size()));
        List<TodayLine> lines = chosen.stream().map(picked -> line(picked, moment.today())).toList();
        return TodayContent.of(lines).pending(own.pending());
    }

    private static List<Picked> newestFirst(List<Picked> weightiest, int most) {
        return weightiest.stream().limit(most).sorted(Comparator.comparing((Picked picked) -> picked.entry().headline().time()).reversed()).toList();
    }

    private static List<Picked> mine(List<NewsEntry> recent, List<OwnValues.Own> own, Instant now) {
        List<Picked> found = new ArrayList<>();
        Set<String> taken = new HashSet<>();
        for (OwnValues.Own value : own) {
            List<NewsEntry> about = Headlines.about(recent, value);
            if (about.isEmpty()) continue;
            int count = 0;
            for (NewsRanking.Ranked ranked : NewsRanking.of(about, value.instrument().id(), value.instrument().name(), now)) {
                NewsEntry entry = about.stream().filter(item -> item.id().equals(ranked.id())).findFirst().orElse(null);
                if (entry == null || ranked.weight() <= 0 || count == PER_COMPANY || !taken.add(gist(entry))) continue;
                found.add(new Picked(entry, value, ranked.weight() + freshness(entry, now) + (value.held() ? 3 : 0)));
                count++;
            }
        }
        found.sort(Comparator.comparingDouble(Picked::score).reversed());
        return found;
    }

    /** @param perTopic so many about the same topic at most */
    private static List<Picked> market(List<NewsEntry> recent, List<Picked> mine, Instant now, int perTopic) {
        Set<String> taken = new HashSet<>();
        mine.forEach(picked -> taken.add(gist(picked.entry())));
        List<Picked> found = new ArrayList<>();
        for (NewsEntry entry : recent) {
            MarketTopic topic = MarketTopic.of(entry.headline().headline());
            // A headline tagged with several companies is a market report; one with a single company is that company's news.
            if (topic == null || Headlines.single(entry) && topic != MarketTopic.MARKET) continue;
            found.add(new Picked(entry, null, topic.weight + freshness(entry, now)));
        }
        found.sort(Comparator.comparingDouble(Picked::score).reversed());
        List<Picked> varied = new ArrayList<>();
        Map<MarketTopic, Integer> told = new EnumMap<>(MarketTopic.class);
        for (Picked picked : found) {
            MarketTopic topic = MarketTopic.of(picked.entry().headline().headline());
            if (told.getOrDefault(topic, 0) >= perTopic || !taken.add(gist(picked.entry()))) continue;
            told.merge(topic, 1, Integer::sum);
            varied.add(picked);
        }
        return varied;
    }

    /** Up to four points for the last hours, none after a day, less than none after that. */
    private static double freshness(NewsEntry entry, Instant now) {
        double hours = Math.max(0, Duration.between(entry.headline().time(), now).toMinutes() / 60.0);
        return hours < 24 ? 4 - hours / 6 : -(hours - 24) / 12;
    }

    /** The same story from another agency or as an update counts once. */
    private static String gist(NewsEntry entry) {
        String plain = Headlines.clean(entry.headline().headline()).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]+", " ").strip();
        return plain.length() > 42 ? plain.substring(0, 42) : plain;
    }

    private static TodayLine line(Picked picked, LocalDate today) {
        NewsEntry entry = picked.entry();
        LocalDate day = entry.headline().time().atZone(TodayMoment.ZONE).toLocalDate();
        String headline = Headlines.clean(entry.headline().headline());
        String source = entry.headline().source();
        String name = picked.own() == null ? "" : TodayText.name(picked.own().instrument().name());
        TodayTarget target = TodayTarget.in(PanelKind.NEWS, entry.id());
        return TodayLine.of(entry.id(), headline).lead(day.equals(today) ? TodayText.time(entry.headline().time()) : TodayText.shortWeekday(day))
                .note(name).own(picked.own() != null)
                .detail(headline + "\n" + TodayText.capital(TodayText.moment(entry.headline().time(), today)) + (source.isBlank() ? "" : ", " + source))
                .to(picked.own() == null ? target : target.about(picked.own().instrument(), picked.own().listing()));
    }
}
