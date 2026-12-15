# Native WebSocket proof of concept

2026-12-15. A local Python test process on Windows launched a dedicated Edge browser using Playwright for the normal interactive comdirect login. The test did not require the ProTrader UI to finish loading. The native WebSocket client was independent of the browser and received endpoint-scoped session material in local process memory only. No session secrets were logged, committed or returned to the assistant.

## Observed results

- Native WebSocket opened successfully after the regular login.
- TBMX protocol negotiation succeeded.
- A read-only Deutsche Telekom Frankfurt ticker subscription returned last price 27.20 EUR, quality realtime.
- The dedicated browser context and browser were closed normally.
- A second ticker subscription on the same native WebSocket returned last price 27.20 EUR, quality realtime.
- Local status file reported `stage: finished`, at 2026-12-15T02:16:43.354558Z. The native test process subsequently exited.

## Interpretation and limitations

The existing native WebSocket can receive a new market-data snapshot after the dedicated browser closes. This proves short-term browser-independent data communication in the tested session; it does not establish how long the session lasts, whether reconnecting without a browser succeeds, or whether the approach is supported by the provider. The price was the last available quote, not evidence of a new trade. Session expiry and provider authorization must be respected. The test was read-only. The target Java 8 implementation is not yet built or tested.

The preceding UI-dependent login detection caused unnecessary waiting; the successful test used arrival at the ProTrader origin as the trigger, with server acceptance as the actual authentication check. The test window closes intentionally; future user-facing tests should clearly communicate this behavior before running.
