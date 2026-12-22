# Build-Stand vor Beginn

Gemessen am 2026-12-22 auf `main` (Commit `b8b1c9d`), JDK 21, Gradle-Wrapper 8.14, JavaFX-Tests
unter Xvfb (`AITRADER_FX_TEST=1`).

| Modul | Tests | Fehler | Übersprungen |
|---|---|---|---|
| ai-trader-core | 271 | 0 | 0 |
| ai-trader-analysis | 78 | 0 | 0 |
| ai-trader-adapter-tbmx | 57 | 0 | 0 |
| ai-trader-adapter-comdirect | 29 | 0 | 8 |
| ai-trader-adapter-demo | 22 | 0 | 0 |
| ai-trader-adapter-keepass | 3 | 0 | 0 |
| ai-trader-adapter-windows | 2 | 0 | 1 |
| ai-trader-launcher | 5 | 0 | 0 |
| ai-trader-desktop | 113 | 0 | 0 |
| **gesamt** | **580** | **0** | **9** |

`gradlew build`: erfolgreich, 6 min 23 s. Die übersprungenen Tests brauchen eine Live-Sitzung
bzw. Windows. CI auf `main` für denselben Commit: grün.

Zum Vergleich: Nach der Umsetzung des Handelssystems (2026-12-22, Stand der Endabnahme) lief
derselbe Build mit 1198 Tests, 0 Fehlern und 9 übersprungenen Tests; siehe [abnahme.md](abnahme.md).

## Befehle

```
# Voller Build mit JavaFX-Tests
AITRADER_FX_TEST=1 xvfb-run -a --server-args="-screen 0 1920x1080x24" ./gradlew build

# Fachliche Tests eines Moduls
./gradlew :ai-trader-core:test :ai-trader-analysis:test :ai-trader-adapter-local:test

# Smoke-Test der Anwendung und ausführbares Jar mit Java-8-Launcher
xvfb-run -a ./gradlew :ai-trader-desktop:run --args=--smoke-test
./gradlew :ai-trader-desktop:appJar
xvfb-run -a java -jar ai-trader-desktop/build/libs/AiTrader.jar --smoke-test
```

Java-Zielversionen: alle Module `release 21`, nur `ai-trader-launcher` `release 8` (seine Tests
laufen mit 21). `verifyLauncherInJar` prüft, dass der Launcher im Jar Klassenformat 52 hat.

Bekannt: `TbmxSharedSubscriptionsTest` kann unter voller paralleler Last in ein Zeitlimit laufen
und besteht einzeln.
