# First Java live news slice

Status: local implementation. On 16 December 2026 the user confirmed successful interactive Edge login followed by retrieval of 2369 headlines in the JavaFX client. No real headlines or banking payloads are included in this repository.

## Architecture

- Core: BrokerSessionPort separates application-wide connection control from NewsPort. LiveNews only loads headlines.
- TBMX adapter: JDK 21 WebSocket transport, protocol negotiation, snapshot retrieval and JSON mapping.
- Comdirect adapter: dedicated interactive Edge login, authorized local session, no application password input and no persistent session export. One shared connection per desktop instance.
- Desktop: ConnectionController owns connection state and asynchronous actions. Main status bar and hamburger menu are the central entry points. News view observes the connection state, loads when connected, refreshes through the existing dock toolbar, filters Today/All and headline search, and releases its observer on close. It contains no login controls or simulation tab.

The original successful Java login and news snapshot wire request are unchanged by this UI refactoring. The new interface has passed local build and smoke checks; the complete authenticated workflow still needs a repeat test with the revised UI. Other desktop views remain synthetic placeholders. The connection indicator reflects local transport state, not an independent continuous server authorization check.

No credentials, session secrets, banking payloads or real news content are stored or logged. Respect server-enforced session expiry and provider authorization. The implementation is versioned in the public project at the owner's request. Provider authorization and data rights remain open.

Article reading: separate NewsArticlePort and ReadNewsArticle use case, on-demand newsBody snapshot, resizable reader below or beside the headlines, and stale-selection protection. Local protocol tests passed; the live article request still needs verification. Limitations: snapshot only, no delta subscription, automatic reconnect or keepalive. The other desktop widgets still use synthetic data.