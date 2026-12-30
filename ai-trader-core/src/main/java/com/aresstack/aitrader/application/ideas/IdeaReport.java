package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.ideas.depots.AdvisorDepot;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepots;
import com.aresstack.aitrader.application.ideas.depots.DepotText;
import com.aresstack.aitrader.application.ideas.depots.DepotTrade;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ProductPrice;
import com.aresstack.aitrader.domain.ideas.RefusedIdea;
import com.aresstack.aitrader.domain.ideas.ScoreLine;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * The trade ideas written out for the advisors, with the same figures and the same words as in the window. Every figure
 * has its source or its day beside it, and what is missing is said instead of left out.
 */
final class IdeaReport {
    /** So many of each are told at once; how many more there are is said. */
    private static final int POSITIONS = 12, REFUSED = 8, ENDED = 6;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    private final TradeIdeas ideas;
    private final Clock clock;
    private final ZoneId zone;

    IdeaReport(TradeIdeas ideas, Clock clock, ZoneId zone) {
        this.ideas = ideas;
        this.clock = clock;
        this.zone = zone;
    }

    // ---- the answer of the day

    /** @param pending what is still missing before the ideas rest on everything there is, as the end of a sentence; may be empty */
    String today(String pending) {
        IdeaBoard board = ideas.board();
        if (!board.computed()) return "Es sind noch keine Ideen berechnet" + (ideas.progress().running() ? ", die Rechnung läuft gerade: " + ideas.progress().step() : "")
                + ". Frag in einer Minute noch einmal.";
        List<String> lines = new ArrayList<>();
        lines.add("Handelsideen, Stand " + moment(board.computedAt()) + (board.session() == null ? "" : ", Tageskurse bis " + day(board.session())) + ". "
                + IdeaText.count(board.looked(), "Aktie", "Aktien") + " angesehen, " + IdeaText.number(board.candidates(), 0) + " davon fielen einer Regel auf.");
        if (!pending.isEmpty()) lines.add("Das kann sich noch ändern: " + pending + ".");
        lines.addAll(board.notes());

        lines.add("");
        if (board.buy().isEmpty()) lines.add("KAUFEN: Heute drängt sich nichts auf. Das ist ein vollständiges Ergebnis; nenn keine eigenen Kandidaten als Ersatz.");
        else {
            lines.add("KAUFEN, die beste Idee zuerst:");
            int number = 1;
            for (IdeaEntry entry : board.buy()) lines.add(number++ + ". " + brief(entry));
        }
        lines.add("");
        lines.add(board.positions().isEmpty() ? "HALTEN ODER VERKAUFEN: keine Position bekannt." : "HALTEN ODER VERKAUFEN, das Dringende zuerst:");
        board.positions().stream().limit(POSITIONS).forEach(advice -> lines.add("- " + brief(advice)));
        more(lines, board.positions().size() - POSITIONS, "Position", "Positionen");
        lines.add("");
        lines.add(board.watch().isEmpty() ? "BEOBACHTEN: nichts." : "BEOBACHTEN, noch keine Idee:");
        for (WatchIdea watch : board.watch()) lines.add("- " + brief(watch));
        List<RefusedIdea> refused = board.refused().stream().filter(one -> board.watch().stream().noneMatch(watch -> watch.security().same(one.security()))).toList();
        refused("GUT GENUG, ABER FÜR ANDERE SPRICHT MEHR", refused.stream().filter(one -> one.rule().equals(IdeaSelection.OUTDONE)).toList(), lines);
        refused("AUFGEFALLEN, ABER AUSGESCHLOSSEN", refused.stream().filter(one -> !one.rule().equals(IdeaSelection.OUTDONE)).toList(), lines);
        lines.add("");
        lines.add("ideas_explain nennt zu jeder Zeile alle Gründe, Einwände und Zahlen, auch zu einer Aktie, die hier fehlt.");
        return String.join("\n", lines);
    }

    private static void refused(String title, List<RefusedIdea> some, List<String> lines) {
        if (some.isEmpty()) return;
        lines.add("");
        lines.add(title + ": " + String.join("; ", some.stream().limit(REFUSED).map(IdeaReport::brief).toList())
                + (some.size() > REFUSED ? "; dazu " + (some.size() - REFUSED) + " weitere" : "") + ".");
    }

    private static void more(List<String> lines, int count, String one, String many) {
        if (count > 0) lines.add("Dazu " + IdeaText.count(count, "weitere " + one, "weitere " + many) + ".");
    }

