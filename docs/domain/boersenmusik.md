# Börsenmusik: der laufende Kurs als Musik

Der Chart kann den laufenden Kurs seines Instruments als leise Musik spielen. Man hört, was der Markt tut, ohne
hinzusehen. Alles wird lokal aus festen Regeln berechnet: kein Modell, keine Anfrage nach außen, keine Kosten.

## Bedienung

- Die Note unten rechts im Chart (`#chart-music`) schaltet die Musik für diesen Chart an und aus. Derselbe Punkt
  steht im Menü der Chart-Einstellungen, weil der Knopf in einem schmalen Fenster weicht.
- Die Musik ist aus, bis man sie einschaltet. Es spielt immer nur ein Chart: Einschalten an einem zweiten Chart
  schaltet sie am ersten aus.
- Sind die Töne an der Uhr ausgeschaltet (`SoundSwitch`), ist der Knopf nicht wählbar und die Musik schweigt.
  Schaltet man die Töne wieder ein, spielt sie weiter.
- Spricht ein Berater oder läuft ein Anruf, wird die Musik leiser (etwa halb so laut). Im Anruf bleibt das
  Mikrofon dauernd offen und nimmt nur eigene Worte als Wortmeldung; dort ganz zu verstummen hieße, dass die
  Musik im Anruf nie spielt. Nur während eines Diktats ist sie stumm, sonst würde das Mikrofon sie mithören.
- Der Tooltip der Note sagt, was die Musik gerade tut: spielt, wartet auf den nächsten Kurs, ist leiser oder
  stumm und warum. Dasselbe steht bei jedem Wechsel im Protokoll (`Market music: ...`), dazu beim Öffnen die
  Tonausgabe und die benutzte Klangbank.

## Regeln

| Was der Markt tut | Was man hört |
| --- | --- |
| Kurs | Ton der Melodie. Der erste Kurs einer Kerze liegt in der Mitte, eine feste Zahl Punkte ist ein Tonleiterschritt. |
| Kurs bleibt auf seinem Schritt | Kein neuer Ton, der alte klingt aus. |
| Kurs pendelt an einer Tongrenze | Kein Trillern: erst 0,35 Schritte hinter der Grenze wechselt der Ton. |
| Neue Kerze | Der gehaltene Ton endet, ein leiser Harfenton markiert die Kerze. Die Melodie setzt in der mittleren Lage auf demselben Notennamen neu an und erklingt erst wieder mit dem nächsten echten Schritt. |
| Übliche Spanne der letzten 20 Kerzen | Maßstab: ein Fünftel davon ist ein Schritt. Er gilt für die ganze Kerze. Ohne Kerzen sind es 0,02 % des Kurses. |
| Trend (Mustererkennung, `AUTO_TREND`) | Tonart: Aufwärtstrend Dur, Abwärtstrend Moll, sonst eine Tonleiter ohne Terz. Sie folgt dem Markt, nie der eigenen Position. |
| Unruhe der letzten 20 Kurse | Lautstärke des gehaltenen Streicherakkords (MIDI-Expression) und etwas mehr Anschlag der Melodie. |
| 15 Sekunden kein Kurs | Die Musik blendet aus. |

Gespielt wird ein Kurs pro Sekunde, der jeweils neueste. Die Kerze der Musik ist die des Charts, mindestens
eine und höchstens fünf Minuten lang. Der Trend wechselt erst, wenn die Mustererkennung ihn aus geschlossenen
Kerzen erkennt; keine Regel sieht in die Zukunft.

## Aufbau

- `ai-trader-analysis`, Paket `analysis.sound`, ohne JavaFX und ohne Ton:
  `PriceMelody` (Kurs zu Ton), `MarketTonality` (Trend zu Tonart, übliche Spanne), `SoundProfile` (der Klang).
- `ai-trader-desktop`, Paket `demo.ui.fx.sound`: `MarketMusic` (spielt einen Chart, eigener Thread), `MidiOut` und
  `SynthOut` (Synthesizer von Java, `javax.sound.midi`), `VoiceActivity` (spricht oder hört ein Berater gerade).
