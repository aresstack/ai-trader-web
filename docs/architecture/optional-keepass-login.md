# Optionale KeePass-Anmeldung

Stand: 16.12.2026.

## Referenzen

- comdirect: BrowseService.performLogin nutzt Playwright, Benutzername und PIN. Alte Formularselektoren sind nicht mehr aktuell.
- Maestro: PlaywrightHueberBrowserSession verwendet Headless-Chrome, HueberCredentialResolver und KeePassLink; die Kopplung erfolgt über KeePassRPC.
- Space Harvester: Ursprung der von Maestro übernommenen KeePassRPC-Implementierung.
- AiTrader verwendet die MIT-lizenzierten Quellmodule maestro-keepass und maestro-secrets-api aus Maestro-Commit 12a505b863f44ae917cb8564fc6ae17ba33caf24 unverändert in ai-trader-adapter-keepass. Lizenz- und Herkunftsdateien liegen im Modul. Es werden ausschließlich Bibliotheksquellen übernommen, keine Einstellungen oder Datenbanken.

## Ablauf

1. Standardmäßig bleibt die manuelle Anmeldung in einem separaten, sichtbaren Edge-Fenster unverändert.
2. Optional unter Hamburger-Menü > Einstellungen > Zugänge den KeePassRPC-Client AiTrader koppeln. Der Einmalcode wird lokal im JavaFX-Dialog eingegeben.
3. Den eindeutigen comdirect-KeePass-Eintrag im editierbaren Dropdown auswählen oder manuell eingeben. Die Titel werden geladen, sobald die Seite „Anmeldung“ zu sehen ist, sowie nach der Kopplung. Im Eintrag muss eine offizielle HTTPS-Adresse von comdirect hinterlegt sein.
4. Automatische Anmeldung ausdrücklich aktivieren und speichern.
5. Die zentrale Verbindungsaktion startet die Anmeldung. Der lokal konfigurierte Zugang wird erst bei erkanntem comdirect-Loginformular und nur im lokalen Prozess verwendet. Bei fehlender Kopplung, fehlendem Eintrag oder gesperrtem KeePass bleibt das sichtbare Formular manuell nutzbar.
6. Der Adapter wartet auf unverdeckte Formularfelder, prüft das erwartete Format und füllt beide Felder einmal mit Tastaturereignissen. Erst nach erneuter Prüfung der Werte, der Login-Origin und des Formularziels klickt er einmal auf die konfigurierte Anmeldeschaltfläche. photoTAN bleibt manuell. Keine automatische Wiederholung.
7. Nach autorisierter Sitzung läuft der vorhandene Java-WebSocket-Client weiter; der dedizierte Browser wird geschlossen.

## Abgrenzung

LoginCredentialSource und LoginCredentials sind vom konkreten Passwortspeicher unabhängige Anwendungsports. ComdirectLoginForm ist Teil des Brokeradapters. KeePassLoginVault, BrokerLoginSettings und OwnerOnlyPairingStore liegen im KeePass-Adapter. Die JavaFX-Einstellungen und der Pairing-Dialog enthalten keine Brokerlogik.

Die persönliche Konfiguration enthält nur den gewählten Eintragstitel und die Opt-in-Einstellung; der KeePassRPC-Kopplungsschlüssel wird außerhalb des Repositorys unter dem Benutzerverzeichnis in einem zugriffsbeschränkten Ordner gespeichert. Kann die Beschränkung nicht hergestellt werden, gilt die Kopplung nur im Arbeitsspeicher. Keine Bankzugangsdaten, PINs, photoTAN-Daten oder Sitzungsdaten werden in AiTrader-Konfigurationsdateien gespeichert. Keine Geheimnisse in Logs oder Testfixtures.

Die öffentliche Anmeldeseite wurde auf Formularstruktur geprüft. Der erste automatische Live-Login, die tatsächliche KeePass-Kopplung und die photoTAN-Freigabe wurden noch nicht durchgeführt. Der sichtbare Edge-Browser bleibt für diesen ersten Integrationsschritt bewusst erhalten. Headless erst nach erfolgreicher Prüfung des vollständigen Ablaufs; Browserlosigkeit der Anmeldung ist nicht bewiesen. Keine Tarnung des Browsers oder Umgehung von Sicherheitsmechanismen.

## Tests

Gradle-Build, JavaFX-Smoke-Test, Tests mit synthetischem Pairing-Schlüssel und Tests der Login-Origin und Formularzielprüfung. Keine echte KeePass-Datenbank oder reale Bankzugangsdaten für die automatisierten Tests verwenden.

