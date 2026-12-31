package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertHit;
import com.aresstack.aitrader.domain.alerts.AlertText;
import demo.ui.fx.notify.NoticeTimes;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** How an alarm stands, in the words the list, the watchlist and the advisors share. */
final class AlertWords {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    /** So many securities of a list are named with how far they are. */
    private static final int NEAREST = 5;

    private AlertWords() {
    }

    /** In few words: "noch 1,2 %", "11:32 zu 98,40 €", "gestern 15:42", "wartet auf Kurse", "aus". */
    static String stand(AlertView view, Instant now, ZoneId zone) {
        String way = way(view);
        return switch (view.state()) {
            case FRESH -> hit(view, now, zone);
            // The mark stands beside it, and the price of that moment in the tooltip.
            case DONE -> view.alert().last() == null ? view.state().label() : NoticeTimes.moment(view.alert().last().time(), now, zone);
            case PROPOSED, OFF, EXPIRED -> view.state().label();
            case ARMED -> way.isEmpty() ? "beobachtet" : way;
            // The way says more than that the venue is closed; the symbol in front shows that it waits.
            case WAITING -> way.isEmpty() ? view.waiting() : way;
        };
    }

    /** How far it still is; for a whole list as far as the nearest of its securities, which is named elsewhere. */
    private static String way(AlertView view) {
        if (view.distance() == null) return "";
        return next(view).map(part -> part.distance().text()).orElse(view.distance().text());
    }

    /** Of a whole list the security that is nearest. */
    static Optional<AlertView> next(AlertView view) {
        return view.parts().stream().filter(part -> part.distance() != null).findFirst();
    }

    /** "11:32 zu 98,40 €"; for one without a price only the time. */
    static String hit(AlertView view, Instant now, ZoneId zone) {
        AlertHit hit = view.alert().last();
        if (hit == null) return "";
        String when = NoticeTimes.moment(hit.time(), now, zone);
        return hit.price() == null ? when : when + " zu " + AlertText.price(hit.price(), followed(view));
    }

    /** The money its price is in: for a knock-out product that of the underlying. */
    static String followed(AlertView view) {
        return view.follows() != null && !view.follows().currency().isBlank() ? view.follows().currency() : view.alert().currency();
    }

    /** What a click on the symbol does, behind what the symbol means. */
    static String symbol(AlertView view) {
        return switch (view.state()) {
            case FRESH -> "Ausgelöst\nKlick: gesehen";
            case PROPOSED -> "Vorschlag" + (view.alert().by().isEmpty() ? "" : " von " + view.alert().by()) + "\nKlick: setzen";
            case ARMED -> "Wird beobachtet\nKlick: ausschalten";
            case WAITING -> "Wartet: " + view.waiting() + "\nKlick: ausschalten";
            case DONE -> view.alert().partOf().isEmpty() ? "Erledigt\nKlick: wieder einschalten" : "Ausgelöst und gesehen";
            case OFF -> "Aus\nKlick: einschalten";
            case EXPIRED -> "Abgelaufen\nKlick: ohne Ende einschalten";
        };
    }

    /** Everything there is to know about it, one thing a line. */
    static String all(AlertView view, Instant now, ZoneId zone) {
        Alert alert = said(view, now, zone);
        List<String> lines = new ArrayList<>();
        lines.add(alert.line());
        AlertHit hit = alert.last();
        if (hit != null) {
            boolean over = view.state() == AlertView.State.FRESH || view.state() == AlertView.State.DONE;
            lines.add((over ? "Ausgelöst " : "Zuletzt ausgelöst ") + hit(view, now, zone) + (hit.missed() ? ", nachträglich festgestellt" : ""));
            if (over && !hit.headline().isEmpty() && !hit.headline().equals(alert.text())) lines.add(hit.headline());
            if (over && !hit.detail().isEmpty()) lines.add(hit.detail());
        }
        if (view.state() == AlertView.State.WAITING) lines.add("Wartet: " + view.waiting());
        if (!view.parts().isEmpty()) lines.addAll(nearest(view));
        if (view.state() == AlertView.State.PROPOSED) lines.add("Zählt erst, wenn du zustimmst");
        if (alert.repeating()) lines.add("Meldet jedes Mal");
        if (alert.until() != null) lines.add((view.state() == AlertView.State.EXPIRED ? "Galt bis " : "Gilt bis ") + until(alert, zone));
        if (!alert.note().isEmpty()) lines.add("Notiz: " + alert.note());
        lines.add(set(alert, now, zone));
        return String.join("\n", lines);
    }

