package com.aresstack.aitrader.application.watchlist.tools;

import com.aresstack.aitrader.application.advisors.AdvisorTelling;
import com.aresstack.aitrader.application.briefing.SecurityNote;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.search.SearchText;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.watchlist.Personal;
import com.aresstack.aitrader.application.watchlist.PersonalBook;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.WishPrice;
import com.aresstack.aitrader.application.watchlist.WishWay;
import com.aresstack.aitrader.application.watchlist.many.ManyValues;
import com.aresstack.aitrader.application.watchlist.many.ValueLookup;
import com.aresstack.aitrader.application.watchlist.many.ValueText;
import com.aresstack.aitrader.application.watchlist.many.WrittenValue;
import com.aresstack.aitrader.application.watchlist.smart.SmartList;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The watchlists as tools of the desk: what is on them and which values deserve a look, new values and whole new lists by name, and
 * the user's notes and wish prices. Whatever an advisor changes can be taken back by the user with one click, and nothing the user
 * has written is ever replaced by an advisor's own thoughts.
 */
public final class WatchTools {
    /** What the program around knows and does. Blocking, and used on the thread of the tool. */
    public interface World extends ManyValues.Broker {
        /** Every list there is: those of the user in their order, then those that fill themselves, as far as the user wants to see them. */
        List<NamedList> lists();

        /** The id of the list the user has in front of them; empty when none is on screen. */
        Optional<String> front();

        /** The values of a list that fills itself, after it had a moment to do so. */
        List<WatchlistEntry> filled(SmartList list);

        /** Everything known about these values, in the same order; waits a little for what is on its way. */
        List<Watched> look(List<WatchlistEntry> entries);

        /** Whether prices arrive at the moment. */
        boolean online();

        /**
         * Puts values on a list, as one step the user can take back.
         *
         * @param name what the list is called when it is made for them; null when there is one with this id
         */
        void add(String list, String name, List<WatchlistEntry> entries);

        /** Takes values off a list, as one step the user can take back. */
        void remove(String list, List<WatchlistEntry> entries);

        /** Brings a list on screen. */
        void show(String list);

        PersonalBook book();

        SecurityNotes notes();

        /** Tells the user what was written down for them, with a way back. */
        void offerBack(Watched value, String done, Runnable back);
    }

    /** So many values are told at once when nobody says how many, and at most. */
    private static final int LINES = 25, MOST_LINES = 60;
    /** So many are told about with everything there is. */
    private static final int WHOLE = 8;
    /** So many are looked up in one call, and so many candidates are named for one of them. */
    private static final int ADDED = 60, CANDIDATES = 4;
    /** So many names stand in a sentence. */
    private static final int NAMES = 20;
    /** A wish this far from the price, in percent, is more often a mistake about the currency. */
    private static final double FAR = 40;

    private final World world;
    private final Executor worker;
    private Duration patience = Duration.ofSeconds(25);

    /** @param worker looks up several values at once */
    public WatchTools(World world, Executor worker) {
        this.world = world;
        this.worker = worker;
    }

    WatchTools waiting(Duration time) {
        patience = time;
        return this;
    }

