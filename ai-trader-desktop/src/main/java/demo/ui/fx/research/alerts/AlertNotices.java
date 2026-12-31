package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertReason;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertHit;
import com.aresstack.aitrader.domain.alerts.AlertSpeech;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.alerts.conditions.DateCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ListCondition;
import com.aresstack.aitrader.domain.alerts.conditions.OrderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TimeCondition;
import demo.ui.fx.notify.NoticeTimes;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tells the user what the alarms report: a card for an alarm that has gone off, one for everything that happened
 * while nobody watched, one with a way back for an alarm that was just set, and one that asks about a proposal.
 *
 * <p>When the market falls, the securities of a list report one after the other. The first gets a card like any other
 * alarm; from the second on, as long as nobody has seen the first, one card speaks for all of them. A card for several
 * names each on a line of its own that leads there, and is a line shorter afterwards.</p>
 *
 * <p>A card and its alarms are confirmed together, wherever that happens: on the card, in the history or in the window
 * of the alarms. An alarm stands on one card at a time. Thread-safe.</p>
 */
final class AlertNotices implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(AlertNotices.class.getName());
    /** In front of the alarm's id in the id of its notice. */
    static final String ALERT = "alert:";
    /** The same for the card the securities of a list share, with the id of the alarm for the list. */
    static final String LIST = "alert-list:";
    private static final String PROPOSAL = "alert-proposal:";
    private static final String MISSED = "alerts-missed";
    private static final String SET = "alert-set:";
    /** In front of the key of a reminder that only puts an alarm off; it goes once it has been seen. */
    private static final String LATER = "later:";
    /** So many are named on a card that is about several. */
    private static final int NAMED = 4;
    /** Whatever else a list reports so soon after its last sound only joins the card. */
    private static final Duration ONE_SOUND = Duration.ofMinutes(1);

    /** Shows something in passing, see {@link demo.ui.fx.notify.NoticeCenter#mention}. */
    interface Mentions {
        void mention(Notice notice, boolean stays);
    }

    /** Where a click leads. */
    interface Places {
        /** Brings on screen what the alarm is about; null when there is nothing to see. */
        Runnable of(Alert alert);

        /**
         * Brings the list of all alarms on screen; null while there is none.
         *
         * @param first the ids of the alarms the user comes for; they stand on top
         */
        Runnable list(Collection<String> first);

        /** What the user will want to do now that it has gone off, e.g. sell at the stop; empty for most alarms. */
        default Optional<Notice.Action> next(Alert alert) {
            return Optional.empty();
        }
    }

    /** What stands behind an alarm that has gone off. */
    interface Background {
        /** Why the price moves, as far as it is known at once. */
        AlertReason reason(Alert alert);

        /** What the user reads instead of a foreign headline. */
        default String german(String headline) {
            return headline;
        }

        /**
         * Finds out more and puts it onto the card. Called on a worker, may take its time.
         *
         * @param known what the card says already
         */
        default void find(Alert alert, AlertReason known, Card card) {
        }
    }

    /** The card of an alarm while more is being found out about it; every call changes it at once. */
    interface Card {
        /** What belongs to the price, e.g. how the share behind a warrant stands. */
        void beside(String line);

        /** What the price moves for, in place of what the card said about it. */
        void reported(String line);

        /** How the user's own positions stand that hang on it. */
        void owned(List<String> lines);
    }

    private final AlertDesk desk;
    private final Notifications notifications;
    private final Mentions mentions;
    private final Places places;
    private final Background background;
    private final Executor worker;
    private final Clock clock;
    private final List<Subscription> subscriptions = new ArrayList<>();
    /** The cards that are up, and the alarms each of them is about, in the order they stand there. */
    private final Map<String, Set<String>> open = new LinkedHashMap<>();
    /** When the shared card of a list was last heard; by the id of the card. */
    private final Map<String, Instant> heard = new HashMap<>();
    /** Cards that are just being taken away because another one says the same. The user has not seen them. */
    private final Set<String> overtaken = ConcurrentHashMap.newKeySet();
    /** The cards about which more is being found out, by the id of their notice. */
    private final Map<String, Told> asking = new ConcurrentHashMap<>();
    private final Instant started;

    /**
     * @param worker where more is found out about an alarm that has gone off
     * @param clock  the program's time in the user's zone
     */
    AlertNotices(AlertDesk desk, Notifications notifications, Mentions mentions, Places places, Background background, Executor worker,
                 Clock clock) {
        this.desk = desk;
        this.notifications = notifications;
        this.mentions = mentions;
        this.places = places;
        this.background = background;
        this.worker = worker;
        this.clock = clock;
        started = clock.instant();
        subscriptions.add(desk.onHit(this::wentOff));
        subscriptions.add(desk.onAdded(this::added));
        subscriptions.add(desk.onChange(this::changed));
        subscriptions.add(notifications.onSettled(this::settled));
    }

    /** What went off in an earlier run and was never confirmed is told again. Called once the kept alarms are there. */
    void remind() {
        List<Alert> unseen = desk.unseen();
        synchronized (open) {
            Set<String> shown = open.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
            if (unseen.stream().allMatch(alert -> shown.contains(alert.id()))) return;
        }
        missed();
        // The history still has the notices of the run in which they went off, and nobody has read those either.
        unseen.stream().flatMap(alert -> Stream.of(ALERT + alert.id(), LIST + alert.partOf(), MISSED)).distinct().forEach(this::overtaken);
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
    }

    // ── What the desk reports ──────────────────────────────────

    private void wentOff(List<Alert> alerts) {
        boolean late = false;
        for (Alert alert : alerts) {
            // It was set a moment ago: that it is set is no longer worth a card.
            notifications.settle(SET + alert.id());
            if (alert.last().missed()) late = true;
            else if (!shared(alert)) tellMore(alert);
        }
        if (late) missed();
    }

    /** The card stands at once; what takes a moment to find out comes onto it afterwards. */
    private void tellMore(Alert alert) {
        AlertReason reason = asked(alert, AlertReason.NONE, background::reason);
        Told told = told(alert, false, reason);
        asking.put(told.notice.id(), told);
        tell(told.notice, List.of(alert.id()));
        worker.execute(() -> {
            try {
                background.find(alert, reason, told);
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Nicht mehr herausgefunden zu: " + told.notice.title(), failure);
            } finally {
                asking.remove(told.notice.id(), told);
            }
        });
    }

    /** What other parts of the program know only adds to a card: whatever goes wrong there, the card comes. */
    private static <T> T asked(Alert alert, T without, Function<Alert, T> other) {
        try {
            return other.apply(alert);
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Auf der Karte fehlt etwas: " + alert.headline(), failure);
            return without;
        }
    }

    /**
     * Puts one security of a list on the card it shares with the others, where there are others.
     *
     * @return false when it gets a card of its own
     */
    private boolean shared(Alert part) {
        String whole = part.partOf(), card = LIST + whole;
        if (whole.isEmpty()) return false;
        synchronized (open) {
            Set<String> there = open.get(card);
            Set<String> about = new LinkedHashSet<>(there != null ? there : Set.of());
            desk.unseen().stream().filter(other -> other.partOf().equals(whole) && !other.id().equals(part.id()) && open.containsKey(ALERT + other.id()))
                    .sorted(Comparator.comparing(other -> other.last().time())).map(Alert::id).forEach(about::add);
            if (about.isEmpty()) return false;
            about.add(part.id());
            Instant now = clock.instant(), last = heard.get(card);
            boolean aloud = there == null || last == null || Duration.between(last, now).compareTo(ONE_SOUND) >= 0;
            if (aloud) heard.put(card, now);
            Notice notice = several(card, about);
            if (aloud) tell(notice.saying(notice.title().replaceAll("[„“]", "") + ". Zuletzt: " + AlertSpeech.of(part, null, "")), about);
            else amend(notice, about);
        }
        return true;
    }

    /** One card for all that nobody has seen happen; a later one takes the place of the first. */
    private void missed() {
        List<Alert> all = desk.unseen().stream().filter(alert -> alert.last().missed() || alert.last().time().isBefore(started))
                .sorted(Comparator.comparing((Alert alert) -> alert.last().time()).reversed()).toList();
        List<String> about = all.stream().map(Alert::id).toList();
        if (all.size() == 1) tell(told(all.getFirst(), true, AlertReason.NONE).notice, about);
        else if (all.size() > 1) tell(several(MISSED, about).saying(all.size() + " Alarme haben ausgelöst, " + when(all) + "."), about);
    }

    /** The card is there from now on, and none of its alarms stands on another one any more. */
    private void tell(Notice notice, Collection<String> about) {
        synchronized (open) {
            open.put(notice.id(), new LinkedHashSet<>(about));
            notifications.tell(notice);
            leave(about, notice.id());
        }
    }

    private void amend(Notice notice, Collection<String> about) {
        synchronized (open) {
            open.put(notice.id(), new LinkedHashSet<>(about));
            notifications.amend(notice);
            leave(about, notice.id());
        }
    }

    /** These alarms stand on that card now. Another one that is left without any goes, without counting as seen. */
    private void leave(Collection<String> alarms, String card) {
        for (Map.Entry<String, Set<String>> other : List.copyOf(open.entrySet())) {
            String id = other.getKey();
            if (id.equals(card) || id.startsWith(SET) || id.startsWith(PROPOSAL) || !other.getValue().removeAll(alarms)) continue;
            if (!other.getValue().isEmpty()) notifications.amend(several(id, other.getValue()));
            else {
                open.remove(id);
                overtaken(id);
            }
        }
    }

    /** Another card says the same by now: this one goes, unless it is about something else as well. */
    private void overtaken(String card) {
        synchronized (open) {
            if (open.containsKey(card)) return;
        }
        overtaken.add(card);
        try {
            notifications.settle(card);
        } finally {
            overtaken.remove(card);
        }
    }

    private boolean away(List<Alert> alerts) {
        return alerts.stream().allMatch(alert -> alert.last().time().isBefore(started));
    }

    private String when(List<Alert> missed) {
        return away(missed) ? "während du weg warst" : "während der Unterbrechung";
    }

    /** An alarm that was confirmed, deleted or answered anywhere leaves its card; that it is set is news while it is there. */
    private void changed() {
        List<String> done = new ArrayList<>();
        synchronized (open) {
            for (Map.Entry<String, Set<String>> card : List.copyOf(open.entrySet())) {
                String id = card.getKey();
                boolean set = id.startsWith(SET);
                List<String> still = card.getValue().stream().filter(alarm -> desk.find(alarm).filter(alert -> set || alert.unseen() || alert.proposed()).isPresent()).toList();
                if (still.isEmpty()) {
                    open.remove(id);
                    done.add(id);
                } else if (still.size() < card.getValue().size() && !set) {
                    card.getValue().retainAll(still);
                    notifications.amend(several(id, still));
                }
            }
        }
        done.forEach(notifications::settle);
    }

    private void settled(String notice) {
        if (overtaken.contains(notice)) return;
        Set<String> about;
        synchronized (open) {
            about = open.remove(notice);
        }
        // A notice of an earlier run, confirmed in the history.
        if (about == null && notice.startsWith(ALERT)) about = Set.of(notice.substring(ALERT.length()));
        if (about == null && notice.startsWith(LIST)) {
            about = desk.unseen().stream().filter(alert -> alert.partOf().equals(notice.substring(LIST.length()))).map(Alert::id).collect(Collectors.toSet());
        }
        if (about == null || notice.startsWith(PROPOSAL) || notice.startsWith(SET)) return;
        for (String id : about) {
            Alert alert = desk.find(id).orElse(null);
            if (alert == null) continue;
            if (alert.key().startsWith(LATER) && !alert.on()) desk.remove(id);
            else if (alert.unseen()) desk.seen(id);
        }
    }

    // ── A card about several alarms ────────────────────────────

    /** What was missed, or what a list has reported: each on a line that leads to it and is gone afterwards. */
    private Notice several(String card, Collection<String> about) {
        List<Alert> alerts = about.stream().map(desk::find).flatMap(Optional::stream).filter(Alert::unseen).toList();
        String number = alerts.size() == 1 ? "Ein Alarm" : alerts.size() + " Alarme";
        String title = card.equals(MISSED) ? number + ", " + when(alerts)
                : number + desk.find(card.substring(LIST.length())).map(AlertNotices::list).map(list -> " aus „" + list + "“").orElse("");
        List<Notice.Line> lines = new ArrayList<>();
        for (Alert alert : alerts.subList(0, Math.min(NAMED, alerts.size()))) lines.add(new Notice.Line(entry(alert), () -> follow(alert)));
        int more = alerts.size() - NAMED;
        if (more > 0) lines.add(new Notice.Line("und " + (more == 1 ? "ein weiterer" : more + " weitere"), null));
        int went = alerts.stream().mapToInt(alert -> alert.condition().went(alert)).sum();
        Instant time = card.equals(MISSED) ? clock.instant() : alerts.stream().map(alert -> alert.last().time()).max(Comparator.naturalOrder()).orElse(clock.instant());
        return new Notice(card, Notice.Kind.ALARM, title, "", null, time, places.list(List.copyOf(about)))
                .moving(went > 0 ? Notice.Move.UP : went < 0 ? Notice.Move.DOWN : Notice.Move.NONE).about(lines);
    }

    private static String list(Alert whole) {
        return whole.condition() instanceof ListCondition condition ? condition.name() : "";
    }

    /** To what one of several is about; that one is done with then. */
    private void follow(Alert alert) {
        Runnable place = asked(alert, null, places::of);
        if (place != null) place.run();
        desk.seen(alert.id());
    }

    /** "Demo Industrie AG unter 98,50 €, gestern 16:42". */
    private String entry(Alert alert) {
        Alert told = alert.later();
        AlertHit hit = told.last();
        boolean single = !hit.detail().isEmpty() && !hit.detail().contains("\n");
        // Of a date it is told which day it is; when that was noticed says nothing about it. Of an executed order, which one.
        if (single && alert.condition() instanceof DateCondition) return told.headline() + ", " + hit.detail();
        return (single && alert.condition() instanceof OrderCondition ? hit.detail() : told.headline()) + ", " + moment(hit.time());
    }

    // ── The card of an alarm ───────────────────────────────────

    /** What a card says, in up to three paragraphs: what has happened, what was reported about it, what the user has in it. */
    private final class Told implements Card {
        final Notice notice;
        private final List<String> price, rest;
        private String reported;
        private List<String> owned = List.of();

        /**
         * @param price how the price stands
         * @param rest  what else there is to say about the alarm itself
         */
        Told(Notice notice, List<String> price, List<String> rest, String reported) {
            this.price = new ArrayList<>(price);
            this.rest = rest;
            this.reported = reported;
            this.notice = notice.reading(text());
        }

        private String text() {
            return Stream.of(Stream.concat(price.stream(), rest.stream()), Stream.of(reported), owned.stream())
                    .map(lines -> lines.filter(line -> !line.isEmpty()).collect(Collectors.joining("\n")))
                    .filter(paragraph -> !paragraph.isEmpty()).collect(Collectors.joining("\n\n"));
        }

        @Override public synchronized void beside(String line) {
            price.add(line);
            amend();
        }

        @Override public synchronized void reported(String line) {
            reported = line;
            amend();
        }

        @Override public synchronized void owned(List<String> lines) {
            owned = List.copyOf(lines);
            amend();
        }

        /** Unless it has gone off again since; that card says something newer. */
        private void amend() {
            if (asking.get(notice.id()) == this) notifications.amend(notice.reading(text()));
        }
    }

    private Told told(Alert reported, boolean late, AlertReason reason) {
        // What it reported on an earlier day was not "heute".
        Alert alert = reported.on(LocalDate.ofInstant(clock.instant(), clock.getZone()), clock.getZone());
        AlertHit hit = alert.last();
        Spot spot = desk.view(alert.id()).map(view -> view.spot()).orElse(null);
        BigDecimal dayChange = spot == null ? null : spot.dayChange().orElse(null);
        List<String> price = late ? List.of(lateLine(alert, spot)) : priceLine(alert, spot, dayChange, reason).stream().toList();
        String list = desk.find(alert.partOf()).map(AlertNotices::list).orElse("");
        List<String> rest = List.of(hit.detail(), alert.note(), list.isEmpty() ? "" : "Aus „" + list + "“");
        int went = alert.condition().went(alert);
        String said = AlertSpeech.of(alert, dayChange, reason.spoken());
        if (late) said = (away(List.of(alert)) ? "Während du weg warst: " : "Während der Unterbrechung: ") + AlertSpeech.of(alert, null, "");
        // An executed order is good to know, but nothing to wait for the user with.
        boolean order = alert.condition() instanceof OrderCondition;
        Notice notice = new Notice(ALERT + alert.id(), order ? Notice.Kind.ORDER : Notice.Kind.ALARM, alert.headline(), "", alert.instrument(), hit.time(),
                asked(alert, null, places::of)).moving(went > 0 ? Notice.Move.UP : went < 0 ? Notice.Move.DOWN : Notice.Move.NONE).saying(said);
        if (order) return new Told(notice, price, rest, "");
        List<Notice.Action> actions = new ArrayList<>();
        asked(alert, Optional.<Notice.Action>empty(), places::next).ifPresent(actions::add);
        actions.add(later(alert));
        return new Told(notice.offering(actions.toArray(Notice.Action[]::new)), price, rest, reason.line(background::german));
    }

    /** "198,40 €, −3,1 % heute, nach den Zahlen von heute Morgen". */
    private static Optional<String> priceLine(Alert alert, Spot spot, BigDecimal dayChange, AlertReason reason) {
        AlertHit hit = alert.last();
        BigDecimal price = hit.price() != null ? hit.price() : spot == null ? null : spot.price();
        // Of a product that follows another security the condition itself tells that one's price.
        if (price == null || alert.instrument() == null || !Objects.equals(alert.condition().follows(alert), alert.listing())) return Optional.empty();
        StringBuilder line = new StringBuilder(AlertText.price(price, alert.currency()));
        if (dayChange != null && !hit.headline().contains("heute")) line.append(", ").append(AlertText.signedPercent(dayChange.doubleValue())).append(" heute");
        if (!reason.text().isEmpty()) line.append(", ").append(reason.text());
        return Optional.of(line.toString());
    }

    /** "gestern 16:42, während du weg warst, jetzt 197,10 €". */
    private String lateLine(Alert alert, Spot spot) {
        String line = moment(alert.last().time()) + (away(List.of(alert)) ? ", während du weg warst" : ", während der Unterbrechung");
        boolean own = spot != null && alert.instrument() != null && Objects.equals(alert.condition().follows(alert), alert.listing());
        return own ? line + ", jetzt " + AlertText.price(spot.price(), alert.currency()) : line;
    }

    /** Where a notice of an earlier run leads: to what its alarm is about while there is one, else to its security. */
    static Runnable place(Notice notice, AlertDesk desk, AlertPlaces places) {
        String id = notice.id();
        if (id.equals(MISSED)) return places.list(List.of());
        if (id.startsWith(LIST)) return places.list(List.of(id.substring(LIST.length())));
        Runnable chart = places.chart(notice.instrument());
        return id.startsWith(ALERT) ? desk.find(id.substring(ALERT.length())).map(places::of).orElse(chart) : chart;
    }

    private String moment(Instant time) {
        String moment = NoticeTimes.moment(time, clock.instant(), clock.getZone());
        return moment.matches("\\d\\d:\\d\\d") ? moment + " Uhr" : moment;
    }

    // ── Putting it off ─────────────────────────────────────────

    private Notice.Action later(Alert alert) {
        return Notice.Action.menu("Später", in(alert, "In 5 Minuten", Duration.ofMinutes(5)), in(alert, "In 15 Minuten", Duration.ofMinutes(15)),
                in(alert, "In einer Stunde", Duration.ofHours(1)), Notice.Action.of("Morgen um 9 Uhr", () -> {
                    ZonedDateTime now = clock.instant().atZone(clock.getZone());
                    remind(alert, now.toLocalDate().plusDays(1).atTime(LocalTime.of(9, 0)).atZone(clock.getZone()).toInstant());
                }));
    }

    private Notice.Action in(Alert alert, String label, Duration time) {
        return Notice.Action.of(label, () -> remind(alert, clock.instant().plus(time)));
    }

    private void remind(Alert alert, Instant when) {
        String what = alert.key().startsWith(LATER) ? alert.key() : LATER + alert.id();
        Alert then = alert.on(LocalDate.ofInstant(when, clock.getZone()), clock.getZone());
        desk.add(AlertRequest.at(when).title(then.last().headline()).about(alert.instrument(), alert.listing()).note(alert.note()).key(what));
    }

    // ── Set and proposed ───────────────────────────────────────

    private void added(List<Alert> alerts) {
        for (Alert alert : alerts) if (alert.proposed()) propose(alert);
        // One that has gone off at once has a card of its own already.
        List<Alert> set = alerts.stream().filter(alert -> !alert.proposed() && alert.last() == null).toList();
        if (set.isEmpty()) return;
        boolean reminders = set.stream().allMatch(alert -> alert.condition() instanceof TimeCondition);
        String title = set.size() == 1 ? reminders ? "Erinnerung gesetzt" : "Alarm gesetzt" : set.size() + (reminders ? " Erinnerungen gesetzt" : " Alarme gesetzt");
        String text = set.size() == 1 ? line(set.getFirst())
                : set.stream().map(alert -> alert.name().isEmpty() ? alert.text() : alert.name()).distinct().limit(NAMED).collect(Collectors.joining(", "));
        synchronized (open) {
            open.put(SET + set.getFirst().id(), set.stream().map(Alert::id).collect(Collectors.toSet()));
        }
        mentions.mention(new Notice(SET + set.getFirst().id(), Notice.Kind.INFO, title, text, set.getFirst().instrument(), clock.instant(),
                places.list(set.stream().map(Alert::id).toList())).offering(Notice.Action.of("Rückgängig", () -> set.forEach(alert -> desk.remove(alert.id())))), false);
        // It may have gone off on another thread before this card was up.
        if (desk.find(set.getFirst().id()).map(Alert::last).isPresent()) notifications.settle(SET + set.getFirst().id());
    }

    /** "Demo Industrie AG unter 98,50 €, noch 1,2 %". */
    private String line(Alert alert) {
        return desk.view(alert.id()).map(view -> view.distance()).filter(Objects::nonNull).filter(distance -> !(alert.condition() instanceof TimeCondition))
                .map(distance -> alert.line() + ", " + distance.text()).orElse(alert.line());
    }

    private void propose(Alert alert) {
        synchronized (open) {
            open.put(PROPOSAL + alert.id(), Set.of(alert.id()));
        }
        String who = alert.by().isEmpty() ? "Vorschlag für einen Alarm" : alert.by() + " schlägt einen Alarm vor";
        mentions.mention(new Notice(PROPOSAL + alert.id(), Notice.Kind.INFO, who, alert.note().isEmpty() ? alert.line() : alert.line() + "\n" + alert.note(),
                alert.instrument(), clock.instant(), places.of(alert))
                .offering(Notice.Action.of("Setzen", () -> desk.arm(alert.id())), Notice.Action.of("Ablehnen", () -> desk.remove(alert.id()))), true);
    }
}
