package com.aresstack.aitrader.application.insight.method;

import com.aresstack.aitrader.application.insight.AnalysisMethod;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldNews;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.insight.CountryLink;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Observation;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportSection;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The event dossier of a hypothesis: what the available news report about its countries and sectors in the
 * last days, sorted by the kind of development (trade policy, sanctions, conflict, regulation, supply, monetary
 * policy, government). It collects and counts; it does not judge. Headlines are placed by the names they use,
 * so a headline that names no country is not in the dossier, and what a headline means for a company is left
 * to the synthesis and to the reader.
 */
public final class GeopoliticalMethod implements AnalysisMethod {
    public static final String ID = "geopolitical_dossier";
    private static final int SHOWN_PER_COUNTRY = 6;

    /** A kind of development and the words that reveal it in German and English headlines. */
    private record Topic(String label, Pattern words) {
        Topic(String label, String words) {
            this(label, Pattern.compile("(?iu)(?<![\\p{L}])(" + words + ")"));
        }
    }

    private static final List<Topic> TOPICS = List.of(
            new Topic("Handelspolitik", "tariff|zoll|zölle|trade war|handelsstreit|handelskrieg|export control|exportkontroll|"
                    + "trade deal|handelsabkommen|import ban|einfuhrverbot|protectionis|protektionis"),
            new Topic("Sanktionen", "sanction|sanktion|embargo|blacklist|entity list"),
            new Topic("Konflikt", "war\\b|krieg|invasion|attack|angriff|military|militär|missile|rakete|ceasefire|waffenstillstand|"
                    + "troops|truppen|strike on|drone|drohne"),
            new Topic("Regulierung", "regulat|regulier|antitrust|kartell|lawsuit|klage|ban\\b|verbot|ruling|urteil|"
                    + "final rule|verordnung|gesetz|legislation|probe\\b|ermittl"),
            new Topic("Rohstoffe und Lieferketten", "supply chain|lieferkette|shortage|engpass|oil\\b|öl\\b|ölpreis|gas\\b|"
                    + "rare earth|seltene erden|semiconductor|halbleiter|chip|lithium|copper|kupfer|shipping|pipeline|opec"),
            new Topic("Geld- und Fiskalpolitik", "interest rate|rate cut|rate hike|zins|central bank|notenbank|zentralbank|"
                    + "inflation|federal reserve|\\bfed\\b|ecb|ezb|stimulus|konjunkturpaket|budget|haushalt|debt ceiling|schulden"),
            new Topic("Regierung und Wahlen", "election|wahl|government|regierung|coalition|koalition|president|präsident|"
                    + "parliament|parlament|referendum|shutdown|resign|rücktritt"));

    private volatile HeadlinePlaces places;

    @Override public String id() { return ID; }
    @Override public String version() { return "1.1"; }
    @Override public String label() { return "Geopolitisches Dossier"; }
    @Override public ReportKind kind() { return ReportKind.GEOPOLITICAL; }
    @Override public Scope scope() { return Scope.HYPOTHESIS; }
    @Override public Duration validFor() { return Duration.ofHours(6); }

    @Override public String description() {
        return "Meldungen der letzten Tage zu den Ländern und Branchen der Hypothese, geordnet nach Handelspolitik, "
                + "Sanktionen, Konflikt, Regulierung, Rohstoffen und Lieferketten, Geldpolitik und Regierung.";
    }

    @Override public List<Parameter> parameters() {
        return List.of(new Parameter("days", "Wie viele Tage zurück die Meldungen gelesen werden.", "14"));
    }

    @Override public List<String> needs() {
        return List.of("Schlagzeilen des Brokers und der Zusatzquellen (Fenster Nachrichten)", "Länder und Branchen der Hypothese",
                "Länderbezüge der Wertpapiere: Sitz, Profil und eingetragene Standorte, Absatzmärkte, Zulieferer");
    }

