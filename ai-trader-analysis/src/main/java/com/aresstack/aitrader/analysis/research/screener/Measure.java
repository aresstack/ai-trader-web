package com.aresstack.aitrader.analysis.research.screener;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * A number every share has or could have: from its daily bars, from the company's reports, from the comparison with its
 * sector or from the calendar. The words are the ones the user reads, {@link #id()} is what is stored and what the
 * advisors write.
 */
public enum Measure {
    PRICE(Group.PRICE, Unit.PRICE, "Kurs", "Der letzte Kurs an der Heimatbörse."),
    CHANGE(Group.PRICE, Unit.PERCENT, "Veränderung am Tag", "Der letzte Kurs gegen den Schluss des Handelstags davor."),
    CHANGE_WEEK(Group.PRICE, Unit.PERCENT, "Veränderung in einer Woche", "Gegen den Schluss vor fünf Handelstagen."),
    CHANGE_MONTH(Group.PRICE, Unit.PERCENT, "Veränderung in einem Monat", "Gegen den Schluss vor 21 Handelstagen."),
    CHANGE_QUARTER(Group.PRICE, Unit.PERCENT, "Veränderung in drei Monaten", "Gegen den Schluss vor 63 Handelstagen."),
    CHANGE_YEAR(Group.PRICE, Unit.PERCENT, "Veränderung in einem Jahr", "Gegen den Schluss vor 252 Handelstagen."),
    GAP(Group.PRICE, Unit.PERCENT, "Kurssprung zur Eröffnung", "Die Eröffnung gegen den Schluss des Handelstags davor."),
    FROM_HIGH(Group.PRICE, Unit.PERCENT, "Abstand zum Hoch der letzten drei Monate", "Minus 10 heißt: 10 % unter dem höchsten Schlusskurs der letzten 63 Handelstage."),
    FROM_YEAR_HIGH(Group.PRICE, Unit.PERCENT, "Abstand zum Jahreshoch", "Minus 10 heißt: 10 % unter dem höchsten Kurs der letzten zwölf Monate."),
    FROM_YEAR_LOW(Group.PRICE, Unit.PERCENT, "Abstand zum Jahrestief", "5 heißt: 5 % über dem tiefsten Kurs der letzten zwölf Monate."),
    DAYS_SINCE_YEAR_HIGH(Group.PRICE, Unit.DAYS, "Tage seit dem Jahreshoch", "Handelstage seit dem höchsten Kurs der letzten zwölf Monate; 0 heißt: heute."),
    DAYS_SINCE_YEAR_LOW(Group.PRICE, Unit.DAYS, "Tage seit dem Jahrestief", "Handelstage seit dem tiefsten Kurs der letzten zwölf Monate; 0 heißt: heute."),
    FALLING_DAYS(Group.PRICE, Unit.DAYS, "Verlusttage in Folge", "So viele Handelstage hintereinander schloss die Aktie tiefer."),
    RISING_DAYS(Group.PRICE, Unit.DAYS, "Gewinntage in Folge", "So viele Handelstage hintereinander schloss die Aktie höher."),
    DAY_RANGE(Group.PRICE, Unit.PERCENT, "Übliche Tagesspanne", "Wie weit der Kurs an einem gewöhnlichen Tag läuft (ATR der letzten 14 Tage in Prozent des Kurses)."),

    VOLUME_RATIO(Group.VOLUME, Unit.TIMES, "Umsatz gegenüber üblich", "Gehandelte Stücke des Tages durch den Durchschnitt der drei Monate davor; 2,5 heißt: zweieinhalbmal so viel. Während des Handels auf den ganzen Tag hochgerechnet."),
    TURNOVER(Group.VOLUME, Unit.MILLIONS, "Handelsumsatz je Tag", "Durchschnitt der letzten 21 Handelstage in Millionen, in der Währung der Heimatbörse."),
    VOLUME(Group.VOLUME, Unit.COUNT, "Gehandelte Stücke am Tag", "An der Heimatbörse."),

    AGAINST_SECTOR(Group.COMPARISON, Unit.POINTS, "Vorsprung vor der Branche am Tag", "Veränderung der Aktie minus Veränderung ihrer Branche in diesem Markt, in Prozentpunkten."),
    AGAINST_SECTOR_WEEK(Group.COMPARISON, Unit.POINTS, "Vorsprung vor der Branche in einer Woche", "Wie „am Tag“, über fünf Handelstage."),
    AGAINST_SECTOR_MONTH(Group.COMPARISON, Unit.POINTS, "Vorsprung vor der Branche in einem Monat", "Wie „am Tag“, über 21 Handelstage."),
    AGAINST_MARKET(Group.COMPARISON, Unit.POINTS, "Vorsprung vor dem Markt am Tag", "Veränderung der Aktie minus Veränderung aller Aktien dieses Marktes, in Prozentpunkten."),
    AGAINST_MARKET_MONTH(Group.COMPARISON, Unit.POINTS, "Vorsprung vor dem Markt in einem Monat", "Wie „am Tag“, über 21 Handelstage."),

    MARKET_CAP(Group.COMPANY, Unit.BILLIONS, "Börsenwert", "Alle Aktien zum aktuellen Kurs, in Milliarden."),
    PE(Group.COMPANY, Unit.NUMBER, "KGV", "Kurs-Gewinn-Verhältnis: Börsenwert durch den Gewinn der letzten zwölf Monate. Ohne Gewinn gibt es keins."),
    PS(Group.COMPANY, Unit.NUMBER, "KUV", "Kurs-Umsatz-Verhältnis: Börsenwert durch den Umsatz der letzten zwölf Monate."),
    PB(Group.COMPANY, Unit.NUMBER, "KBV", "Kurs-Buchwert-Verhältnis: Börsenwert durch das Eigenkapital."),
    DIVIDEND_YIELD(Group.COMPANY, Unit.PERCENT, "Dividendenrendite", "Dividenden der letzten zwölf Monate in Prozent des Kurses."),
    REVENUE_GROWTH(Group.COMPANY, Unit.PERCENT, "Umsatzwachstum", "Umsatz des letzten Quartals gegen dasselbe Quartal des Vorjahres."),
    PROFIT_GROWTH(Group.COMPANY, Unit.PERCENT, "Gewinnwachstum", "Gewinn des letzten Quartals gegen dasselbe Quartal des Vorjahres."),
    MARGIN(Group.COMPANY, Unit.PERCENT, "Gewinnspanne", "Was vom Umsatz der letzten zwölf Monate als Gewinn übrig blieb."),

    EARNINGS_IN(Group.DATES, Unit.DAYS, "Tage bis zu den Quartalszahlen", "Kalendertage bis zum nächsten bekannten Termin; 0 heißt: heute.");

    /** How the measures are sorted where one is chosen. */
    public enum Group {
        PRICE("Kurs"), VOLUME("Handel"), COMPARISON("Vergleich"), COMPANY("Unternehmen"), DATES("Termine");

        private final String label;

        Group(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** What the number means. */
    public enum Unit {
        /** An amount in the share's currency. */
        PRICE,
        PERCENT,
        /** Percentage points. */
        POINTS,
        /** "2,5-mal so viel". */
        TIMES,
        NUMBER,
        DAYS,
        COUNT,
        /** Millions of the share's currency. */
        MILLIONS,
        /** Billions of the share's currency. */
        BILLIONS
    }

    private static final Set<Measure> SIGNED = EnumSet.of(CHANGE, CHANGE_WEEK, CHANGE_MONTH, CHANGE_QUARTER, CHANGE_YEAR, GAP,
            FROM_HIGH, FROM_YEAR_HIGH, FROM_YEAR_LOW, REVENUE_GROWTH, PROFIT_GROWTH);

    private final Group group;
    private final Unit unit;
    private final String label;
    private final String help;

    Measure(Group group, Unit unit, String label, String help) {
        this.group = group;
        this.unit = unit;
        this.label = label;
        this.help = help;
    }

    /** Stored and written by advisors, e.g. {@code from_year_low}. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public Group group() {
        return group;
    }

    public Unit unit() {
        return unit;
    }

    public String label() {
        return label;
    }

    /** What the number says, in one or two sentences. */
    public String help() {
        return help;
    }

    /** Whether the number says "more or less than before" and is therefore always read with its sign. */
    public boolean signed() {
        return unit == Unit.POINTS || SIGNED.contains(this);
    }

    public static Optional<Measure> of(String id) {
        String wanted = id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(measure -> measure.id().equals(wanted)).findFirst();
    }

    public static List<Measure> of(Group group) {
        return Arrays.stream(values()).filter(measure -> measure.group == group).toList();
    }
}
