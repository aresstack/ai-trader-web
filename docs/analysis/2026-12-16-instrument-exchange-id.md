# Instrument-Handelsplatz-Kennung

Stand: 2026-12-16.

Statischer Befund: Im öffentlich abgerufenen ProTrader-Hauptbundle
`main.a9270e1dcffe11ae.js` ruft der Getter `instrumentExchangeId`
einen gemeinsamen Helfer mit Instrument-ID und Handelsplatz-ID auf.
Der Helfer verbindet zwei vorhandene Kennungen mit einem Punkt. Ein
weiterer Helfer trennt anhand dieses Punkts und erwartet zwei Teile.

Diese Beobachtung beschreibt das aktuelle Anbieterformat, keine
anbieterübergreifende Identitätsregel. Die Ableitung bleibt im
TBMX-Adapter. Eine erneute native Live-Abfrage der implementierten
Handelsplatzsuche wurde in diesem Arbeitsschritt nicht durchgeführt.