## Korrektur nach erstem Live-Versuch

Der Nutzer bestätigte die KeePass-Kopplung, meldete aber Scrollversuche bei sichtbarem Cookie-Banner und eine Warnung wegen fehlerhafter Zugangsdaten. Die genaue Ursache ist noch nicht nachgewiesen. Es wurde kein weiterer echter Anmeldeversuch ausgelöst.

Die frühere automatische Submit-Aktion wurde entfernt. Der neue Browsertest verwendet ausschließlich lokal abgefangene Anfragen mit synthetischen Eingaben und einem nachgebildeten Overlay. Er bestätigt, dass vor dessen Entfernen keine Eingabe erfolgt, beide Felder danach korrekt gefüllt werden und kein Submit stattfindet. Ausführen mit AITRADER_BROWSER_TEST=1 und Gradle-Test ComdirectLoginBrowserTest; benötigt installiertes Edge. Echte Formularfunktion und KeePass-Datenzuordnung sind noch zu bestätigen. Headless und automatisches Absenden bleiben bis zur erfolgreichen Live-Verifikation offen.

## Configurable browser locators

The settings dialog now has a Browser-Locatoren tab. Form, username, PIN, login action and cookie rejection are editable. Default values are centralized in LoginLocators, while LoginLocatorSettings persists only user overrides through local Java Preferences. Restoring defaults removes overrides upon saving. Each connection loads the current settings.

The default cookie action uses the accessible button name "Alle verweigern und Dialog schließen", observed and successfully invoked through Windows accessibility in the actual Edge window. The Playwright locator using that name is not yet verified against the real banner. The browser remains available for manual completion if the configured consent control is missing or ambiguous. The automatic bank form submission remains disabled pending live verification after cookie rejection.

The existing isolated login browser test and the settings persistence/reset test pass, as do the Gradle build and JavaFX smoke test. The additional dedicated consent locator browser test could not be run.

## Automatisches Absenden wieder aktiviert

Der Nutzer bestätigte im Live-Browser, dass der Cookie-Banner automatisch geschlossen und die Eingabefelder ausgefüllt werden. Die automatische Anmeldung klickt nun nach erneuter Prüfung beider Werte und des Formularziels genau einmal auf die konfigurierte Anmeldeschaltfläche. Bei Abweichungen bleibt die manuelle Anmeldung möglich. Der isolierte Browsertest mit synthetischen Daten bestätigt genau eine Formularübermittlung nach Entfernen des Overlays. Der vollständige Live-Login einschließlich photoTAN steht noch aus. Es wurde kein echter Anmeldeversuch durch den Test ausgelöst.

## Anmeldung ohne Browserfenster (Headless)

Unter Einstellungen > Anmeldung ist „Ohne Browserfenster anmelden“ nur bei aktivierter automatischer Anmeldung auswählbar. Standardmäßig ist es ausgeschaltet. Beim Deaktivieren der automatischen Anmeldung wird es ebenfalls deaktiviert. Die Einstellung wird lokal gespeichert und bei der nächsten Verbindung berücksichtigt.

Der Browser wird ohne sichtbares Fenster gestartet, sofern KeePass Anmeldedaten bereitstellt. Sind diese vor Browserstart nicht verfügbar, wird eine sichtbare manuelle Anmeldung angeboten. Scheitert die automatische Formularübermittlung im Headless-Modus, wird kein weiterer automatischer Versuch gestartet; der Nutzer kann das Häkchen entfernen und bewusst erneut verbinden. Warum eine Anmeldung nicht zustande kam, sagt `LoginTrouble` in Worten für den Nutzer. photoTAN bleibt manuell. Weitere notwendige Bankdialoge können einen sichtbaren Browser erfordern.

Der vollständige Headless-Live-Login wurde noch nicht bestätigt.

## Anzeige der Locator-Standardwerte

Standardwerte erscheinen als nicht markierbarer JavaFX-Prompt-Text. Nur individuelle Abweichungen sind echter Feldinhalt. Leere oder nur aus Leerzeichen bestehende Felder verwenden den Standard. Der Reset leert alle Felder; beim Speichern werden die zugehörigen lokalen Overrides entfernt. Bereits gespeicherte Abweichungen bleiben beim Öffnen sichtbar. Der optionale JavaFX-Test LocatorFieldsTest prüft Prompt-Text, Überschreiben, Löschen und Reset (AITRADER_FX_TEST=1).