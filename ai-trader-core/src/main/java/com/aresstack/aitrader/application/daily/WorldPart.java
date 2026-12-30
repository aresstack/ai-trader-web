package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * World affairs of the period: which events the news are about, where they are heading, and which industries and
 * which of the user's own securities feel it. The program's world situation has found all of that; here it is told.
 */
final class WorldPart {
    private static final int AFFAIRS = 3;
    private static final int READ = 2;
    private static final int HEADLINES = 3;
    private static final int EFFECTS = 3;

    private final DailyInputs in;
    private final Map<String, List<String>> names;
    private final PartDraft draft = new PartDraft(DailySection.WORLD);
    private int weight = 100;

    private WorldPart(DailyInputs in) {
        this.in = in;
        names = ValuePart.names(in);
    }

    static PartDraft of(DailyInputs in) {
        return new WorldPart(in).draft();
    }

    private PartDraft draft() {
        DailyInputs.World world = in.world();
        List<DailyInputs.Affair> affairs = world == null ? List.of() : world.affairs();
        for (int i = 0; i < Math.min(AFFAIRS, affairs.size()); i++) affair(affairs.get(i), i);
        if (affairs.isEmpty()) {
            boolean unread = world == null || world.reports() == 0;
            DailyFact quiet = DailyFact.of(DailySection.WORLD, unread ? "Zur Weltlage liegen " + since() + " keine Meldungen vor."
                    : "Politisch war es " + since() + " ruhig, keine Meldung betrifft die Märkte als Ganzes.", weight--);
            draft.say(unread ? quiet : quiet.from(world.reports() + " gelesene Meldungen", in.now(), "").shownIn(DailyPlace.of(DailyPlace.Window.WORLD)), 5);
        }
        return draft;
    }

    /**
     * One event. What it is comes first and stays longest, then what it does to the user's own securities and to
     * whole industries, the headline that says it best, and last what is only guessed.
     */
    private void affair(DailyInputs.Affair affair, int place) {
        boolean read = place < READ;
        boolean due = affair.occasion() != null;
        // A second event without a direction that touches nothing the user owns is the first thing to go.
        int rank = place == 0 ? 9 : due ? 7 : affair.reported() || !affair.own().isEmpty() ? 5 : 3;
        String count = affair.reports() + (affair.reports() == 1 ? " Meldung " : " Meldungen ") + since();
        DailyFact topic = draft.fact(fact(affair, (place == 0 ? "Das wichtigste Thema ist " : "Dazu kommt ") + "„" + affair.title() + "“ mit " + count + ".")
                .from("eigene Auswertung der Meldungen", in.now(), ""));
        List<DailyFact> behind = new ArrayList<>(List.of(topic));
        String text = topic.statement();
        if (!affair.course().isEmpty()) {
            DailyFact course = draft.fact(fact(affair, affair.reported() ? (affair.reports() == 1 ? "Die Meldung deutet" : "Die Meldungen deuten") + " darauf hin: " + affair.course() + "." : "Wohin es geht, ist offen.")
                    .from("eigene Auswertung der Meldungen", in.now(), ""));
            behind.add(course);
            text += " " + course.statement();
        }
        if (read) draft.line(text, behind, rank);
        // The calendar does not know what a summit brought; the headline about it says it best. The date itself only
        // explains why the event is told today, so it is the first to go when time is short.
        if (due) {
            tell(fact(affair, "Im Kalender stand dazu heute „" + affair.occasion().title() + "“.").named(List.of(affair.title(), affair.occasion().title()))
                    .from(affair.occasion().source(), null, affair.occasion().url()), read ? 6 : 0);
        }
        headlines(affair, !read ? 0 : due ? 7 : Math.max(1, rank - 4));
        own(affair, read ? rank - 1 : 0);
        effects(affair, read ? rank - 3 : 0);
    }

    private DailyFact fact(DailyInputs.Affair affair, String statement) {
        return DailyFact.of(DailySection.WORLD, affair.title(), statement, weight--).named(List.of(affair.title())).shownIn(new DailyPlace(DailyPlace.Window.WORLD, affair.id()));
    }

    /** Keeps a statement as evidence, and reads it out when it has a rank. */
    private void tell(DailyFact fact, int rank) {
        if (rank > 0) draft.say(fact, rank);
        else draft.fact(fact);
    }