- `HistoricalChartView` meldet Kurse und Kerzen nur, solange sein Chart gespielt wird.

## Den Klang ändern

Alles, was Geschmack ist, steht in `SoundProfile.calm()`: Tonleitern, Akkorde, Instrumente, Lautstärken, die
Hysterese und wie viele Schritte eine Kerzenspanne umfasst. Die Regeln bleiben davon unberührt.

## Klangbank

Ohne Datei spielt Java mit seinen eigenen, einfachen Instrumenten. Schöner klingt eine SoundFont-Datei. Gesucht
wird in dieser Reihenfolge:

1. die erste `.sf2`-Datei in `~/.ai-trader/sound`,
2. die GeneralUser-GS-Bank, die das Audio Studio nach `~/.aresstack/audio/libraries` geladen hat.

Mit dem Programm wird keine Klangbank ausgeliefert und keine ins Repository gelegt.

## Offen

- Noch nie auf einem Rechner mit Tonausgabe gehört; Lautstärken und Tempo sind Schätzwerte aus der Hörprobe.
- Tonfolgen für erkannte Muster und ein eigenes Zeichen für den Stop gibt es noch nicht.
- Mehrere Märkte gleichzeitig (ein Instrument je Markt) sind nicht gebaut.

## Tonausgabe

Glocke und Musik spielen über `demo.ui.fx.sound.SoundOutput`. Unter Windows ist das das Standardgerät von
Windows (`WaveOut`, winmm, derselbe Weg wie die Stimme der Berater), sonst die Standardleitung von Java Sound.
Java Sound wird unter Windows gemieden: Auf Angelos Rechner spielten seine Leitungen ohne Fehlermeldung in
die "Steam Streaming Speakers", während das Standardgerät die Sound Blaster war (29.12.2026 im laufenden
Programm über die Windows-Tonsitzungen nachgesehen).

Der Synthesizer von Java rechnet den Klang nur aus (`openStream`), ein eigener Faden trägt ihn zur Ausgabe.
Dafür startet das Programm mit `--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED` (Launcher,
`run`, `.run/AiTrader.run.xml`). Fehlt die Option, spielt der Synthesizer wie früher selbst, und das Protokoll
sagt es.

Im Protokoll: `Market music: sound output open (...)` nennt den Weg, `Market music: first sound sent to ...`
den ersten Klang mit Pegel, `Bell: strikes through ...` jeden Glockenschlag. Wer die Töne an der Uhr
einschaltet, hört sofort einen Glockenschlag.

### Ausgabegerät wählen

Einstellungen, Reiter "Ton": `SoundDevice` merkt das gewählte Gerät unter seinem Namen (leer = Standardgerät).
Die Wahl gilt sofort: Die Glocke öffnet die Ausgabe bei jedem Schlag neu, die Musik zieht im laufenden Spiel um.
Fehlt das gewählte Gerät, spielt das Standardgerät, und die Auswahl zeigt es an. Nach der Wahl schlägt die
Glocke einmal, wenn die Töne eingeschaltet sind. winmm kürzt Gerätenamen auf 31 Zeichen; die vollen Namen
kommen von Java Sound, das dieselben Geräte kennt. Für die Stimme der Berater steht die Wahl in der
System-Property `hermes.output.device`; ob die Sprachbibliothek sie schon beachtet, steht in
`docs/architecture/speech.md`.

### Einschalten

Die Note merkt sich das Programm über den Neustart (`music.on` in den Preferences): War sie an, spielt der
erste Chart, der sich öffnet. Beim Einschalten antwortet sofort die Harfe, auf demselben Weg wie jede Note der
Musik, auch wenn noch kein Kurs da ist. Kommt kein Kurs, zeigt die Note das in Warnfarbe und im Tooltip.

### Lautstärke

