package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.news.story.NewsReport;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Invented public news pages of the broker for the demo: what they list for a company, further back than the invented
 * feed and with market reports that only mention it, and the same headlines by category. A pure function of the clock;
 * every title says that it is made up.
 */
public final class DemoPublicNews implements PublicNews {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final int DAYS = 80, ROWS = 14;
    /** The feed reaches back two weeks, the pages go on from there. */
    private static final int FEED_DAYS = 14;
    private static final Duration AGAIN = Duration.ofMinutes(20);
    private static final String SIMULATED = "Simulierte Meldung: ", ADDRESS = "https://demo.invalid/inf/news/";
    private static final String TOP = "Top News", NOTICES = "Adhoc", MARKETS = "Marktberichte", INDEX = "DAX und MDAX", USA = "USA", RATES = "Geldpolitik/Zinsen",
            POLITICS = "Politik", COMMODITIES = "Rohstoffe", ECONOMY = "Konjunktur";
    private static final List<String> CATEGORIES = List.of(TOP, NOTICES, MARKETS, INDEX, USA, RATES, POLITICS, COMMODITIES, ECONOMY);
    private static final String[] TOPICS = {"%s eröffnet ein Entwicklungszentrum", "%s verlängert den Vertrag mit der Vorstandschefin", "%s kauft eigene Aktien zurück",
            "%s bringt ein neues Produkt auf den Markt", "%s schließt eine Partnerschaft mit einem Zulieferer", "%s baut 400 Stellen auf"};
    private static final String[] CLOSES = {"Demo-Index schließt leicht im Plus", "Demo-Index gibt etwas nach", "Demo-Index kaum verändert, Halbleiter gesucht",
            "Demo-Index erholt sich, Autowerte vorn"};

    /** @param company the only one it is about; null for a report on many */
    private record Row(Headline headline, DemoCompanies.Company company, Set<String> categories) {
    }

    private final Clock clock;
    private final DemoNews feed;
    private final Map<String, Instant> read = new HashMap<>();

    public DemoPublicNews(Clock clock) {
        this.clock = clock;
        this.feed = new DemoNews(clock);
    }

    @Override public Page about(String isin, Kind kind, int page) {
        DemoCompanies.Company company = DemoCompanies.byIsin(isin).orElse(null);
        if (company == null || kind != Kind.SHARE) return new Page(List.of(), false);
        List<Headline> rows = headlines(row -> row.company() == null ? row.categories().contains(MARKETS) : row.company().equals(company));
        int from = Math.min(rows.size(), page * ROWS), to = Math.min(rows.size(), from + ROWS);
        return new Page(rows.subList(from, to), to < rows.size());
    }

    @Override public synchronized Optional<Listing> next(boolean everything) {
        Instant now = clock.instant();
        for (String category : CATEGORIES) {
            Instant at = read.get(category);
            if (at != null && Duration.between(at, now).compareTo(AGAIN) < 0) continue;
            read.put(category, now);
            List<Headline> rows = headlines(row -> row.categories().contains(category));
            return Optional.of(new Listing(category, rows.subList(0, Math.min(20, rows.size()))));
        }
        return Optional.empty();
    }

    /** What the pages listed on the days before the feed begins, as the program would have kept it. */
    Map<LocalDate, List<NewsReport>> kept(ZoneId zone) {
        LocalDate feed = clock.instant().atZone(zone).toLocalDate().minusDays(FEED_DAYS - 1);
        Map<LocalDate, List<NewsReport>> days = new HashMap<>();
        for (Row row : rows()) {
            LocalDate day = row.headline().time().atZone(zone).toLocalDate();
            if (!day.isBefore(feed)) continue;
            NewsReport report = NewsReport.of(row.headline(), row.company() == null ? "" : row.company().isin(), "", row.headline().time());
            for (String category : row.categories()) report = report.and(NewsReport.of(row.headline(), "", category, row.headline().time()));
            days.computeIfAbsent(day, key -> new ArrayList<>()).add(report);
        }
        return days;
    }

