package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.SchoolLibrary;
import com.aresstack.aitrader.application.school.SchoolSearch;
import com.aresstack.aitrader.domain.school.HowTo;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Questions as the user says them, and the instruction that has to come first in the school's search and when an advisor
 * looks one up. When an instruction gets another question, or a new one is written, this shows what it pushes aside. The
 * way to find an instruction by other words is its list {@code also}.
 */
class SchoolQuestionsTest {
    private static final String QUESTIONS = """
            Wie gebe ich eine Order auf? → order-aufgeben
            Zeig mir, wie ich eine Order aufgebe. → order-aufgeben
            Wie kaufe ich Aktien? → order-aufgeben
            Wie kann ich ein Limit setzen? → limit-setzen
            Wie kaufe ich erst, wenn der Widerstand durchbrochen ist? → kauf-ueber-marke
            Wie gebe ich eine Stop-Buy-Order auf? → kauf-ueber-marke
            Wie wähle ich einen guten Optionsschein aus? → optionsschein-finden
            Wie wählt man den richtigen Optionsschein aus? → optionsschein-finden
            Wie finde ich einen Call auf SAP? → optionsschein-finden
            Nach welchen Kriterien filtere ich Optionsscheine? → selbst-filtern
            Wie halte ich einen Reiter bei den Optionsscheinen fest? → suche-behalten
            Wie kann ich einen Tab anpinnen? → suche-behalten
            Welcher Schein ist besser? → produkte-vergleichen
            Wie oft hätte sich mein Schein gelohnt? → schein-gelohnt
            Wie groß ist die Chance, dass sich der Schein lohnt? → schein-gelohnt
            Wie wahrscheinlich gewinne ich mit dem Optionsschein? → schein-gelohnt
            Wie tief fällt SAP, bevor sie dreht? → fertige-frage
            Wie weit bewegt sich SAP in einem Monat? → fertige-frage
            Wie lange soll der Schein laufen? → restlaufzeit-waehlen
            Welchen Basispreis nehme ich? → basispreis-waehlen
            Wie finde ich einen Turbo? → knock-out-finden
            Wie stelle ich den Stopp ein? → stopp-setzen
            Wie setze ich einen Alarm? → alarm-setzen
            Wie richte ich einen Alarm ein? → alarm-setzen
            Wie lösche ich einen Alarm? → alarm-aendern
            Wie zeichne ich eine Trendlinie ein? → linie-zeichnen
            Wie blende ich den RSI ein? → indikator-einblenden
            Wie füge ich einen Indikator hinzu? → indikator-einblenden
            Wie speichere ich das Aussehen von meinem Chart? → indikatoren-speichern
            Kann jeder neue Chart gleich mit meinen Indikatoren starten? → indikatoren-speichern
            Wie stelle ich den Zeitraum im Chart ein? → zeitraum-aendern
            Wie mache ich den Chart von SAP auf? → chart-oeffnen
            Wie sehe ich den Chart meines Scheins? → schein-im-chart
            Wie lege ich eine Watchlist an? → watchlist-anlegen
            Kann mir ein Berater eine Watchlist anlegen? → watchlist-anlegen
            Wie füge ich eine Aktie zur Watchlist hinzu? → wert-beobachten
            Wie nehme ich SAP in meine Watchlist auf? → wert-beobachten
            Wie trage ich einen Wunschkurs ein? → wunschkurs
            Zu welchem Kurs will ich kaufen, wo schreibe ich das auf? → wunschkurs
            Wo schreibe ich eine Notiz zu SAP auf? → notiz-schreiben
            Wie ordne ich die Fenster nebeneinander an? → fenster-verschieben
            Wie mache ich ein Fenster auf? → fenster-oeffnen
            Wie hole ich das Fenster zurück, das ich zugemacht habe? → rueckgaengig
            Wie ziehe ich ein Fenster auf den zweiten Monitor? → zweiter-bildschirm
            Wie ziehe ich einen Reiter heraus? → reiter-herausziehen
            Wie sehe ich Analysten und Kennzahlen nebeneinander? → reiter-herausziehen
            Wie lege ich einen Reiter wieder zurück? → reiter-herausziehen
            Kann ich zwei Suchen nach Optionsscheinen nebeneinander haben? → reiter-herausziehen
            Wie kopple ich zwei Fenster? → fenster-verknuepfen
            Wie verkaufe ich eine Position? → verkaufen
            Wie verkaufe ich meinen Schein? → verkaufen
            Wie verkaufe ich nur die Hälfte? → teilverkauf-planen
            Wie storniere ich eine Order? → order-streichen
            Wie breche ich eine Order ab? → order-streichen
            Warum geht meine Order nicht durch? → order-nicht-ausgefuehrt
            Wie rechne ich die Stückzahl aus? → stueckzahl-berechnen
            Wie wechsle ich zum Übungskonto? → konto-wechseln
            Wie stelle ich auf das Übungskonto um? → konto-wechseln
            Wie lege ich einen Handelsplan an? → handelsplan-anlegen
            Wie viel habe ich dieses Jahr verdient? → echtes-ergebnis
            Was hätte mir die Strategie gebracht? → strategie-in-euro
            Welcher Stopp ist im Rücktest der beste? → stopp-ausprobieren
            Was wäre, wenn ich länger gehalten hätte? → stopp-ausprobieren
            Lohnt sich die Strategie mit einem Schein? → strategie-mit-schein
            Welche Fehler mache ich beim Handeln? → aus-fehlern-lernen
            Wie melde ich mich bei comdirect an? → anmelden
            Wo stelle ich das Design um? → hell-oder-dunkel
            Wie stelle ich die Schrift größer? → schrift-groesser
            Wo finde ich die Einstellungen? → einstellungen-finden
            Wie schalte ich den Ton aus? → ton-aus
            Wie lese ich das Orderbuch? → orderbuch-lesen
            Wann kommen die nächsten Quartalszahlen? → termin-quartalszahlen
            Warum ist meine Aktie heute so gefallen? → warum-faellt-die-aktie
            Was halten die Analysten von SAP? → analysten-meinung
            Wie vergleiche ich zwei Aktien? → firmen-vergleichen
            Wie filtere ich die Nachrichten? → nachrichten-filtern
            Wie melde ich ein Abo ab? → abo-beenden
            Wie frage ich einen Berater? → berater-fragen
            Wieso sagt der Berater nichts? → berater-antwortet-nicht
            Was kostet mich der Berater? → berater-kosten
            Wie ändere ich die Stimme des Beraters? → berater-stimme
            Muss ich bei meinen Positionen etwas tun? → position-ueberwachen
            Wie setze ich nachträglich einen Stopp? → stopp-nachtraeglich
            Wie komme ich schnell aus einer Position raus? → ausstieg-vorbereiten
            Ab wann bin ich im Plus? → gewinnschwelle
            Ist die Aktie im Aufwärtstrend? → trend-in-worten
            Wie vergleiche ich eine Aktie mit dem DAX? → kurse-vergleichen
            Welche Aktien bewegen den DAX? → index-treiber
            Welche Aktien im DAX steigen heute am stärksten? → index-gewinner
            Wer sind die Tagesgewinner im DAX? → index-gewinner
            Welche Firmen stecken im DAX? → index-gewinner
            Wie läuft der DAX heute? → markt-heute
            Wie ist die Autobranche zuletzt gelaufen? → branche-verlauf
            Gibt es einen Index für Banken? → branche-verlauf
            Wie höre ich den Kurs als Musik? → kurs-als-musik
            Wann ist die nächste Wahl in den USA? → termin-politik
            Wann entscheidet die Notenbank über die Zinsen? → termin-wirtschaftsdaten
            Warum ist der Termin nur geschätzt? → termin-geschaetzt
            Welche deutschen Firmen berichten diese Woche? → termin-land-branche
            Wie filtere ich den Kalender nach Land? → termin-land-branche
            Welcher Handelsstil passt zu mir? → handelsstil-finden
            Lohnt sich Daytrading? → handelsstil-finden
            Wie melde ich einen Fehler? → fehler-melden
            Wie schalte ich den Alarmton aus? → alarm-ton
            Wie mache ich einen Handelsplan? → handelsplan-anlegen
            Was passiert, wenn mein Schein ausläuft? → schein-laeuft-aus
            Wo sehe ich meine Verluste? → echtes-ergebnis
            Wie setze ich Kursziel und Stopp auf einmal? → ziel-und-stopp
            Welche Aktie soll ich kaufen? → was-koennte-ich-kaufen
            Sind die Vorschläge gut? → ideen-bilanz
            Wie bekomme ich eine Nachricht, wenn der Kurs fällt? → alarm-setzen
            Wo ist die Suche? → alles-suchen
            Wie finde ich die WKN von einer Aktie? → isin-herausfinden
            Wie bekomme ich eine Liste nach Excel? → tabelle-speichern
            Wie nehme ich eine Order zurück? → order-streichen
            Bin ich zu stark in einer Branche? → zu-viel-auf-einmal
            Wie erfahre ich Neues zu einer Aktie? → thema-verfolgen
            Wie hole ich ein Fenster wieder nach vorne? → fenster-weg
            Wie schalte ich zwischen den Perspektiven um? → perspektive-anlegen
            Welcher Berater ist für Politik da? → berater-wechseln
            Wie teste ich eine Idee an alten Daten? → idee-nachrechnen
            Wie viel Geld soll ich in eine Aktie stecken? → stueckzahl-berechnen
            Wie schließe ich ein Fenster? → fenster-schliessen
            Wie mache ich ein Fenster zu? → fenster-schliessen
            Wie finde ich Aktien mit hoher Dividende? → dividende-suchen
            Welche Aktien zahlen viel Dividende? → dividende-suchen
            Was ist gerade in China los? → land-auswaehlen
            Warum zeigt die Marktübersicht nur noch ein Land? → land-auswaehlen
            """;

    @Test void whatTheUserAsksFindsItsInstruction() {
        SchoolLibrary library = SchoolFiles.bundled().content().library();
        SchoolSearch search = new SchoolSearch(library);
        List<String> wrong = new ArrayList<>();
        for (String line : QUESTIONS.lines().toList()) {
            String[] parts = line.split(" → ");
            List<String> found = search.howTos(parts[0]).stream().map(HowTo::id).limit(4).toList();
            if (found.isEmpty() || !found.getFirst().equals(parts[1])) wrong.add(parts[0] + " finds " + found + " and not " + parts[1]);
        }
        assertEquals("", String.join("\n", wrong));
    }
}
