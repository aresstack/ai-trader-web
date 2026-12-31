package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorTelling;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertLists;
import com.aresstack.aitrader.application.alerts.AlertPreview;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.alerts.sources.OwnLists;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ListCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The alarms as tools of the desk. What the user asks for is set at once, and its card takes it back; what an advisor
 * thinks of by itself is a proposal and counts once the user has agreed. Nobody changes or deletes an alarm the user
 * did not speak of.
 */
final class AlertTools {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy"), CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final Pattern NEVER = Pattern.compile("nie|never|none|kein|ohne ende|unbegrenzt|immer|forever");
    /** So many alarms are listed at once. */
    private static final int LISTED = 40;
    /** So many entries of a list of choices are named when nobody asked for exactly this kind. */
    private static final int NAMED = 6;
    /** A price this far away is more often a mistake about the currency than a wish; share of the price now. */
    private static final double FAR = 0.4;
    /** So long an answer waits for the price and the candles, and for the desk to look at the new alarm for the first time. */
    private static final Duration LOOK = Duration.ofSeconds(6), FIRST = Duration.ofSeconds(2);

    /** What an alarm is about; both null for one about no single security. */
    private record About(Instrument instrument, Listing listing) {
        static final About NOTHING = new About(null, null);
    }

    /** What the program around knows. */
    interface World {
        /** The security somebody means by name, WKN, ISIN or symbol. Blocking. */
        NamedSecurities.Found find(String words);

        /** The security the user has in front; empty when there is none. */
        Optional<Selection> front();

        /** What moves this security: the underlying of a product, else the very one. */
        Instrument subject(Instrument instrument);

        /** The last day of a product that ends; empty for what goes on. */
        Optional<LocalDate> lastDay(Instrument instrument);
    }

    private final AlertDesk desk;
    private final AlertUndo undo;
    private final World world;
    private final MarketOverview market;
    private final ListingPreference venues;
    private final Executor worker;
    private final Clock clock;

    /** @param clock the program's time in the user's zone */
    AlertTools(AlertDesk desk, AlertUndo undo, World world, MarketOverview market, ListingPreference venues, Executor worker, Clock clock) {
        this.desk = desk;
        this.undo = undo;
        this.world = world;
        this.market = market;
        this.venues = venues;
        this.worker = worker;
        this.clock = clock;
    }