    /** Newest first. */
    private List<Headline> headlines(Predicate<Row> wanted) {
        return rows().stream().filter(wanted).map(Row::headline).sorted(Comparator.comparing(Headline::time).reversed().thenComparing(Headline::id)).toList();
    }

    private List<Row> rows() {
        Instant now = clock.instant();
        LocalDate today = now.atZone(ZONE).toLocalDate();
        List<Row> rows = new ArrayList<>();
        for (NewsHeadline known : feed.loadNews()) {
            DemoCompanies.Company company = known.instrumentIds().stream().findFirst().flatMap(DemoCompanies::byInstrumentId).orElse(null);
            Set<String> categories = new LinkedHashSet<>();
            if (company == null) categories.addAll(List.of(MARKETS, INDEX));
            else if (known.headline().contains("Ausblick") || known.headline().contains("Prognose")) categories.addAll(List.of(TOP, home(company)));
            rows.add(new Row(new Headline(known.id(), known.headline(), known.time(), ADDRESS + known.id()), company, categories));
        }
        for (ExternalNewsItem world : DemoWorld.headlines(now)) {
            // The site writes German.
            if (!world.language().equals("de")) continue;
            String id = world.url().substring(world.url().lastIndexOf('/') + 1);
            rows.add(new Row(new Headline("W" + id, world.title(), world.publishedAt(), ADDRESS + "W" + id), null, filed(world.title())));
        }
        List<DemoCompanies.Company> companies = DemoCompanies.everywhere();
        for (int back = 0; back < DAYS; back++) {
            LocalDate day = today.minusDays(back);
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            long number = day.toEpochDay();
            add(rows, now, day, "17:52", "C" + number, SIMULATED + "Aktien Frankfurt Schluss: " + CLOSES[(int) (number % CLOSES.length)], null, MARKETS, INDEX);
            if (number % 2 == 0) add(rows, now, day, "15:15", "R" + number, SIMULATED + "Überblick: Unternehmen am Nachmittag", null, MARKETS);
            for (int index = 0; index < companies.size(); index++) {
                DemoCompanies.Company company = companies.get(index);
                String name = company.instrument().name();
                if (back >= FEED_DAYS && (number + index) % 6 == 0) {
                    add(rows, now, day, "11:%02d".formatted(index % 60), "K" + number + "-" + index, SIMULATED + TOPICS[(int) ((number / 6 + index) % TOPICS.length)].formatted(name), company, home(company));
                }
                if ((number * 7 + index) % 211 == 0) {
                    add(rows, now, day, "07:%02d".formatted(index % 60), "H" + number + "-" + index, SIMULATED + "EQS-Adhoc: " + name + " besetzt den Finanzvorstand neu", company, NOTICES, home(company));
                }
            }
        }
        return rows;
    }

    private static void add(List<Row> rows, Instant now, LocalDate day, String time, String id, String title, DemoCompanies.Company company, String... categories) {
        Instant at = day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant();
        if (!at.isAfter(now)) rows.add(new Row(new Headline(id, title, at, ADDRESS + id), company, Set.of(categories)));
    }

    private static String home(DemoCompanies.Company company) {
        return company.instrument().currency().equals("USD") ? USA : INDEX;
    }

    private static Set<String> filed(String title) {
        Map<String, String> words = new LinkedHashMap<>();
        words.put(RATES, "Leitzins|Zinss|Zinsen|Notenbank|EZB|Fed ");
        words.put(COMMODITIES, "Ölpreis|Rohöl|OPEC|Seltene");
        words.put(ECONOMY, "Inflation|Konjunktur|Industrieproduktion|Geschäftsklima|Arbeitsmarkt");
        words.put(POLITICS, "Zölle|Zöllen|Handelsstreit|Waffenruhe|Präsident|Kongress|Wahlkampf|NATO|Regierung");
        words.put(USA, "USA|US-");
        Set<String> filed = new LinkedHashSet<>();
        words.forEach((category, pattern) -> {
            if (java.util.regex.Pattern.compile(pattern).matcher(title).find()) filed.add(category);
        });
        if (filed.size() > 1) filed.add(TOP);
        return filed;
    }
}
