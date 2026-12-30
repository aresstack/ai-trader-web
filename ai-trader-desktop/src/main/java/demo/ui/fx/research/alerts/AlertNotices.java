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
import com.aresstack.aitrader.domain.alerts.conditions.OrderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TimeCondition;
import demo.ui.fx.notify.NoticeTimes;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tells the user what the alarms report: a card for an alarm that has gone off, one for everything that happened
 * while nobody watched, one with a way back for an alarm that was just set, and one that asks about a proposal.
 *
 * <p>A card and its alarm are confirmed together, wherever that happens: on the card, in the history or in the window
 * of the alarms. Thread-safe.</p>
 */
final class AlertNotices implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(AlertNotices.class.getName());
    /** In front of the alarm's id in the id of its notice. */
    static final String ALERT = "alert:";
    private static final String PROPOSAL = "alert-proposal:";
    private static final String MISSED = "alerts-missed";
    private static final String SET = "alert-set:";
    /** In front of the key of a reminder that only puts an alarm off; it goes once it has been seen. */
    private static final String LATER = "later:";
    /** So many of the missed ones are named on their card. */
    private static final int NAMED = 4;

    /** Shows something in passing, see {@link demo.ui.fx.notify.NoticeCenter#mention}. */
    interface Mentions {
        void mention(Notice notice, boolean stays);
    }

    /** Where a click leads. */
    interface Places {
        /** Brings on screen what the alarm is about; null when there is nothing to see. */
        Runnable of(Alert alert);

        /** Brings the list of all alarms on screen; null while there is none. */
        Runnable list();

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
    /** The cards that are up, and the alarms each of them is about. */
    private final Map<String, Set<String>> open = new LinkedHashMap<>();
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
        Set<String> shown = new HashSet<>();
        synchronized (open) {
            open.values().forEach(shown::addAll);
        }
        if (desk.all().stream().anyMatch(alert -> alert.unseen() && !shown.contains(alert.id()))) missed();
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
            else tellMore(alert);
        }
        if (late) missed();
    }

    /** The card stands at once; what takes a moment to find out comes onto it afterwards. */
    private void tellMore(Alert alert) {
        AlertReason reason = asked(alert, AlertReason.NONE, background::reason);
        Told told = told(alert, false, reason);
        asking.put(told.notice.id(), told);
        tell(told.notice.id(), Set.of(alert.id()), told.notice);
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
            LOG.log(System.Logger.Level.WARNING, "Auf der Karte fehlt etwas: " + headline(alert), failure);
            return without;
        }
    }

    /** One card for all that nobody has seen happen; a later one takes the place of the first. */
    private void missed() {
        List<Alert> all = desk.all().stream().filter(alert -> alert.unseen() && (alert.last().missed() || alert.last().time().isBefore(started)))
                .sorted(Comparator.comparing((Alert alert) -> alert.last().time()).reversed()).toList();
        if (all.isEmpty()) return;
        if (all.size() == 1) {
            tell(ALERT + all.getFirst().id(), Set.of(all.getFirst().id()), told(all.getFirst(), true, AlertReason.NONE).notice);
            return;
        }
        // Each may still have a card of its own from before; the common one takes over.
        Set<String> ids = all.stream().map(Alert::id).collect(Collectors.toCollection(TreeSet::new));
        List<String> before = new ArrayList<>();
        synchronized (open) {
            for (String id : ids) if (open.remove(ALERT + id) != null) before.add(ALERT + id);
        }
        before.forEach(notifications::settle);
        String when = away(all) ? "während du weg warst" : "während der Unterbrechung";
        List<String> lines = new ArrayList<>(all.stream().limit(NAMED).map(alert -> brief(alert) + ", " + moment(alert.last().time())).toList());
        if (all.size() > NAMED) lines.add("und " + (all.size() - NAMED) + " weitere");
        Runnable list = places.list();
        // Each apart from the next: a line that is too long for the card goes on in the one below it.
        tell(MISSED, ids, new Notice(MISSED, Notice.Kind.ALARM, all.size() + " Alarme, " + when, String.join("\n\n", lines), null, clock.instant(),
                list != null ? list : places.of(all.getFirst()))
                .saying(all.size() + " Alarme haben ausgelöst, " + when + "."));
    }

    private void tell(String id, Set<String> about, Notice notice) {
        synchronized (open) {
            open.put(id, about);
        }
        notifications.tell(notice);
    }

    private boolean away(List<Alert> alerts) {
        return alerts.stream().allMatch(alert -> alert.last().time().isBefore(started));
    }

    /** An alarm that was confirmed, deleted or answered anywhere takes its card along; that it is set is news while it is there. */
    private void changed() {
        List<String> done = new ArrayList<>();
        synchronized (open) {
            open.entrySet().removeIf(card -> {
                boolean set = card.getKey().startsWith(SET);
                boolean still = card.getValue().stream().map(desk::find).flatMap(Optional::stream)
                        .anyMatch(alert -> set || alert.unseen() || alert.proposed());
                if (!still) done.add(card.getKey());
                return !still;
            });
        }
        done.forEach(notifications::settle);
    }

    private void settled(String notice) {
        Set<String> about;
        synchronized (open) {
            about = open.remove(notice);
        }
        // A notice of an earlier run, confirmed in the history.
        if (about == null && notice.startsWith(ALERT)) about = Set.of(notice.substring(ALERT.length()));
        if (about == null || notice.startsWith(PROPOSAL) || notice.startsWith(SET)) return;
        for (String id : about) {
            Alert alert = desk.find(id).orElse(null);
            if (alert == null) continue;
            if (alert.key().startsWith(LATER) && !alert.on()) desk.remove(id);
            else if (alert.unseen()) desk.seen(id);
        }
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

    private Told told(Alert alert, boolean late, AlertReason reason) {
        AlertHit hit = alert.last();
        Spot spot = desk.view(alert.id()).map(view -> view.spot()).orElse(null);
        BigDecimal dayChange = spot == null ? null : spot.dayChange().orElse(null);
        List<String> price = late ? List.of(lateLine(alert, spot)) : priceLine(alert, spot, dayChange, reason).stream().toList();
        List<String> rest = List.of(hit.detail(), alert.note());
        int went = alert.condition().went(alert);
        String said = AlertSpeech.of(alert, dayChange, reason.spoken());
        if (late) said = (away(List.of(alert)) ? "Während du weg warst: " : "Während der Unterbrechung: ") + AlertSpeech.of(alert, null, "");
        // An executed order is good to know, but nothing to wait for the user with.
        boolean order = alert.condition() instanceof OrderCondition;
        Notice notice = new Notice(ALERT + alert.id(), order ? Notice.Kind.ORDER : Notice.Kind.ALARM, headline(alert), "", alert.instrument(), hit.time(),
                asked(alert, null, places::of)).moving(went > 0 ? Notice.Move.UP : went < 0 ? Notice.Move.DOWN : Notice.Move.NONE).saying(said);
        if (order) return new Told(notice, price, rest, "");
        List<Notice.Action> actions = new ArrayList<>();
        asked(alert, Optional.<Notice.Action>empty(), places::next).ifPresent(actions::add);
        actions.add(later(alert));
        return new Told(notice.offering(actions.toArray(Notice.Action[]::new)), price, rest, reason.line(background::german));
    }

    /** "Demo Industrie AG unter 200,00 €", "Demo Industrie AG: Gewinnmitnahme prüfen". */
    static String headline(Alert alert) {
        AlertHit hit = alert.last();
        if (alert.name().isEmpty()) return hit.headline();
        return alert.name() + (hit.sentence().startsWith(":") ? ": " : " ") + hit.headline();
    }

    /** The same for one line among several: of an executed order which one it was. */
    private static String brief(Alert alert) {
        String detail = alert.last().detail();
        return alert.condition() instanceof OrderCondition && !detail.isEmpty() && !detail.contains("\n") ? detail : headline(alert);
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
        desk.add(AlertRequest.at(when).title(alert.last().headline()).about(alert.instrument(), alert.listing()).note(alert.note()).key(what));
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
        mentions.mention(new Notice(SET + set.getFirst().id(), Notice.Kind.INFO, title, text, set.getFirst().instrument(), clock.instant(), places.list())
                .offering(Notice.Action.of("Rückgängig", () -> set.forEach(alert -> desk.remove(alert.id())))), false);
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
