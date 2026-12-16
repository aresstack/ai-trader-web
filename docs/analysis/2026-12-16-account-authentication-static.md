# Lesende Kontendienste: statische Authentifizierungsanalyse

Der aktuelle Webclient `main.a9270e1dcffe11ae.js` setzt nach erfolgreicher
WebSocket-Verbindung den Tokenwert `-` für diese Sitzung. Der Connector
verwendet denselben Sitzungskontext für `accountIds`, `portfolio`,
`cash` und `orders`. Der Tokenwert ist kein personenbezogenes
Sitzungsgeheimnis. Der Systemwährungs-Helfer des aktuellen Clients liefert
`EUR`. Die Portfolio-Cash-Projektion behandelt den Positionswert als Wert
in dieser Systemwährung; die Anzeige leitet deshalb die Einheit im
comdirect-Adapter ab.

Dies ist ein statischer Codebefund, kein Nachweis, dass eine bestimmte
Berechtigung oder Antwortstruktur für den nativen Client funktioniert.
Der reguläre Login, die Sitzungsprüfung und die Benutzerberechtigungen
bleiben erforderlich. Keine privaten Antwortwerte in Logs übernehmen.
