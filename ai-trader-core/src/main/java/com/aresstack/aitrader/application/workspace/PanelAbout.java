package com.aresstack.aitrader.application.workspace;

import java.util.List;

/**
 * What a window is for, in one sentence for someone who has never opened it, and other words people look for
 * it with. The menus show the sentence as a tooltip, the search finds the window by all of it. The switch has
 * no default, so a new window cannot be added without its sentence.
 *
 * @param sentence one plain sentence
 * @param words    other names for the window or for what is in it
 */
public record PanelAbout(String sentence, List<String> words) {
    public PanelAbout {
        words = List.copyOf(words);
    }

    public static PanelAbout of(PanelKind kind) {
        return switch (kind) {
            case CHART -> about("Zeigt den Verlauf eines Kurses, mit Linien, Mustern und eigenen Zeichnungen.",
                    "Kursverlauf", "Kerzen", "Diagramm", "Technische Analyse");
            case QUOTE -> about("Was ein Wert gerade kostet: Geld, Brief und Spanne, wo der Kurs im Tag und im Jahr steht und ob viel gehandelt wird.",
                    "Kurs", "Preis", "Geld", "Brief", "Realtime", "Spanne", "52 Wochen", "Volumen", "Tageshoch", "Tagestief", "Kursquellen", "Verzögerung");
            case NEWS -> about("Nachrichten zum gewählten Wert, zum ganzen Markt und zu Themen, die du verfolgst.", "News", "Meldungen", "Schlagzeilen",
                    "Abo", "Abos", "RSS", "Feeds", "Google News");
            case PORTFOLIO -> about("Dein Depot: was du hältst, was es wert ist und was es gebracht hat, dazu deine Orders.",
                    "Bestand", "Wertpapiere", "Konto", "Gewinn", "Verlust", "Portfolio");
            case WATCHLIST -> about("Deine Merkliste mit den Kursen von jetzt.", "Merkliste", "Beobachtungsliste", "Favoriten");
            case SEARCH -> about("Findet Aktien, Indizes, Fonds und Währungen nach Name, Kürzel, WKN oder ISIN.",
                    "Instrument", "Wertpapier finden", "WKN", "ISIN");
            case ORDER -> about("Bereitet einen Kauf oder Verkauf vor und rechnet die Kosten aus.", "Kaufen", "Verkaufen", "Orderticket", "Ordermaske");
            case ASSISTANT -> about("Frag die Berater: Sie sehen, was gerade offen ist, und können es dir zeigen.",
                    "Berater", "KI", "Chat", "Claude", "ChatGPT", "Assistent");
            case ORDERS -> about("Deine offenen und ausgeführten Orders.", "Orderbuch", "Aufträge");
            case TIMEFRAMES -> about("Derselbe Wert in mehreren Zeiträumen nebeneinander.", "Zeitebenen", "Zeiträume");
            case TODAY -> about("Dein Tag auf einer Seite: der Markt, deine Werte, was sich bewegt hat und was ansteht.",
                    "Startseite", "Übersicht", "Tagesüberblick");
            case INDICES -> about("Indizes wie DAX und Nasdaq mit ihren Mitgliedern, Gewinnern und Verlierern.",
                    "Indizes", "DAX", "Nasdaq", "Gewinner", "Verlierer", "Börse");
            case EXCHANGES -> about("Vergleicht die Kurse eines Werts an allen Börsen.", "Handelsplätze", "Xetra", "Tradegate", "Spanne", "Spread");
            case TIME_AND_SALES -> about("Wer gerade kauft und verkauft: jeder einzelne Handel, große hervorgehoben.", "Umsätze", "Ticks", "Trades", "Abschlüsse");
            case DEPTH -> about("Das Orderbuch: wie viele Stück zu welchem Kurs gesucht und angeboten werden.", "Orderbuch", "Level 2", "Geld und Brief");
            case VOLATILITY -> about("Wie stark der Kurs schwankt, womit der Markt rechnet und ob Optionsscheine gerade teuer sind.",
                    "Vola", "Schwankung", "VIX", "VDAX", "Implizite Volatilität", "Risiko");
            case COMPANY -> about("Was die Firma macht, verdient und ausschüttet, und was für die nächsten Jahre erwartet wird.",
                    "Firma", "Profil", "Bilanz", "Prognose", "Dividende", "Fundamentaldaten", "Vorstand", "Aktionäre");
            case ANALYSTS -> about("Wer zum Kaufen, Halten oder Verkaufen rät, mit Kursziel, Begründung und Trefferquote.",
                    "Kursziel", "Empfehlung", "Rating", "Einstufung", "Analysen");
            case FUNDAMENTAL_CHART -> about("Wie weit der Kurs in einer Woche bis fünf Jahren gekommen ist, dazu Umsatz und Gewinn als Chart.",
                    "Kennzahlen-Chart", "Performance", "Umsatz", "Gewinn", "KGV", "Geschäftszahlen");
            case WARRANTS -> about("Findet Optionsscheine zu einer Aktie oder einem Index.", "Call", "Put", "Hebel", "Derivate", "Scheine");
            case CERTIFICATES -> about("Findet Zertifikate zu einer Aktie oder einem Index.", "Knock-out", "Turbo", "Discount", "Bonus", "Derivate");
            case TRADE_PLAN -> about("Hält fest, warum du einen Handel eingehst und wann du wieder aussteigst.", "Plan", "Stopp", "Ziel", "Risiko");
            case PRODUCT_COMPARISON -> about("Stellt bis zu fünf Optionsscheine und Zertifikate nebeneinander und sagt, welches wofür am besten ist.",
                    "Vergleich", "Szenario", "Optionsscheine vergleichen", "Zertifikate vergleichen");
            case POSITIONS -> about("Behält im Auge, was du hältst: Plan, Grenzen und Zeichen zum Ausstieg.", "Überwachung", "Ausstieg", "Limits");
            case STRATEGIES -> about("Feste Regeln für Kauf und Verkauf, geprüft an früheren Kursen.", "Backtest", "Handelssystem", "Regeln", "Signale");
            case EVALUATION -> about("Was eine Strategie an einer Aktie in Euro gebracht hätte, und was ein anderer Stopp oder ein anderes Ziel geändert hätte.",
                    "Rücktest", "Backtest", "Ergebnis", "Stopp ausprobieren", "Haltedauer", "Historie");
            case SCREENER -> about("Findet Aktien nach Kennzahlen, Kurs und Bewegung.", "Filter", "Aktien finden", "Finviz");
            case SECTORS -> about("Welche Branchen gerade steigen und welche fallen.", "Sektoren", "Industrie");
            case MARKET_MAP -> about("Der Markt als Karte: Große Felder sind große Firmen, die Farbe zeigt, wohin der Kurs läuft.",
                    "Heatmap", "Landkarte", "Treemap");
            case EVENT_CALENDAR -> about("Was ansteht: Quartalszahlen, Dividenden und Wirtschaftsdaten.", "Termine", "Earnings", "Quartalszahlen", "Zinsentscheid");
            case ETF_SCREENER -> about("Zeigt ETFs nach Regionen und Branchen und vergleicht sie.", "Fonds", "ETF", "Sparplan", "Indexfonds");
            case INSIDER_TRADES -> about("Käufe und Verkäufe, die Vorstände und andere Insider melden mussten.", "Vorstand", "Directors' Dealings", "SEC");
            case QUOTE_SOURCES -> about("Woher ein Kurs kommt, wie alt er ist, warum gerade dieser Handelsplatz gezeigt wird und ob die anderen dasselbe sagen.",
                    "Datenquelle", "Kursqualität", "Verzögerung");
            case STOCK_BRIEFING -> about("Eine Aktie auf einen Blick: Nachrichten, Termine und ihre Branche.", "Überblick", "Steckbrief", "Zusammenfassung");
            case WORLD -> about("Der Globus: wo gerade gehandelt wird und was in der Welt geschieht.", "Globus", "Weltkarte", "Handelszeiten");
            case INSIGHT -> about("Die Berichte der Berater, jeden Tag zum Lesen und Anhören, und deine Vermutungen über den Markt, geprüft an den Daten.",
                    "Tagesberichte", "Morgenbericht", "Abendbericht", "Wochenbericht", "Vorlesen", "Berichte", "Hypothesen", "Forschung");
            case WHITEBOARD -> about("Eine Tafel, auf der du und die Berater gemeinsam zeichnen.", "Tafel", "Zeichnen", "Skizze");
            case DATA_SOURCES -> about("Welcher Anbieter gerade Daten liefert, welcher nicht und was dann hilft.",
                    "Anbieter", "Datenanbieter", "Finnhub", "Marketaux", "GDELT", "Keine Daten", "Keine Nachrichten");
            case ALERTS -> about("Sagt Bescheid, wenn ein Kurs, ein Indikator oder ein Termin erreicht ist.", "Alarm", "Benachrichtigung", "Limit", "Wecker");
            case PULLBACKS -> about("Aktien, die stark gefallen sind: warum, und wie es nach ähnlichen Rückgängen weiterging.",
                    "Dip", "Kursrutsch", "Einbruch", "Gelegenheit");
            case IDEAS -> about("Was sich gerade kaufen oder verkaufen ließe, jede Idee mit ihren Gründen.", "Vorschläge", "Chancen", "Tipps", "Musterdepot", "Beraterdepot");
            case JOURNAL -> about("Jedes Geschäft mit seinem Grund und seinem Ergebnis, damit du daraus lernst.", "Tagebuch", "Notizen", "Fehler");
            case HIT_RATES -> about("Welche Muster und Signale früher recht hatten, wie oft, und welche Aktien sie gerade zeigen.",
                    "Trefferquote", "Muster", "Signale", "Wahrscheinlichkeit", "Erfolgsquote", "Statistik", "Kerzenmuster", "Chartmuster", "Indikatoren");
            case LAB -> about("Was der Forschungsberater gerechnet hat, mit den Ergebnissen.", "Python", "Berechnung", "Forschung");
            case SCHOOL -> about("Lektionen, Begriffe und Hilfe zu jedem Fenster.", "Hilfe", "Lernen", "Lexikon", "Glossar", "Anleitung");
        };
    }

    private static PanelAbout about(String sentence, String... words) {
        return new PanelAbout(sentence, List.of(words));
    }
}