    private void headlines(DailyInputs.Affair affair, int rank) {
        boolean said = false;
        for (DailyInputs.Headline headline : affair.headlines().subList(0, Math.min(HEADLINES, affair.headlines().size()))) {
            String text = headline.text().replaceAll("[.\\s]+$", "").replace("„", "").replace("“", "").replace("\"", "");
            DailyFact fact = fact(affair, "„" + text + "“" + (headline.source().isBlank() ? "" : ", meldet " + headline.source()) + ".")
                    .from(headline.source(), headline.time(), headline.url());
            // A German voice cannot read an English headline; the advisor may put it into German words.
            tell(fact, !said && headline.german() ? rank : 0);
            said |= headline.german();
        }
    }

    /** What it means for the user's own securities; those with the same reason share a sentence. */
    private void own(DailyInputs.Affair affair, int rank) {
        List<DailyInputs.Effect> left = new ArrayList<>(affair.own());
        for (int told = 0; !left.isEmpty() && told < EFFECTS; told++) {
            DailyInputs.Effect first = left.getFirst();
            List<DailyInputs.Effect> alike = left.stream().filter(effect -> effect.helps() == first.helps() && effect.reason().equals(first.reason())).toList();
            left.removeAll(alike);
            List<String> spoken = new ArrayList<>();
            List<String> called = new ArrayList<>();
            for (DailyInputs.Effect effect : alike) {
                List<String> known = called(effect);
                called.addAll(known);
                if (spoken.size() < 3) spoken.add(DailyNames.spoken(known));
            }
            String verb = affair.reported() ? spoken.size() == 1 ? "hat" : "haben" : spoken.size() == 1 ? "hätte" : "hätten";
            tell(effect(affair, first, assumed(affair, "Von deinen Werten ") + verb + " " + DailyText.list(spoken)
                    + (first.guess() ? " vermutlich " : " dadurch ") + wind(first) + ": " + first.reason()).named(called), told == 0 ? rank : 0);
        }
    }

    /** What it means for whole industries, without repeating what was just said about an own security. */
    private void effects(DailyInputs.Affair affair, int rank) {
        String told = affair.own().isEmpty() ? "" : affair.own().getFirst().reason();
        int number = 0;
        for (DailyInputs.Effect effect : affair.effects()) {
            if (number == EFFECTS) break;
            if (!told.isEmpty() && told.contains(effect.reason())) continue;
            tell(effect(affair, effect, assumed(affair, "Für ") + effect.who() + (affair.reported() ? " ist das " : " wäre das ")
                    + (effect.guess() ? "vermutlich " : "meist ") + wind(effect) + ": " + effect.reason()).named(List.of(effect.who())), number++ > 0 ? 0 : effect.guess() ? rank - 2 : rank);
        }
    }

    private DailyFact effect(DailyInputs.Affair affair, DailyInputs.Effect effect, String statement) {
        return fact(affair, statement).from(effect.source().isEmpty() ? "übliche Zusammenhänge" : effect.source(), null, effect.url());
    }

    /** Without a clear direction the consequence is told for the case the event's own words describe. */
    private static String assumed(DailyInputs.Affair affair, String start) {
        return affair.reported() || affair.course().isEmpty() ? start : "Für den Fall „" + affair.course() + "“ gilt: " + start;
    }

    private static String wind(DailyInputs.Effect effect) {
        return effect.helps() ? "Rückenwind" : "Gegenwind";
    }

    private List<String> called(DailyInputs.Effect effect) {
        for (DailyInputs.Value each : in.values()) {
            DailyInputs.Value company = each.derivative() ? each.underlying() : each;
            if (company != null && !company.isin().isEmpty() && company.isin().equals(effect.isin())) return names.getOrDefault(company.key(), DailyNames.of(company.name()));
        }
        return DailyNames.of(effect.who());
    }

    private String since() {
        return switch (in.kind()) {
            case MORNING -> in.today().getDayOfWeek() == DayOfWeek.MONDAY ? "seit Freitagabend" : "seit gestern Abend";
            case BEFORE_NEW_YORK, EVENING -> "heute";
            case WEEK -> "in dieser Woche";
        };
    }

    /** From when on a report counts the news: the evening before the last trading day ended, the day itself, or seven days. */
    static Instant start(DailyKind kind, Instant now, ZoneId zone) {
        LocalDate today = now.atZone(zone).toLocalDate();
        return switch (kind) {
            // On Monday the weekend counts too.
            case MORNING -> today.minusDays(today.getDayOfWeek() == DayOfWeek.MONDAY ? 3 : 1).atTime(18, 0).atZone(zone).toInstant();
            case BEFORE_NEW_YORK, EVENING -> today.atStartOfDay(zone).toInstant();
            case WEEK -> today.minusDays(7).atStartOfDay(zone).toInstant();
        };
    }
}
