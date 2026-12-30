# Comdirect Informer in AiTrader: Indizes, Unternehmen, Analysten, Derivate-Finder

Stand: 2026-12-19. Alle Bilder stammen aus den automatisierten Oberflächentests
(`build/ui-preview`, hier nach `docs/screenshots` kopiert) mit Fixture-Daten; die Live-Tests
gegen comdirect sind in `docs/analysis/2026-12-17-implementation-status.md` dokumentiert.

## Wo die Funktionen erreichbar sind

| Funktion | Öffnen | Platz | Folgt der Auswahl |
|---|---|---|---|
| Indizes (Katalog, Mitglieder, Watchlist) | Symbol in der linken Leiste unten oder Menü ☰ → Fenster öffnen → Indizes | Slot links unten | nein |
| Unternehmen (Profil, Bilanz, Dividende, Prognose) | Symbol in der rechten Leiste unten oder ☰ → Fenster öffnen → Unternehmen | Slot rechts unten | ja, Gruppe A |
| Analysten | Symbol in der rechten Leiste unten oder ☰ → Fenster öffnen → Analysten | Slot rechts unten | ja, Gruppe A |
| Optionsscheine (Finder) | Vorlage „Derivate“ oder ☰ → Fenster öffnen → Optionsscheine | Fenster der Mitte, mehrfach möglich | Basiswert aus der Auswahl, solange verknüpft |
| Zertifikate (Finder) | Vorlage „Derivate“ oder ☰ → Fenster öffnen → Zertifikate | Fenster der Mitte, mehrfach möglich | Basiswert aus der Auswahl, solange verknüpft |

Jedes Panel kann wie alle anderen angeheftet, in die Mitte gelöst oder in einen anderen
Slot gezogen werden. Die neue Vorlage „Derivate“ enthält Chart, beide Finder und das
Unternehmenspanel; sie erscheint beim nächsten Start als eigener Reiter.

## Indizes

![Indizes](screenshots/app-metal-indices.png)

Oben der Katalog mit Filter, unten die Mitglieder des gewählten Index. „Werte“ nennt, wie viele
Mitglieder bekannt sind; „4 von 575“ steht dort nur, wenn Comdirect wirklich nur einen Teil
nennt, und „–“, wenn Comdirect für diesen Index gar keine Mitglieder nennt (zum Beispiel MSCI
World). Von welchem Tag die Liste ist, sagt der Hinweis an der Zeile. Alle Listen erneuern sich
jede Woche von selbst, solange das Programm läuft, auch ohne dass jemand den Index öffnet; das
Aktualisieren-Symbol liest nur früher. Die Erhebung braucht keine Anmeldung. Doppelklick auf ein Mitglied löst
es über die Brokersuche auf und macht es zur Auswahl der Gruppe A (Chart, Nachrichten,
Unternehmen, Analysten folgen). Der Stern legt eine Watchlist mit allen Mitgliedern an, die
der Broker kennt; die Statuszeile nennt, wie viele aufgelöst wurden. Für beides ist die
Brokerverbindung nötig, die Erhebung selbst nicht.

## Unternehmen

![Unternehmen im Slot](screenshots/app-metal-company.png)

Das Panel folgt der Auswahl. Beim Wechsel des Instruments zeigt es sofort den gespeicherten
Schnappschuss und liest im Hintergrund neu, wenn dieser älter ist als in den Einstellungen
festgelegt (Einstellungen → Firmendaten und Derivate, Standard 7 Tage, 0 = nur manuell). Das
Aktualisieren-Symbol liest immer neu; das Link-Symbol öffnet die Quelle im Browser.

Die Pillen oben schalten die Abschnitte um:

- **Profil**: Branche, KGVe, DIVe, Marktkapitalisierung, Streubesitz, Wertpapiertyp,
  Marktsegment, Geschäftsjahr, Symbol, ISIN, WKN, Kontakt, Internet und das Firmenportrait.
  ![Profil](screenshots/company-profile-metal.png)
