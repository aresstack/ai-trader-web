/**
 * Prices of one underlying from several sources side by side: venue quotes, issuer indications,
 * values reconstructed from linear products and delayed third-party values. Each candidate names
 * its kind, age and origin; a rating says what it may be used for. Only a venue quote can ever be
 * tradable. Everything else is an orientation and is handed on with
 * {@link com.aresstack.aitrader.domain.trading.DataQuality#MODEL}.
 */
package com.aresstack.aitrader.domain.trading.marketdata;