    @Override public Report run(String reportId, Run run) {
        Hypothesis hypothesis = run.hypothesis();
        Instant now = run.clock().instant();
        int days = Math.max(1, Math.min(365, run.number("days", 14)));
        Instant since = now.minus(days, ChronoUnit.DAYS);
        List<ReportSection> sections = new ArrayList<>();
        List<Finding> gaps = new ArrayList<>();
        Evidence.Headlines read = run.evidence().headlines(since);
        if (!read.note().isBlank()) gaps.add(Finding.gap(read.note()));
        WorldNews world = WorldNews.of(read.items(), places(), since);
        List<Observation> observations = new ArrayList<>();
        Instant today = LocalDate.ofInstant(now, ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant newest = read.items().stream().map(NewsHeadline::time).filter(time -> time != null)
                .max(Instant::compareTo).orElse(null);

        Set<String> used = new LinkedHashSet<>();
        Map<String, Integer> topicTotals = new LinkedHashMap<>();
        Set<String> counted = new LinkedHashSet<>();
        if (hypothesis.countries().isEmpty()) {
            gaps.add(Finding.gap("Die Hypothese nennt kein Land. Ohne Land lässt sich keine Meldung zuordnen."));
        }
        for (String code : hypothesis.countries()) {
            List<NewsHeadline> headlines = world.of(code);
            List<Finding> findings = new ArrayList<>();
            observations.add(new Observation(ID, Observation.Layer.DERIVED, "country:" + code, "headlines_" + days + "d",
                    BigDecimal.valueOf(headlines.size()), "", "Meldungen", today, null, now));
            if (headlines.isEmpty()) {
                findings.add(Finding.gap("In den letzten " + days + " Tagen nennt keine der " + world.total()
                        + " gelesenen Meldungen " + Text.country(code) + "."));
            } else {
                Map<String, Integer> topics = new LinkedHashMap<>();
                for (NewsHeadline headline : headlines) {
                    // A headline that names two countries counts once in the totals.
                    boolean first = counted.add(headline.id());
                    for (String topic : topics(headline.headline())) {
                        topics.merge(topic, 1, Integer::sum);
                        if (first) topicTotals.merge(topic, 1, Integer::sum);
                    }
                }
                StringBuilder count = new StringBuilder(headlines.size() + " Meldungen in " + days + " Tagen");
                if (!topics.isEmpty()) {
                    count.append(", davon ");
                    topics.forEach((topic, number) -> count.append(topic).append(' ').append(number).append(", "));
                    count.setLength(count.length() - 2);
                }
                findings.add(Finding.metric(count.append('.').toString(), ID));
                // Headlines of a topic first: they are what a geopolitical hypothesis rests on.
                List<NewsHeadline> ordered = new ArrayList<>(headlines.stream().filter(headline -> !topics(headline.headline()).isEmpty()).toList());
                headlines.stream().filter(headline -> topics(headline.headline()).isEmpty()).forEach(ordered::add);
                for (NewsHeadline headline : ordered.subList(0, Math.min(SHOWN_PER_COUNTRY, ordered.size()))) {
                    List<String> kinds = topics(headline.headline());
                    String source = (headline.source().isBlank() ? read.sourceId() : headline.source()) + ", "
                            + Text.moment(headline.time(), ZoneId.systemDefault());
                    findings.add(Finding.fact((kinds.isEmpty() ? "" : "[" + String.join(", ", kinds) + "] ") + headline.headline(), source));
                    if (!headline.source().isBlank()) used.add(headline.source());
                }
                if (headlines.size() > SHOWN_PER_COUNTRY) {
                    findings.add(Finding.metric((headlines.size() - SHOWN_PER_COUNTRY) + " weitere Meldungen stehen im Fenster Nachrichten.", ID));
                }
            }
            sections.add(new ReportSection(Text.country(code), findings));
        }

        if (!hypothesis.sectors().isEmpty()) {
            List<Finding> findings = new ArrayList<>();
            for (String sector : hypothesis.sectors()) {
                Pattern word = Pattern.compile("(?iu)(?<![\\p{L}])" + Pattern.quote(sector));
                List<NewsHeadline> hits = read.items().stream().filter(headline -> word.matcher(headline.headline()).find()).toList();
                if (hits.isEmpty()) {
                    findings.add(Finding.gap("Keine gelesene Meldung nennt „" + sector + "“ im Titel. Die Quellen ordnen "
                            + "Meldungen keiner Branche zu; gesucht wird nur das Wort."));
                    continue;
                }
                findings.add(Finding.metric(hits.size() + " Meldungen nennen „" + sector + "“ im Titel.", ID));
                for (NewsHeadline headline : hits.subList(0, Math.min(3, hits.size()))) {
                    findings.add(Finding.fact(headline.headline(), (headline.source().isBlank() ? read.sourceId() : headline.source())
                            + ", " + Text.moment(headline.time(), ZoneId.systemDefault())));
                }
            }
            sections.add(new ReportSection("Branchen", findings));
        }

        if (!hypothesis.instruments().isEmpty() && !hypothesis.countries().isEmpty()) {
            sections.add(new ReportSection("Betroffene Unternehmen", affected(run, hypothesis, gaps)));
        }
        gaps.add(Finding.gap("Meldungen werden an Namen erkannt (Land, Hauptstadt, Notenbank, Leitindex), nicht am Inhalt."));
        if (world.total() == 0) gaps.add(Finding.gap("Im Zeitraum wurde keine einzige Meldung gelesen."));
        sections.add(new ReportSection("Datenlücken", gaps));
        run.record().accept(observations);

        StringBuilder summary = new StringBuilder(counted.size() + " von " + world.total() + " Meldungen der letzten "
                + days + " Tage nennen eines der " + hypothesis.countries().size() + " Länder");
        if (!topicTotals.isEmpty()) {
            summary.append("; häufigste Themen: ");
            topicTotals.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(3)
                    .forEach(entry -> summary.append(entry.getKey()).append(" (").append(entry.getValue()).append("), "));
            summary.setLength(summary.length() - 2);
        }
        summary.append('.');
        List<String> sources = new ArrayList<>();
        if (!read.sourceId().isBlank()) sources.add(read.sourceId());
        sources.addAll(used);
        return new Report(reportId, 0, kind(), hypothesis.subject(), hypothesis.id(), label() + " · " + hypothesis.title(), now,
                LocalDate.ofInstant(since, ZoneOffset.UTC), LocalDate.ofInstant(now, ZoneOffset.UTC), newest, id(), version(),
                run.parameters(), sources, List.of(), summary.toString(), sections);
    }

    /**
     * How the hypothesis' securities are connected with its countries. An entered or derived link is a fact with
     * its source, an assistant's unchecked entry an assumption; a security without any link to the countries is a
     * gap, because then nothing but the user's judgement ties it to the events.
     */
    private static List<Finding> affected(Run run, Hypothesis hypothesis, List<Finding> gaps) {
        List<Finding> findings = new ArrayList<>();
        List<String> countries = hypothesis.countries();
        String named = String.join(", ", countries.stream().map(Text::country).toList());
        for (Hypothesis.Security security : hypothesis.instruments()) {
            List<CountryLink> links = run.countries().of(security);
            List<CountryLink> matching = links.stream().filter(link -> countries.contains(link.country())).toList();
            for (CountryLink link : matching) {
                StringBuilder text = new StringBuilder(security.name()).append(": ").append(link.kind().label()).append(' ')
                        .append(Text.country(link.country()));
                if (link.sharePercent() != null) text.append(", Anteil ").append(Text.number(link.sharePercent())).append(" %");
                if (!link.note().isBlank()) text.append(" (").append(link.note()).append(')');
                text.append('.');
                findings.add(link.origin() == CountryLink.Origin.MACHINE_SUGGESTED
                        ? Finding.assumption(text + " Von der KI eingetragen, an der Quelle zu prüfen.", link.source())
                        : Finding.fact(text.toString(), link.source()));
            }
            if (matching.isEmpty()) {
                String known = links.isEmpty() ? "Zu dem Unternehmen ist kein Land bekannt."
                        : "Bekannt ist: " + String.join("; ", links.stream().map(link -> link.kind().label() + " "
                        + Text.country(link.country())).toList()) + ".";
                gaps.add(Finding.gap(security.name() + " hat keinen hinterlegten Bezug zu " + named + ". " + known));
            }
            if (links.stream().noneMatch(link -> link.kind().entered())) {
                gaps.add(Finding.gap("Für " + security.name() + " sind weder Standorte noch Absatzmärkte noch Zulieferer eingetragen."));
            }
        }
        for (String code : countries) {
            List<String> others = run.countries().to(code).stream().map(CountryLink::subject)
                    .filter(subject -> hypothesis.instruments().stream().noneMatch(security -> security.subject().equals(subject)))
                    .map(subject -> subject.substring(subject.indexOf(':') + 1)).distinct().toList();
            if (!others.isEmpty()) {
                findings.add(Finding.metric("Weitere Wertpapiere mit eingetragenem Bezug zu " + Text.country(code) + ", die nicht "
                        + "zur Hypothese gehören: " + String.join(", ", others) + ".", ID));
            }
        }
        if (findings.isEmpty()) findings.add(Finding.gap("Kein Wertpapier der Hypothese ist mit einem ihrer Länder verbunden."));
        return findings;
    }

    static List<String> topics(String headline) {
        if (headline == null) return List.of();
        String lower = headline.toLowerCase(Locale.ROOT);
        return TOPICS.stream().filter(topic -> topic.words().matcher(lower).find()).map(Topic::label).toList();
    }

    private HeadlinePlaces places() {
        HeadlinePlaces known = places;
        if (known == null) places = known = HeadlinePlaces.bundled();
        return known;
    }
}