    public void register(DeskToolbox toolbox) {
        toolbox.topic(ToolTopic.of("watchlist", "the user's watchlists: what is going on with the values on them and which deserve a look today, which have become cheap; put values "
                        + "on a list, make a new one, write a note or a wish price to a value",
                "Fragt der Nutzer nach seinen Werten oder seiner Watchlist, lies sie zuerst mit watchlist_read. Nenn dann nur, was heute wichtig ist, mit dem Grund, und zähl nicht "
                        + "die ganze Liste auf; ist nichts wichtig, sag das. Günstig geworden heißt: deutlich gefallen, ohne dass der Grund dafür dagegen spricht. Lies dafür mit "
                        + "order=cheap, prüf die ersten zwei oder drei mit pullback_explain und sag auch, was dagegen spricht. Möchte der Nutzer Werte beobachten oder eine Liste "
                        + "haben, etwa „die zehn größten Chiphersteller“, kommen die Namen von dir und der Rest von watchlist_add, ohne Rückfrage. Was dabei nicht eindeutig war, "
                        + "schickst du gleich noch einmal mit der ISIN des richtigen. Was er dir zu einem Wert sagt, schreibst du mit watchlist_note in seinen Worten auf, mit "
                        + "dictated=true. Eigene Gedanken lässt du ohne dictated, dann stehen sie unter deinem Namen. Einen Wunschkurs trägst du nur ein, wenn er ihn nennt.",
                "watchlist", "merkliste", "beobachtungsliste", "=beobachte", "=beobachten", "meine werte", "meinen werten", "meiner werte", "wunschkurs", "notier", "notiz",
                "neue liste", "eine liste", "liste mit", "die liste", "der liste", "meine liste", "meiner liste", "günstig geworden", "günstiger geworden", "billig geworden",
                "billiger geworden"));
        toolbox.register(new DeskTool("watchlist_read",
                "What is on the user's watchlists and what is going on there: price and change, why a value deserves a look today, the last four weeks, high and low of the year, "
                        + "next report, the user's notes and wish prices. Use it for 'what is going on with my values?', 'which of them has become cheap?' and before you say "
                        + "what the user watches. Works without an open window.",
                List.of(text("list", "Name of a list, also of one that fills itself; alle for all of the user's own lists together. The one the user has in front when left out.", false),
                        text("values", "Only these, with everything there is about each: names, WKN or ISIN, separated by commas, at most " + WHOLE + ".", false),
                        text("order", "What comes first: " + ReadingOrder.ids() + ". urgent is what needs attention today; cheap is what has fallen most in four weeks, measured by its "
                                + "usual moves. urgent when left out.", false),
                        number("most", "How many values, " + LINES + " when left out, at most " + MOST_LINES + ".")),
                arguments -> DeskToolResult.text(read(ToolArguments.of(arguments)))));
        toolbox.register(new DeskTool("watchlist_add",
                "Put values on a watchlist, one or many, and make a new list for them where the name is new. When the user asks for a list of something, e.g. the ten largest chip "
                        + "makers, name the companies yourself. The answer says what stands there now, what stood there before and what was in doubt or not found; only say what it "
                        + "says. The user can take it back with one click.",
                List.of(text("values", "Names, WKN, ISIN or US symbols, separated by commas or line breaks, at most " + ADDED + ". The name is enough; give a number only when you have "
                                + "read it here, never from memory. A line that ends with a colon names the group of the lines below it. Left out only for a new, empty list.", false),
                        text("list", "Name of the list. A name there is none with makes a new list. The list the user's star means when left out.", false),
                        text("group", "A group on the list they go into, made when it is new.", false),
                        flag("new_list", "true makes a new list even though another one is called something similar.")),
                arguments -> DeskToolResult.text(add(ToolArguments.of(arguments)))));
        toolbox.register(new DeskTool("watchlist_remove",
                "Take values off one of the user's watchlists, only when the user asked for it. They can take it back with one click. To move values, add them to the other list first.",
                List.of(text("values", "Names, WKN or ISIN, separated by commas.", true),
                        text("list", "Name of the list. Needed when a value stands on several.", false)),
                arguments -> DeskToolResult.text(remove(ToolArguments.of(arguments)))));
        toolbox.register(new DeskTool("watchlist_note",
                "Write something down to a value: a note, the price the user waits for, or an alarm on that price. A note is added to those there are; none is replaced. The user "
                        + "sees it in the list and in the overview of the share.",
                List.of(text("value", "Name, WKN or ISIN.", true),
                        text("note", "The note, German, one or two sentences.", false),
                        flag("dictated", "true when the user said what to write down: then it is their own note. Leave it out for your own thoughts; they are kept under your name."),
                        number("wish", "The price the user waits for, in the currency the value is watched in; 0 takes it away. Only when the user named it."),
                        flag("alarm", "true tells the user when the wish price is reached, false takes that alarm away. Left out it stays as it is.")),
                arguments -> DeskToolResult.text(note(ToolArguments.of(arguments)))));
    }

