package com.aresstack.aitrader.application.fundamentals;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The company figures a private investor meets, each found under whatever name a provider gives its
 * row, with an explanation in plain German. One place for both, so every window and every advisor
 * says the same thing about the same figure.
 */
public enum CompanyFigure {
    REVENUE("Umsatz", "Alles, was die Firma in einem Jahr eingenommen hat, vor Abzug der Kosten.",
            label -> label.startsWith("umsatz") && !label.contains("rendite") && !label.contains("je aktie")),
    GROSS_PROFIT("Bruttogewinn", "Umsatz minus die Kosten für Waren und Herstellung. Miete, Werbung und Verwaltung sind noch nicht abgezogen.",
            label -> label.contains("bruttogewinn") || label.contains("bruttoergebnis") || label.contains("rohertrag")),
    OPERATING_INCOME("Operatives Ergebnis", "Was das eigentliche Geschäft abwirft, bevor Zinsen und Steuern bezahlt sind.",
            label -> label.contains("operatives ergebnis") || label.equals("ebit") || label.contains("betriebsergebnis")),
    NET_INCOME("Jahresüberschuss", "Was am Ende des Jahres nach allen Kosten, Zinsen und Steuern übrig bleibt: der Gewinn.",
            label -> label.contains("jahresüberschuss") || label.contains("konzernergebnis") || label.equals("ergebnis")
                    || label.equals("gewinn") || label.contains("ergebnis nach steuern") || label.contains("nettogewinn")),
    EPS("Ergebnis je Aktie", "Der Gewinn der Firma geteilt durch alle Aktien: So viel hat eine einzelne Aktie im Jahr verdient.",
            label -> label.contains("je aktie") && (label.contains("ergebnis") || label.contains("gewinn"))),
    DIVIDEND("Dividende je Aktie", "Der Teil des Gewinns, den die Firma im Jahr je Aktie auszahlt.",
            label -> label.contains("dividende") && !label.contains("rendite")),
    DIVIDEND_YIELD("Dividendenrendite", "Die Dividende im Verhältnis zum Kurs, wie ein Zinssatz. 3 % heißt: Auf 1.000 Euro kommen im Jahr 30 Euro.",
            label -> label.contains("dividendenrendite")),
    PE("KGV", "Kurs-Gewinn-Verhältnis: wie viele Jahresgewinne die Aktie kostet. Bei 15 dauert es 15 Jahre, bis der heutige Gewinn "
            + "den Kaufpreis verdient hat. Niedrig ist günstig, hoch heißt, dass die Anleger mit viel Wachstum rechnen.",
            label -> label.startsWith("kgv") || label.contains("kurs-gewinn")),
    PS("KUV", "Kurs-Umsatz-Verhältnis: wie viele Jahresumsätze die ganze Firma an der Börse kostet. Hilfreich, wenn eine Firma noch "
            + "keinen Gewinn macht.",
            label -> label.startsWith("kuv") || label.contains("kurs-umsatz")),
    PB("KBV", "Kurs-Buchwert-Verhältnis: der Börsenwert im Verhältnis zum eigenen Vermögen der Firma. Unter 1 kostet die Firma "
            + "weniger, als in ihren Büchern steht.",
            label -> label.startsWith("kbv") || label.contains("kurs-buchwert")),
    EQUITY_RATIO("Eigenkapitalquote", "Welcher Teil des Vermögens der Firma selbst gehört und nicht geliehen ist. Ab etwa 30 % gilt eine "
            + "Firma als solide, Banken liegen immer viel niedriger.",
            label -> label.contains("eigenkapitalquote")),
    EQUITY("Eigenkapital", "Was der Firma gehört, wenn alle Schulden abgezogen sind.",
            label -> label.contains("eigenkapital") && !label.contains("quote") && !label.contains("rendite")),
    TOTAL_ASSETS("Bilanzsumme", "Alles, was die Firma besitzt: Gebäude, Maschinen, Vorräte, Geld und Forderungen.",
            label -> label.contains("bilanzsumme") || label.contains("gesamtvermögen")),
    DEBT("Finanzschulden", "Geliehenes Geld, für das die Firma Zinsen zahlt, etwa Kredite und Anleihen.",
            label -> label.contains("finanzschulden") || label.contains("finanzverbindlichkeiten") || label.equals("schulden")
                    || label.contains("verzinsliche schulden")),
    CASH("Liquide Mittel", "Geld, das die Firma sofort ausgeben könnte.",
            label -> label.contains("liquide mittel") || label.contains("zahlungsmittel")),
    CASH_FLOW("Operativer Cashflow", "Das Geld, das durch das laufende Geschäft wirklich in die Kasse kam. Anders als der Gewinn lässt es sich "
            + "kaum schönrechnen.",
            label -> (label.contains("cashflow") || label.contains("cash flow") || label.contains("cash-flow"))
                    && !label.contains("je aktie") && !label.contains("frei")),
    INVESTMENTS("Investitionen", "Was die Firma für neue Maschinen, Gebäude und Technik ausgegeben hat.",
            label -> label.contains("investitionen")),
    FREE_CASH_FLOW("Freier Cashflow", "Was vom eingenommenen Geld nach den Investitionen übrig bleibt, für Dividenden, Aktienrückkäufe oder Schulden.",
            label -> (label.contains("cashflow") || label.contains("cash flow") || label.contains("cash-flow")) && label.contains("frei")),
    SHARES("Aktien im Umlauf", "Wie viele Aktien es gibt. Kommen neue dazu, gehört jedem Aktionär ein kleinerer Teil der Firma.",
            label -> label.contains("aktien im umlauf") || label.contains("anzahl der aktien") || label.contains("anzahl aktien"));

    private final String label;
    private final String explanation;
    private final Predicate<String> matches;

    CompanyFigure(String label, String explanation, Predicate<String> matches) {
        this.label = label;
        this.explanation = explanation;
        this.matches = matches;
    }

    /** The usual German name. */
    public String label() {
        return label;
    }

    /** What the figure says, for someone who meets it for the first time. */
    public String explanation() {
        return explanation;
    }

    /** Whether a provider's row states this figure. */
    public boolean matches(String providerLabel) {
        return providerLabel != null && matches.test(providerLabel.strip().toLowerCase(Locale.ROOT));
    }

    /** The figure a provider's row states; empty for a row nobody explained yet. */
    public static Optional<CompanyFigure> of(String providerLabel) {
        // Yield before dividend, ratio before equity: the more specific name decides, whatever the order above.
        return Arrays.stream(values()).filter(figure -> figure.matches(providerLabel)).findFirst();
    }
}
