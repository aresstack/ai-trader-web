# „Etwas stimmt nicht“: der Bericht zu einem Fehler

Stand: 2026-12-30. Bedienung über ☰ → „Etwas stimmt nicht …“, die Suche oder den Knopf „Bericht“ an einer Fehlermeldung.

Ein Klick packt alles, was man bei einem Fehler zuerst fragt, in eine ZIP-Datei: was der Nutzer dazu sagt, Bilder der
offenen Fenster, das Protokoll und den Zustand des Programms. Vorher werden persönliche Daten entfernt, und das Fenster
zeigt genau das, was in der Datei stehen wird. Verschickt wird nichts.

## Bedienung

- Die Bilder entstehen in dem Moment, in dem der Nutzer den Menüpunkt wählt. Sie zeigen also, was er gesehen hat.
- Links stehen die Teile mit einem Haken. Was keinen Haken hat, kommt nicht in die Datei.
- **Bilder:** Graue Stellen sind abgedeckt. Ein Klick deckt eine Stelle auf, mit gedrückter linker Maustaste deckt man eine
  weitere ab. Das Mausrad vergrößert, die rechte Maustaste verschiebt.
- **Texte:** Ersetztes ist farbig. Zeilen, die nicht mitsollen, markiert man und drückt Entf.
- „Wertpapiere verbergen“ ist zu Beginn an und gilt für Bilder und Texte.
- „Speichern“ schreibt `AiTrader-Bericht-<Datum>-<Uhrzeit>.zip` in den Ordner „Downloads“ und legt die Datei in die
  Zwischenablage, damit man sie in eine Nachricht einfügen kann.

Zwei Meldungen führen von selbst hierher:

- **„Etwas hat nicht geklappt“** bei einem unerwarteten Fehler in der Oberfläche (`FxErrorHandler`). Derselbe Fehler steht
  nur einmal ausführlich im Protokoll und danach beim 2., 4., 8. … Mal in einer Zeile.
- **„AiTrader ist abgestürzt“** nach dem nächsten Start, wenn Java selbst abgebrochen ist, zum Beispiel wegen des
  Grafiktreibers. Davon weiß das eigene Protokoll nichts, es steht in der Datei `hs_err_pid….log` von Java. Gemeldet wird
  das einmal je Absturz und höchstens sieben Tage lang. Andere Java-Programme legen solche Dateien in denselben Ordner;
  gezählt werden nur die, in deren Startzeile AiTrader steht (`CrashFile`).

## Was in der Datei steht

| Datei | Inhalt |
|---|---|
| `beschreibung.txt` | was der Nutzer geschrieben hat, unverändert |
| `bild-1.png` … | die Fenster des Programms, das Hauptfenster zuerst, nie der Rest des Bildschirms |
| `zustand.txt` | Fassung, Betriebssystem, Java, Speicher, Bildschirme, offene Fenster, Verbindung, Zugänge, Datenquellen |
| `protokoll.txt` | die letzten 24 Stunden, mindestens 300 und höchstens 20 000 Zeilen |
| `absturz.txt` | der Anfang von Javas Bericht, wenn es einen gibt |

## Was entfernt wird

**In den Texten** ersetzt `PersonalData` jedes Stück durch ein Wort in Klammern, damit der Satz lesbar bleibt:

| Wort | Was dort stand |
|---|---|
| `[Zugang]` | Schlüssel, Kennwörter, Tokens, PIN und TAN, auch lange Zufallsnamen ohne Erklärung |
| `[Konto]` | die Nummern der eigenen Depots, IBAN, Nummern hinter „Konto“, „Order“, „Kunde“ |
| `[Nummer]` | jede andere Zahl mit sieben oder mehr Ziffern |
| `[Benutzer]`, `[Rechner]`, `~` | Benutzername, Name des Rechners, eigener Ordner |
| `[E-Mail]`, `[Adresse]` | E-Mail-Adressen, IP- und Geräteadressen |
| `[Text]` | was der Nutzer gesucht, gesagt oder benannt hat, und was hinter einem `?` an einen Anbieter ging |
| `[Betrag]` | Geldbeträge und Stückzahlen |
| `Wertpapier 3` | dasselbe Wertpapier trägt überall dieselbe Nummer, ob dort Name, Kurzname, ISIN, WKN oder Symbol stand |

Lieber geht zu viel weg als zu wenig: Eine Zahl, die lang genug für ein Konto ist, gilt als eine.

**In den Bildern** deckt `WindowPictures` ab:

- überall: Zugänge, Konten, E-Mail-Adressen, Benutzer und Rechner, dazu die Wertpapiere des Nutzers.
- in den Fenstern über das eigene Geld (Depot, Order, Orders, Positionen, Auswertung, Handelstagebuch, Handelsplan): jede Zahl,
  jede Zeile einer Tabelle, größere Zeichnungen und alles, was der Nutzer eingetippt hat. Will der Nutzer die Wertpapiere
  zeigen, werden dort nur die Namen sichtbar, auch die mit Basispreis und Laufzeit. Zahlen und Notizen bleiben abgedeckt.
- in den Teilen anderer Fenster, die sich selbst als vertraulich melden (nächster Abschnitt): alles.
- Einsatz und höchster Verlust aus „Mein Handel“ und was daraus folgt, zum Beispiel eine Stückzahl. Das gilt, sobald der Nutzer
  eigene Beträge eingestellt hat; der Vorschlag des Programms verrät nichts über ihn.

**Welche Wertpapiere** etwas über den Nutzer sagen, weiß `UserSecurities`: die aus den eigenen Listen, dem Depot, den Orders,
Plänen und Alarmen, dem Handelstagebuch, den offenen Fenstern und die Aktien hinter den Scheinen darin. Die Werte eines Index
verraten nichts.

Sichtbar bleiben absichtlich: Kurse, der Rat an einem Wert („Stopp setzen“) und die Namen auf der Marktkarte. Was der Nutzer selbst in die Beschreibung schreibt, bleibt,
wie es ist.

## Was ein neues Fenster tun muss

Meistens nichts. Zeigt es aber etwas, das nur den Nutzer angeht, sagt es das mit `demo.ui.fx.setup.report.Confidential`:

```java
// Guthaben, eigener Gewinn, Notiz, Gespräch, selbst gewählter Name
Confidential.mark(balance, notes);
// nur, solange es um etwas aus dem Depot geht
Confidential.mark(held, figures);
// eine Spalte, nachdem ihre Zellen ihr Aussehen haben
Confidential.mark(profitColumn);
// was aus dem Einsatz in „Mein Handel“ folgt: Stückzahl, Summe
Confidential.stake(pieces);
// Gemaltes, in dem kein Text zu finden ist: Stellen mit Beträgen und Stellen mit Namen
Confidential.painted(canvas, () -> placesOfAmounts());
Confidential.names(canvas, () -> placesOfNames());
```

- Ein Name, der im Fenster gekürzt steht („Demo Ind.“), wird erkannt, wenn das Fenster mit `AdvisorMay.read(label, whole)`
  sagt, wofür er steht. Das braucht es auch für die Berater.
- Eine neue Fensterart, in der jede Zahl eine des Nutzers ist, kommt in die Liste `WindowPictures.MONEY`. Der Text einer
  Tabellenzeile gilt dort als Name eines Wertpapiers. Eine Spalte mit eigenen Worten des Nutzers, zum Beispiel „Gelernt“ im
  Handelstagebuch, braucht deshalb auch dort `Confidential.mark(column)`.
- Hat ein Feature eine eigene Liste von Wertpapieren des Nutzers, gehört sie in `UserSecurities`.
- Ins Protokoll gehört trotzdem nichts Persönliches. Der Bericht ist die zweite Sicherung, nicht die erste.

`PicturesOfEveryWindowTest` öffnet jedes Fenster mit einem Depot aus auffälligen Zahlen und wird rot, sobald davon etwas im Bild
lesbar ist. Ein neues Fenster ist damit von selbst dabei.

## Wo was liegt

Alles in `demo.ui.fx.setup.report`:

| Baustein | Aufgabe |
|---|---|
| `ProblemReports` | Menü, Suche, Knopf an der Fehlermeldung, Meldung nach einem Absturz; sammelt alles ein |
| `ReportWindow`, `PicturePreview`, `LinesPreview` | das Fenster mit der Vorschau |
| `WindowPictures`, `WindowPicture` | die Bilder und was darin abgedeckt ist |
| `PersonalData`, `StandIns`, `UserSecurities` | was persönlich ist und was statt dessen dort steht |
| `ProgramState`, `LogExcerpt`, `CrashFile` | Zustand, Protokoll, Javas eigener Bericht |
| `ReportFile` | die ZIP-Datei |

Die Dateien liest und schreibt ein eigener Thread, denn die Threads des Programms können gerade das sein, was hängt.

Tests: `PersonalDataTest`, `LogExcerptTest`, `CrashFileTest`, `ReportFileTest`, dazu mit `AITRADER_FX_TEST=1` `ReportWindowTest`,
`WindowPicturesTest`, `PicturesOfEveryWindowTest` und `ProblemReportInTheProgramTest`.
