package com.aresstack.aitrader.application.volatility;

import com.aresstack.aitrader.application.volatility.VolatilityPicture.Own;
import com.aresstack.aitrader.domain.statistics.VolatilityComparison;
import com.aresstack.aitrader.domain.statistics.VolatilityPoint;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.StringJoiner;

/** Puts a {@link VolatilityPicture} into words, the same ones for the window and the advisors. */
public final class VolatilityText {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM., HH:mm 'Uhr'").withZone(ZONE);
    private static final double RESTLESS = 0.8, CALM = 0.2;

    private VolatilityText() {
    }

    /** The one thing to know; empty while nothing can be said. */
    public static String headline(VolatilityPicture picture) {
        if (picture.own().filter(Own::dear).isPresent()) return "Dieser Schein ist teurer als vergleichbare.";
        if (picture.comparison().isPresent()) {
            return switch (picture.comparison().get().level()) {
                case DEAR -> "Optionsscheine sind gerade teuer.";
                case CHEAP -> "Optionsscheine sind gerade günstig.";
                case USUAL -> "Optionsscheine kosten so viel wie üblich.";
            };
        }
        OptionalDouble rank = picture.rank();
        if (rank.isEmpty()) return "";
        return rank.getAsDouble() >= RESTLESS ? "Der Kurs schwankt stärker als sonst."
                : rank.getAsDouble() <= CALM ? "Der Kurs schwankt weniger als sonst." : "Der Kurs schwankt wie üblich.";
    }

    /** Why the headline says so and what follows from it. */
    public static String reason(VolatilityPicture picture) {
        StringJoiner text = new StringJoiner("\n\n");
        picture.own().filter(Own::dear).ifPresent(own -> text.add("In seinem Preis stecken " + percent(own.volatility()) + " Schwankung im Jahr, bei vergleichbaren Scheinen sind es "
                + percent(own.peers().orElseThrow()) + "."));
        picture.comparison().ifPresent(comparison -> {
            text.add("Der Markt rechnet mit " + percent(comparison.implied()) + " Schwankung im Jahr. In den letzten zwölf Monaten waren es über ähnlich lange Zeiträume meist "
                    + percent(comparison.span().usual()) + ", selten mehr als " + percent(comparison.span().wild()) + ".");
            if (comparison.level() == VolatilityComparison.Level.DEAR) text.add("Geht die Erwartung zurück, verliert ein Schein an Wert, auch wenn der Kurs steigt.");
            if (comparison.level() == VolatilityComparison.Level.CHEAP) text.add("Nimmt die Erwartung zu, gewinnt ein Schein an Wert, auch ohne dass sich der Kurs bewegt.");
        });
        return text.toString();
    }

    /** Where the expected figure comes from. */
    public static String basis(ExpectedVolatility expected) {
        return expected.basis() == ExpectedVolatility.Basis.INDEX ? expected.source() : "aus " + expected.products() + " Scheinen";
    }

    /** The same in full sentences. */
    public static String origin(ExpectedVolatility expected) {
        if (expected.basis() == ExpectedVolatility.Basis.INDEX) {
            return expected.source() + ": die Schwankung, die Händler für die nächsten " + expected.days() + " Tage erwarten, auf ein Jahr gerechnet. Stand "
                    + TIME.format(expected.at()) + ".";
        }
        return "Womit der Markt rechnet, auf ein Jahr gerechnet. Ermittelt aus den Preisen von " + expected.products() + " Optionsscheinen nahe am Kurs"
                + (expected.issuers() > 1 ? " von " + expected.issuers() + " Emittenten" : "") + " mit etwa " + expected.days() + " Tagen Laufzeit. "
                + "Darin steckt auch der Aufschlag der Emittenten, die Zahl liegt also etwas zu hoch. Stand " + TIME.format(expected.at()) + ".";
    }

    /** Where today lies between calm and restless. */
    public static String standing(VolatilityPicture picture) {
        OptionalDouble rank = picture.rank();
        if (rank.isEmpty()) return "";
        return (picture.rankedByExpected() ? "Erwartet wird mehr Schwankung als an " : "Die letzten Wochen waren unruhiger als ")
                + Math.round(rank.getAsDouble() * 100) + (picture.rankedByExpected() ? " % der Tage des letzten Jahres." : " % des letzten Jahres.");
    }

    public static String usualDay(VolatilityPicture picture) {
        if (picture.usualDay().isEmpty()) return "";
        String share = String.format(Locale.GERMANY, "±%.1f %%", picture.usualDay().getAsDouble() * 100);
        if (picture.usualDayAmount().isEmpty() || picture.subject().isIndex() && picture.currency().isBlank()) return share;
        double amount = picture.usualDayAmount().getAsDouble();
        String unit = switch (picture.subject().isIndex() ? "PKT" : picture.currency().toUpperCase(Locale.ROOT)) {
            case "EUR" -> "€";
            case "USD" -> "$";
            case "PKT", "PTS", "XXP" -> "Pkt.";
            default -> picture.currency();
        };
        return share + " · " + String.format(Locale.GERMANY, amount >= 100 ? "%,.0f" : "%,.2f", amount) + (unit.isBlank() ? "" : " " + unit);
    }

    public static String percent(double fraction) {
        return Math.round(fraction * 100) + " %";
    }

    /** Everything, for an advisor. */
    public static String all(VolatilityPicture picture) {
        StringJoiner text = new StringJoiner("\n");
        boolean warrant = !picture.subject().id().equals(picture.instrument().id());
        text.add("Schwankung (Volatilität) von " + picture.subject().name() + (warrant ? ", gefragt über " + picture.instrument().name() : "") + ", in Prozent pro Jahr.");
        picture.expected().ifPresent(now -> text.add("Erwartet: " + percent(now.value()) + ". " + origin(now)));
        if (picture.expected().isEmpty()) text.add("Erwartet: nicht bekannt, es gibt keinen Volatilitätsindex und zu wenige passende Optionsscheine.");
        picture.actual().ifPresent(past -> {
            VolatilityProfile.Span month = past.spans().get(0);
            text.add("Tatsächlich in den letzten " + month.sessions() + " Handelstagen: " + percent(month.recent()) + ", Stand Tagesschluss " + DAY.format(past.asOf())
                    + (month.comparable() ? ". In den letzten zwölf Monaten meist " + percent(month.usual()) + ", je ein Zehntel der Zeit unter " + percent(month.calm())
                    + " und über " + percent(month.wild()) + "." : "."));
        });
        if (picture.actual().isEmpty()) text.add("Tatsächlich: nicht bekannt, es gibt zu wenige Tageskurse.");
        for (String line : new String[]{headline(picture), reason(picture).replace("\n\n", " "), standing(picture)}) if (!line.isEmpty()) text.add(line);
        if (!usualDay(picture).isEmpty()) text.add("Übliche Bewegung an einem Tag: " + usualDay(picture) + ".");
        picture.own().ifPresent(own -> text.add("Im Preis dieses Scheins stecken " + percent(own.volatility())
                + (own.peers().isPresent() ? ", in vergleichbaren " + percent(own.peers().getAsDouble()) + "." : "; vergleichbare Scheine sind nicht bekannt.")));
        if (!picture.expectedCourse().isEmpty()) {
            VolatilityPoint first = picture.expectedCourse().get(0);
            text.add("Verlauf der erwarteten Schwankung bekannt seit " + DAY.format(first.day()) + ", damals " + percent(first.volatility()) + ".");
        }
        return text.toString();
    }
}