    void register(DeskToolbox toolbox) {
        toolbox.topic(ToolTopic.of("alarm", "alarms and reminders: tell the user when a price, an indicator, a pattern, a piece of news, a date or a time is reached, for one "
                        + "security or for each on a list such as the depot; list, set, change and delete them",
                "Will der Nutzer Bescheid bekommen („Sag Bescheid, wenn SAP unter 200 fällt“, „Erinner mich um halb vier“), setzt du den Alarm gleich mit "
                        + "alarm_create und asked=true. Frag nicht nach, was sich annehmen lässt; sag ihm danach in einem Satz, worauf der Alarm wartet und wie "
                        + "weit es bis dahin ist. Hältst du selbst einen Alarm für sinnvoll, etwa am Stopp oder vor Quartalszahlen, lass asked weg: Er bekommt "
                        + "eine Karte und entscheidet. Sag dann nicht, der Alarm sei gesetzt. Seine Alarme änderst und löschst du nur, wenn er es verlangt.",
                "alarm", "bescheid", "melde dich", "meld dich", "erinner", "benachrichtig", "warn mich", "warne mich", "pass auf", "im auge", "weck mich", "sobald"));
        toolbox.register(new DeskTool("alarm_list",
                "The user's alarms and reminders with their ids: what has gone off and when, what is proposed, what is being watched and how far it still is, what waits "
                        + "and why, what is off. Ask this before you change or delete one, and for 'which alarms do I have?' or 'what happened while I was away?'.",
                List.of(text("instrument", "Only those about this security: name, WKN or ISIN. A warrant and its share count as one. All when left out.", false)),
                arguments -> DeskToolResult.text(list(ToolArguments.of(arguments)))));
        toolbox.register(new DeskTool("alarm_kinds",
                "Everything an alarm can wait for, with the settings of each kind, and what is not possible for a security and why.",
                List.of(text("instrument", "Name, WKN or ISIN, when it is about one security: the lines drawn into its chart are named too.", false),
                        text("waits_for", "Only this kind, then with every choice there is, e.g. signal or pattern.", false)),
                arguments -> DeskToolResult.text(kinds(ToolArguments.of(arguments)))));
        toolbox.register(new DeskTool("alarm_create",
                "Set an alarm or a reminder. With asked it counts at once; without, the user gets it as your proposal and decides. Kinds: " + kindsInShort()
                        + ". The answer says what it waits for and how far that is.",
                List.of(text("instrument", "Name, WKN or ISIN of the security; the one the user has in front when left out. Not needed for a reminder or for news about anything.", false),
                        text("list", "Instead of instrument, for 'when one of my shares falls by 5 %': one alarm for each security on a list, also those that join it later. "
                                + "Mein Depot, Meine Basiswerte (what moves the products held) or the name of a watchlist; alarm_kinds names them all.", false),
                        text("waits_for", "The kind, see above; when left out price, and for a list change.", false),
                        number("price", "For price: the price it has to reach, in the currency of the venue."),
                        text("side", "For price: below, above or reached; when left out, what follows from the price now.", false),
                        text("settings", "The other settings as name=value; name=value, numbers with a decimal point. price: when=close counts only the closing price. "
                                + "change: percent, direction=down|up|any, since=today|set. trailing: percent below the high since it was set. time: when=15:30 or 2027-01-15 09:00 "
                                + "or in 20 Minuten; title. news: words=Gewinnwarnung, Übernahme. date: what=earnings|dividend|meeting|expiry|any, days before it. "
                                + "average: side, average=sma-200, bars=day. alarm_kinds tells those of the others.", false),
                        text("note", "One German sentence that is shown when it goes off: why it matters, or what to do then.", false),
                        flag("every_time", "true tells it every time, not only once. Left out, what is usual for the kind."),
                        text("until", "The last day it counts: " + ToolArguments.DAY + " Also diese Woche, diesen Monat, Verfall. No end when left out.", false),
                        text("venue", "Venue or currency whose price counts, e.g. Xetra or USD. The user's usual venue when left out.", false),
                        flag("asked", "true when the user asked for this alarm. Leave it out for an idea of your own.")),
                arguments -> DeskToolResult.text(create(ToolArguments.of(arguments)))));
        toolbox.register(new DeskTool("alarm_change",
                "Change an alarm, switch it on or off, agree to a proposal in the user's name or confirm that they have seen it. Only what is given changes. An alarm that is "
                        + "not your own proposal only when the user asked for it, then with asked.",
                List.of(text("id", "Id from alarm_list.", true),
                        number("price", "Another price."),
                        text("side", "below, above or reached; with a new price it follows from the price now.", false),
                        text("settings", "Other settings as name=value; name=value, see alarm_create.", false),
                        text("note", "Another note; - takes it away.", false),
                        flag("every_time", "true for every time, false for once."),
                        text("until", "Another last day; nie for no end.", false),
                        flag("on", "true switches it on or agrees to a proposal, false switches it off."),
                        flag("seen", "true when the user knows that it has gone off."),
                        flag("asked", "true when the user asked for this change.")),
                arguments -> DeskToolResult.text(change(ToolArguments.of(arguments)))));
        toolbox.register(new DeskTool("alarm_delete",
                "Delete alarms. What is not your own proposal only when the user asked for it, then with asked. The user can take it back on a card.",
                List.of(text("id", "Id from alarm_list, or several separated by commas.", true),
                        flag("asked", "true when the user asked for it.")),
                arguments -> DeskToolResult.text(delete(ToolArguments.of(arguments)))));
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

    // ── Telling which there are ────────────────────────────────

    private String list(ToolArguments arguments) {
        Instrument about = arguments.has("instrument") ? known(arguments.text("instrument")) : null;
        String subject = about == null ? null : world.subject(about).id();
        // One for a whole list is one on each of its securities as well.
        List<AlertView> views = desk.views().stream().filter(view -> subject == null || about(view.alert(), subject)
                || view.parts().stream().anyMatch(part -> about(part.alert(), subject))).toList();
        if (views.isEmpty()) return about == null ? "Es ist kein Alarm gesetzt." : "Zu " + about.name() + " ist kein Alarm gesetzt.";
        Map<String, Long> count = views.stream().collect(Collectors.groupingBy(view -> switch (view.state()) {
            case FRESH -> "ausgelöst und noch nicht gesehen";
            case PROPOSED -> "vorgeschlagen";
            case ARMED -> "beobachtet";
            case WAITING -> "wartend";
            case DONE, OFF, EXPIRED -> "erledigt oder aus";
        }, LinkedHashMap::new, Collectors.counting()));
        StringBuilder text = new StringBuilder((about == null ? "Alarme: " : "Alarme zu " + about.name() + ": ")
                + count.entrySet().stream().map(entry -> entry.getValue() + " " + entry.getKey()).collect(Collectors.joining(", ")) + ".");
        views.stream().limit(LISTED).forEach(view -> text.append("\n[").append(view.alert().id()).append("] ").append(AlertWords.told(view, clock.instant(), clock.getZone())));
        if (views.size() > LISTED) text.append("\nund ").append(views.size() - LISTED).append(" weitere. Nenn einen Wert, um seine zu sehen.");
        return text.toString();
    }

    private boolean about(Alert alert, String subject) {
        return alert.instrument() != null && world.subject(alert.instrument()).id().equals(subject);
    }

    /** "price (Kurs), change (Veränderung), …", for the description of the tool that sets one. */
    private String kindsInShort() {
        return desk.kinds().all().stream().map(kind -> kind.id() + " (" + kind.label() + ")").collect(Collectors.joining(", "));
    }

    private String kinds(ToolArguments arguments) {
        About about = arguments.has("instrument") ? about(arguments, true) : About.NOTHING;
        if (arguments.has("waits_for")) {
            AlertKind kind = kind(arguments.text("waits_for"));
            String reason = reason(kind, about);
            return line(kind, about, Integer.MAX_VALUE) + (reason.isEmpty() ? "" : "\nFür " + about.instrument().name() + " geht das gerade nicht: " + reason + ".");
        }
        List<String> lines = new ArrayList<>(List.of("Worauf ein Alarm warten kann, dahinter die Angaben für settings:"));
        List<String> not = new ArrayList<>();
        for (AlertKind kind : desk.kinds().all()) {
            String reason = reason(kind, about);
            if (reason.isEmpty()) lines.add(line(kind, about, NAMED));
            else not.add(kind.id() + " (" + reason + ")");
        }
        if (!not.isEmpty()) lines.add("Für " + about.instrument().name() + " geht gerade nicht: " + String.join(", ", not) + ".");
        lines.add("Alle Möglichkeiten einer langen Liste nennt alarm_kinds mit waits_for.");
        lines.add("Für jeden Wert einer Liste (list) geht alles außer "
                + desk.kinds().all().stream().filter(kind -> !kind.takesList()).map(AlertKind::id).collect(Collectors.joining(", ")) + ". Listen: " + lists() + ".");
        return String.join("\n", lines);
    }

    /** "Mein Depot (7 Werte), Meine Basiswerte (3 Werte), Meine Werte (Liste ist leer)". */
    private String lists() {
        String all = desk.lists().all().stream().map(list -> list.name() + " (" + (list.size() == 0 ? list.nothing() : list.size() == 1 ? "1 Wert" : list.size() + " Werte") + ")")
                .collect(Collectors.joining(", "));
        return all.isEmpty() ? "noch keine" : all;
    }

    /** "change: Veränderung. percent (%, Vorgabe 5); direction = down (im Minus), …". */
    private static String line(AlertKind kind, About about, int most) {
        String settings = new AlertSettings(kind, fields(kind, about)).describe(most);
        return kind.id() + ": " + kind.label() + (kind.needsInstrument() ? "" : ", geht auch ohne Wertpapier") + ". " + (settings.isEmpty() ? "Keine Angaben." : settings);
    }

    private static List<AlertField> fields(AlertKind kind, About about) {
        return about.instrument() == null ? kind.fields() : kind.fields(about.instrument(), about.listing());
    }

    /** Why this kind cannot be had for the security; empty when it can. */
    private static String reason(AlertKind kind, About about) {
        return about.instrument() == null ? "" : kind.unavailable(about.instrument(), about.listing()).orElse("");
    }

    // ── Setting one ────────────────────────────────────────────

    private String create(ToolArguments arguments) {
        if (arguments.has("list")) return create(list(arguments.text("list")), arguments);
        AlertKind kind = kind(arguments.text("waits_for"));
        About about = !kind.takesInstrument() ? About.NOTHING : about(arguments, kind.needsInstrument());
        String reason = reason(kind, about);
        if (!reason.isEmpty()) throw new IllegalArgumentException("„" + kind.label() + "“ geht für " + about.instrument().name() + " nicht: " + reason + ".");
        Look now = look(about.listing(), spot -> request(kind, about, arguments, spot));
        return create(now, arguments.flag("asked"));
    }

    /** The same for each security on a list. */
    private String create(AlertLists.Listed list, ToolArguments arguments) {
        // No price fits several securities; how much one falls does.
        AlertKind kind = kind(arguments.has("waits_for") ? arguments.text("waits_for") : ChangeCondition.KIND);
        if (arguments.has("instrument")) throw new IllegalArgumentException("Entweder instrument oder list, beides zugleich geht nicht.");
        if (!kind.takesList()) throw new IllegalArgumentException("„" + kind.label() + "“ geht nur für ein einzelnes Wertpapier, nicht für jeden Wert einer Liste.");
        if (list.size() == 0) throw new IllegalArgumentException("Für „" + list.name() + "“ geht das gerade nicht: " + list.nothing() + ".");
        if (list.size() > AlertLists.MOST) {
            throw new IllegalArgumentException("Auf „" + list.name() + "“ stehen " + list.size() + " Werte, ein Alarm beobachtet höchstens " + AlertLists.MOST + ".");
        }
        AlertRequest each = request(kind, About.NOTHING, arguments, null);
        AlertRequest whole = AlertRequest.of(null, null, new ListCondition(list.id(), list.name(), each.condition())).note(each.note())
                .repeating(!arguments.has("every_time") || each.everyTime()).until(each.until());
        return create(new Look(whole, null, AlertPreview.of(whole, null, clock.instant())), arguments.flag("asked"));
    }

    /** By its name, or by enough of it to know which one is meant. */
    private AlertLists.Listed list(String given) {
        List<AlertLists.Listed> all = desk.lists().all();
        String wanted = given.replaceAll("[„“”\"]", "").strip().toLowerCase(Locale.GERMAN);
        List<Predicate<AlertLists.Listed>> ways = List.of(list -> named(list).equals(wanted), list -> named(list).contains(wanted), list -> wanted.contains(named(list)),
                list -> wanted.contains("watchlist") && !list.id().equals(OwnLists.DEPOT) && !list.id().equals(OwnLists.UNDERLYINGS));
        for (Predicate<AlertLists.Listed> way : ways) {
            List<AlertLists.Listed> meant = all.stream().filter(way).toList();
            if (meant.size() == 1) return meant.getFirst();
        }
        throw new IllegalArgumentException("Welche Liste ist mit „" + given + "“ gemeint? Es gibt: " + lists() + ".");
    }

    private static String named(AlertLists.Listed list) {
        return list.name().toLowerCase(Locale.GERMAN);
    }

    private String create(Look now, boolean asked) {
        AlertRequest request = now.request();
        Alert same = twin(request, now.preview()).orElse(null);
        if (same != null && !(asked && same.proposed())) {
            return (same.proposed() ? "Das ist schon vorgeschlagen, der Nutzer hat noch nicht entschieden: " : "Diesen Alarm gibt es schon: ") + told(settled(same.id()).orElseThrow()) + ".";
        }
        if (same != null) {
            desk.arm(same.id());
            return set(same.id(), now);
        }
        if (asked) return set(desk.add(request).id(), now);
        return proposed(desk.propose(request.by(who())), now);
    }

    private AlertRequest request(AlertKind kind, About about, ToolArguments arguments, Spot spot) {
        AlertSettings reader = new AlertSettings(kind, fields(kind, about));
        Map<String, String> settings = reader.read(arguments.text("settings"));
        if (arguments.has("price")) settings.put("price", reader.value("price", number(arguments)));
        if (arguments.has("side") && reader.has("side")) settings.put("side", reader.value("side", arguments.text("side")));
        AlertCondition condition = condition(kind, about, settings);
        if (condition instanceof PriceCondition price && !settings.containsKey("side")) {
            PriceCondition towards = PriceCondition.towards(price.price(), spot == null ? null : spot.price());
            condition = price.atClose() ? towards.closing() : towards;
        }
        return AlertRequest.of(about.instrument(), about.listing(), condition).note(kind.takesNote() ? arguments.text("note") : "")
                .repeating(arguments.has("every_time") ? arguments.flag("every_time") : kind.repeats()).until(until(arguments, null, about.instrument()));
    }

    /** With what stands there at first where nothing is said, like in the strip the user fills in. */
    private static AlertCondition condition(AlertKind kind, About about, Map<String, String> settings) {
        Map<String, String> all = new LinkedHashMap<>(settings);
        for (AlertField field : fields(kind, about)) {
            String preset = field.presets().entrySet().stream().filter(when -> when.getKey().equals("side=" + all.get("side"))).map(Map.Entry::getValue)
                    .findFirst().orElse(field.preset());
            if (!preset.isEmpty()) all.putIfAbsent(field.name(), preset);
        }
        for (String name : settings.keySet()) {
            kind.impossible(all, name).ifPresent(reason -> {
                throw new IllegalArgumentException("„" + settings.get(name) + "“ geht bei " + name + " hier nicht: " + reason + ".");
            });
        }
        return kind.read(all);
    }

    /** One that waits for the very same already, as far as anybody can read. */
    private Optional<Alert> twin(AlertRequest request, AlertPreview preview) {
        Instant now = clock.instant();
        return desk.all().stream().filter(alert -> alert.on() && !alert.expired(now) && alert.condition().kind().equals(request.condition().kind())
                && Objects.equals(id(alert.instrument()), id(request.instrument())) && Objects.equals(alert.listing(), request.listing())
                && alert.condition().about().equals(request.condition().about()) && alert.text().equals(preview.text())).findFirst();
    }

    private static String id(Instrument instrument) {
        return instrument == null ? null : instrument.id();
    }

    // ── What the answers say ───────────────────────────────────

    private String set(String id, Look now) {
        AlertView view = settled(id).orElseThrow();
        return "Der Alarm ist gesetzt: " + told(known(view, now)) + "." + warned(view.alert(), now)
                + " Der Nutzer sieht dazu eine Karte und kann ihn dort zurücknehmen; die Einzelheiten musst du nicht aufzählen.";
    }

    private String proposed(Alert alert, Look now) {
        String way = now.preview().way().isEmpty() ? "" : ", " + now.preview().way();
        return "Vorgeschlagen, noch nicht gesetzt: [" + alert.id() + "] " + alert.line() + way + priced(alert.listing(), now.spot()) + "." + warned(alert, now)
                + " Der Nutzer entscheidet auf der Karte. Sag ihm in einem Satz, warum du den Alarm für sinnvoll hältst.";
    }

    /** The desk fetches the candles of an average in the background; how far it is was worked out before already. */
    private static AlertView known(AlertView view, Look now) {
        if (view.distance() != null || now.preview().way().isEmpty()) return view;
        return new AlertView(view.alert(), view.state(), view.waiting(), view.spot(), now.preview().mark(), new Distance(0, now.preview().way()),
                now.preview().already(), view.follows());
    }

    private String told(AlertView view) {
        return "[" + view.alert().id() + "] " + AlertWords.told(view, clock.instant(), clock.getZone());
    }

    private String priced(Listing listing, Spot spot) {
        return spot == null || listing == null ? "" : ", Kurs jetzt " + AlertText.price(spot.price(), listing.currency()) + " an " + listing.venue()
                + (spot.time() == null ? "" : " von " + CLOCK.format(spot.time().atZone(clock.getZone())));
    }

    /** What the user should know about it: that the price is there already, or so far away that something may be mixed up. */
    private static String warned(Alert alert, Look now) {
        StringBuilder text = new StringBuilder();
        if (!now.preview().hint().isEmpty()) text.append(" ").append(now.preview().hint());
        // The mark of a knock-out lies at the price of its underlying, and the price here is that of the product.
        if (now.spot() != null && now.preview().mark() != null && Objects.equals(alert.condition().follows(alert), alert.listing())) {
            double way = Math.abs(now.preview().mark().doubleValue() / now.spot().price().doubleValue() - 1);
            if (way > FAR) {
                text.append(" Das ist weit weg vom Kurs. Prüf, ob Wert und Währung stimmen (").append(alert.name())
                        .append(alert.listing() == null ? "" : ", " + alert.listing().venue() + " in " + alert.currency()).append("), sonst ändere ihn.");
            }
        }
        return text.toString();
    }

    /** How the alarm stands once the desk has had a first look at it; without a price or candles it says so after a moment. */
    private Optional<AlertView> settled(String id) {
        long end = System.nanoTime() + FIRST.toNanos();
        Optional<AlertView> view = desk.view(id);
        while (view.filter(AlertView::beginning).isPresent() && System.nanoTime() < end) {
            try {
                Thread.sleep(40);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return view;
            }
            view = desk.view(id);
        }
        return view;
    }

    // ── Changing and deleting ──────────────────────────────────

    private String change(ToolArguments arguments) {
        Alert named = alarm(arguments.text("id"));
        boolean condition = List.of("price", "side", "settings").stream().anyMatch(arguments::has);
        boolean only = !condition && List.of("note", "every_time", "until", "on").stream().noneMatch(arguments::has);
        // What one security of a list has reported can only be seen; everything else is done with the alarm for the list.
        Alert alert = only ? named : whole(named);
        boolean asked = arguments.flag("asked");
        if (!asked) mine(alert, "geändert");
        if (condition || List.of("note", "every_time", "until").stream().anyMatch(arguments::has)) {
            if (arguments.has("on") && !arguments.flag("on")) throw new IllegalArgumentException("Entweder ausschalten oder ändern, beides zugleich geht nicht.");
            return edit(alert, arguments, asked);
        }
        if (arguments.has("on")) {
            if (alert.proposed() && !asked) throw new IllegalArgumentException("Ob ein Vorschlag gilt, entscheidet der Nutzer. Hat er zugestimmt, schreib asked=true dazu.");
            if (arguments.flag("on")) desk.arm(alert.id());
            else desk.disarm(alert.id());
            AlertView after = settled(alert.id()).orElseThrow();
            if (!alert.proposed()) undo.changed(alert, after.alert());
            return (alert.proposed() ? "Der Vorschlag gilt jetzt: " : arguments.flag("on") ? "Eingeschaltet: " : "Ausgeschaltet: ") + told(after) + ".";
        }
        if (arguments.flag("seen")) {
            desk.seen(alert.id());
            return "Vermerkt, dass der Nutzer es gesehen hat: " + told(desk.view(alert.id()).orElseThrow()) + ".";
        }
        throw new IllegalArgumentException("Was soll sich ändern? Gib price, side, settings, note, every_time, until, on oder seen an.");
    }

    private String edit(Alert alert, ToolArguments arguments, boolean asked) {
        AlertKind kind = desk.kinds().find(each(alert).kind())
                .orElseThrow(() -> new IllegalArgumentException("Diese Alarmart kennt das Programm nicht mehr. Lösch den Alarm und setz einen neuen."));
        About about = new About(alert.instrument(), alert.listing());
        Look now = look(alert.listing(), spot -> changed(alert, kind, about, arguments, spot));
        if (alert.proposed() && !asked) {
            // Another proposal: nothing an advisor changes counts before the user has agreed.
            desk.remove(alert.id());
            return proposed(desk.propose(now.request().by(alert.by())), now);
        }
        Alert after = desk.change(alert.id(), now.request()).orElseThrow(() -> new IllegalArgumentException("Den Alarm gibt es nicht mehr."));
        if (!alert.proposed()) undo.changed(alert, after);
        AlertView view = settled(after.id()).orElseThrow();
        return (alert.proposed() ? "Der Vorschlag ist geändert und gilt jetzt: " : "Geändert: ") + told(known(view, now)) + "." + warned(after, now)
                + (alert.proposed() ? "" : " Vorher: " + alert.text() + ".");
    }

    private AlertRequest changed(Alert alert, AlertKind kind, About about, ToolArguments arguments, Spot spot) {
        AlertSettings reader = new AlertSettings(kind, fields(kind, about));
        Map<String, String> other = reader.read(arguments.text("settings"));
        if (arguments.has("side")) other.put("side", reader.value("side", arguments.text("side")));
        if (arguments.has("price")) other.put("price", reader.value("price", number(arguments)));
        AlertCondition condition = each(alert);
        if (!other.isEmpty()) {
            Map<String, String> settings = new LinkedHashMap<>(condition.settings());
            settings.putAll(other);
            condition = condition(kind, about, settings);
            // From below the price to above it, an alarm for falling prices becomes one for rising ones.
            if (condition instanceof PriceCondition price && other.containsKey("price") && !other.containsKey("side")) {
                condition = price.moved(price.price(), spot == null ? null : spot.price()).orElse(price);
            }
        }
        if (alert.condition() instanceof ListCondition list) condition = new ListCondition(list.list(), list.name(), condition);
        String note = !arguments.has("note") ? alert.note() : arguments.text("note").equals("-") ? "" : arguments.text("note");
        return AlertRequest.of(alert.instrument(), alert.listing(), condition).note(note).by(alert.by()).key(alert.key())
                .repeating(arguments.has("every_time") ? arguments.flag("every_time") : alert.repeating()).until(until(arguments, alert.until(), alert.instrument()));
    }

    /** What an alarm for a whole list waits for with each security; of any other one its condition. */
    private static AlertCondition each(Alert alert) {
        return alert.condition() instanceof ListCondition list ? list.each() : alert.condition();
    }

    /** The alarm for the list a security has reported for; any other one itself. */
    private Alert whole(Alert alert) {
        return alert.partOf().isEmpty() ? alert : desk.find(alert.partOf()).orElse(alert);
    }

    private String delete(ToolArguments arguments) {
        List<Alert> meant = arguments.several("id").stream().map(this::alarm).map(this::whole).distinct().toList();
        if (!arguments.flag("asked")) meant.forEach(alert -> mine(alert, "gelöscht"));
        // A proposal that is withdrawn leaves with its card; there is nothing to take back.
        List<Alert> set = meant.stream().filter(alert -> !alert.proposed()).toList();
        meant.stream().filter(Alert::proposed).forEach(alert -> desk.remove(alert.id()));
        undo.remove(set.stream().map(Alert::id).toList());
        return (set.isEmpty() ? "Zurückgezogen: " : "Gelöscht: ") + meant.stream().map(Alert::line).collect(Collectors.joining("; ")) + "."
                + (set.isEmpty() ? "" : " Auf der Karte kann der Nutzer es zurücknehmen.");
    }

    /** An advisor by itself touches only what it has proposed and nobody has agreed to. */
    private void mine(Alert alert, String done) {
        if (alert.proposed() && alert.by().equals(who())) return;
        throw new IllegalArgumentException("Nicht " + done + ": „" + alert.line() + "“ ist kein Vorschlag von dir. Hat der Nutzer es verlangt, schreib asked=true dazu; "
                + "sonst frag ihn erst.");
    }

    /** By its id; the name of a security counts too while there is only one alarm on it. */
    private Alert alarm(String given) {
        String wanted = given.replaceAll("[\\[\\]\\s]", "").toLowerCase(Locale.ROOT);
        Optional<Alert> exact = desk.find(wanted).filter(alert -> alert.id().equals(wanted));
        if (exact.isPresent()) return exact.get();
        String words = given.strip().toLowerCase(Locale.GERMAN);
        List<Alert> named = words.length() < 3 ? List.of() : desk.all().stream().filter(alert -> alert.name().toLowerCase(Locale.GERMAN).contains(words)).toList();
        if (named.size() == 1) return named.getFirst();
        throw new IllegalArgumentException("Einen Alarm „" + given + "“ gibt es nicht. alarm_list nennt alle mit ihrer Kennung.");
    }

    // ── What the arguments mean ────────────────────────────────

    private AlertKind kind(String given) {
        String wanted = given.isEmpty() ? PriceCondition.KIND : given.strip();
        return desk.kinds().find(wanted.toLowerCase(Locale.ROOT)).or(() -> desk.kinds().all().stream().filter(kind -> kind.label().equalsIgnoreCase(wanted)).findFirst())
                .orElseThrow(() -> new IllegalArgumentException("Auf „" + given + "“ kann kein Alarm warten. Es gibt: " + kindsInShort() + "."));
    }

    private Instrument known(String words) {
        NamedSecurities.Found found = world.find(words);
        if (!found.known()) throw new IllegalArgumentException("„" + words + "“: " + found.problem());
        return found.instrument();
    }

    /** @param needed whether the kind watches a security at all; then the one in front of the user is meant when none is named */
    private About about(ToolArguments arguments, boolean needed) {
        Selection front = world.front().orElse(null);
        if (!arguments.has("instrument")) {
            if (!needed) return About.NOTHING;
            if (front == null) throw new IllegalArgumentException("Welches Wertpapier? Im Programm ist gerade keines gewählt.");
            return at(front.instrument(), front.listing(), arguments.text("venue"));
        }
        Instrument named = known(arguments.text("instrument"));
        // The user speaks of the price they see: that of the venue they have opened.
        return at(named, front != null && front.instrument().id().equals(named.id()) ? front.listing() : null, arguments.text("venue"));
    }

    private About at(Instrument instrument, Listing seen, String venue) {
        if (venue.isEmpty() && seen != null) return new About(instrument, seen);
        List<Listing> offered;
        try {
            offered = market.listings(instrument);
        } catch (RuntimeException unavailable) {
            // The desk looks for the venue by itself once there is a connection.
            return new About(instrument, null);
        }
        if (venue.isEmpty()) return new About(instrument, venues.choose(instrument, offered).orElse(null));
        String wanted = venue.toLowerCase(Locale.GERMAN);
        List<Listing> meant = List.of();
        List<Function<Listing, Boolean>> ways = List.of(listing -> listing.exchangeId().equalsIgnoreCase(venue) || listing.venue().equalsIgnoreCase(venue),
                listing -> listing.currency().equalsIgnoreCase(venue) || AlertText.unit(listing.currency()).equals(venue),
                listing -> listing.venue().toLowerCase(Locale.GERMAN).contains(wanted));
        for (Function<Listing, Boolean> way : ways) if (meant.isEmpty()) meant = offered.stream().filter(way::apply).toList();
        if (meant.isEmpty()) {
            throw new IllegalArgumentException("„" + venue + "“ ist kein Handelsplatz von " + instrument.name() + ". Es gibt: "
                    + offered.stream().map(listing -> listing.venue() + " (" + listing.currency() + ")").distinct().collect(Collectors.joining(", ")) + ".");
        }
        return new About(instrument, venues.choose(instrument, meant).orElse(meant.getFirst()));
    }

    private static String number(ToolArguments arguments) {
        BigDecimal price = arguments.number("price").orElseThrow();
        if (price.signum() <= 0) throw new IllegalArgumentException("Der Kurs muss größer als null sein.");
        return AlertText.plain(price);
    }

    /** The end of the last day it counts; what stands there already when nothing is said. */
    private Instant until(ToolArguments arguments, Instant before, Instrument instrument) {
        String said = arguments.text("until").toLowerCase(Locale.GERMAN);
        if (said.isEmpty()) return before;
        if (NEVER.matcher(said).matches()) return null;
        LocalDate today = LocalDate.now(clock);
        LocalDate last = switch (said) {
            case "diese woche", "this week" -> today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
            case "diesen monat", "dieser monat", "this month" -> today.with(TemporalAdjusters.lastDayOfMonth());
            case "verfall", "expiry" -> Optional.ofNullable(instrument).flatMap(world::lastDay)
                    .orElseThrow(() -> new IllegalArgumentException("Einen Verfallstag hat nur ein Schein. Nenn einen Tag."));
            default -> arguments.dayFrom("until", today, today).orElseThrow();
        };
        if (last.isBefore(today)) throw new IllegalArgumentException("Der " + DAY.format(last) + " ist schon vorbei.");
        return last.plusDays(1).atStartOfDay(clock.getZone()).toInstant();
    }

    /** Who is speaking: one of the staff, or an assistant outside the program. */
    private static String who() {
        String id = AdvisorTelling.running().map(AdvisorTelling::advisorId).orElse("");
        return Advisor.staff().stream().filter(advisor -> advisor.id().equals(id)).map(Advisor::title).findFirst().orElse("Berater");
    }

    // ── How it stands right now ────────────────────────────────

    /** @param spot null while no price is known */
    private record Look(AlertRequest request, Spot spot, AlertPreview preview) {
    }

    /** Reads the price, makes the request with it and works out what it would do; does not wait longer than a user on the phone would. */
    private Look look(Listing listing, Function<Spot, AlertRequest> request) {
        long end = System.nanoTime() + LOOK.toNanos();
        Spot spot = within(end, () -> Spot.of(market.marketData(listing)).orElse(null), listing != null).orElse(null);
        AlertRequest made = request.apply(spot);
        AlertPreview preview = within(end, () -> desk.preview(made, spot), true).orElseGet(() -> AlertPreview.of(made, spot, clock.instant()));
        return new Look(made, spot, preview);
    }

    private <T> Optional<T> within(long end, Supplier<T> read, boolean wanted) {
        if (!wanted) return Optional.empty();
        try {
            return Optional.ofNullable(CompletableFuture.supplyAsync(read, worker).get(Math.max(1, end - System.nanoTime()), TimeUnit.NANOSECONDS));
        } catch (ExecutionException | TimeoutException unavailable) {
            return Optional.empty();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abgebrochen.");
        }
    }
}
