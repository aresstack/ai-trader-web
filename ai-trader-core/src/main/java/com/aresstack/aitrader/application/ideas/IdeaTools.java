package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepot;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepots;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The trade ideas as tools of the desk: an advisor gives the same answer as the window, explains it, puts an idea of its
 * own forward and says how the earlier ones turned out. A model words and weighs; what is proposed and every figure comes
 * from rules and prices. No tool here fills in, places or changes an order.
 */
public final class IdeaTools {
    /** So long an advisor waits for the very first ideas; later ones are always there. */
    private static final Duration PATIENCE = Duration.ofSeconds(25);
    /** What a reason of an advisor is worth. The advisor does not choose it; two of different origin are just enough. */
    static final int REASON = 20;
    private static final int EARLIER = 3, CHOICES = 8, LONGEST_NAME = 24;
    /** The window finds the practice depot of an advisor by this and the id of the advisor; alone it means the one in the lead. */
    public static final String DEPOT = "depot:";

    /** What the tools need from the program around them. */
    public interface Desk {
        /**
         * The share somebody means with a name, symbol, WKN or ISIN; a warrant or certificate leads to the share behind it.
         * Blocking.
         *
         * @throws IllegalArgumentException with a sentence that helps to ask better when none or several fit
         */
        IdeaSecurity share(String words);

        /** What the user has in front in the window: the id of an idea, the name of a position, or the ISIN of a share; empty when there is nothing. */
        String viewed();

        /**
         * Opens the window with this idea, this position, or whatever is about this share, in front; named like {@link #viewed()}. An advisor's
         * practice depot is named by {@link IdeaTools#DEPOT} and the advisor.
         */
        void show(String wanted);

        /** What is still missing before the ideas rest on everything there is, as the end of a sentence; empty when nothing is. */
        String pending();

        /** Whether a WKN, ISIN or symbol is that of the very paper held, and not only of the share behind it. */
        boolean isPaper(PositionAdvice advice, String number);

        /** What the warrant held is worth with the share at the suggested stop, as a sentence; empty when that is unknown. Blocking. */
        String atStop(PositionAdvice advice);
    }

    /** @param key what the window finds it by */
    private record Answer(String text, String key) {
    }

    private final TradeIdeas ideas;
    private final Desk desk;
    private final IdeaReport report;
    private final IdeaDebates debates;

    private IdeaTools(TradeIdeas ideas, IdeaDebates debates, Desk desk, Clock clock, ZoneId zone) {
        this.ideas = ideas;
        this.debates = debates;
        this.desk = desk;
        this.report = new IdeaReport(ideas, clock, zone);
    }

