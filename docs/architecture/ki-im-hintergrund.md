# KI im Hintergrund

Manches erledigt das Programm mit einem Sprachmodell, ohne dass jemand einen Berater fragt: Nachrichten übersetzen, einen
Tagesbericht formulieren, eine fertige Rechnung in Worte fassen. Dafür gibt es genau einen Weg, den Dienst
`BackgroundModel` (`application.background`). Alle Teile des Programms teilen sich eine Tagesgrenze, und der Nutzer sieht
in den Einstellungen unter „Berater“, was wofür ausgegeben wurde.

Niemand fragt an ihm vorbei. Ein eigener Aufruf eines Modells, eine eigene Grenze oder ein eigener Zähler gehören nicht in
ein Fenster.

## So wird gefragt

```java
BackgroundModel ki = setup.services().find(BackgroundModel.class).orElseThrow();

BackgroundTask task = BackgroundTask.of("Nachrichten übersetzen",      // steht so in der Kostenliste
                "Übersetze jede Zeile ins Deutsche, eine je Zeile.",   // Rolle und Form der Antwort
                headlines)                                             // das Material, mehr weiß das Modell nicht
        .answer(600);                                                  // höchstens so viele Token Antwort

ki.later(task).whenComplete((answer, failure) -> …);                   // auf eigenem Thread
```

- `ask` wartet auf die Antwort und gehört nie auf den JavaFX-Thread, `later` fragt nebenher, höchstens zwei Aufgaben zugleich.
- Keine Antwort heißt `BackgroundRefusal` (bei `later` als Ursache). `reason()` sagt, warum: `OFF` abgeschaltet, `NO_MODEL` nichts
  eingerichtet oder KeePass zu, `LIMIT` Tagesgrenze, `FAILED` das Modell hat nicht geantwortet. `getMessage()` ist ein Satz
  für den Nutzer.
- **Es muss immer ohne Antwort gehen.** Das Fenster zeigt dann, was das Programm selbst weiß: die Schlagzeile im Original, den
  Bericht aus seinen Zahlen. Eine Fehlermeldung ist es nicht wert, höchstens ein kleiner Hinweis.
- Dasselbe wird nie zweimal bezahlt. Dieselbe Frage bekommt einen Tag lang die gespeicherte Antwort, `keepFor(…)` ändert die
  Dauer, `Duration.ZERO` fragt immer neu. Fragen zwei Fenster zugleich dasselbe, wartet das zweite auf die Antwort des ersten.
- `withThoroughModel()` nimmt das größere der beiden Modelle, die für die Berater gewählt sind. Ohne diesen Zusatz antwortet
  das schnelle, das fast immer reicht und oft nur ein Zehntel kostet.
- `wishedByUser()` steht nur an Aufgaben, die der Nutzer gerade selbst angestoßen hat, zum Beispiel mit einem Knopf „Auswerten“.
  Sie zählen mit, die Tagesgrenze hält sie nicht auf. Was teurer als ein Cent werden kann, sagt es vorher am Knopf:
  `quote(task).words()` liefert „höchstens 3 US-Cent“ oder „kostenlos“ (fragt nach Preisen, also nicht auf dem JavaFX-Thread).

Viele kleine Fragen fasst man zu einer zusammen: zwanzig Schlagzeilen in einem Auftrag kosten einmal die Anleitung statt zwanzigmal.

## Zahlen kommen aus dem Programm

Das Modell formuliert und wägt ab, es rechnet nicht. Kurse, Termine und Trefferquoten stehen im Material und werden aus der
Antwort nur übernommen, wenn sie dort vorkommen. Wer Zahlen in der Antwort zulässt, prüft sie gegen das Material.

`StatedFigures.of(material).cover(satz)` sagt, ob jede Zahl und jeder Tag eines Satzes im Material steht, deutsch oder englisch
geschrieben, gerundet nur hinter „rund“, „etwa“ und dergleichen. Ein Satz, der das nicht erfüllt, fällt weg; verbessert wird er
nicht. So prüft das Abwägen der Handelsideen. Der Tagesbericht prüft strenger, weil seine Aussagen einzeln vorliegen: Dort muss
auch der Name zur Zahl passen, und aus einem Plus darf kein Rückgang werden (`SentenceCheck`).

## Was es kostet

Vor jeder Frage wird der höchste mögliche Preis für die Tagesgrenze vorgemerkt, danach der wirkliche gebucht. So kommen auch
mehrere Fragen zugleich nicht über die Grenze, und eine gescheiterte gibt ihren Anteil zurück.

| Dienst | Preis vorher | Preis nachher |
| --- | --- | --- |
| OpenRouter | aus der öffentlichen Modellliste, einmal am Tag gelesen | nennt der Dienst zu jeder Antwort |
| eigener Rechner oder eigenes Netz | kostenlos | kostenlos |
| anderer Dienst ohne Preisliste | 5 US-Cent je Frage angenommen | aus den Token geschätzt, sonst 5 US-Cent |

Vorgabe sind 10 US-Cent am Tag. Beim allerersten Mal erscheint eine Meldung, wofür die KI gerade arbeitet und was sie höchstens
kostet, und eine am Tag, wenn die Grenze erreicht ist. Beide führen zu den Einstellungen.

Gespräche mit den Beratern laufen nicht über diesen Dienst, werden aber mitgezählt (`note`) und nie gestoppt. Das Werkzeug
`ai_costs` lässt einen Berater die Frage „Was hat mich die KI heute gekostet?“ beantworten; die Grenze ändert nur der Nutzer.

Gespeichert wird unter `research/background/`: die Grenze und die Kosten der letzten 60 Tage in `spending.json` (gehört zur
Sicherung), die Antworten in `cache/` (gehören nicht dazu).