    private String brief(IdeaEntry entry) {
        TradeIdea idea = entry.idea();
        List<String> lines = new ArrayList<>();
        lines.add(title(idea.security()) + (idea.byAdvisor() ? ", vorgeschlagen vom Berater " + ideas.authorName(idea.author()) : "") + ": " + sentence(idea.summary()));
        lines.add(plan(idea) + (entry.outcome().sessions() > 0 ? " Seit dem Vorschlag " + IdeaText.percent(entry.outcome().percent()) + "." : ""));
        preferred(idea).ifPresent(product -> lines.add("Als " + kind(product.kind()) + ": " + named(product) + ", " + IdeaText.odds(product) + "."
                + ideas.price(idea, product).filter(ProductPrice::fades).map(price -> " " + dear(price)).orElse("")));
        if (!idea.objections().isEmpty()) lines.add("Dagegen: " + sentence(idea.objections().get(0).text()));
        idea.measured().ifPresent(record -> lines.add("An alten Kursen gemessen: " + IdeaText.brief(record) + "."));
        return String.join("\n   ", lines);
    }

    private static String brief(PositionAdvice advice) {
        return held(advice) + ": " + advice.title() + ". " + sentence(advice.sentence()) + stop(advice)
                + advice.warning().map(warning -> " Dagegen: " + sentence(warning.text())).orElse("");
    }

    private String brief(WatchIdea watch) {
        return title(watch.security()) + ": " + IdeaText.condition(watch) + ", noch " + IdeaText.share(watch.distancePercent()) + " entfernt. " + sentence(watch.summary());
    }

    private static String brief(RefusedIdea refused) {
        return refused.security().name() + " (" + (refused.rule().equals(IdeaSelection.OUTDONE) ? refused.reason() : ruled(refused)) + ")";
    }

    private static String ruled(RefusedIdea refused) {
        return refused.rule() + (told(refused) ? ": " + refused.reason() : "");
    }

    // ---- everything about one of them

    /** An idea as it was written down, what became of it so far, and how it came to its place. */
    String full(IdeaEntry entry) {
        return full(entry, standing(entry.outcome()));
    }

    /** One that passed every test and found no place among the best; it is neither proposed nor in the book. */
    String full(TradeIdea idea, RefusedIdea refused) {
        return full(IdeaEntry.open(idea), "Wird nicht vorgeschlagen und steht nicht im Ideenbuch. " + ruled(refused));
    }

    private String full(IdeaEntry entry, String standing) {
        TradeIdea idea = entry.idea();
        List<String> lines = new ArrayList<>(List.of(grounds(entry, standing, true)));
        if (!idea.score().isEmpty()) {
            lines.add("Rang: " + String.join("; ", idea.score().stream().map(IdeaReport::points).toList()) + ". Zusammen " + idea.points() + " Punkte, nötig sind "
                    + IdeaSelection.ENOUGH_POINTS + ".");
        }
        if (!idea.checks().isEmpty()) lines.add("Geprüft: " + String.join(", ", idea.checks()) + ".");
        return String.join("\n", lines);
    }

    /** What speaks for an idea and against it, for those who weigh it up. */
    String grounds(IdeaEntry entry) {
        return grounds(entry, standing(entry.outcome()), false);
    }

    private String grounds(IdeaEntry entry, String standing, boolean links) {
        TradeIdea idea = entry.idea();
        List<String> lines = new ArrayList<>();
        lines.add(title(idea.security()) + ": Idee " + (idea.byAdvisor() ? "vom Berater " + ideas.authorName(idea.author()) : "der Regeln") + " vom " + moment(idea.createdAt())
                + ", gefunden durch " + String.join(", ", idea.sources().stream().map(source -> "„" + ideas.sourceName(source) + "“").toList()) + ".");
        lines.add("Kern: " + sentence(idea.summary()));
        lines.add(plan(idea));
        lines.add("Stand: " + standing + ".");
        entry.disliked().ifPresent(reason -> lines.add("Der Nutzer hat sie ausgeblendet: " + reason.label() + "."));
        reasons("Dafür", idea.reasons(), links, lines);
        reasons("Dagegen", idea.objections(), links, lines);
        String warrant = IdeaText.warrant(idea.record());
        lines.add("Gemessen: " + IdeaText.sentence(idea.record()) + (warrant.isEmpty() ? "" : " " + warrant));
        dates(idea.dates(), lines);
        if (!idea.lapses().isEmpty()) lines.add("Hinfällig: " + sentence(idea.lapses()));
        products(idea, lines);
        return String.join("\n", lines);
    }

