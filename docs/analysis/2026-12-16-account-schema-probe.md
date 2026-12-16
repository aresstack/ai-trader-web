# Lesender Konten-Strukturtest

Der auf ausdrückliche Nutzerfreigabe eingesetzte Diagnosemodus
`--inspect-account-schema` verwendet die reguläre zentrale Anmeldung.
Er fragt anschließend `accountIds` und für eine der gelieferten Kennungen
`portfolio`, `cash` und `orders` über dieselbe TBMX-Verbindung ab.
Er führt keine Orderoperation aus.

Die Konto-ID verbleibt im Prozessspeicher. Die Ausgabe enthält nur
Datentypen sowie Feldnamen aus einer festen technischen Zulassungsliste.
Unbekannte Feldnamen erscheinen ausschließlich als `<other-fields>`.
Text-, Zahlen- und andere Antwortwerte sowie Fehlertexte des Servers
werden nicht ausgegeben. Ein Ablehnungs- oder Timeout-Zustand wird als
Kategorie angegeben.

Synthetische Tests prüfen die Abfragefolge und die Filterung der Ausgabe.
Eine erfolgreiche reguläre Bankanmeldung ist Voraussetzung für einen
Live-Befund; ein laufender oder fehlgeschlagener Login belegt keine
Antwortstruktur. Die Diagnose öffnet eine eigene Sitzung, wodurch eine
bestehende Bank-Sitzung möglicherweise beendet wird.
