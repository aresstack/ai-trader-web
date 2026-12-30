package demo.ui.fx.settings;

import com.aresstack.aitrader.application.search.ProgramEntry;

import java.util.List;
import java.util.function.Consumer;

/**
 * What can be set on a page of the settings, in the words people look for it with. The search in the title bar lists
 * the pages by this, because building them all for every typed letter would take too long. A new page needs its line
 * here; a test compares both.
 *
 * @param page    the page's id
 * @param title   its title
 * @param details what is on it
 * @param words   other words for something on it
 */
record SettingsTopic(String page, String title, String details, List<String> words) {
    static final List<SettingsTopic> ALL = List.of(
            topic("general", "Allgemein", "Breite des Suchfelds, Wartezeit der Tooltips, Einrichtung Schritt für Schritt.",
                    "Tooltip", "Suchfeld", "Verzögerung", "Hinweistexte", "Einrichtung", "Einrichten", "Erste Schritte", "Assistent"),
            topic("appearance", "Darstellung", "Farben, Aufleuchten der Kurse, Schriftgröße, Zeilenabstand und Fensterraster.",
                    "Thema", "Dunkel", "Hell", "Nachtmodus", "Design", "Aussehen", "Farbschema", "Raster", "Fensterabstand",
                    "Kursbewegung", "Rot und Grün", "Rot und Blau", "Farbenblind", "Rotgrünschwäche", "Blinken",
                    "Schrift", "Größe", "Vergrößern", "Verkleinern", "Zoom", "Skalierung", "Dichte", "Zeilenhöhe", "Lesbarkeit"),
            topic("chart", "Chart", "Womit neue Charts beginnen, Zeiträume und ihre Farben.",
                    "Chartvorlage", "Vorlage für neue Charts", "Indikatoren in jedem Chart", "Zeiträume", "Zeitebenen", "Multi-Timeframe"),
            topic("patterns", "Muster", "Wie streng Kerzenmuster und Formationen erkannt werden.",
                    "Kerzenmuster", "Formationen", "Strenge", "Mustererkennung", "Doji"),
            topic("venue", "Handelsplatz", "An welcher Börse sich Wertpapiere und Charts öffnen.",
                    "Bevorzugter Handelsplatz", "Börsenplatz", "Xetra", "Tradegate", "Frankfurt"),
            topic("trader", "Mein Handel", "Was du handelst und was ein Geschäft höchstens kosten darf.",
                    "Profil", "Handelsprofil", "Risiko", "Verlustgrenze", "Erfahrung"),
            topic(FeesPage.ID, "Gebühren", "Was eine Order kostet und was du anders zahlst als in der Preisliste.",
                    "Ordergebühr", "Preisliste", "Orderentgelt", "Orderkosten", "Provision", "Rabatt", "Vieltrader", "Börsenentgelt", "Neukunde"),
            topic("research", "Firmen und Derivate", "Wie oft Firmendaten erneuert werden, welche Bewertungen blasser stehen, und womit eine Suche nach Optionsscheinen oder Zertifikaten beginnt.",
                    "Fundamentaldaten", "Analysten", "Alte Bewertungen", "Trefferquote", "Standardkriterien", "Finder", "Aktualisieren"),
            topic("sound", "Ton", "Das Gerät, auf dem Glocke, Börsenmusik und Stimmen spielen.",
                    "Lautsprecher", "Ausgabegerät", "Audio", "Sound", "Kopfhörer"),
            topic("notices", "Meldungen", "Ton und Ansage der Alarme, Windows-Benachrichtigung, Ruhezeit.",
                    "Benachrichtigungen", "Klingeln", "Ruhezeit", "Alarmton", "Ansage"),
            topic("advisors", "Berater", "Sprachmodelle und Stimmen der Berater, was sie dürfen, und was die KI am Tag kosten darf.",
                    "KI im Hintergrund", "Kosten", "Sprachmodell", "Modell", "Stimme", "Vorlesen", "Telefon", "Rechte", "Zeichnungen löschen"),
            topic("daily", "Tagesberichte", "Ob Berichte von selbst kommen, welche und um welche Uhrzeit.",
                    "Morgenbericht", "Abendbericht", "Wochenbericht", "Vor New York", "Bericht", "Tagesbericht", "Uhrzeit der Berichte"),
            topic("shortcuts", "Tastenkombinationen", "Welche Taste welchen Befehl auslöst.",
                    "Tastenkürzel", "Shortcuts", "Tastatur", "Hotkeys", "Tastenbelegung"),
            topic("access", "Zugänge", "Zugangsschlüssel und Anmeldungen: wofür sie gut sind und ob sie funktionieren.",
                    "Schlüssel", "Zugangsschlüssel", "API-Key", "KeePass", "Passwort", "OpenRouter", "Finnhub", "Marketaux"),
            topic("login", "Anmeldung", "Automatische Anmeldung bei comdirect, Browser und Sitzung.",
                    "comdirect", "Login", "Automatisch anmelden", "Browser", "Sitzung", "photoTAN"),
            topic("backup", "Sicherung", "Tägliche Sicherung, einen früheren Stand zurückholen, Umzug auf einen anderen Rechner.",
                    "Backup", "Datensicherung", "Wiederherstellen", "Umzug", "Export", "Import"));

    private static SettingsTopic topic(String page, String title, String details, String... words) {
        return new SettingsTopic(page, title, details, List.of(words));
    }

    ProgramEntry entry(Consumer<String> open) {
        return new ProgramEntry("Einstellung", title, details, words, () -> open.accept(page));
    }
}