Rechtsklick auf die Note zeigt einen Schieberegler (0 bis 100, 80 ist die Lautstärke, für die der Klang
abgestimmt ist). Er wirkt sofort und wird gemerkt (`music.volume`). Die Musik folgt weiter dem Schalter an der
Uhr, der seinen Zustand ebenfalls über den Neustart behält (`sound.on`).

### Was man hört, und was es bedeutet (Stand 29.12.2026, ersetzt ältere Angaben oben)

Drei Bestandteile, einzeln wählbar per Rechtsklick auf die Note ("Was zu hören ist"), gemerkt über den
Neustart (`music.part.*`). Voreinstellung: nur die Melodie.

- **Melodie** (E-Piano, seit dem Orchester das Instrument nach dem langfristigen Verlauf): Der Kurs steigt und fällt. Ein Ton nur, wenn der Kurs eine Stufe weiter ist.
- **Hintergrund** (Streicher und Bass): die Schwankung des Marktes. Die Lautstärke der Streicher folgt ihr bis
  hinunter auf null, alle vier Sekunden setzen die Streicher neu an, und der Bass klingt dazu, solange sich
  der Markt bewegt, umso kräftiger, je mehr. Ein stiller Markt hat keinen Hintergrund.
- **Neue Kerze** (Harfe): ein leiser Zweiklang, wenn eine Kerze beginnt.

Die Schwankung (`MarketUnrest`) kommt allein aus den Kursen, ohne Volumen: Streuung der Renditen der letzten
15 Kerzen samt laufendem Kurs, auf eine Minute gebracht und am Kurs selbst gemessen. 0,12 % je Minute gilt als
volle Unruhe, unter 15 % davon ist der Markt still. Das ist das Maß der ersten Hörproben. Vorher maß das
Programm die Unruhe an der zuletzt üblichen Kerzenspanne; dieses Maß gleicht sich selbst aus, der Hintergrund
stand deshalb als gleichbleibender Ton.

Hörprobe aus dem Programm selbst: `AITRADER_LISTEN=<Ordner> ./gradlew :ai-trader-desktop:test --tests
'demo.ui.fx.sound.MarketMusicListeningTest'` schreibt WAV-Dateien mit nachgestellten ruhigen und bewegten Kursen.

### Das Orchester: weitere Spuren um die Melodie (Stand 29.12.2026)

Der Kurs bleibt die Melodie. Um sie herum liegen Spuren mit eigenen Instrumenten, die nur etwas spielen, wenn
es etwas zu sagen gibt. Nichts davon ist erfunden: Jeder Ton kommt aus Zahlen des Marktes, dieselben Kurse
ergeben dasselbe Stück. Es klingen nie mehr als drei Spuren zugleich, und ein Ereignis ist ein Satz in fester
Reihenfolge: das Ereignis, die Antwort der Indikatoren, der Schluss.

| Spur | Instrument | Wann sie spielt | Was sie sagt |
| --- | --- | --- | --- |
| Melodie | nach dem langfristigen Verlauf | bei jeder Stufe des Kurses | Der Kurs. Das Instrument ist der Charakter der Aktie: stetiger Anstieg Nylongitarre, Pendeln Marimba, steiler Anstieg mit Rückfall Akkordeon, anhaltender Verfall und Tal mit Erholung Waldhorn, sonst E-Piano. |
| Ouvertüre | Instrument der Melodie | wenn die Aktie geöffnet wird | Die Tagesschlüsse der letzten Jahre im Zeitraffer. Der Schlusston wird umso länger gehalten, je länger die laufende Bewegung schon dauert. |
| Zeitebenen | Streicher | beim Öffnen und wenn sich die Lage ändert | Vier Akkorde von tief nach hoch: Jahre, Monate, Wochen, jetzt. Dur heißt steigend, Moll fallend, ohne Terz ohne Richtung. Sprechen die Indikatoren einer Ebene gegen sie, antwortet am Ende einmal die Flöte. |
| Schluss | tiefe Fläche | am Ende einer Melodie und eines Satzes | Ruhender Akkord: der Kurs läuft, wie er es gewohnt ist. Offene Quinte: er ist entfernt davon. Ohne Bass: Der gewohnte Lauf ist gebrochen und der Kurs steht, wo er nie lange war. |
| Indikatoren | Flöte | als Antwort auf ein Ereignis | Zwei Töne je Gruppe in deren eigener Richtung: zuerst der Trend, dann höher das Momentum. |
| Marke | Holzblock | Kurs erreicht eine Unterstützung oder einen Widerstand | Zwei Schläge, tief bei einer alten Marke. Ein dritter, wenn der Kurs sie durchbricht. Ein tiefer Ton darunter, wenn viel Umsatz dabei ist. Eine Wendekerze an der Marke ist eine kleine Figur. |
| Formation | Koto | Formation entsteht, wird bestätigt oder scheitert | Ein Motiv aus ihren Eckpunkten, tiefer bei langen Formationen. Bestätigt führt es zu Ende, gescheitert fällt es zurück. |
| Spielweise | die Melodie selbst | laufend | Eng und trocken, solange die Schwankung zusammengedrückt ist, weit und kräftiger beim Ausbruch daraus. |

