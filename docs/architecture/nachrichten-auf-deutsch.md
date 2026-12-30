# Nachrichten auf Deutsch

Viele Quellen liefern englische Überschriften. Jedes Fenster, das Überschriften zeigt, kann sie auf Deutsch zeigen. Der Dienst
dafür ist `NewsInGerman` (`application.news`), ohne Fenster, für alle derselbe.

```java
NewsInGerman german = context.research().findOr(NewsInGerman.class, NewsInGerman.none());

label.setText(german.shown(headline));            // deutsch, wenn bekannt, sonst das Original
german.wish(List.of(headline, …));                // für das, was gerade zu sehen ist
Subscription open = german.onChange(() -> Platform.runLater(this::render));   // Neues ist da oder der Schalter wurde bewegt
…
open.close();                                     // beim Schließen des Fensters
```

| Aufruf | Bedeutung |
|---|---|
| `headline(original)` | die gespeicherte Übersetzung, sofort; leer bei deutschen, unbekannten und bei ausgeschaltetem Dienst |
| `shown(original)` | dasselbe mit dem Original als Ersatz |
| `wish(originale)` | Wunsch für sichtbare Überschriften. Deutsche, bekannte und schon gefragte zählen nicht, man darf also alle sichtbaren nennen, auch bei jedem Neuzeichnen |
| `summary(text)`, `wishSummary(titel, text)` | dasselbe für den einen Text, den der Nutzer gerade geöffnet hat: höchstens drei deutsche Sätze |
| `on()`, `on(ja/nein)` | der Schalter des Nutzers, er gilt in jedem Fenster |
| `obstacle()` | ein Satz, warum gerade nichts übersetzt wird; leer, solange nichts im Weg steht |
| `spentToday()` | was das Übersetzen heute gekostet hat |

Kein Aufruf wartet. Gemeldet wird auf einem eigenen Thread.

## Was es kostet

Gefragt wird über `BackgroundModel` ([KI im Hintergrund](ki-im-hintergrund.md)): Es gilt die gemeinsame Tagesgrenze, und in der
Kostenliste steht „Nachrichten übersetzen“. Damit wenig zusammenkommt:

- Nur was auf dem Bildschirm steht, bis zu 25 Überschriften in einer Frage.
- Ob eine Überschrift fremd ist, entscheidet `HeadlineLanguage` an ihren Wörtern, ohne Modell. Im Zweifel bleibt sie, wie sie ist.
- Jede Übersetzung wird 60 Tage aufgehoben (`research/news/cache/german.json`), die Überschrift aus zwei Quellen zählt einmal.
- Antwortet niemand, wartet der Dienst: bis zum nächsten Tag bei erreichter Grenze, sonst 5 Minuten, dann länger. Hebt der Nutzer
  die Grenze an, geht es sofort weiter.

## Was nicht durchgeht

Eine Übersetzung, die eine Zahl enthält, die im Original nicht steht, wird verworfen, ebenso der klassische Fehler
„billion“ gleich „Billion“. Nach zwei unbrauchbaren Antworten bleibt das Original für immer.

Im Demo-Modus antwortet kein Modell; die Übersetzungen der erfundenen Überschriften stehen in `DemoGermanNews`.
