# Volatilität

Das Fenster „Volatilität“ (`PanelKind.VOLATILITY`) steht in der rechten Seitenleiste und folgt über seine Kette dem Wert, der
gerade betrachtet wird. Es stellt zwei Zahlen nebeneinander:

- **Tatsächlich:** wie stark der Kurs in den letzten 20 Handelstagen geschwankt hat, aufs Jahr gerechnet
  ([Schwankung je Aktie](statistik-je-aktie.md)).
- **Erwartet:** womit der Markt rechnet.

Alles kommt aus einem Dienst, den auch andere Fenster nehmen:

```java
Volatilities service = context.research().find(Volatilities.class).orElseThrow();
service.follow(instrument, picture -> …)       // sofort das Gespeicherte, dann das Neue
service.await(instrument, Duration.ofSeconds(20))
```

## Woher die erwartete Schwankung kommt

1. **Volatilitätsindex**, wenn es einen für den Index gibt (`VolatilityIndexes`): VDAX-New für den DAX, VSTOXX für den
   EURO STOXX 50, VIX für den S&P 500. Sein Stand ist die erwartete Schwankung der nächsten 30 Tage. Ein Stand, der älter als
   sieben Tage ist, zählt nicht. Wer den Volatilitätsindex selbst ansieht, sieht das Bild seines Index.
2. **Optionsscheine** für alles andere, also auch für jede Aktie (`WarrantVolatility`). Gefragt werden dieselben Scheine, die
   die [Produktsuche](neue-fenster.md) ohnehin sucht. Es zählen Scheine mit Basispreis höchstens 12 % vom Kurs entfernt und
   mindestens 25 Tagen Restlaufzeit. Ab drei Emittenten zählt jeder Emittent gleich. Unter drei Scheinen steht dort „–“.

Der Wert aus Scheinen enthält die Marge der Emittenten und liegt deshalb meist etwas über dem einer Optionsbörse. Das steht im
Hinweis am Wert.

## Was sich daraus ergibt

- Ein Satz: ob Optionsscheine gerade teuer, günstig oder wie üblich sind. Ohne erwartete Schwankung sagt er etwas über den Kurs.
- Der Rang innerhalb der letzten zwölf Monate, von ruhig bis unruhig.
- Was an einem Tag üblich ist, in Prozent und im Kurs (Schwankung geteilt durch die Wurzel aus 252).
- Bei einem klassischen Optionsschein zusätzlich seine eigene Schwankung und die vergleichbarer Scheine.

## Der Verlauf der Erwartung

Für Aktien gibt es keinen früheren Verlauf zu kaufen oder zu lesen. Das Fenster schreibt den Wert deshalb selbst mit, einmal am
Tag, solange die Heimatbörse geöffnet ist (`ExpectedDiary`, Datei `volatility/expected.json`). Die Linie beginnt an dem Tag, an dem
der Wert zum ersten Mal angesehen wurde.

## Für die Berater

`statistics_volatility` nennt dasselbe Bild in Worten.

## Noch nicht mit einer echten Anmeldung geprüft

- ob comdirect Tageskurse für VDAX-New, VSTOXX und VIX liefert. Ohne sie nimmt das Fenster Optionsscheine
- ob genug Scheine mit brauchbarem Kurs gefunden werden und wie lange die Suche dauert
