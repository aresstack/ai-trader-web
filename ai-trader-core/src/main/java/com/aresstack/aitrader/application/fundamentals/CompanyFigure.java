package com.aresstack.aitrader.application.fundamentals;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The company figures a private investor meets, each found under whatever name a provider gives its
 * row, with an explanation in plain German. One place for both, so every window and every advisor
 * says the same thing about the same figure. The order is the one a table lists them in.
 */
public enum CompanyFigure {
    REVENUE(Statement.EARNINGS, Form.MONEY, "Umsatz", "Alles, was die Firma in einem Jahr eingenommen hat, vor Abzug der Kosten.",
            label -> label.startsWith("umsatz") && none(label, "rendite", "je aktie", "marge", "wachstum")),
    GROSS_PROFIT(Statement.EARNINGS, Form.MONEY, "Bruttogewinn",
            "Umsatz minus die Kosten für Waren und Herstellung. Miete, Werbung und Verwaltung sind noch nicht abgezogen.",
            label -> any(label, "bruttogewinn", "bruttoergebnis", "rohertrag") && none(label, "marge", "je aktie")),
    EBITDA(Statement.EARNINGS, Form.MONEY, "EBITDA", "Gewinn vor Zinsen, Steuern und Abschreibungen. Zeigt, was das Geschäft abwirft, bevor der "
            + "Verschleiß von Maschinen und Gebäuden abgezogen ist.",
            label -> label.contains("ebitda") && none(label, "marge", "je aktie")),
    OPERATING_INCOME(Statement.EARNINGS, Form.MONEY, "Operatives Ergebnis",
            "Was das eigentliche Geschäft abwirft, bevor Zinsen und Steuern bezahlt sind. Heißt oft auch EBIT.",
            label -> any(label, "operatives ergebnis", "betriebsergebnis") || label.matches("ebit( .*)?")),
    HOLDINGS_RESULT(Statement.EARNINGS, Form.MONEY, "Beteiligungsergebnis", "Gewinn oder Verlust aus Anteilen, die die Firma an anderen Firmen hält.",
            label -> label.contains("beteiligungsergebnis")),
    INTEREST_RESULT(Statement.EARNINGS, Form.MONEY, "Zinsergebnis",
            "Eingenommene Zinsen minus bezahlte Zinsen. Ein Minus heißt: Die Firma zahlt mehr Zinsen, als sie bekommt.",
            label -> label.contains("zinsergebnis")),
    PRETAX_INCOME(Statement.EARNINGS, Form.MONEY, "Gewinn vor Steuern",
            "Was nach allen Kosten und Zinsen übrig bleibt, bevor der Staat seine Steuern bekommt. Heißt auch Ergebnis der gewöhnlichen Geschäftstätigkeit.",
            label -> any(label, "ergebnis der gew", "gewinn vor steuern", "ergebnis vor steuern", "vorsteuerergebnis") && none(label, "je aktie")),
    NET_INCOME(Statement.EARNINGS, Form.MONEY, "Jahresüberschuss", "Was am Ende des Jahres nach allen Kosten, Zinsen und Steuern übrig bleibt: der Gewinn.",
            label -> any(label, "jahresüberschuss", "konzernergebnis", "ergebnis nach steuern", "nettogewinn") && none(label, "je aktie")
                    || label.equals("ergebnis") || label.equals("gewinn")),
    EPS(Statement.EARNINGS, Form.PER_SHARE, "Ergebnis je Aktie",
            "Der Gewinn der Firma geteilt durch alle Aktien: So viel hat eine einzelne Aktie im Jahr verdient.",
            label -> label.contains("je aktie") && any(label, "ergebnis", "gewinn") && none(label, "brutto", "vor steuern", "wachstum")),
    EPS_PRETAX(Statement.EARNINGS, Form.PER_SHARE, "Ergebnis je Aktie vor Steuern", "Der Gewinn vor Steuern geteilt durch alle Aktien. Heißt auch Ergebnis je Aktie brutto.",
            label -> label.contains("je aktie") && any(label, "ergebnis", "gewinn") && any(label, "brutto", "vor steuern") && none(label, "wachstum")),
    DIVIDEND(Statement.EARNINGS, Form.PER_SHARE, "Dividende je Aktie", "Der Teil des Gewinns, den die Firma im Jahr je Aktie auszahlt.",
            label -> label.contains("dividende") && none(label, "rendite", "sonder", "vorzug", "summe", "zahlung", "wachstum")),
    PREFERRED_DIVIDEND(Statement.EARNINGS, Form.PER_SHARE, "Dividende Vorzugsaktien",
            "Dividende für Vorzugsaktien. Sie ist oft etwas höher, dafür dürfen diese Aktionäre nicht mitbestimmen.",
            label -> label.contains("dividende") && label.contains("vorzug") && none(label, "rendite")),
    SPECIAL_DIVIDEND(Statement.EARNINGS, Form.PER_SHARE, "Sonderdividende", "Eine einmalige Zahlung zusätzlich zur normalen Dividende, etwa nach einem Verkauf.",
            label -> label.contains("sonderdividende")),
    PAYOUT(Statement.EARNINGS, Form.MONEY, "Ausschüttungssumme", "So viel Geld zahlt die Firma insgesamt als Dividende an alle Aktionäre aus.",
            label -> any(label, "ausschüttungssumme", "dividendenzahlung")),
    DEPRECIATION(Statement.EARNINGS, Form.MONEY, "Abschreibungen",
            "Was Gebäude, Maschinen und Technik im Jahr an Wert verlieren. Das mindert den Gewinn, kostet in dem Jahr aber kein Geld.",
            label -> label.contains("abschreibung")),
    RESEARCH(Statement.EARNINGS, Form.MONEY, "Forschung und Entwicklung", "Was die Firma für die Entwicklung neuer Produkte ausgegeben hat.",
            label -> label.contains("forschung")),
    EMPLOYEES(Statement.EARNINGS, Form.COUNT, "Mitarbeiter", "Wie viele Menschen für die Firma arbeiten.", label -> label.contains("mitarbeiter")),