- **Bilanz**: die Kennzahlen der letzten fünf Geschäftsjahre, so wie der Informer sie zeigt
  (Umsatz, Jahresüberschuss, Ergebnis je Aktie, Dividende, Mitarbeiter, Eigenkapital,
  Bilanzsumme, Bruttorendite, Nettorendite, Eigenkapitalquote). Einheiten stehen am Zeilenlabel,
  Größenordnungen (Mio., Mrd.) in der Zelle. Platzhalter des Anbieters bleiben leer.
  ![Bilanz](screenshots/company-balance-dark.png)
- **Dividende**: Auszahlungsjahr, Dividende, Währung, Rendite aus der Historie.
- **Prognose**: die Bilanzprognose mit Schätzjahren (Periode endet auf „e“). Sie ist nur für
  comdirect-Kunden sichtbar; ohne Brokerverbindung erklärt das Panel das und bietet den
  Verbinden-Knopf, mit Verbindung liest AiTrader sie mit der Websitzung des Logins, ohne
  zweite Anmeldung.
  ![Prognose](screenshots/company-forecast-metal.png)

Die Fußzeile nennt Quelle, Erhebungszeit und ob eine Kundensitzung benutzt wurde.

## Analysten

![Analysten](screenshots/analysts-metal.png)

Analystenbewertungen zeigt comdirect nur angemeldeten Kunden. Mit Brokerverbindung liest das
Panel sie beim Instrumentwechsel (ab dem eingestellten Alter) oder über das
Aktualisieren-Symbol. Oben stehen zwei Konsense getrennt und beschriftet: „Konsens laut
comdirect“ (Zahlen des Anbieters) und „Von AiTrader aus den Einzelbewertungen berechnet“.
Darunter die Tabelle der Einzelbewertungen mit Datum, Analysehaus, Bewertung im Wortlaut des
Anbieters, vorheriger Einstufung, Kursziel und Hinweis. Tabellen der Anbieterseite, die
AiTrader nicht interpretiert, erscheinen zusätzlich wörtlich. Ohne Sitzung zeigt das Panel
den letzten gespeicherten Stand oder den Hinweis mit Verbinden-Knopf.

### Wie der Kundenbereich gelesen wird

Wie die Seiten hinter der Anmeldung aussehen, ist seit dem 30.12.2026 aus Bildschirmfotos bekannt. In Repository und
Tests stehen davon nur nachgebaute Seiten mit erfundenem Inhalt. Weil comdirect sie jederzeit ändern kann, erkennt der
Abruf alles an seinen Worten und nicht an seinem Aufbau.

**Liste der Bewertungen** (`InformerAnalysis`, Seite `/inf/aktien/detail/analyse/analystenbewertung.html`):

1. Eine Seite enthält alles: die Zählung des Anbieters und eine Schlagzeile je Bewertung. Aus der Schlagzeile werden
   Haus, Urteil, Kursziel und Richtung (`AnalystLists`, `AnalystWords`); was sie nicht sicher sagt, bleibt leer.
2. Der Pfeil in der Spalte Trend ist das Urteil selbst (hoch, seitwärts, runter). `PageSigns` liest ihn aus dem Namen
   des Symbols. Er zählt nur, wenn er zur Zählung des Anbieters passt oder keiner Schlagzeile widerspricht.
3. Die Laufleiste der Indizes, der Kursblock, Werbung und Rechtshinweise bleiben draußen (`InformerPage`).
4. Ist die Seite umgezogen oder leer, folgt der Abruf den Verweisen auf Analyseseiten derselben Aktie, höchstens sechs
   Seiten, und behält wörtlich, was er nicht erkennt.
5. Zu einem Index führt comdirect keine Analysen. Das steht dann so da und gilt nicht als Fehler.