    public static void register(DeskToolbox toolbox, TradeIdeas ideas, IdeaDebates debates, Desk desk, Clock clock, ZoneId zone) {
        IdeaTools tools = new IdeaTools(ideas, debates, desk, clock, zone);
        toolbox.topic(ToolTopic.of("ideas", "what to buy or sell right now: today's trade ideas with stop, target, warrant and objections, whether to keep "
                        + "a position, how earlier ideas turned out, and which of the three advisors leads with its practice depot",
                "Fragt der Nutzer, was er kaufen oder verkaufen könnte, lies ideas_today und nenn ihm höchstens die zwei oder drei besten: den Grund, "
                        + "Stopp, Ziel, den passenden Schein, wenn er Scheine handelt, und immer auch, was am stärksten dagegen spricht. Drängt sich nichts "
                        + "auf, sag genau das. Erfinde keinen Kurs, keine Marke und keine Quote, jede Zahl steht in den Werkzeugen. Eine Idee ist ein "
                        + "Vorschlag; entscheiden und handeln tut der Nutzer. Will er eine ausprobieren, füllst du die Ordermaske des Übungskontos aus. "
                        + "Jeder von euch dreien führt ein Übungsdepot mit Spielgeld: ideas_depots sagt, wer vorn liegt. Red deine eigenen Verluste nicht schön.",
                "handelsidee", "idee", "kaufen", "kauf", "verkaufen", "verkauf", "vorschlag", "vorschläg", "schlag mir", "einsteigen", "aussteigen",
                "position halten", "positionen halten", "aktie halten", "schein halten", "weiter halten", "noch halten", "ideenbuch", "drängt sich",
                "musterdepot", "beraterdepot", "übungsdepot", "dein depot", "deinem depot", "euer depot", "eure depots", "euren depots", "depots der berater",
                "von euch", "wer führt", "liegt vorn", "euch trauen", "kann ich trauen", "trauen kann"));
        toolbox.register(DeskTool.of("ideas_today",
                "What the user could buy or sell right now, worked out by rules from prices and measured evidence: at most five ideas to buy with entry, stop, "
                        + "target, the fitting warrant and the main objection, what to do with each position held, what to watch, and what was left out and why. "
                        + "Ask this for 'what could I buy today?', 'should I sell?' and 'should I keep my position?' before you say anything about it.",
                arguments -> {
                    tools.await();
                    return DeskToolResult.text(tools.report.today(desk.pending()));
                }));
        toolbox.register(new DeskTool("ideas_explain",
                "Everything about one trade idea, one held position or one watched share: all reasons with their source, all objections, how the same rule did "
                        + "in the past, dates ahead, the warrants with their price at target and stop, how it earned its place, and what two advisors said when the "
                        + "user had them weigh it up. For a share without an idea it "
                        + "says why there is none. Ask this for 'what speaks against this idea?' and 'should I keep it?'.",
                List.of(new DeskTool.Parameter("idea", "Name, symbol, WKN or ISIN of the share or of the warrant held. Leave out for the one the user has in front in "
                                + "the window.", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("show", "true opens the window with it, when the user wants to see it.", DeskTool.Kind.FLAG, false)),
                arguments -> {
                    tools.await();
                    return DeskToolResult.text(tools.explain(ToolArguments.of(arguments)));
                }));
        toolbox.register(new DeskTool("ideas_record",
                "Put forward an idea of your own; the window shows it with your name, and it is followed to its end so that everybody sees whether you were right. "
                        + "Only with reasons you read with your tools in this conversation, at least two of different origin, and only when the user wants ideas from "
                        + "you. It passes the same checks as every other idea and may be turned down. It buys nothing.",
                List.of(new DeskTool.Parameter("advisor", "Who you are: politik, handel or forschung; an assistant outside the program gives its own name.",
                                DeskTool.Kind.TEXT, true),
                        new DeskTool.Parameter("security", "Name, symbol, WKN or ISIN of the share.", DeskTool.Kind.TEXT, true),
                        DeskTool.Parameter.list("reasons", "What speaks for it, the strongest first.", true, List.of(
                                new DeskTool.Parameter("origin", "chart, company, news (politics too) or sector.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("text", "One plain German sentence with its figures.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("source", "Where you read it, with the day: Reuters 29.12., Geschäftszahlen Q3 2026.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("link", "Web address of it, when there is one.", DeskTool.Kind.TEXT, false))),
                        new DeskTool.Parameter("against", "What speaks against it, German sentences separated by semicolons. An honest objection costs nothing.",
                                DeskTool.Kind.TEXT, true),
                        new DeskTool.Parameter("direction", "steigend or fallend; steigend when left out.", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("horizon", "Tage, Wochen or Monate; left out, what the user usually trades.", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("stop", "Price of the share at which the idea is wrong. Leave it out to have it worked out from the chart, which is "
                                + "usually better.", DeskTool.Kind.NUMBER, false),
                        new DeskTool.Parameter("target", "Price of the share at which the gain is taken; leave it out like stop.", DeskTool.Kind.NUMBER, false),
                        new DeskTool.Parameter("void_if", "What would make the idea void before that, in a German sentence.", DeskTool.Kind.TEXT, false)),
                arguments -> DeskToolResult.text(tools.record(ToolArguments.of(arguments)))));
        toolbox.register(new DeskTool("ideas_results",
                "How the ideas turned out: how many reached target or stop, the mean result after costs next to the index, by the source that found them, by the "
                        + "advisor who put them forward and by product, share or warrant, and the ones that ended last. Ask this before you say how good the "
                        + "ideas, a source or an advisor are.",
                List.of(new DeskTool.Parameter("of", "Only the ideas of one source, e.g. Rücksetzer, or of one advisor, e.g. handel, or regeln. All when left out.",
                        DeskTool.Kind.TEXT, false)),
                arguments -> DeskToolResult.text(tools.results(ToolArguments.of(arguments).text("of")))));
        toolbox.register(new DeskTool("ideas_depots",
                "How the practice depots of the three advisors stand. Each began with the same play money and buys from the ideas what suits its own field; it is worked "
                        + "out from the idea book, no order was ever placed for it. Who is ahead, what each holds and why, what it sold last, next to the index. Ask this "
                        + "for 'who of you is ahead?', 'whom can I trust?' and 'what would you buy yourself?'.",
                List.of(new DeskTool.Parameter("advisor", "Only one of them in full, with its last sales: politik, handel or forschung. All three in short when left out.",
                                DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("show", "true opens the window with it, when the user wants to see it.", DeskTool.Kind.FLAG, false)),
                arguments -> DeskToolResult.text(tools.depots(ToolArguments.of(arguments), zone))));
    }

    /** The first ideas after the installation need a while; whoever asks then waits a little instead of hearing that there are none. */
    private void await() throws InterruptedException {
        if (ideas.board().computed()) return;
        CountDownLatch there = new CountDownLatch(1);
        Runnable stop = ideas.listen(() -> {
            if (ideas.board().computed()) there.countDown();
        });
        try {
            if (!ideas.board().computed()) there.await(PATIENCE.toMillis(), TimeUnit.MILLISECONDS);
        } finally {
            stop.run();
        }
    }

    // ---- one of them

    private String explain(ToolArguments arguments) {
        String asked = arguments.text("idea");
        String words = asked.isEmpty() ? desk.viewed() : asked;
        if (words.isEmpty()) throw new IllegalArgumentException("Welche Idee? Im Fenster ist keine gewählt. Nenn die Aktie oder den Schein; ideas_today nennt alle.");
        Answer answer = find(words);
        if (arguments.flag("show")) desk.show(answer.key());
        return (asked.isEmpty() ? "Im Fenster gewählt: " : "") + answer.text();
    }

    private Answer find(String words) {
        Optional<IdeaEntry> written = ideas.book().entry(words);
        if (written.isPresent()) return new Answer(full(written.get()), words);
        List<IdeaSecurity> known = known(words, true);
        if (known.size() == 1) return about(known.get(0), words);
        try {
            return about(desk.share(words), words);
        } catch (IllegalArgumentException unknown) {
            // Part of a name is enough when it can only mean one of those at hand.
            List<IdeaSecurity> similar = known.isEmpty() ? known(words, false) : known;
            if (similar.isEmpty()) throw unknown;
            if (similar.size() == 1) return about(similar.get(0), words);
            throw new IllegalArgumentException("Das können mehrere sein: " + String.join("; ", similar.stream().limit(CHOICES).map(IdeaReport::title).toList())
                    + ". Nenn den ganzen Namen oder die ISIN.");
        }
    }

    private String full(IdeaEntry entry) {
        String absence = ideas.absence(entry);
        return report.full(ideas.today(entry)) + (absence.isEmpty() ? "" : "\nSteht gerade nicht unter „Kaufen“: " + absence + ".") + debates.told(IdeaDebates.key(entry));
    }

    /** The securities the ideas speak of that go by these words. */
    private List<IdeaSecurity> known(String words, boolean exactly) {
        IdeaBoard board = ideas.board();
        Map<String, IdeaSecurity> found = new LinkedHashMap<>();
        board.positions().stream().map(PositionAdvice::position).filter(position -> exactly ? position.label().equalsIgnoreCase(words) : contains(position.label(), words))
                .forEach(position -> found.putIfAbsent(position.security().key(), position.security()));
        List<IdeaSecurity> all = new ArrayList<>();
        board.buy().forEach(entry -> all.add(entry.idea().security()));
        board.positions().forEach(advice -> all.add(advice.position().security()));
        board.watch().forEach(watch -> all.add(watch.security()));
        board.refused().forEach(refused -> all.add(refused.security()));
        ideas.book().entries().forEach(entry -> all.add(entry.idea().security()));
        for (IdeaSecurity one : all) if (exactly ? one.named(words) : contains(one.name(), words)) found.putIfAbsent(one.key(), one);
        return List.copyOf(found.values());
    }

    private static boolean contains(String name, String words) {
        return words.length() > 2 && name.toLowerCase(Locale.GERMAN).contains(words.toLowerCase(Locale.GERMAN));
    }

    /**
     * Everything the ideas have to say about one share, the running idea first.
     *
     * @param words what it was asked by; whoever names one warrant hears of that one, and of the others on the same share only that they exist
     */
    private Answer about(IdeaSecurity security, String words) {
        IdeaBoard board = ideas.board();
        List<IdeaEntry> written = ideas.book().entries().stream().filter(entry -> entry.idea().security().same(security)).toList();
        Optional<IdeaEntry> running = written.stream().filter(IdeaEntry::open).findFirst();
        List<String> parts = new ArrayList<>();
        running.map(this::full).ifPresent(parts::add);
        List<PositionAdvice> held = board.positions().stream().filter(advice -> advice.position().security().same(security)).toList();
        List<PositionAdvice> meant = held.stream().filter(advice -> named(advice, words)).toList();
        (meant.isEmpty() ? held : meant).stream().map(advice -> report.full(advice, desk.atStop(advice)) + debates.told(IdeaDebates.key(advice))).forEach(parts::add);
        List<String> besides = meant.isEmpty() ? List.of() : held.stream().filter(advice -> !meant.contains(advice)).map(report::besides).toList();
        if (!besides.isEmpty()) parts.add("Auch auf diese Aktie: " + String.join("; ", besides) + ".");
        if (running.isEmpty()) {
            Optional<WatchIdea> watched = board.watch().stream().filter(watch -> watch.security().same(security)).findFirst();
            // That it is not ready yet says the condition better.
            board.refused().stream().filter(one -> one.security().same(security)).filter(one -> watched.isEmpty() || IdeaReport.told(one)).findFirst()
                    .map(refused -> ideas.outdone(security).filter(idea -> refused.rule().equals(IdeaSelection.OUTDONE)).map(idea -> report.full(idea, refused))
                            .orElseGet(() -> report.full(refused))).ifPresent(parts::add);
            watched.map(report::full).ifPresent(parts::add);
        }
        if (parts.isEmpty()) {
            parts.add(ideas.noticed(security).map(report::full).orElseGet(() -> IdeaReport.title(security) + ": Dazu gibt es gerade keine Idee. " + (ideas.covers(security)
                    ? "Die Aktie wird bei jeder Rechnung angesehen, zuletzt fiel aber keiner Regel etwas auf."
                    : "Sie gehört nicht zu den Aktien, die angesehen werden. Steht sie auf einer Watchlist, kommt sie dazu.")));
        }
        List<IdeaEntry> earlier = written.stream().filter(entry -> !entry.open()).limit(EARLIER).toList();
        if (!earlier.isEmpty()) parts.add("Frühere Ideen dazu:\n" + String.join("\n", earlier.stream().map(entry -> "- " + report.line(entry)).toList()));
        return new Answer(String.join("\n\n", parts), !meant.isEmpty() ? meant.get(0).position().label() : running.map(entry -> entry.idea().id()).orElse(security.key()));
    }

    private boolean named(PositionAdvice advice, String words) {
        String label = advice.position().label();
        return label.equalsIgnoreCase(words) || contains(label, words) && !contains(advice.position().security().name(), words) || desk.isPaper(advice, words);
    }

    // ---- an idea of one's own

    private String record(ToolArguments arguments) {
        String author = author(arguments.text("advisor"));
        List<IdeaReason> reasons = new ArrayList<>();
        for (ToolArguments reason : arguments.entries("reasons")) {
            if (!reason.has("text")) continue;
            if (!reason.has("source")) throw new IllegalArgumentException("Woher stammt „" + reason.text("text") + "“? Jeder Grund nennt seine Quelle mit dem Tag.");
            reasons.add(new IdeaReason(IdeaProposal.SOURCE, origin(reason.text("origin")), reason.text("text"), reason.text("source"), REASON, reason.text("link")));
        }
        if (reasons.isEmpty()) throw new IllegalArgumentException("Was spricht dafür? Nötig sind mindestens zwei Gründe verschiedener Herkunft, etwa Chart und Unternehmen.");
        // Worth nothing in the count: an objection that cost points would only be kept quiet.
        List<IdeaReason> objections = Arrays.stream(arguments.text("against").split("[;\\n]")).map(String::strip).filter(text -> !text.isEmpty())
                .map(text -> new IdeaReason(IdeaProposal.SOURCE, reasons.get(0).origin(), text, "Einwand des Beraters", 0)).toList();
        if (objections.isEmpty()) throw new IllegalArgumentException("Was spricht dagegen? Eine Idee ohne Gegenargument wird nicht eingetragen.");
        IdeaDirection direction = direction(arguments.text("direction"));
        Horizon horizon = horizon(arguments.text("horizon"));
        TradeIdeas.Verdict verdict = ideas.propose(new IdeaProposal(author, desk.share(arguments.text("security")), direction, horizon,
                arguments.number("stop").orElse(null), arguments.number("target").orElse(null), reasons, objections, arguments.text("void_if")));
        if (!verdict.accepted()) return "Nicht eingetragen. " + verdict.refusal() + " Sag das dem Nutzer, statt es mit anderen Worten noch einmal zu versuchen.";
        IdeaEntry entry = verdict.entry();
        boolean shown = ideas.board().idea(entry.idea().id()).isPresent();
        return "Eingetragen" + (shown ? ", sie steht jetzt in „Handelsideen“ unter Kaufen." : ". Unter Kaufen stehen schon fünf bessere, im Ideenbuch wird sie trotzdem bis "
                + "zu ihrem Ende verfolgt.") + " Gekauft ist damit nichts.\n" + report.full(entry);
    }

    /** One of the staff however it is called, else the name an assistant outside gives itself. */
    private static String author(String given) {
        String said = given.toLowerCase(Locale.GERMAN);
        for (Advisor advisor : Advisor.staff()) if (said.contains(advisor.id())) return advisor.id();
        String name = given.replaceAll("[^\\p{L}\\p{N} .-]", "").strip();
        // Nobody signs in the name of the rules.
        if (name.isEmpty() || said.contains(TradeIdea.RULES)) throw new IllegalArgumentException("Wer schlägt das vor? Nenn dein Fach: "
                + String.join(", ", Advisor.staff().stream().map(Advisor::id).toList()) + ".");
        return name.length() > LONGEST_NAME ? name.substring(0, LONGEST_NAME).strip() : name;
    }

    private static ReasonOrigin origin(String given) {
        return switch (given.toLowerCase(Locale.GERMAN)) {
            case "chart", "kurs", "technik" -> ReasonOrigin.CHART;
            case "company", "unternehmen", "firma", "zahlen" -> ReasonOrigin.COMPANY;
            case "news", "nachrichten", "nachricht", "politics", "politik", "world" -> ReasonOrigin.NEWS;
            case "sector", "branche", "industry" -> ReasonOrigin.SECTOR;
            default -> throw new IllegalArgumentException("Die Herkunft „" + given + "“ gibt es nicht. Es gibt chart, company, news und sector.");
        };
    }

    private static IdeaDirection direction(String given) {
        return switch (given.toLowerCase(Locale.GERMAN)) {
            case "", "steigend", "steigende kurse", "rising", "long", "up", "kaufen" -> IdeaDirection.RISING;
            case "fallend", "fallende kurse", "falling", "short", "down" -> IdeaDirection.FALLING;
            default -> throw new IllegalArgumentException("„" + given + "“ ist keine Richtung. Es gibt steigend und fallend.");
        };
    }

    private Horizon horizon(String given) {
        return switch (given.toLowerCase(Locale.GERMAN)) {
            case "" -> ideas.preferences().horizons().contains(Horizon.WEEKS) ? Horizon.WEEKS : ideas.preferences().horizons().iterator().next();
            case "tage", "days" -> Horizon.DAYS;
            case "wochen", "weeks" -> Horizon.WEEKS;
            case "monate", "months" -> Horizon.MONTHS;
            default -> throw new IllegalArgumentException("„" + given + "“ ist keine Dauer. Es gibt Tage, Wochen und Monate.");
        };
    }

    // ---- what became of them

    private String results(String of) {
        List<IdeaEntry> entries = ideas.book().entries();
        if (of.isEmpty() || entries.isEmpty()) return report.results("alle Ideen", entries, true);
        String wanted = of.toLowerCase(Locale.GERMAN).replaceFirst("^berater(in)? ", "");
        IdeaResults results = ideas.results();
        for (IdeaResults.Line author : results.authors()) {
            if (named(author, wanted)) return report.results("nur " + (author.id().equals(TradeIdea.RULES) ? "die Regeln" : "Berater " + author.name()),
                    entries.stream().filter(entry -> entry.idea().author().equals(author.id())).toList(), false);
        }
        for (IdeaResults.Line source : results.sources()) {
            if (named(source, wanted)) return report.results("nur mit der Quelle „" + source.name() + "“",
                    entries.stream().filter(entry -> entry.idea().sources().contains(source.id())).toList(), false);
        }
        throw new IllegalArgumentException("Von „" + of + "“ steht keine Idee im Buch. Es gibt Ideen von: "
                + String.join(", ", java.util.stream.Stream.concat(results.authors().stream(), results.sources().stream()).map(IdeaResults.Line::name).toList()) + ".");
    }

    private String depots(ToolArguments arguments, ZoneId zone) {
        String asked = arguments.text("advisor").toLowerCase(Locale.GERMAN);
        AdvisorDepots all = ideas.depots(zone);
        AdvisorDepot only = asked.isEmpty() ? null : all.depots().stream().filter(depot -> asked.contains(depot.advisor())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("„" + arguments.text("advisor") + "“ führt kein Depot. Es gibt die Depots von: "
                        + String.join(", ", all.depots().stream().map(AdvisorDepot::advisor).sorted().toList()) + "."));
        if (arguments.flag("show")) desk.show(DEPOT + (only == null ? "" : only.advisor()));
        return report.depots(all, only);
    }

    private static boolean named(IdeaResults.Line line, String wanted) {
        return line.id().equalsIgnoreCase(wanted) || line.name().toLowerCase(Locale.GERMAN).equals(wanted) || wanted.startsWith(line.id() + "s") && line.id().length() > 5
                || wanted.length() > 3 && line.name().toLowerCase(Locale.GERMAN).contains(wanted);
    }
}