    TOTAL_ASSETS(Statement.BALANCE, Form.MONEY, "Bilanzsumme", "Alles, was die Firma besitzt: Gebäude, Maschinen, Vorräte, Geld und Forderungen.",
            label -> any(label, "bilanzsumme", "gesamtvermögen")),
    CASH(Statement.BALANCE, Form.MONEY, "Liquide Mittel", "Geld, das die Firma sofort ausgeben könnte.",
            label -> any(label, "liquide mittel", "zahlungsmittel")),
    EQUITY(Statement.BALANCE, Form.MONEY, "Eigenkapital", "Was der Firma gehört, wenn alle Schulden abgezogen sind.",
            label -> label.contains("eigenkapital") && none(label, "quote", "rendite")),
    SHARE_CAPITAL(Statement.BALANCE, Form.MONEY, "Gezeichnetes Kapital",
            "Die Einlage der Aktionäre bei der Ausgabe der Aktien. Mit dem Wert an der Börse hat sie nichts zu tun.",
            label -> any(label, "gezeichnetes kapital", "grundkapital")),
    LIABILITIES(Statement.BALANCE, Form.MONEY, "Verbindlichkeiten", "Alles, was die Firma anderen schuldet: Banken, Lieferanten, Mitarbeitern und dem Staat.",
            label -> any(label, "verbindlichkeiten", "fremdkapital") && none(label, "gegenüber", "kreditinstitut", "bank", "finanz", "quote")),
    DEBT(Statement.BALANCE, Form.MONEY, "Finanzschulden", "Geliehenes Geld, für das die Firma Zinsen zahlt, etwa Kredite und Anleihen.",
            label -> any(label, "finanzschulden", "finanzverbindlichkeiten", "verzinsliche schulden") && none(label, "netto") || label.equals("schulden")),
    BANK_DEBT(Statement.BALANCE, Form.MONEY, "Schulden bei Banken",
            "Kredite von Banken. Sie sind nur ein Teil aller Schulden. Heißen auch Verbindlichkeiten gegenüber Kreditinstituten.",
            label -> any(label, "kreditinstitut", "schulden bei banken", "bankverbindlichkeiten", "bankschulden")),
    NET_DEBT(Statement.BALANCE, Form.MONEY, "Nettoverschuldung",
            "Schulden minus das Geld, das die Firma hat. Ein Minus ist gut: Dann hat sie mehr Geld als Schulden.",
            label -> any(label, "nettoverschuldung", "nettofinanzschulden", "nettofinanzverbindlichkeiten", "nettoschulden")),
    SHARES(Statement.BALANCE, Form.COUNT, "Aktien im Umlauf", "Wie viele Aktien es gibt. Kommen neue dazu, gehört jedem Aktionär ein kleinerer Teil der Firma.",
            label -> any(label, "aktien im umlauf", "anzahl der aktien", "anzahl aktien") || label.equals("stücke")),