    /**
     * What the rules say about a position, with their reasons.
     *
     * @param paper what the warrant held is worth with the share at the suggested stop, as a sentence; may be empty
     */
    String full(PositionAdvice advice, String paper) {
        List<String> lines = new ArrayList<>();
        lines.add("Position " + held(advice) + ": " + advice.title() + ".");
        lines.add(sentence(advice.sentence()) + stop(advice) + (paper.isEmpty() ? "" : " " + paper));
        if (advice.price() != null) {
            lines.add("Kurs der Aktie " + IdeaText.price(advice.price(), advice.position().security().currency()) + (advice.session() == null ? "" : " vom " + day(advice.session())) + ".");
        }
        reasons("Dafür", advice.reasons(), true, lines);
        reasons("Dagegen", advice.objections(), true, lines);
        dates(advice.dates(), lines);
        return String.join("\n", lines);
    }

    /** A position next to the one asked about. */
    String besides(PositionAdvice advice) {
        return held(advice) + ": " + advice.title();
    }

    /** What has to happen first. */
    String full(WatchIdea watch) {
        List<String> lines = new ArrayList<>();
        lines.add(title(watch.security()) + ": noch keine Idee, " + IdeaText.condition(watch) + ". Der Kurs steht bei "
                + IdeaText.price(watch.price(), watch.security().currency()) + " (" + day(watch.session()) + "), noch " + IdeaText.share(watch.distancePercent()) + " entfernt.");
        watch.then().ifPresent(levels -> lines.add("Dann: " + levels(levels, watch.security().currency()) + "."));
        reasons("Dafür", watch.reasons(), true, lines);
        return String.join("\n", lines);
    }

    /** Why something that caught a rule's eye is not proposed. */
    String full(RefusedIdea refused) {
        return title(refused.security()) + ": fiel auf, wird aber nicht vorgeschlagen. " + sentence(ruled(refused));
    }

    /** What a rule saw in a share that was not looked at more closely. */
    String full(Candidate noticed) {
        String seen = "Aufgefallen ist: " + sentence(noticed.reasons().get(0).text());
        return title(noticed.security()) + ": Dazu gibt es gerade keine Idee. " + (ideas.preferences().horizons().contains(noticed.horizon())
                ? seen + " Auf den ersten Blick sprach aber für andere Aktien mehr, deshalb wurde sie nicht genauer geprüft."
                : seen + " Das trägt aber nur eine Idee für " + noticed.horizon().phrase() + ", und in „Mein Handel“ ist eine andere Haltedauer gewählt.");
    }

    /** Whether there is more to say than the name of the rule. */
    static boolean told(RefusedIdea refused) {
        return !refused.reason().equals(refused.rule());
    }

    /** One line about an idea that is over. */
    String line(IdeaEntry entry) {
        TradeIdea idea = entry.idea();
        String products = String.join(", ", entry.outcome().products().stream().filter(one -> one.product() == preference()).limit(1)
                .map(one -> "als " + kind(one.product()) + " " + IdeaText.whole(one.percent())).toList());
        return idea.security().name() + ", " + day(LocalDate.ofInstant(idea.createdAt(), zone)) + ", " + (idea.byAdvisor() ? "Berater " + ideas.authorName(idea.author())
                : ideas.sourceName(idea.leadSource())) + ": " + standing(entry.outcome()) + (products.isEmpty() ? "" : ", " + products);
    }

    private static void reasons(String title, Collection<IdeaReason> reasons, boolean links, List<String> lines) {
        if (reasons.isEmpty()) return;
        lines.add(title + ":");
        for (IdeaReason reason : reasons) {
            // What a measurement says against the idea rests on the sentence that follows as "Gemessen".
            lines.add("- " + reason.origin().label() + ": " + sentence(reason.text()) + (reason.source().equals("messung") ? ""
                    : " [" + reason.basis() + (reason.link().isEmpty() || !links ? "" : ", " + reason.link()) + "]"));
        }
    }

    private void dates(List<IdeaDate> dates, List<String> lines) {
        if (dates.isEmpty()) return;
        lines.add("Termine in dieser Zeit: " + String.join("; ", dates.stream().map(date -> day(date.day()) + " " + date.title()).toList()) + ".");
    }