Dazu als Ereignisse der Flöte: Kurs und Momentum laufen auseinander (zwei Stimmen in Gegenbewegung), und der
Durchschnitt aus 50 Tagen kreuzt den aus 200 (drei Töne in seine Richtung).

Jede Spur ist einzeln wählbar, Rechtsklick auf die Note, unter den drei bisherigen Bestandteilen, gemerkt über
den Neustart (`music.voice.<Name>`). Voreinstellung: alle an. Der Tooltip der Note sagt, worauf das Stück
gerade steht: Instrument und Grund, die Zeitebenen, wo der Kurs steht. Im Protokoll steht jeder Satz
(`Market music: level reached`).

**Woher die Zahlen kommen.** Der Chart lädt für die gespielte Aktie einmal die Tageskerzen der letzten acht
Jahre (`HistoricalChartView.feedLongCourse`); daraus kommen Charakter, Ouvertüre, die langen Ebenen, die Marken
und der gewohnte Lauf. Ohne Tageskerzen spielt alles, was aus dem Chart allein kommt. Der gewohnte Lauf ist ein
Korridor um die Trendlinie der letzten 120 Schlüsse (`Home.Corridor`): Neue Kurse werden an ihm gemessen, bevor
sie ihn ändern, und er gilt als gebrochen, wenn acht der letzten zehn Schlüsse auf einer Seite außerhalb lagen.

**Aufbau.** Alles Rechnen liegt in `com.aresstack.aitrader.analysis.sound.orchestra`, ohne Oberfläche und ohne
Ton: `Composer` macht aus Kerzen und laufendem Kurs Sätze (`Sentence` aus `Tone`), `Arranger` lässt immer nur
einen Satz sprechen, den gewichtigeren zuerst, und sagt dasselbe nicht zweimal. `MarketMusic` spielt die Sätze
auf fünf weiteren Kanälen und lässt die Melodie währenddessen leiser werden. Die Analyse der geschlossenen
Kerzen läuft auf einem eigenen Thread, weil die Mustererkennung Zeit braucht.

**Neue Ereignisse einbauen.** Dafür gibt es genau eine Stelle: eine Klasse, die `EventSource` erfüllt, und eine
Zeile in `EventSources.standard()`. Sie bekommt einmal je Sekunde das Bild des Marktes (`MarketScene`: Kerzen,
Tageskerzen, erkannte Muster, Marken, Zeitebenen, Indikatorgruppen, laufender Kurs) und meldet, was eben
geschehen ist, als `MarketEvent` mit seinen Tönen. Menüeintrag, Merken der Wahl, Reihenfolge, Abstand zu
anderen Sätzen und die Antwort der Indikatoren kommen von selbst. Die vier vorhandenen Quellen (`ZoneSource`,
`FormationSource`, `DivergenceSource`, `AverageCrossSource`) sind die Vorlage.