    CASH_FLOW(Statement.CASH, Form.MONEY, "Operativer Cashflow",
            "Das Geld, das durch das laufende Geschäft wirklich in die Kasse kam. Anders als der Gewinn lässt es sich kaum schönrechnen.",
            label -> cashFlow(label) && none(label, "je aktie", "frei", "kurs", "marge")),
    INVESTMENTS(Statement.CASH, Form.MONEY, "Investitionen", "Was die Firma für neue Maschinen, Gebäude und Technik ausgegeben hat.",
            label -> label.contains("investitionen")),
    FREE_CASH_FLOW(Statement.CASH, Form.MONEY, "Freier Cashflow",
            "Was vom eingenommenen Geld nach den Investitionen übrig bleibt, für Dividenden, Aktienrückkäufe oder Schulden.",
            label -> cashFlow(label) && label.contains("frei") && none(label, "je aktie", "kurs")),
    BUYBACKS(Statement.CASH, Form.MONEY, "Aktienrückkäufe",
            "Geld, mit dem die Firma eigene Aktien zurückgekauft hat. Danach gehört jedem Aktionär ein größerer Teil der Firma.",
            label -> any(label, "rückkäufe", "rückkauf")),
    CASH_FLOW_PER_SHARE(Statement.CASH, Form.PER_SHARE, "Cashflow je Aktie", "Das Geld, das durch das laufende Geschäft in die Kasse kam, geteilt durch alle Aktien.",
            label -> cashFlow(label) && label.contains("je aktie") && none(label, "kurs")),