    /** Of each kind the one the window shows as well: what can be bought, and the calculated one only where nothing was found. */
    private void products(TradeIdea idea, List<String> lines) {
        List<IdeaProduct> derived = Stream.of(TraderProfile.Product.values()).filter(TraderProfile.Product::derivative).flatMap(kind -> idea.product(kind).stream()).toList();
        if (derived.isEmpty()) return;
        lines.add("Statt der Aktie, mit den Preisen vom " + day(derived.get(0).day()) + ":");
        TraderProfile.Product usual = preference();
        Stream.concat(derived.stream().filter(product -> product.kind() == usual), derived.stream().filter(product -> product.kind() != usual)).forEach(product -> {
            String paper = IdeaText.paper(product), currency = product.currency();
            lines.add("- " + kind(product.kind()) + (product.kind() == usual ? ", das handelt der Nutzer meist" : "") + ": " + IdeaText.product(product)
                    + (paper.isEmpty() ? ", nur gerechnet, genau diesen gibt niemand aus" : ", " + paper) + ". Ein Stück " + IdeaText.price(product.price(), currency)
                    + ", am Ziel etwa " + roughly(product.atTarget(), currency) + " (" + IdeaText.whole(product.chancePercent()) + "), am Stopp etwa "
                    + roughly(product.atStop(), currency) + " (" + IdeaText.whole(-product.riskPercent()) + ")."
                    + ideas.price(idea, product).map(price -> " " + dear(price) + " " + IdeaText.basis(price)).orElse(""));
        });
    }

    /** "Teuer bewertet: Wird die Aktie ruhiger, sind es am Ziel statt +29 % nur noch +12 %." */
    private static String dear(ProductPrice price) {
        String calm = IdeaText.calm(price), level = IdeaText.level(price);
        return Character.toUpperCase(level.charAt(0)) + level.substring(1) + (calm.isEmpty() ? "." : ": " + calm);
    }

    /** A price that is worked out and not quoted needs no third decimal, unless there is little else. */
    private static String roughly(double value, String currency) {
        double steps = value < 0.1 ? 1000 : 100;
        return IdeaText.price(Math.round(value * steps) / steps, currency);
    }

    // ---- what became of them

    /**
     * The balance of the idea book.
     *
     * @param title   which ideas are counted
     * @param entries the ideas counted, newest first
     * @param all     whether that is the whole book; only then the weights of the sources are told
     */
    String results(String title, List<IdeaEntry> entries, boolean all) {
        if (entries.isEmpty()) return "Im Ideenbuch steht noch nichts. Jede Idee wird aufgeschrieben und bis zu ihrem Ende verfolgt, ob gekauft oder nicht.";
        IdeaResults results = IdeaResults.of(entries, ideas::sourceName, ideas::authorName);
        List<String> lines = new ArrayList<>();
        lines.add("Ideenbuch, " + title + ": " + balance(results.all()));
        if (results.all().closed() > 0) {
            List<TradeIdeas.SourceInfo> weighed = all ? ideas.sources() : List.of();
            lines.add("Nach Quelle (an einer Idee sind oft mehrere beteiligt):");
            for (IdeaResults.Line line : results.sources()) {
                lines.add("- " + line.name() + ": " + balance(line) + weighed.stream().filter(source -> source.id().equals(line.id())).map(IdeaReport::weight).findFirst().orElse(""));
            }
            lines.add("Nach Urheber:");
            for (IdeaResults.Line line : results.authors()) lines.add("- " + line.name() + ": " + balance(line));
        }
        if (!results.products().isEmpty()) {
            lines.add("Dieselben Ideen, je nachdem womit man ihnen gefolgt wäre:");
            for (IdeaResults.ProductLine line : results.products()) {
                lines.add("- " + line.product().label() + ": " + IdeaText.count(line.closed(), "Idee", "Ideen") + ", " + Math.round(line.gainRate()) + " % mit Gewinn, im Mittel "
                        + IdeaText.percent(line.mean()) + ", im schlechtesten Fall " + IdeaText.percent(line.worst()));
            }
        }
        List<IdeaEntry> ended = entries.stream().filter(entry -> !entry.open()).sorted((one, other) -> other.outcome().day().compareTo(one.outcome().day())).toList();
        if (!ended.isEmpty()) {
            lines.add("Zuletzt beendet:");
            ended.stream().limit(ENDED).forEach(entry -> lines.add("- " + line(entry)));
        }
        if (!results.all().enough()) lines.add("Unter " + IdeaResults.Line.ENOUGH + " beendeten Ideen sagt eine Quote noch nichts, das kann Zufall sein.");
        else lines.add("Zeilen mit weniger als " + IdeaResults.Line.ENOUGH + " beendeten Ideen können Zufall sein.");
        return String.join("\n", lines);
    }

