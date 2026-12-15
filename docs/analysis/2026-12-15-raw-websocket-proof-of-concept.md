# Raw TBMX WebSocket proof of concept

2026-12-15. In the authenticated Argos browser context, a separate tab t2 loaded a same-origin JSON configuration document without Angular or the TBMX application. No session cookies or credentials were read, exported or stored.

- Native WebSocket upgrade accepted in 84 ms.
- Separate test: protocol version 79 accepted, server responded `connected` in 135 ms.
- Separate test: read-only ticker subscription for Deutsche Telekom Frankfurt returned a full snapshot in 227 ms. Fields: qualityId, pre, last, bid, ask, open, high, low, dayTotalSize. The known application placeholder `-` was used, not a copied session secret. No trading actions. Subscription and WebSocket closed at test completion.
- Earlier native curl and PowerShell ClientWebSocket tests without an authenticated session both returned HTTP 401 before TBMX negotiation.

## Consequence

Angular, Shared Worker and the manufacturer's data service are not required for the demonstrated raw market-data communication. The successful test still runs inside the existing authenticated browser context and does not establish that the same authentication can be used by a standalone Java process. The exact server-side authentication mechanism and supported session lifecycle remain open. No session material transferred. An independent authorized Java session remains to be demonstrated. Build the transport independently of the session provider and preserve server-enforced authentication and expiry.