    OPERATING_MARGIN(Statement.RATIOS, Form.PERCENT, "Operative Marge",
            "Wie viel von jedem eingenommenen Euro das eigentliche Geschäft abwirft, vor Zinsen und Steuern. 10 % heißt: 10 Cent je Euro.",
            label -> any(label, "operative marge", "ebit-marge", "ebitmarge")),
    PRETAX_MARGIN(Statement.RATIOS, Form.PERCENT, "Marge vor Steuern",
            "Wie viel von jedem eingenommenen Euro vor Steuern übrig bleibt. 10 % heißt: 10 Cent je Euro. Heißt auch Bruttorendite.",
            label -> any(label, "marge vor steuern", "bruttorendite", "vorsteuermarge")),
    NET_MARGIN(Statement.RATIOS, Form.PERCENT, "Marge nach Steuern",
            "Wie viel von jedem eingenommenen Euro am Ende als Gewinn übrig bleibt. 10 % heißt: 10 Cent je Euro. Heißt auch Nettomarge oder Nettorendite.",
            label -> any(label, "marge nach steuern", "nettomarge", "nettorendite", "nettoumsatzrendite")),
    EQUITY_RATIO(Statement.RATIOS, Form.PERCENT, "Eigenkapitalquote", "Welcher Teil des Vermögens der Firma selbst gehört und nicht geliehen ist. Ab etwa 30 % "
            + "gilt eine Firma als solide, Banken liegen immer viel niedriger.",
            label -> label.contains("eigenkapitalquote")),
    EQUITY_RETURN(Statement.RATIOS, Form.PERCENT, "Eigenkapitalrendite", "Wie viel Gewinn die Firma mit dem Geld ihrer Eigentümer macht. Ab etwa 15 % gilt das als gut.",
            label -> label.contains("eigenkapitalrendite")),
    GROWTH(Statement.RATIOS, Form.PERCENT, "Gewinnwachstum", "Um wie viel der Gewinn in einem Jahr wächst.", label -> label.contains("gewinnwachstum")),
    PE(Statement.RATIOS, Form.MULTIPLE, "KGV", "Kurs-Gewinn-Verhältnis: wie viele Jahresgewinne die Aktie kostet. Bei 15 dauert es 15 Jahre, bis der heutige Gewinn "
            + "den Kaufpreis verdient hat. Niedrig ist günstig, hoch heißt, dass die Anleger mit viel Wachstum rechnen.",
            label -> label.startsWith("kgv") || label.contains("kurs-gewinn")),
    PS(Statement.RATIOS, Form.MULTIPLE, "KUV", "Kurs-Umsatz-Verhältnis: wie viele Jahresumsätze die ganze Firma an der Börse kostet. Hilfreich, wenn eine Firma noch "
            + "keinen Gewinn macht.",
            label -> label.startsWith("kuv") || label.contains("kurs-umsatz")),
    PB(Statement.RATIOS, Form.MULTIPLE, "KBV", "Kurs-Buchwert-Verhältnis: der Börsenwert im Verhältnis zum eigenen Vermögen der Firma. Unter 1 kostet die Firma "
            + "weniger, als in ihren Büchern steht.",
            label -> label.startsWith("kbv") || label.contains("kurs-buchwert")),
    PCF(Statement.RATIOS, Form.MULTIPLE, "KCV", "Kurs-Cashflow-Verhältnis: wie viele Jahre die Firma bräuchte, um mit dem Geld aus dem laufenden Geschäft ihren Börsenwert "
            + "zu verdienen. Niedrig ist günstig.",
            label -> label.startsWith("kcv") || label.contains("kurs-cash")),
    DIVIDEND_YIELD(Statement.RATIOS, Form.PERCENT, "Dividendenrendite",
            "Die Dividende im Verhältnis zum Kurs, wie ein Zinssatz. 3 % heißt: Auf 1.000 Euro kommen im Jahr 30 Euro.",
            label -> label.contains("dividendenrendite")),
    MARKET_VALUE(Statement.RATIOS, Form.MONEY, "Marktkapitalisierung", "Was die ganze Firma an der Börse kostet: Kurs mal Zahl der Aktien.",
            label -> any(label, "marktkap", "börsenwert")),
    FREE_FLOAT(Statement.RATIOS, Form.PERCENT, "Streubesitz", "Der Teil der Aktien, der keinem großen Aktionär gehört und an der Börse frei gehandelt wird.",
            label -> label.contains("streubesitz"));

    /** The parts a company report is read in. */
    public enum Statement {
        EARNINGS("Gewinn und Verlust"), BALANCE("Vermögen und Schulden"), CASH("Geldfluss"), RATIOS("Kennzahlen");

        private final String label;

        Statement(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** Where a row belongs that no figure explains. */
        public static Statement of(FundamentalHistory.Group group) {
            return switch (group) {
                case EARNINGS, DIVIDEND -> EARNINGS;
                case BALANCE -> BALANCE;
                case CASH_FLOW -> CASH;
                case VALUATION, OTHER -> RATIOS;
            };
        }
    }

    /** What kind of number a figure is, and with that how it is written. */
    public enum Form {
        /** A sum in the largest fitting unit, e.g. "12,4 Mrd.". */
        MONEY,
        /** An amount for one share, to the cent. */
        PER_SHARE,
        PERCENT,
        /** So many times the profit or the sales, e.g. "14,2". */
        MULTIPLE,
        COUNT
    }

    private final Statement statement;
    private final Form form;
    private final String label;
    private final String explanation;
    private final Predicate<String> matches;

    CompanyFigure(Statement statement, Form form, String label, String explanation, Predicate<String> matches) {
        this.statement = statement;
        this.form = form;
        this.label = label;
        this.explanation = explanation;
        this.matches = matches;
    }

    public Statement statement() {
        return statement;
    }

    public Form form() {
        return form;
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
        return Arrays.stream(values()).filter(figure -> figure.matches(providerLabel)).findFirst();
    }

    private static boolean any(String label, String... parts) {
        return Arrays.stream(parts).anyMatch(label::contains);
    }

    private static boolean none(String label, String... parts) {
        return !any(label, parts);
    }

    private static boolean cashFlow(String label) {
        return any(label, "cashflow", "cash flow", "cash-flow");
    }
}
