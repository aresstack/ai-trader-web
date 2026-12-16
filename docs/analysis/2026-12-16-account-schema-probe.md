# Lesender Konten-Strukturtest

Der auf ausdrückliche Nutzerfreigabe eingesetzte Diagnosemodus
`--inspect-account-schema` verwendet die reguläre zentrale Anmeldung.
Er fragt anschließend `accountIds` und für die gelieferten Kennungen
`portfolio`, `cash` und `orders` über dieselbe TBMX-Verbindung ab.
Die Strukturen werden ohne Kennung oder Wert zusammengefasst.
Er führt keine Orderoperation aus.

Die Konto-ID verbleibt im Prozessspeicher. Die Ausgabe enthält nur
Datentypen sowie Feldnamen aus einer festen technischen Zulassungsliste.
Unbekannte Feldnamen erscheinen ausschließlich als `<other-fields>`.
Text-, Zahlen- und andere Antwortwerte sowie Fehlertexte des Servers
werden nicht ausgegeben. Ein Ablehnungs- oder Timeout-Zustand wird als
Kategorie angegeben.

Der autorisierte Lauf lieferte ausschließlich folgende Struktur:
`accountIds` als Liste von Zeichenketten, `portfolio` als Objekt mit
numerischem `netValue` und einer `positions`-Liste, `cash` als Liste
von Objekten mit numerischem `amount` und `currencyId` als Zeichenkette,
und `orders` als Objekt mit einer `orders`-Liste. Es wurden keine
Antwortwerte protokolliert. Die Felder einzelner Positionen und Orders sind
durch diesen Lauf nicht bestätigt.

Synthetische Tests prüfen die Abfragefolge und die Filterung der Ausgabe.
Eine erfolgreiche reguläre Bankanmeldung ist Voraussetzung für einen
Live-Befund; ein laufender oder fehlgeschlagener Login belegt keine
Antwortstruktur. Die Diagnose öffnet eine eigene Sitzung, wodurch eine
bestehende Bank-Sitzung möglicherweise beendet wird. Das Anwendungsfenster
bleibt nach dem Test für die Nutzerin oder den Nutzer geöffnet.