    // ---- the practice depots of the advisors

    /**
     * What each advisor made of the same play money, the best first.
     *
     * @param only the one that is told in full; {@code null} for a short word on each
     */
    String depots(AdvisorDepots all, AdvisorDepot only) {
        List<String> lines = new ArrayList<>();
        lines.add("Übungsdepots der Berater" + (all.since() == null ? "" : " seit dem " + day(all.since())) + ". " + DepotText.MEANING);
        if (only == null) {
            for (AdvisorDepot depot : all.depots()) {
                lines.add(standing(all, depot));
                depot.open().forEach(trade -> lines.add("  Hält " + told(trade)));
            }
            lines.add("Mit advisor nennt ideas_depots auch, was einer zuletzt verkauft hat und warum er es gekauft hatte.");
        } else {
            lines.add(standing(all, only) + " Guthaben " + DepotText.euros(only.cash()) + ".");
            lines.add("So kauft dieser Berater: " + DepotText.habit(only.advisor()));
            if (!only.open().isEmpty()) lines.add("Hält gerade:");
            only.open().forEach(trade -> lines.add("- " + told(trade)));
            if (!only.sold().isEmpty()) lines.add("Zuletzt verkauft:");
            only.sold().stream().limit(ENDED).forEach(trade -> lines.add("- " + told(trade)));
            only.best().ifPresent(trade -> lines.add("Am meisten brachte " + trade.security().name() + ", " + DepotText.gain(trade.result()) + "."));
            only.worst().ifPresent(trade -> lines.add("Am meisten kostete " + trade.security().name() + ", " + DepotText.gain(trade.result()) + "."));
        }
        all.marketPercent().ifPresent(percent -> lines.add("Der " + all.marketName() + " brachte in derselben Zeit " + IdeaText.percent(percent) + "."));
        if (all.depots().stream().anyMatch(depot -> !depot.trades().isEmpty() && depot.sold().size() < IdeaResults.Line.ENOUGH)) {
            lines.add("Unter " + IdeaResults.Line.ENOUGH + " Verkäufen sagt ein Vorsprung noch wenig, das kann Glück sein.");
        }
        return String.join("\n", lines);
    }

    private String standing(AdvisorDepots all, AdvisorDepot depot) {
        String place = DepotText.place(all, depot);
        return ideas.authorName(depot.advisor()) + (place.isEmpty() ? "" : ", " + place) + ": " + DepotText.euros(depot.value()) + ", " + IdeaText.percent(depot.percent()) + ". "
                + DepotText.counts(depot) + ".";
    }

    private String told(DepotTrade trade) {
        return trade.security().name() + " (" + DepotText.paper(trade) + "), " + DepotText.standing(trade, today()) + ", " + DepotText.gain(trade.result()) + " ("
                + IdeaText.whole(trade.percent()) + "). Grund: " + sentence(trade.why().text());
    }

    private static String balance(IdeaResults.Line line) {
        String running = line.open() == 0 ? "" : IdeaText.count(line.open(), "läuft noch", "laufen noch");
        if (line.closed() == 0) return running + ", beendet ist noch keine.";
        List<String> ends = new ArrayList<>();
        if (line.targets() > 0) ends.add(line.targets() + " am Ziel");
        if (line.stops() > 0) ends.add(line.stops() + " am Stopp");
        if (line.expired() > 0) ends.add(line.expired() + " nach Ablauf der Zeit");
        return line.closed() + " beendet (" + String.join(", ", ends) + ")" + (running.isEmpty() ? "" : ", " + running) + ". " + Math.round(line.gainRate())
                + " % mit Gewinn, im Mittel " + IdeaText.percent(line.mean()) + " je Idee nach Kosten"
                + (Double.isNaN(line.market()) ? "" : ", der Index brachte in derselben Zeit " + IdeaText.percent(line.market())) + ".";
    }

    private static String weight(TradeIdeas.SourceInfo source) {
        double factor = source.weight().factor();
        return factor == 1 ? "" : " Zählt derzeit " + (factor == 0 ? "nicht" : "nur halb") + ": " + source.weight().why() + ".";
    }

