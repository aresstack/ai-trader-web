# Nachrichten-Abos

Stand: 30.12.2026

Ein Abo ist ein Dauerauftrag für Nachrichten: ein RSS- oder Atom-Feed eines Verlags oder einer Behörde, oder
eine Suche, die ein Suchdienst als Feed beantwortet. Abos legt der Nutzer an oder ein Berater für ihn. Ein eigenes
Fenster haben sie nicht: Sie stehen im Fenster „Nachrichten“ in der Auswahl oben links, jedes mit der Zahl seiner
neuen Meldungen. Der Tooltip sagt, was gelesen wird, wofür, wer es bestellt hat, seit wann und wann zuletzt. Ist ein
Abo ausgewählt, steht am Ende derselben Liste „abbestellen“.

Verfolgen lässt sich ein Thema dort, wo es auftaucht: neben der Suche, an einer Meldung und mit der rechten
Maustaste an jedem Wertpapier. Ein Feld nimmt Suchwörter oder eine Adresse, „Vorschläge“ nennt Feeds bekannter
Verlage. Die Adresse darf die eines Feeds sein oder die einer normalen Webseite:

- Die Seite wird einmal gelesen, um ihren Feed zu finden: zuerst den, den sie in ihrem Kopf für Feedreader nennt
  (`link rel="alternate"`), sonst einen Link auf derselben Webseite, der nach einem Feed aussieht. Führt der zu einer
  Übersicht der Feeds, geht es von dort noch einen Schritt weiter, höchstens drei Seiten im Ganzen.
- Nennt eine Seite mehrere Feeds, zählt der ihres Ressorts (`…/wirtschaft/` zu `…/wirtschaft/rss`), sonst der erste.
  Feeds mit Leserkommentaren zählen nicht.
- Abonniert wird die Adresse des Feeds, die Seite selbst wird nie wieder abgerufen. Der Titel des Feeds wird der Name
  des Abos, ohne den Werbespruch dahinter.
- Lehnt eine Seite den Abruf ab, steht das da, und es bleibt bei diesem einen Versuch.

## Was ein Abo tut

- Die Adresse wird einmal gelesen, bevor das Abo gilt. Liefert sie keinen Feed, entsteht kein Abo.
- Danach wird jedes Abo höchstens alle 30 Minuten gelesen, im Hintergrund, auch wenn das Fenster zu ist.
  „Aktualisieren“ liest die Themen auf dem Bildschirm sofort, höchstens einmal je Minute.
- Übernommen werden Überschrift, Zeit, Verlag, Link und der kurze Anreißer, den der Feed selbst mitgibt.
  Artikeltexte werden nicht gelesen.
- Jede Meldung bleibt einmal erhalten (gleicher Link = gleiche Meldung), je Abo die neuesten 300. So bleiben
  die Meldungen der letzten Tage sichtbar, obwohl ein Feed selbst nur die neuesten zeigt.
- Jede Meldung trägt die Herkunft ihres Abos (`NewsSubscription.origin`). So stehen die Meldungen aller Abos auch
  zwischen allen anderen Nachrichten, mit denselben Filtern, Übersetzungen und derselben Bündelung, und bei den
  Beratern in `data_news` ohne Symbol.
- Wer ein Abo abbestellt, nimmt seine Meldungen aus dem Fenster, außer eine andere Quelle brachte sie auch.
- Höchstens 40 Abos laufen gleichzeitig.

## Berater

| Werkzeug | Zweck |
| --- | --- |
| `news_subscriptions` | alle Abos mit Kennung, Zweck, Besteller, letztem Abruf |
| `news_feed_suggestions` | vorgeschlagene Feeds zum Weltgeschehen und die Suchdienste mit ihren Bedingungen |
| `news_subscribe` | Abo anlegen: `feed` oder `search`, immer mit `purpose` (wofür) |
| `news_subscription_read` | Meldungen eines Abos, auf Wunsch frisch gelesen |
| `news_unsubscribe` | ein Abo abbestellen, das ein Berater angelegt hat |

Ein Berater muss angeben, wofür ein Abo gut ist, und ist angewiesen, dem Nutzer in einem Satz zu sagen, was er
abonniert hat. Abos des Nutzers kann ein Berater nicht abbestellen; der Nutzer kann alle abbestellen.

## Suchdienste

**Google News** beantwortet jede Suche als Feed unter `news.google.com/rss/search?q=…&hl=…&gl=…&ceid=…`,
ohne Schlüssel. Zu den Bedingungen, geprüft am 29.12.2026:

- Laut der Beschreibung bei feeder.co steht in jedem dieser Feeds, er werde allein für die Anzeige von Google
  News in einem persönlichen Feedreader zur privaten, nicht gewerblichen Nutzung bereitgestellt. Den Feed selbst
  konnten wir aus der Entwicklungsumgebung nicht abrufen.
- Googles `robots.txt` schließt automatische Programme von dieser Adresse aus; unser eigener Abruf wurde
  deshalb abgelehnt.
- Die allgemeinen Nutzungsbedingungen von Google News (Fassung von 2006, weiter abrufbar) erlauben nur die
  Anzeige für den eigenen, nicht gewerblichen Gebrauch und untersagen, Inhalte mit Robotern zu beobachten oder
  zu kopieren und Ergebnisse umzuformatieren.

Das Programm liest einen solchen Feed wie ein Feedreader: nur auf ausdrückliches Abo, höchstens alle 30 Minuten,
mit 15 Sekunden Abstand zwischen zwei Abfragen bei Google, und zeigt Überschrift, Verlag und Link. Ob das
Auswerten der Überschriften durch ein Sprachmodell noch „Anzeige in einem Feedreader“ ist, sagt Google nicht.
Ein zugesagtes Limit gibt es nicht; zu dichte Abrufe beantwortet Google mit Ablehnung. Die Links führen über
Google zum Verlag, einen Anreißer gibt es nicht.

**GDELT** (`api.gdeltproject.org`, Ausgabe als RSS) ist frei, ohne Schlüssel und für automatische Abfragen
gedacht, bei höchstens einer Abfrage alle fünf Sekunden. Es durchsucht Nachrichtenseiten weltweit über drei
Tage. Die Treffer sind breiter und ungeordneter als bei Google News. Das Feed-Format von GDELT ist nicht live
geprüft: Die Entwicklungsumgebung teilt sich ihre Adresse mit anderen und wurde von GDELT abgewiesen.

## Vorgeschlagene Feeds

tagesschau (alle Meldungen, Ausland), BBC (World, US & Canada), NPR (News, Politics), The Guardian (World, US),
New York Times (World, Politics), Deutsche Welle, Der Spiegel, FAZ. Keiner wird gelesen, solange ihn niemand
abonniert. Die Adressen sind die von den Verlagen genannten und aus der Entwicklungsumgebung nicht abrufbar
gewesen; eine geänderte Adresse zeigt sich beim Anlegen, weil das Abo dann abgelehnt wird. Die
Nutzungsbedingungen der einzelnen Verlage wurden nicht einzeln gelesen. Solche Feeds sind in aller Regel nur
für die private, nicht gewerbliche Nutzung freigegeben.

## Technik

- Kern `application.subscriptions`: `NewsSubscription`, `NewsSubscriptions` (Liste, Abruf, Sammlung),
  `SubscriptionTools`, Ports `SubscriptionFeeds` und `SubscriptionStore`.
- Adapter `ai-trader-adapter-feeds`: `SubscribedFeeds` (liest jede Adresse, baut Suchadressen, `open` geht von einer
  Webseite zu ihrem Feed), `FeedLinks` (findet den Weg dorthin), `FeedCatalog.world()` (Vorschläge). `FeedHttp` kennt
  je Host einen eigenen Mindestabstand.
- Desktop `demo.ui.fx.research.news`: `SubscriptionSettings` (`research/news/subscriptions.json`), `StoryScopes`
  (Auswahl im Nachrichtenfenster), `FollowInput` und `FollowActions` (Thema verfolgen), Verdrahtung in `MarketIntel`
  (ein Hintergrund-Thread, alle fünf Minuten wird gelesen, was fällig ist). Die gesammelten Meldungen liegen im
  vorhandenen Nachrichtenspeicher unter `abo/<Kennung>`; das Nachrichtenfenster bekommt sie über `NewsDesk`, der nach
  jeder Änderung an den Abos sofort nachliest.
- Demo-Modus: `DemoSubscriptionFeeds` mit erfundenen Feeds, zwei Abos sind vorbelegt.

## Offen

- Abruf der echten Feeds auf Angelos Rechner (Google News, GDELT, die vorgeschlagenen Adressen).
- Keine Benachrichtigung, wenn ein Thema in mehreren Abos zugleich auftaucht, und kein Abendbriefing.
