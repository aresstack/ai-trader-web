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
festgelegt (Einstellungen → Informer und Finder, Standard 7 Tage, 0 = nur manuell). Das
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

Die Seiten hinter der Anmeldung konnte bisher niemand ohne Zugang ansehen. Der Abruf setzt
deshalb wenig voraus (`InformerAnalysis`):

1. Er beginnt auf der Seite der Aktie und folgt den Verweisen auf Analyseseiten derselben
   Aktie, höchstens sechs Seiten. Die bekannte Adresse
   `/inf/aktien/detail/analyse/analystenbewertung.html` ist nur der letzte Ausweg.
2. Er wartet, bis nachgeladene Inhalte stehen, und liest eingebettete Rahmen mit.
3. Einzelbewertungen und die Zusammenfassung des Anbieters erkennt er an ihren Worten
   (Kaufen, Halten, Kursziel und so weiter), gleich ob sie in Zeilen, Spalten oder im Text
   stehen. Was er nicht erkennt, bleibt als Tabelle oder Text wörtlich erhalten.
4. Zeilen über den Kunden (Zugangsnummer, Konto, Depot, Anrede, IBAN, lange Ziffernfolgen)
   fallen schon beim Lesen weg (`CustomerLines`).

Im Protokoll steht danach je Aktie eine Zeile „comdirect-Kundenseiten <ISIN>: …“ mit Ort,
Überschriften, Tabellen, Spalten und dem, was erkannt wurde. Adressparameter, Sitzung und
Angaben über den Kunden stehen dort nicht. Damit lässt sich nach der nächsten Anmeldung
sehen, ob die Seite so aussieht wie angenommen.

## Optionsschein- und Zertifikatefinder

![Vorlage Derivate](screenshots/app-metal-derivatives.png)

Arbeitsablauf:

1. Eine Aktie im Index-Browser, in der Watchlist, im Chart oder über die Suche auswählen.
2. Finder öffnen (Vorlage „Derivate“ oder ☰ → Fenster öffnen). Solange das Verknüpfungssymbol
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
   Emittent und Restlaufzeit für diesen Finder und Zertifikatetyp; jede neue Suche startet
   damit. „Standard entfernen“ und „Kriterien zurücksetzen“ stehen daneben; Einstellungen →
   Informer und Finder listet alle gespeicherten Standards.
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