    // ---- building blocks

    /** "Demo Halbleiter AG (ISIN XX0000000001, DEMA, Technologie)". */
    static String title(IdeaSecurity security) {
        List<String> parts = Stream.of(security.isin().isEmpty() ? "" : "ISIN " + security.isin(), security.symbol(), security.sector()).filter(part -> !part.isEmpty()).toList();
        return security.name() + (parts.isEmpty() ? "" : " (" + String.join(", ", parts) + ")");
    }

    String plan(TradeIdea idea) {
        return "Auf " + idea.direction().label() + ", " + idea.horizon().phrase() + ", spätestens bis " + day(IdeaText.ends(idea)) + ". "
                + levels(idea.levels(), idea.security().currency()) + ".";
    }

    private static String levels(PriceLevels levels, String currency) {
        return "Einstieg " + IdeaText.price(levels.entry(), currency) + ", Stopp " + IdeaText.price(levels.stop(), currency) + ", Ziel " + IdeaText.price(levels.target(), currency)
                + ", " + IdeaText.odds(levels) + ", also " + IdeaText.ratio(levels);
    }

    /** "Läuft seit 5 Handelstagen, +2,1 %, der Index +0,4 %". */
    private String standing(IdeaOutcome outcome) {
        return IdeaText.ended(outcome) + (outcome.closed() ? " am " + day(outcome.day()) + ", " + IdeaText.percent(outcome.afterCosts()) + " nach Kosten"
                : outcome.sessions() == 0 ? "" : ", " + IdeaText.percent(outcome.percent()))
                + (outcome.market() == null || outcome.sessions() == 0 ? "" : ", der Index " + IdeaText.percent(outcome.market()));
    }

    /** "Demo Call 60 auf Demo Halbleiter AG, Übungskonto, +12,0 %". */
    private static String held(PositionAdvice advice) {
        var position = advice.position();
        List<String> parts = new ArrayList<>();
        parts.add(position.label() + (position.derivative() && !position.label().contains(position.security().name()) ? " auf " + position.security().name() : ""));
        if (!position.depot().isEmpty()) parts.add(position.depot());
        else if (position.practice()) parts.add("Übungskonto");
        if (position.gainPercent() != null) parts.add(IdeaText.percent(position.gainPercent()) + " seit dem Kauf");
        return String.join(", ", parts);
    }

    private static String stop(PositionAdvice advice) {
        if (advice.stop() == null) return "";
        String mark = IdeaText.price(advice.stop(), advice.position().security().currency());
        // Mostly the sentence names it already.
        if (advice.sentence().contains(mark)) return "";
        return " Stopp nach den Regeln bei " + mark
                + advice.stopDistance().map(distance -> ", " + IdeaText.share(distance) + " vom Kurs entfernt").orElse("")
                + (advice.position().derivative() ? "; das ist der Kurs der Aktie, nicht der des Papiers." : ".");
    }

    private java.util.Optional<IdeaProduct> preferred(TradeIdea idea) {
        return preference().derivative() ? idea.product(preference()) : java.util.Optional.empty();
    }

    private TraderProfile.Product preference() {
        return ideas.preferences().product();
    }

    private static String named(IdeaProduct product) {
        String paper = IdeaText.paper(product);
        return IdeaText.product(product) + (paper.isEmpty() ? " (nur gerechnet)" : " (" + paper + ")");
    }

    /** What one piece of a kind is called. */
    private static String kind(TraderProfile.Product product) {
        return switch (product) {
            case SHARE -> "Aktie";
            case WARRANT -> "Optionsschein";
            case KNOCK_OUT -> "Knock-out";
            case CERTIFICATE -> "Zertifikat";
            case ETF -> "ETF";
        };
    }

    private static String points(ScoreLine line) {
        return line.text().replaceFirst("\\.$", "") + " " + (line.points() > 0 ? "+" : line.points() < 0 ? "−" : "") + Math.abs(line.points());
    }

    private static String sentence(String text) {
        String said = text == null ? "" : text.strip();
        return said.isEmpty() || said.endsWith(".") || said.endsWith("!") || said.endsWith("?") ? said : said + ".";
    }

    private String moment(Instant moment) {
        var when = moment.atZone(zone);
        return day(when.toLocalDate()) + ", " + TIME.format(when) + " Uhr";
    }

    private String day(LocalDate day) {
        return IdeaText.day(day, today());
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), zone);
    }
}