**Seite hinter einer Schlagzeile** (`InformerReports`, `ReportPage`): Sie wird erst geöffnet, wenn jemand die
Bewertung öffnet oder ein Berater nach der Begründung fragt. Gelesen werden Text, Quelle, Zeitpunkt und aus „Analyst im
Fokus“ die Zahl der Prognosen, der Anteil der eingetroffenen und die anderen Analysen des Hauses. Zeigt die Seite eine
andere Bewertung, sucht der Abruf den Verweis noch einmal in der Liste. Die Texte gehören der Nachrichtenagentur: Sie
stehen nur im Programm des Nutzers und weder im Protokoll noch im Repository.

**Trefferquoten aller Häuser** (`HouseRecords`, `HousesPage`): Der Knopf „zum Analystenvergleich“ führt zu einer Liste
der Häuser. Sie wird höchstens einmal in der Woche gelesen und nur verwendet, wenn sie für dasselbe Haus dieselben
Werte nennt wie die Seite der Bewertung. Häuser, die dort fehlen, liest das Programm einzeln nach, eines nach dem
anderen mit fünf Sekunden Pause. Was als „eingetroffen“ zählt, erklärt comdirect öffentlich nirgends. `Explanation`
sucht die Erklärung auf den Seiten selbst, in Hinweisen und in der Hilfe; ohne Fund sagt das Programm, dass es sie
nicht kennt.

**Bilanzprognose**: Schätzungen je Jahr mit Herkunft, dazu als eigener Abschnitt, wie sie sich in einem und drei Monaten
und in einem Jahr geändert haben. Aus der Übersicht kommen Aktionärsstruktur, Vorstand, Aufsichtsrat und Beteiligungen.

Zeilen über den Kunden (Zugangsnummer, Konto, Depot, Anrede, IBAN, lange Ziffernfolgen) fallen schon beim Lesen weg
(`CustomerLines`). Eine Adresse wird ohne alles gespeichert, was zur Sitzung oder zum Kunden gehört
(`InformerHtml.shareable`).

Im Protokoll steht danach je Seite eine Zeile „comdirect-Kundenseiten <ISIN>: …“: Ort, Überschriften, Tabellen,
Spalten, die Namen der Symbole und Adressparameter, was erkannt wurde und was fehlt. Werte von Adressparametern, die
Sitzung, Angaben über den Kunden und die Texte der Agentur stehen dort nicht. Damit lässt sich nach der nächsten
Anmeldung sehen, ob eine Seite anders aussieht als angenommen.

## Optionsschein- und Zertifikatefinder

Die Fenster „Optionsscheine“ und „Zertifikate“ öffnen sich mit der Suche nach der eigenen Erwartung, siehe
[Optionsscheine und Zertifikate finden](oberflaeche/derivate-finden.md). Der Trichter „Alle Kriterien“ in der Titelleiste
zeigt stattdessen die Suchmaske der Bank mit jedem ihrer Felder; das Fenster merkt sich die Wahl. Von ihr handelt dieser
Abschnitt.

![Vorlage Derivate](screenshots/app-metal-derivatives.png)

Arbeitsablauf:

1. Eine Aktie im Index-Browser, in der Watchlist, im Chart oder über die Suche auswählen.
2. Finder öffnen (Vorlage „Derivate“ oder ☰ → Fenster öffnen) und auf den Trichter klicken. Solange das Verknüpfungssymbol
   neben dem Basiswertfeld aktiv ist, wird die Auswahl beim Anbieter als Basiswert aufgelöst
   und eingetragen; gesucht wird noch nicht.
3. Kriterien ergänzen. Die Filter sind die des Anbieters: Vorauswahl (Call/Put bzw.
   Bull/Bear), Basispreis oder Knock-Out von–bis, Restlaufzeit, Emittent, Aktionen; hinter dem
   Filtersymbol „Mehr Kriterien“ (Hebel, Omega, Delta, implizite Volatilität, Aufgeld, Spread,
   Zeitwert, Theta, Vega, Gamma, Abstand zum Knock-Out, Volltextsuche und je Zertifikatetyp
   weitere). Beim Zertifikatefinder wählt der Chip links den Typ; das Formular wechselt mit.
