package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertReason;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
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
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tells the user what the alarms report: a card for an alarm that has gone off, one for everything that happened
 * while nobody watched, one with a way back for an alarm that was just set, and one that asks about a proposal.
 *
 * <p>A card and its alarm are confirmed together, wherever that happens: on the card, in the history or in the window
 * of the alarms. Thread-safe.</p>
 */
final class AlertNotices implements AutoCloseable {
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

    private final AlertDesk desk;
    private final Notifications notifications;
    private final Mentions mentions;
    private final Places places;
    private final Function<Instrument, AlertReason> reasons;
    private final Clock clock;
    private final List<Subscription> subscriptions = new ArrayList<>();
    /** The cards that are up, and the alarms each of them is about. */
    private final Map<String, Set<String>> open = new LinkedHashMap<>();
    private final Instant started;

    /**
     * @param reasons what the price has moved for, see {@link AlertReason}
     * @param clock   the program's time in the user's zone
     */
    AlertNotices(AlertDesk desk, Notifications notifications, Mentions mentions, Places places, Function<Instrument, AlertReason> reasons,
                 Clock clock) {
        this.desk = desk;
        this.notifications = notifications;
        this.mentions = mentions;
        this.places = places;
        this.reasons = reasons;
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
            else tell(ALERT + alert.id(), Set.of(alert.id()), notice(alert, false));
        }
        if (late) missed();
    }

    /** One card for all that nobody has seen happen; a later one takes the place of the first. */
    private void missed() {
        List<Alert> all = desk.all().stream().filter(alert -> alert.unseen() && (alert.last().missed() || alert.last().time().isBefore(started)))
                .sorted(Comparator.comparing((Alert alert) -> alert.last().time()).reversed()).toList();
        if (all.isEmpty()) return;
        if (all.size() == 1) {
            tell(ALERT + all.getFirst().id(), Set.of(all.getFirst().id()), notice(all.getFirst(), true));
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
        List<String> lines = new ArrayList<>(all.stream().limit(NAMED).map(alert -> headline(alert) + ", " + moment(alert.last().time())).toList());
        if (all.size() > NAMED) lines.add("und " + (all.size() - NAMED) + " weitere");
        Runnable list = places.list();
        tell(MISSED, ids, new Notice(MISSED, Notice.Kind.ALARM, all.size() + " Alarme, " + when, String.join("\n", lines), null, clock.instant(),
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

    private Notice notice(Alert alert, boolean late) {
        AlertHit hit = alert.last();
        Spot spot = desk.view(alert.id()).map(view -> view.spot()).orElse(null);
        BigDecimal dayChange = spot == null ? null : spot.dayChange().orElse(null);
        AlertReason reason = late ? AlertReason.NONE : reasons.apply(alert.instrument());
        List<String> lines = new ArrayList<>();
        if (late) lines.add(lateLine(alert, spot));
        else priceLine(alert, spot, dayChange, reason).ifPresent(lines::add);
        if (!hit.detail().isEmpty()) lines.add(hit.detail());
        if (!alert.note().isEmpty()) lines.add(alert.note());
        int went = alert.condition().went(alert);
        String said = AlertSpeech.of(alert, dayChange, reason.spoken());
        if (late) said = (away(List.of(alert)) ? "Während du weg warst: " : "Während der Unterbrechung: ") + AlertSpeech.of(alert, null, "");
        // An executed order is good to know, but nothing to wait for the user with.
        boolean order = alert.condition() instanceof OrderCondition;
        Notice notice = new Notice(ALERT + alert.id(), order ? Notice.Kind.ORDER : Notice.Kind.ALARM, headline(alert), String.join("\n", lines),
                alert.instrument(), hit.time(), places.of(alert)).moving(went > 0 ? Notice.Move.UP : went < 0 ? Notice.Move.DOWN : Notice.Move.NONE).saying(said);
        if (order) return notice;
        return places.next(alert).map(next -> notice.offering(next, later(alert))).orElseGet(() -> notice.offering(later(alert)));
    }

    /** "Demo Industrie AG unter 200,00 €", "Demo Industrie AG: Gewinnmitnahme prüfen". */
    static String headline(Alert alert) {
        AlertHit hit = alert.last();
        if (alert.name().isEmpty()) return hit.headline();
        return alert.name() + (hit.sentence().startsWith(":") ? ": " : " ") + hit.headline();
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
        return Character.isDigit(moment.charAt(0)) && !moment.contains(" ") ? moment + " Uhr" : moment;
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
