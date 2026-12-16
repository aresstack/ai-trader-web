# TBMX-Abonnements und Chart-Zeiträume

Stand: 2026-12-16.

Die statische Prüfung der öffentlich abgerufenen Ressourcen
`tbmx-shared-worker.js.7992650f35cbbb6f.js` und
`main.a9270e1dcffe11ae.js` ergab:

- Die Deltaoperationen kopieren und überspringen eine Anzahl UTF-16-Zeichen
  der bisherigen Antwort oder fügen URI-dekodierten Text ein. Das gesamte
  Ausgangsdokument muss verarbeitet werden.
- Ein Delta ohne vorherigen vollständigen Datenstand ist ein Fehler.
- Die Chartkonfiguration enthält die in `ChartRange` hinterlegten
  Kombinationen aus Zeitraum und Granularität.

Die Implementierung überträgt diese Regeln auf eigene Adapterklassen.
Synthetische Tests prüfen parallele Requests, Abmeldung, Text-Deltas und
die Ersetzung vollständiger historischer Aggregatdaten einschließlich
Volumen. Eine erneute native Live-Verifikation am Broker ist offen.
Eine automatische Brokeranmeldung nach Verbindungsverlust ist nicht
implementiert. Laufende Abonnements erhalten einen Fehler. Nach erneuter
manueller Anmeldung öffnen Chart, Watchlist und Ordervorbereitung ihre
ausgewählten lesenden Abonnements erneut.