4. Lupe oder Enter: die Suche läuft bei comdirect. Die Tabelle zeigt die Spalten des
   Anbieters, die Fußzeile Seite, Trefferzahl und die Kriterienzeile, mit der comdirect die
   Suche bestätigt (inklusive aktuellem Kurs des Basiswerts).
5. Pfeile blättern durch die Seiten (20 je Seite); Klick auf einen Spaltenkopf sortiert beim
   Anbieter, sofern er die Spalte sortiert.
6. Doppelklick oder Kontextmenü auf einen Treffer: „Im Chart anzeigen“ (Auswahl der Gruppe A
   über die Brokersuche), „Zur Watchlist hinzufügen“, „Order vorbereiten“ (Orderticket mit
   den bestehenden Handelsmechanismen) oder „Bei comdirect öffnen“.
7. Mehrere Suchen zugleich: der „+“-Reiter oben im Panel öffnet eine weitere Suche mit eigenen
   Kriterien und Ergebnissen; Reiter heißen nach ihrem Basiswert und lassen sich schließen.
8. Neben dem Basiswert steht sein aktueller Kurs (vom Broker, sobald verbunden, sonst die
   Angabe von comdirect nach der Suche). Das Kerzensymbol daneben übernimmt den Basiswert in
   den Chart oder in die Watchlist.
9. Standardkriterien: ⋯ → „Aktuelle Kriterien als Standard speichern“ merkt sich zum Beispiel
   Emittent und Restlaufzeit für diese Suche und diesen Zertifikatetyp; jede neue Suche startet
   damit. „Standard entfernen“ und „Kriterien zurücksetzen“ stehen daneben; Einstellungen →
   Firmendaten und Derivate listet alle gespeicherten Standards.
10. Suchmaske einklappen: Sobald eine Suche Treffer liefert, klappt die Suchmaske auf eine
   Zeile zusammen, z. B. „Optionsscheine · DAX · Basispreis 25000–26000 · Morgan Stanley ·
   607 Treffer“; die Tabelle bekommt den frei gewordenen Platz. Klick auf die Zeile oder den
   Pfeil rechts klappt die Maske mit unveränderten Eingaben wieder auf (und wieder zu); dabei
   wird nicht neu gesucht. Ist die Zeile zu schmal, wird sie gekürzt, der Tooltip zeigt alle
   Kriterien. Geänderte, noch nicht gesuchte Eingaben markiert „(geändert)“. Jeder Reiter hat
   seinen eigenen Zustand; eine neue Suche beginnt aufgeklappt.

![Optionsscheine](screenshots/finder-warrants-metal.png)

![Zertifikate](screenshots/finder-certificates-dark.png)

![Suchmaske aufgeklappt](screenshots/finder-warrants-open-metal.png)

Die Suche braucht keine Anmeldung. Für Kurse, Charts, Watchlist und Order ist die
Brokerverbindung nötig; ein Schein, den der Broker nicht kennt, wird als solcher gemeldet.

## Datenquelle, Stand und Rechte

Jedes Panel nennt Quelle („Comdirect Informer“), Zeitpunkt der Erhebung, ob eine
Kundensitzung benutzt wurde, und bei fehlenden Abschnitten den Grund („nur für
comdirect-Kunden“, „nicht angeboten“, Fehlertext). Erhebungen werden als eigene
Schnappschüsse unter `~/.ai-trader/informer/` abgelegt und nie überschrieben;
Suchergebnisse der Finder werden nicht archiviert. Zugangsdaten und Sitzungscookies werden
weder gespeichert noch protokolliert. Nutzungs- und Datenrechte des Anbieters sind vor einer
produktiven oder veröffentlichten Nutzung zu klären.