    private static DeskTool.Parameter text(String name, String description, boolean required) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.TEXT, required);
    }

    private static DeskTool.Parameter number(String name, String description) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.NUMBER, false);
    }

    private static DeskTool.Parameter flag(String name, String description) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.FLAG, false);
    }

    private NamedLists lists() {
        return new NamedLists(world.lists(), world.front().orElse(null));
    }

    // ── Reading ────────────────────────────────────────────────

    private String read(ToolArguments arguments) {
        NamedLists lists = lists();
        if (arguments.has("values")) return about(lists, values(arguments.text("values"), WHOLE));
        String asked = arguments.text("list");
        NamedList list = NamedLists.every(asked) ? null : asked.isEmpty() || NamedLists.general(asked) && lists.called(asked).isEmpty() ? meant(lists).orElse(null) : lists.one(asked);
        ReadingOrder order = arguments.has("order") ? ReadingOrder.parse(arguments.text("order")) : null;
        int most = arguments.whole("most", LINES, MOST_LINES);
        return list == null ? everything(lists, order == null ? ReadingOrder.URGENT : order, most) : one(lists, list, order, most);
    }

    /** The list a question is about that names none: the one in front, else the standard one, else the only one. */
    private static Optional<NamedList> meant(NamedLists lists) {
        return lists.front().or(lists::standard).or(() -> lists.own().size() == 1 ? Optional.of(lists.own().getFirst()) : Optional.empty());
    }

    private String one(NamedLists lists, NamedList list, ReadingOrder asked, int most) {
        SmartList automatic = list.automatic();
        List<WatchlistEntry> entries = automatic == null ? list.list().entries() : world.filled(automatic);
        List<String> parts = new ArrayList<>();
        if (entries.isEmpty()) {
            parts.add(list.quoted() + " ist leer." + (automatic == null ? "" : " " + automatic.nothing()));
        } else {
            List<Watched> values = world.look(entries);
            if (automatic != null) values = shown(automatic, values);
            // A list with an order of its own is told in it.
            ReadingOrder order = asked != null ? asked : automatic != null && automatic.order() == SmartList.Order.GIVEN ? ReadingOrder.LIST : ReadingOrder.URGENT;
            parts.add(new NamedList(new Watchlist(list.id(), list.name(), values.stream().map(Watched::entry).toList()), automatic, list.standard()).brief(lists.front(list))
                    + (automatic == null ? "" : ", füllt sich selbst: " + automatic.about()));
            parts.add(told(values, order, most, value -> ""));
        }
        String others = lists.others(List.of(list));
        if (!others.isEmpty()) parts.add(others);
        return String.join("\n", parts);
    }

    /** What stands on screen of a list that fills itself: the first ones of its order, each with why it is there before everything else. */
    private static List<Watched> shown(SmartList list, List<Watched> values) {
        List<Watched> led = values.stream().map(value -> value.led(list.reasons(value.entry()))).toList();
        List<Watched> sorted = list.order() == SmartList.Order.MOVE ? ReadingOrder.MOVING.sorted(led) : led;
        return sorted.subList(0, Math.min(list.limit(), sorted.size()));
    }

    /** All lists of the user as one; a value that stands on several comes once and says on which. */
    private String everything(NamedLists lists, ReadingOrder order, int most) {
        List<NamedList> own = lists.own();
        Map<String, WatchlistEntry> entries = new LinkedHashMap<>();
        for (NamedList list : own) for (WatchlistEntry entry : list.list().entries()) entries.putIfAbsent(Watched.key(entry), entry);
        if (entries.isEmpty()) return "Auf den Watchlists des Nutzers steht noch nichts. " + lists.there();
        String head = own.size() == 1 ? own.getFirst().brief(lists.front(own.getFirst()))
                : "Alle " + own.size() + " eigenen Listen zusammen, " + (entries.size() == 1 ? "1 Wert" : entries.size() + " Werte") + ": " + own.stream().map(NamedList::quoted).collect(Collectors.joining(", "));
        String others = lists.others(own);
        return head + "\n" + told(world.look(List.copyOf(entries.values())), order, most, value -> own.size() == 1 ? "" : where(own.stream().filter(list -> list.holds(value.entry())).toList()))
                + (others.isEmpty() ? "" : "\n" + others);
    }

    private interface Where {
        String of(Watched value);
    }

    private String told(List<Watched> values, ReadingOrder order, int most, Where where) {
        List<Watched> sorted = order.sorted(values);
        List<Watched> told = sorted.subList(0, Math.min(most, sorted.size()));
        List<String> lines = new ArrayList<>();
        if (!world.online()) lines.add("Der Nutzer ist nicht angemeldet, das sind die letzten bekannten Kurse.");
        lines.add(WatchReport.summary(values));
        List<Watched> urgent = order != ReadingOrder.URGENT ? List.of() : told.stream().filter(value -> value.hint().map(WatchHint::attention).orElse(false)).toList();
        if (order == ReadingOrder.URGENT) lines.add(urgent.isEmpty() ? "Heute braucht keiner davon Aufmerksamkeit." : "Heute wichtig:");
        for (Watched value : urgent) lines.add(WatchReport.line(value, order, where.of(value)));
        if (!urgent.isEmpty() && urgent.size() < told.size()) lines.add("Sonst:");
        for (Watched value : told) if (!urgent.contains(value)) lines.add(WatchReport.line(value, order, where.of(value)));
        int left = sorted.size() - told.size();
        if (left > 0) lines.add((left == 1 ? "Ein weiterer Wert fehlt hier" : left + " weitere Werte fehlen hier") + "; mit most siehst du mehr, mit values einzelne.");
        return String.join("\n", lines);
    }

    /** Everything about single values, on whatever list they stand. */
    private String about(NamedLists lists, List<WrittenValue> asked) {
        List<String> problems = new ArrayList<>();
        List<WatchlistEntry> entries = new ArrayList<>();
        for (WrittenValue value : asked) {
            Meant meant = meant(lists, value);
            if (meant.entry() == null) problems.add(meant.problem());
            else if (entries.stream().noneMatch(entry -> Watched.key(entry).equals(Watched.key(meant.entry())))) entries.add(meant.entry());
        }
        List<String> parts = new ArrayList<>();
        if (!entries.isEmpty()) {
            if (!world.online()) parts.add("Der Nutzer ist nicht angemeldet, das sind die letzten bekannten Kurse.");
            for (Watched value : world.look(entries)) parts.add(WatchReport.all(value, where(lists.holding(value.entry())), world.notes().of(value.key())));
        }
        parts.addAll(problems);
        return String.join("\n\n", parts);
    }

    private static String where(List<NamedList> lists) {
        return and(lists.stream().map(NamedList::quoted).toList());
    }

    // ── Which value is meant ───────────────────────────────────

    /** @param entry null when it is not clear or not found; then the problem says why, in words for the advisor */
    private record Meant(WatchlistEntry entry, String problem) {
    }

    /** A value as it stands on a list of the user; one that stands on none as the broker knows it. */
    private Meant meant(NamedLists lists, WrittenValue value) {
        List<WatchlistEntry> all = lists.own().stream().flatMap(list -> list.list().entries().stream()).toList();
        List<WatchlistEntry> known = distinct(on(all, value));
        if (known.size() == 1) return new Meant(known.getFirst(), "");
        if (known.size() > 1) return new Meant(null, "„" + value.text() + "“ passt auf mehrere Werte: " + and(known.stream().map(WatchReport::name).toList()) + ". Nenn die WKN.");
        ValueLookup.Answer answer;
        try {
            answer = world.find(value);
        } catch (RuntimeException unavailable) {
            return new Meant(null, "„" + value.text() + "“ steht auf keiner Liste, und die Suche geht gerade nicht: " + reason(unavailable));
        }
        if (answer.hits().isEmpty()) return new Meant(null, "„" + value.text() + "“ steht auf keiner Liste und ist auch beim Broker nicht zu finden.");
        if (!answer.sure()) return new Meant(null, "„" + value.text() + "“ ist nicht eindeutig: " + candidates(answer.hits()) + ". Nenn die ISIN.");
        Instrument found = answer.hits().getFirst();
        Optional<WatchlistEntry> there = all.stream().filter(entry -> entry.listing().instrumentId().equals(found.id()) || !found.isin().isBlank() && found.isin().equalsIgnoreCase(entry.isin())).findFirst();
        return there.or(() -> world.entry(found)).map(entry -> new Meant(entry, "")).orElseGet(() -> new Meant(null, "Für „" + value.text() + "“ gibt es beim Broker keinen Handelsplatz."));
    }

    /** The entries somebody means by a number or a name; by a part of the name only where none is called just so. */
    private static List<WatchlistEntry> on(List<WatchlistEntry> entries, WrittenValue value) {
        if (!value.isin().isEmpty()) return entries.stream().filter(entry -> value.isin().equalsIgnoreCase(entry.isin())).toList();
        List<WatchlistEntry> numbered = value.wkn().isEmpty() ? List.of() : entries.stream().filter(entry -> value.wkn().equalsIgnoreCase(entry.wkn())).toList();
        if (!numbered.isEmpty()) return numbered;
        String name = value.name().isEmpty() ? value.text() : value.name();
        List<WatchlistEntry> called = entries.stream().filter(entry -> SearchText.sameName(name, entry.instrumentName())).toList();
        if (!called.isEmpty() || !value.wkn().isEmpty()) return called;
        String part = words(name);
        Predicate<WatchlistEntry> partly = entry -> !part.isBlank() && words(entry.instrumentName()).contains(part);
        return entries.stream().filter(partly).toList();
    }

    private static String words(String name) {
        return " " + name.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\p{N}]+", " ").strip() + " ";
    }

    private static List<WatchlistEntry> distinct(List<WatchlistEntry> entries) {
        Map<String, WatchlistEntry> once = new LinkedHashMap<>();
        for (WatchlistEntry entry : entries) once.putIfAbsent(Watched.key(entry), entry);
        return List.copyOf(once.values());
    }

    private static String candidates(List<Instrument> hits) {
        return hits.stream().limit(CANDIDATES).map(hit -> hit.name() + " (" + (hit.isin().isBlank() ? hit.wkn() : hit.isin()) + ")").collect(Collectors.joining(", "));
    }

    /** What an advisor has named; some write a list the way programs do. */
    private static List<WrittenValue> values(String text, int most) {
        List<WrittenValue> values = ValueText.each(text.replaceAll("^\\s*\\[|]\\s*$", "").replace("\"", "")).values();
        if (values.isEmpty()) throw new IllegalArgumentException("In „" + text + "“ steht kein Wertpapier. Nenn Namen, WKN oder ISIN, durch Kommas getrennt.");
        if (values.size() > most) throw new IllegalArgumentException("Mehr als " + most + " auf einmal gehen nicht, das sind " + values.size() + ". Ruf das Werkzeug mehrmals auf.");
        return values;
    }

    // ── Onto a list ────────────────────────────────────────────

    private String add(ToolArguments arguments) {
        NamedLists lists = lists();
        String asked = arguments.text("list");
        NamedList target = target(lists, asked, arguments.flag("new_list"));
        String name = asked.replaceAll("[„“”\"]", "").strip();
        if (!arguments.has("values")) {
            if (target != null) throw new IllegalArgumentException("Sag mit values, was auf " + target.quoted() + " soll.");
            make(name, List.of());
            return "Die leere Liste „" + name + "“ ist angelegt, der Nutzer hat sie vor sich.";
        }
        List<WrittenValue> values = values(arguments.text("values"), ADDED);
        BlockingQueue<Runnable> turns = new LinkedBlockingQueue<>();
        try (ManyValues many = new ManyValues(world, worker, turns::add, () -> { })) {
            many.onto(target == null ? null : target.list());
            many.read(new ValueText.Content(values, 0));
            await(many, turns);
            // Whoever adds a value for somebody else has to be sure which one it is.
            for (ManyValues.Value value : many.values()) if (doubtful(value)) many.want(value, false);
            List<WatchlistEntry> joining = many.joining(arguments.has("group") ? arguments.text("group") : null);
            if (!joining.isEmpty()) {
                if (target == null) make(name, joining);
                else world.add(target.id(), null, joining);
            }
            return result(many, target == null ? "„" + name + "“" : target.quoted(), target == null, joining);
        }
    }

    /** Models remember names better than numbers: a number that belongs to somebody else than the name beside it may be made up. */
    private static boolean doubtful(ManyValues.Value value) {
        WrittenValue written = value.written();
        boolean both = !written.name().isEmpty() && !(written.isin().isEmpty() && written.wkn().isEmpty());
        return value.state() == ManyValues.State.DOUBTFUL || both && value.state() == ManyValues.State.FOUND
                && value.chosen().stream().noneMatch(found -> SearchText.related(written.name(), found.name()))
                && value.entry().stream().noneMatch(entry -> SearchText.related(written.name(), entry.instrumentName()));
    }

    private void make(String name, List<WatchlistEntry> entries) {
        String id = UUID.randomUUID().toString();
        world.add(id, name, entries);
        world.show(id);
    }

    /** @return null for a list that is still to be made */
    private static NamedList target(NamedLists lists, String asked, boolean fresh) {
        NamedList known = asked.isEmpty() ? null : lists.called(asked).orElse(null);
        if (known == null && (asked.isEmpty() || NamedLists.general(asked))) {
            if (fresh) throw new IllegalArgumentException("Eine neue Liste braucht einen Namen. Gib ihr mit list einen kurzen.");
            return starred(lists);
        }
        if (known != null) {
            if (fresh) throw new IllegalArgumentException("Eine Liste " + known.quoted() + " gibt es schon. Nimm sie, oder nenn einen anderen Namen.");
            if (!known.own()) throw new IllegalArgumentException(known.quoted() + (known.automatic() == null ? " folgt ihrem Index" : " füllt sich selbst") + ", darauf kann niemand Werte setzen. " + lists.there());
            return known;
        }
        List<NamedList> like = fresh ? List.of() : lists.like(asked).stream().filter(NamedList::own).toList();
        if (!like.isEmpty()) throw new IllegalArgumentException("Eine Liste „" + asked + "“ gibt es nicht, aber " + where(like) + ". Nenn die Liste genau so, oder setz new_list=true für eine neue.");
        return null;
    }

    /** The list a star means: the standard one, else the one on screen, else the only one there is. */
    private static NamedList starred(NamedLists lists) {
        return lists.standard().or(() -> lists.front().filter(NamedList::own)).or(() -> lists.own().size() == 1 ? Optional.of(lists.own().getFirst()) : Optional.empty())
                .orElseThrow(() -> new IllegalArgumentException(lists.own().isEmpty() ? "Der Nutzer hat noch keine Watchlist. Gib mit list einen Namen an, dann entsteht sie."
                        : "Auf welche Liste? " + lists.there() + " Frag den Nutzer, wenn es nicht klar ist."));
    }

    /** The answers of the broker are taken on this thread, one by one, until all are there or it takes too long. */
    private void await(ManyValues many, BlockingQueue<Runnable> turns) {
        long end = System.nanoTime() + patience.toNanos();
        try {
            while (many.count().searching() > 0) {
                Runnable turn = turns.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS);
                if (turn == null) return;
                turn.run();
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    private static String result(ManyValues many, String list, boolean fresh, List<WatchlistEntry> joined) {
        List<String> lines = new ArrayList<>();
        if (joined.isEmpty()) lines.add(fresh ? "Die Liste " + list + " ist nicht angelegt, weil kein Wert dafür da ist." : "Auf " + list + " ist nichts dazugekommen.");
        else lines.add((fresh ? "Die Liste " + list + " ist angelegt, der Nutzer hat sie vor sich. Darauf " + (joined.size() == 1 ? "steht" : "stehen " + joined.size() + " Werte") + ": "
                : "Neu auf " + list + ": ") + names(joined.stream().map(WatchReport::name).toList()) + ". Der Nutzer kann das mit „Rückgängig“ zurücknehmen.");
        List<ManyValues.Value> there = of(many, value -> value.standing() == ManyValues.Standing.ON_THE_LIST);
        if (!there.isEmpty()) lines.add((there.size() == 1 ? "Stand schon darauf: " : "Standen schon darauf: ") + names(there.stream().map(value -> WatchReport.name(value.entry().orElseThrow())).toList()) + ".");
        List<ManyValues.Value> doubtful = of(many, value -> doubtful(value) && value.standing() == ManyValues.Standing.NEW);
        if (!doubtful.isEmpty()) {
            lines.add("Nicht eindeutig und deshalb nicht aufgenommen:");
            for (ManyValues.Value value : doubtful) lines.add("- „" + value.written().text() + "“: " + candidates(value.hits()));
            lines.add("Ruf watchlist_add für die richtigen noch einmal mit der ISIN auf. Weißt du nicht, welcher gemeint ist, frag den Nutzer.");
        }
        missing(many, ManyValues.State.UNKNOWN, "Nicht gefunden: ", lines);
        missing(many, ManyValues.State.UNTRADED, "Ohne Handelsplatz beim Broker: ", lines);
        missing(many, ManyValues.State.SEARCHING, "Nicht rechtzeitig nachgesehen, versuch es damit gleich noch einmal: ", lines);
        List<ManyValues.Value> failed = of(many, value -> value.state() == ManyValues.State.FAILED);
        if (!failed.isEmpty()) lines.add("Nicht nachgesehen: " + names(texts(failed)) + ". " + reason(failed.getFirst().trouble().orElse(null)));
        return String.join("\n", lines);
    }

    private static void missing(ManyValues many, ManyValues.State state, String what, List<String> lines) {
        List<ManyValues.Value> values = of(many, value -> value.state() == state);
        if (!values.isEmpty()) lines.add(what + names(texts(values)) + ".");
    }

    private static List<ManyValues.Value> of(ManyValues many, Predicate<ManyValues.Value> which) {
        return many.values().stream().filter(which).toList();
    }

    private static List<String> texts(List<ManyValues.Value> values) {
        return values.stream().map(value -> "„" + value.written().text() + "“").toList();
    }

    // ── Off a list ─────────────────────────────────────────────

    private String remove(ToolArguments arguments) {
        NamedLists lists = lists();
        String asked = arguments.text("list");
        NamedList named = asked.isEmpty() || NamedLists.general(asked) && lists.called(asked).isEmpty() ? null : lists.one(asked);
        if (named != null && !named.own()) {
            throw new IllegalArgumentException(named.quoted() + (named.automatic() == null ? " folgt ihrem Index" : " füllt sich selbst") + ", davon kann niemand Werte nehmen.");
        }
        Map<NamedList, List<WatchlistEntry>> leaving = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        for (WrittenValue value : values(arguments.text("values"), ADDED)) {
            List<NamedList> searched = named != null ? List.of(named) : lists.own();
            List<WatchlistEntry> found = distinct(on(searched.stream().flatMap(list -> list.list().entries().stream()).toList(), value));
            if (found.size() > 1) {
                problems.add("„" + value.text() + "“ passt auf mehrere Werte: " + and(found.stream().map(WatchReport::name).toList()) + ". Nenn die WKN.");
                continue;
            }
            if (found.isEmpty()) {
                List<WatchlistEntry> elsewhere = named == null ? List.of() : distinct(on(lists.own().stream().flatMap(list -> list.list().entries().stream()).toList(), value));
                problems.add("„" + value.text() + "“ steht " + (named == null ? "auf keiner Liste des Nutzers." : "nicht auf " + named.quoted()
                        + (elsewhere.isEmpty() ? "." : ", aber auf " + where(lists.own().stream().filter(list -> list.holds(elsewhere.getFirst())).toList()) + ".")));
                continue;
            }
            WatchlistEntry entry = found.getFirst();
            List<NamedList> on = named != null ? List.of(named) : lists.own().stream().filter(list -> list.holds(entry)).toList();
            NamedList from = on.size() == 1 ? on.getFirst() : on.stream().filter(lists::front).findFirst().orElse(null);
            if (from == null) problems.add(WatchReport.name(entry) + " steht auf " + where(on) + ". Von welcher Liste? Nenn sie mit list.");
            else leaving.computeIfAbsent(from, list -> new ArrayList<>()).addAll(from.list().entriesOf(entry.listing().instrumentId(), entry.isin()));
        }
        List<String> lines = new ArrayList<>();
        leaving.forEach((list, entries) -> {
            world.remove(list.id(), entries);
            lines.add("Von " + list.quoted() + " genommen: " + names(entries.stream().map(WatchReport::name).toList()) + ". Der Nutzer kann das mit „Rückgängig“ zurücknehmen.");
        });
        lines.addAll(problems);
        return String.join("\n", lines);
    }

    // ── Writing something down ─────────────────────────────────

    private String note(ToolArguments arguments) {
        boolean noted = arguments.has("note"), wished = arguments.has("wish"), alarmed = arguments.has("alarm");
        if (!noted && !wished && !alarmed) throw new IllegalArgumentException("Sag dazu, was aufgeschrieben werden soll: note, wish oder alarm.");
        NamedLists lists = lists();
        Meant meant = meant(lists, WrittenValue.of(arguments.text("value")));
        if (meant.entry() == null) throw new IllegalArgumentException(meant.problem());
        WatchlistEntry entry = meant.entry();
        Watched value = world.look(List.of(entry)).getFirst();
        List<String> said = new ArrayList<>();
        List<Written> written = new ArrayList<>();
        // The price first: it is the part that can be refused.
        if (wished || alarmed) said.add(wish(value, arguments, written));
        if (noted) said.add(note(value, arguments.text("note"), arguments.flag("dictated"), written));
        if (!written.isEmpty()) {
            world.offerBack(value, written.size() == 1 ? written.getFirst().done() : "Notiz und Wunschkurs eingetragen", () -> written.forEach(each -> each.back().run()));
        }
        if (lists.own().stream().noneMatch(list -> list.holds(entry))) said.add("Der Wert steht auf keiner Liste des Nutzers. Was notiert ist, steht im Aktienüberblick; beobachten lässt er sich mit watchlist_add.");
        return String.join("\n", said);
    }

    /** Something the user can take back, and what it is called on the card that offers it. */
    private record Written(String done, Runnable back) {
    }

    private String note(Watched value, String text, boolean dictated, List<Written> written) {
        String author = dictated ? SecurityNote.USER : AdvisorTelling.speaker();
        SecurityNotes notes = world.notes();
        SecurityNote note = notes.add(value.key(), value.entry().instrumentName(), author, text).orElseThrow(() -> new IllegalArgumentException("Eine leere Notiz lässt sich nicht aufschreiben."));
        written.add(new Written(dictated ? "Notiz eingetragen" : "Notiz von " + author, () -> notes.delete(note.id())));
        return "Aufgeschrieben bei " + WatchReport.name(value.entry()) + (dictated ? " als Notiz des Nutzers" : " als Notiz von " + author) + ": „" + note.text() + "“";
    }

    private String wish(Watched value, ToolArguments arguments, List<Written> written) {
        PersonalBook book = world.book();
        Personal before = book.of(value.entry());
        String who = WatchReport.name(value.entry());
        BigDecimal price = arguments.number("wish").orElse(null);
        if (price != null && price.signum() < 0) throw new IllegalArgumentException("Der Wunschkurs muss größer als null sein; 0 nimmt ihn weg.");
        if (price == null && before.wish() == null) {
            throw new IllegalArgumentException("Bei " + who + " steht kein Wunschkurs, auf den ein Alarm passt. Nenn ihn mit wish, oder nimm alarm_create für einen anderen Alarm.");
        }
        boolean alarm = arguments.has("alarm") ? arguments.flag("alarm") : before.alarm();
        if (alarm && !book.alarming()) throw new IllegalArgumentException("Alarme gibt es in diesem Programm gerade nicht.");
        WishPrice wish = price == null ? before.wish() : price.signum() == 0 ? null : book.wish(value, price);
        if (wish == null && before.wish() == null) return "Bei " + who + " stand kein Wunschkurs.";
        Runnable back = book.writeWish(value, wish, alarm);
        if (wish == null) {
            written.add(new Written("Wunschkurs gelöscht", back));
            return "Der Wunschkurs von " + before.wish().text() + " bei " + who + " ist gelöscht.";
        }
        // An alarm that was set tells the user itself, with a way back.
        if (!alarm || before.alarm()) written.add(new Written("Wunschkurs " + wish.text(), back));
        WishWay way = value.noted(book.of(value.entry())).wish().orElseThrow();
        boolean changed = !wish.equals(before.wish());
        List<String> said = new ArrayList<>();
        said.add((changed ? "Eingetragen bei " : "Bei ") + who + (changed ? ": " : " steht: ") + WatchReport.wish(way) + (changed && before.wish() != null ? ", vorher " + before.wish().text() : "") + ".");
        if (alarmed(before, way)) said.add(way.alarm() ? "Der Nutzer bekommt Bescheid, wenn der Kurs dort ist." : "Der Alarm darauf ist weg.");
        if (way.percent() != null && Math.abs(way.percent()) > FAR) {
            said.add("Das ist weit weg vom Kurs, " + value.last().map(last -> new WishPrice(value.key(), "", last, value.entry().listing().currency(), null, value.now().toInstant()).text()).orElse("")
                    + ". Frag nach, ob die Währung stimmt.");
        }
        return String.join(" ", said);
    }

    private static boolean alarmed(Personal before, WishWay way) {
        return before.alarm() != way.alarm();
    }

    // ── Words ──────────────────────────────────────────────────

    /** The names, and of very many only the first ones. */
    private static String names(List<String> names) {
        return names.size() <= NAMES ? String.join(", ", names) : String.join(", ", names.subList(0, NAMES)) + " und " + (names.size() - NAMES) + " weitere";
    }

    private static String and(Collection<String> parts) {
        List<String> all = new ArrayList<>(parts);
        if (all.isEmpty()) return "";
        String last = all.removeLast();
        return all.isEmpty() ? last : String.join(", ", all) + " und " + last;
    }

    private static String reason(Throwable failure) {
        String message = failure == null ? null : failure.getMessage();
        if (message == null || message.isBlank()) return "Der Abruf ist fehlgeschlagen.";
        return message.contains("TBMX-Verbindung") ? "Es gibt keine Verbindung zum Broker." : message.strip();
    }
}
