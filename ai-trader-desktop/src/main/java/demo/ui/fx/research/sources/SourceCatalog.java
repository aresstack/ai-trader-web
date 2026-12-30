package demo.ui.fx.research.sources;

import com.aresstack.aitrader.application.sources.DataSource;
import com.aresstack.aitrader.application.sources.DataSource.Group;

/** The providers of outside data the program knows: what the user gets from each and on which terms. */
public final class SourceCatalog {
    public static final DataSource COMDIRECT = new DataSource("comdirect", "comdirect", Group.PRICES,
            "Kurse, Kursverläufe und Schlagzeilen", "mit deiner Anmeldung, nur für dich");
    public static final DataSource MORGAN_STANLEY = new DataSource("morgan-stanley", "Morgan Stanley", Group.PRICES,
            "Kurs des Basiswerts, wie ihn der Emittent auf der Seite eines seiner Scheine zeigt; gefragt, sobald das Fenster „Kursquellen“ einen davon zeigt",
            "mit Zustimmung des Emittenten; unverbindlich und nie handelbar");

    public static final DataSource INFORMER = new DataSource("informer", "Comdirect Informer", Group.COMPANY,
            "Stammdaten, Bilanzen, Kennzahlen und Dividenden aus den öffentlichen Seiten", "kostenlos, ohne Anmeldung");
    public static final DataSource CUSTOMER = new DataSource("comdirect-kunde", "comdirect-Kundenbereich", Group.COMPANY,
            "Analystenbewertungen und Bilanzprognosen", "nur nach der Anmeldung bei comdirect");
    public static final DataSource SEC = new DataSource("sec-filings", "SEC EDGAR", Group.COMPANY,
            "Geschäftszahlen, Pflichtmeldungen (8-K, 10-Q, 10-K) und Insidergeschäfte aller Unternehmen, die in den USA berichten",
            "öffentlich, kostenlos; für Meldungstexte und Insidergeschäfte verlangt die SEC eine Kontaktangabe");
    public static final DataSource FINNHUB = new DataSource("finnhub", "Finnhub", Group.COMPANY,
            "Nachrichten aus Nordamerika, Ergebnisse gegen Schätzungen, Empfehlungen der Analysten, Zahlentermine",
            "kostenloser Zugang mit eigenem Schlüssel für die private Nutzung, laut Anbieter 60 Abfragen je Minute; welche Teile er einschließt, zeigt erst der Schlüssel");

    public static final DataSource COMDIRECT_NEWS = new DataSource("comdirect-nachrichten", "comdirect-Nachrichtenseiten", Group.NEWS,
            "Schlagzeilen zu einer Aktie über Monate zurück und die Rubriken von Top News bis Ad-hoc, ohne Anmeldung",
            "öffentliche Seiten, sparsam gelesen; nur Überschrift, Zeit und Link");
    public static final DataSource FEEDS = new DataSource("feeds", "Börsen-Feeds", Group.NEWS,
            "Schlagzeilen der Verlage und Behörden, deren Feeds eingeschaltet sind", "kostenlos; nur Überschrift, Kurztext und Link");
    public static final DataSource SUBSCRIPTIONS = new DataSource("abo", "Nachrichten-Abos", Group.NEWS,
            "Feeds und Suchen, die du oder ein Berater abonniert hat, auch zum Weltgeschehen ohne Finanzbezug; news_subscriptions nennt sie",
            "je Abo die Bedingungen seines Anbieters; gelesen höchstens alle 30 Minuten");
    public static final DataSource GDELT = new DataSource("gdelt", "GDELT", Group.NEWS,
            "Schlagzeilen aus Nachrichtenseiten weltweit, Suche über den Firmennamen, drei Monate zurück",
            "kostenlos, ohne Schlüssel, eine Abfrage alle fünf Sekunden; nur Überschrift und Link");
    public static final DataSource MARKETAUX = new DataSource("marketaux", "Marketaux", Group.NEWS,
            "Finanznachrichten zu US-Werten mit Textauszug und gemessener Stimmung je Unternehmen",
            "kostenlos 25 Abfragen am Tag mit je 3 Artikeln, danach ab 29 $ im Monat; eigener Schlüssel");
    public static final DataSource FINVIZ = new DataSource("finviz", "Finviz Elite", Group.NEWS,
            "Schlagzeilen zu US-Werten aus dem Export", "nur mit einem bezahlten Finviz-Elite-Zugang");

    public static final DataSource TREASURY = new DataSource("us-treasury", "US-Finanzministerium", Group.RATES,
            "Renditen der US-Staatsanleihen je Laufzeit, täglich; damit rechnet das Programm bei Optionsscheinen in Dollar",
            "öffentlich, kostenlos, ohne Schlüssel");
    public static final DataSource NEW_YORK_FED = new DataSource("ny-fed", "Federal Reserve Bank of New York", Group.RATES,
            "Tagesgeldsätze: effektiver Leitzins mit Zielband, SOFR", "öffentlich, kostenlos; Hinweis des Herausgebers ist mitzugeben");
    public static final DataSource ECB = new DataSource("ecb", "Europäische Zentralbank", Group.RATES,
            "Leitzinsen des Euroraums, Wechselkurse von rund dreißig Währungen und die Zinskurve für die Bewertung von Optionsscheinen",
            "öffentlich, kostenlos, ohne Schlüssel; die Quelle ist zu nennen");

    public static final DataSource FINVIZ_CALENDAR = new DataSource("finviz-kalender", "Finviz-Kalender", Group.CALENDAR,
            "Quartalszahlen und Dividendentage der US-Werte, US-Konjunkturdaten", "öffentliche Kalenderseiten, sparsam gelesen");
    public static final DataSource COMDIRECT_CALENDAR = new DataSource("comdirect-kalender", "comdirect-Kalender", Group.CALENDAR,
            "Quartalszahlen, Hauptversammlungen, Splits und Börsengänge, dazu alle Termine deiner eigenen Werte, Konjunkturdaten und Börsenfeiertage",
            "öffentliche Kalenderseiten, sparsam gelesen");
    public static final DataSource DESTATIS = new DataSource("destatis", "Statistisches Bundesamt", Group.CALENDAR,
            "Veröffentlichungstermine der amtlichen deutschen Statistik", "öffentlich, kostenlos");

    public static final DataSource ARGOS = new DataSource("argos", "Argos", Group.READING,
            "liest auf Wunsch einen einzelnen Artikel hinter einer Überschrift im eigenen Browser",
            "nur frei lesbare Seiten; robots.txt des Verlags wird beachtet; nichts wird gespeichert");

    private SourceCatalog() {
    }
}