**Eigene Entscheidungen, nicht gehört und nicht an echten Kursen geprüft:** alle Schwellen (Breite des
Korridors, Abstände zwischen Sätzen, ab wann Umsatz als viel gilt, ab wann die Schwankung als zusammengedrückt
gilt), die Voreinstellung alle an, und dass die Mustererkennung für die Musik alle Muster liest, auch die im
Chart ausgeblendeten. Ein sehr schneller Lauf, der die Tastatur verließe, setzt zwei Oktaven weiter innen fort.

Hörprobe des Orchesters aus dem Programm selbst: derselbe Aufruf wie oben mit
`--tests 'demo.ui.fx.sound.MarketMusicListeningTest.rendersTheOrchestra'` schreibt `orchester.wav` und dazu
jede Note mit Zeit und Spur. Mit `AITRADER_SOUNDFONT=<Datei.sf2>` spielen die Instrumente dieser Klangbank.

### Töne der Indikatoren (Stand 29.12.2026)

Jeder Indikator im Chart kann einen Ton bekommen, so wie er eine Farbe bekommt: Rechtsklick auf sein Kästchen
oben links, Untermenü "Ton". Zur Wahl stehen "Kein Ton" (Voreinstellung) und sieben Klänge (Harfe,
Glockenspiel, Klavier, Marimba, Flöte, gezupfte Streicher, Horn, `IndicatorSound`). Beim Auswählen erklingt
der Klang zur Probe, erst wie bei "nach oben", dann wie bei "nach unten". Die Wahl steht beim Indikator in den
Fenstereinstellungen (`sound`) und übersteht den Neustart.

Ein Ton ist immer kurz: drei Töne, steigend in Dur für "nach oben", fallend in Moll für "nach unten". Es gibt
keinen Dauerklang. **Wann** es klingt, ergibt sich aus dem Indikator und seinen eigenen Parametern
(`analysis.sound.IndicatorSignal`), nichts wird für den Ton ein zweites Mal eingestellt:

| Indikator | Es klingt, wenn |
|---|---|
| SMA, EMA, WMA | der Kurs die Linie kreuzt; wahlweise, wenn der Durchschnitt einen anderen Durchschnitt des Charts kreuzt |
| Bollinger, Envelopes | der Kurs das Band nach oben oder unten verlässt |
| RSI, Stochastik, CCI, Williams %R | der Wert über die obere oder unter die untere Linie geht |
| MACD | die MACD-Linie ihre Signallinie kreuzt |
| Momentum, ROC | der Wert die Nulllinie kreuzt |

Alle anderen Indikatoren haben keinen solchen Moment; ihr Eintrag "Ton" ist grau.

Die obere und untere Linie von RSI, Stochastik, CCI und Williams %R stehen jetzt unter "Parameter bearbeiten"
("Obere Linie", "Untere Linie", vorbelegt wie bisher, z. B. 70 und 30). Sie gelten für die gestrichelten
Linien im Chart und für den Ton gemeinsam. Im Kurznamen ("RSI 14") erscheinen sie nicht.

Gegen Dauerklingeln: Ein Kurs, der um die Linie zittert, zählt erst als gekreuzt, wenn er ein Zehntel der
üblichen Kerzenspanne darüber oder darunter liegt; ein Wert über der oberen Linie muss erst ein Stück
zurückkommen, bevor er erneut klingen kann. Das erste Ergebnis nach einem anderen Wert, einem anderen
Intervall oder einer Lücke in den Kerzen stellt nur fest, wo es steht, und klingt nicht. Ausgeblendete
Indikatoren klingen nicht.

Die Töne (`IndicatorSounds`) brauchen die Note im Chart nicht, folgen aber dem Schalter an der Uhr und dem
Lautstärkeregler der Note, werden leiser, solange ein Berater spricht, und schweigen bei offenem Mikrofon. Sie
laufen über dieselbe Ausgabe wie Glocke und Musik (`SoundOutput`).