    /** What it reported on an earlier day was not "heute". */
    private static Alert said(AlertView view, Instant now, ZoneId zone) {
        return view.alert().on(LocalDate.ofInstant(now, zone), zone);
    }

    /** Of a whole list the securities that are nearest, and which ones are not being watched. */
    private static List<String> nearest(AlertView view) {
        List<String> lines = new ArrayList<>();
        List<AlertView> near = view.parts().stream().filter(part -> part.distance() != null).limit(NEAREST).toList();
        near.forEach(part -> lines.add(part.alert().name() + " " + part.distance().text()));
        int rest = view.parts().size() - near.size();
        if (!near.isEmpty() && rest > 0) lines.add("und " + rest + (rest == 1 ? " weiterer Wert" : " weitere Werte"));
        if (view.state() == AlertView.State.ARMED && !view.waiting().isEmpty()) lines.add("Nicht alle werden beobachtet, " + view.waiting());
        return lines;
    }

    /** The same in one line, for an advisor who speaks about the user instead of to them, with the price it follows. */
    static String told(AlertView view, Instant now, ZoneId zone) {
        Alert alert = said(view, now, zone);
        // Which securities of a list are how near is told further on.
        String way = view.distance() == null || !view.parts().isEmpty() ? "" : ", " + view.distance().text();
        List<String> parts = new ArrayList<>();
        parts.add(alert.line());
        parts.add(switch (view.state()) {
            case FRESH -> "ausgelöst, vom Nutzer noch nicht gesehen";
            case PROPOSED -> "vorgeschlagen, zählt erst mit dem Ja des Nutzers";
            case ARMED -> "wird beobachtet" + way;
            case WAITING -> "wartet, weil: " + view.waiting() + way;
            case DONE -> "erledigt";
            case OFF -> "ausgeschaltet";
            case EXPIRED -> "abgelaufen";
        });
        AlertHit hit = alert.last();
        if (hit != null) {
            parts.add("ausgelöst " + hit(view, now, zone) + (hit.missed() ? " in der Abwesenheit des Nutzers" : "")
                    + (hit.headline().isEmpty() || hit.headline().equals(alert.text()) ? "" : ": " + hit.headline()) + (hit.detail().isEmpty() ? "" : ", " + hit.detail().replace("\n", "; ")));
        }
        if (!view.parts().isEmpty()) parts.add("gilt für " + view.parts().size() + (view.parts().size() == 1 ? " Wert, " : " Werte, am nächsten dran: ") + String.join(", ", nearest(view)));
        if (view.spot() != null && view.follows() != null) {
            boolean other = alert.instrument() != null && !view.follows().instrumentId().equals(alert.instrument().id());
            parts.add("Kurs" + (other ? " des Basiswerts " : " ") + AlertText.price(view.spot().price(), followed(view)) + " an " + view.follows().venue() + ", "
                    + NoticeTimes.moment(view.spot().time(), now, zone));
        }
        parts.add(alert.repeating() ? "meldet jedes Mal" : "meldet einmal");
        if (alert.until() != null) parts.add("bis " + until(alert, zone));
        if (!alert.note().isEmpty()) parts.add("Notiz: " + alert.note().replaceAll("\\s+", " "));
        parts.add(set(alert, now, zone).replaceFirst("^G", "g").replaceFirst("^V", "v"));
        return String.join(" · ", parts);
    }

    /** "Gesetzt gestern 10:15 von Handelsideen bei 101,20 €". */
    private static String set(Alert alert, Instant now, ZoneId zone) {
        String said = (alert.proposed() ? "Vorgeschlagen " : "Gesetzt ") + NoticeTimes.moment(alert.created(), now, zone);
        if (!alert.by().isEmpty()) said += " von " + alert.by();
        // Of a product that follows another security the price kept is that one's.
        boolean own = Objects.equals(alert.condition().follows(alert), alert.listing());
        return alert.createdPrice() == null || !own ? said : said + " bei " + AlertText.price(alert.createdPrice(), alert.currency());
    }

    /** The last day it counts. */
    static String until(Alert alert, ZoneId zone) {
        return alert.until() == null ? "" : DAY.format(alert.until().minusNanos(1).atZone(zone));
    }
}
