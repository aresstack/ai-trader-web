# First Java live news slice

> History. The window described here was replaced on 30 December 2026 by [Nachrichten](../oberflaeche/nachrichten.md): `NewsDesk` collects all
> sources, `StoriesView` shows them. Still valid is what this page says about the connection: `NewsPort` stays `SNAPSHOT`, and the snapshot of
> `newsItems` covers only about the last ten days and carries no category. Older news on one security and the categories come from the public
> pages of comdirect (`ComdirectNews`).

Status: local implementation. On 16 December 2026 the user confirmed successful interactive Edge login followed by retrieval of 2369 headlines in the JavaFX client. No real headlines or banking payloads are included in this repository.

## Architecture

- Core: BrokerSessionPort separates application-wide connection control from NewsPort. LiveNews only loads headlines.
- TBMX adapter: JDK 21 WebSocket transport, protocol negotiation, snapshot retrieval and JSON mapping.
- Comdirect adapter: dedicated interactive Edge login, authorized local session, no application password input and no persistent session export. One shared connection per desktop instance.
- Desktop: ConnectionController owns connection state and asynchronous actions. Main status bar and hamburger menu are the central entry points. News view observes the connection state, loads when connected, refreshes through the existing dock toolbar, filters Today/All and headline search, and releases its observer on close. It contains no login controls or simulation tab.

The original successful Java login and news snapshot wire request are unchanged by this UI refactoring. The new interface has passed local build and smoke checks; the complete authenticated workflow still needs a repeat test with the revised UI. Other desktop views remain synthetic placeholders. The connection indicator reflects local transport state, not an independent continuous server authorization check.

No credentials, session secrets, banking payloads or real news content are stored or logged. Respect server-enforced session expiry and provider authorization. The implementation is versioned in the public project at the owner's request. Provider authorization and data rights remain open.

Article reading: separate NewsArticlePort and ReadNewsArticle use case, on-demand newsBody snapshot, resizable reader below or beside the headlines, and stale-selection protection. Local protocol tests passed; the live article request still needs verification. Limitations: snapshot only, no delta subscription, automatic reconnect or keepalive. The other desktop widgets still use synthetic data.

## Filters and history (ticket #19)

> Gone since 31 December 2026: `NewsFilter`, `NewsSelection`, `NewsPort.historyMode()` and `loadNews(Instant)`. The window filters with
> `StoryFilter`, and everything older than the snapshot comes from the program's own 90 days, see
> [Ein Bestand für alle Nachrichten](nachrichten-bestand.md).

- Core: `NewsPeriod` (Heute, Seit gestern, 3 Tage, 1 Woche, 2 Wochen, 1 Monat, Alle; anchored at local midnight like the relative ranges of the original ProTrader), `NewsFilter` (period, sources, countries/regions, text, instrument) and `NewsSelection` (matches, coverage, available sources/countries, metadata gaps). Filter logic is UI-independent and unit-tested.
- Server history vs. local filtering: `NewsPort.historyMode()` declares `SERVER_HISTORY` or `SNAPSHOT`. Only a server-history provider receives the period start (`loadNews(Instant)`). The TBMX port stays `SNAPSHOT`, because period parameters of the web `newsItems` request are not verified; periods then filter the delivered snapshot locally. The status line shows hits of delivered headlines, and the tooltip shows the delivered span and its origin. When a period reaches further back than the oldest delivered headline the status says "Bestand erst ab …" instead of implying older news.
- Metadata: `countryIds` are taken verbatim (textual or numeric) from the provider. Headlines without source or country never match a restricted filter unless "Ohne Angabe" is selected; nothing is guessed. Comparable legacy semantics: `NewsRequestManager` with instrument/country/text filters and `News.isActiveInRange`.
- Persistence: period, sources and countries are stored per news panel in `NewsSettings` via the `ConfigureNews` command (null fields keep their value). Older workspace files without these fields load as "Alle". The free-text search remains transient.
