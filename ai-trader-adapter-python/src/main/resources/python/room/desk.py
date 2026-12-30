"""The program's data for a script: prices, key figures, news, patterns, dates. Read only.

Everything comes from what the program itself knows and may show. Of the depot that is which shares are in it. There
is no way from here to an account, an order, a password, a file or the network. Times are plain local times of the
program, without a time zone.
"""
import json
import time as _time

import pandas as pd

import _room

__all__ = ["search", "members", "market", "prices", "closes", "patterns", "track_record", "signals", "fundamentals", "dividends",
           "earnings", "analysts", "insiders", "product", "news", "events", "rates", "now", "DataError"]

# What the running script has asked for already; the next one gets it fresh.
_kept = {}
_now = None
# How long the running script has waited for data.
_waited = 0.0
# What the user has to know about the data; it stands below everything the script shows.
_remarks = []


class DataError(Exception):
    """The program has no such data; the text says what it does have."""


def _begin(settings):
    global _now, _waited
    _now, _waited = pd.Timestamp(settings["now"]), 0.0
    _kept.clear()
    _remarks.clear()


def _remark(text):
    if text not in _remarks:
        _remarks.append(text)


def _ask(source, /, **question):
    question = {key: value for key, value in question.items() if value is not None}
    key = source + json.dumps(question, sort_keys=True, default=str)
    if key in _kept:
        return _kept[key]
    global _waited
    asked = _time.monotonic()
    state, _, answer = _room.ask(source, json.dumps(question, default=str)).partition("\n")
    _waited += _time.monotonic() - asked
    if state != "ok":
        raise DataError(answer or "Dazu hat das Programm keine Daten.")
    answer = json.loads(answer)
    _kept[key] = answer
    return answer


def _frame(answer, index=None):
    frame = pd.DataFrame(answer["columns"])
    for column in answer.get("times", ()):
        frame[column] = pd.to_datetime(frame[column], unit="ms")
    if index:
        frame = frame.set_index(index)
    frame.attrs.update(answer.get("about", {}))
    return frame


def _day(value):
    return None if value is None else str(pd.Timestamp(value).date())


def now():
    """The program's present as a Timestamp."""
    return _now


def search(text, limit=10):
    """Shares, indices, currencies and commodities that match a text: name, isin, wkn, symbol, type."""
    return _frame(_ask("search", text=str(text), limit=int(limit)))


def members(index):
    """Members of a share index as they are today, e.g. DAX, MDAX, S&P 500, Nasdaq 100, Dow Jones, or the shares in one
    of the user's watchlists, or in the depot ("Mein Depot"), those behind warrants included: name, isin."""
    return _frame(_ask("members", index=str(index)))


def market(name):
    """The shares of an index or of one of the user's watchlists side by side, one row each, on the newest trading day.

    name, isin, symbol, sector, industry, currency, then the figures of the screener: price, changes in percent, distance
    to highs and lows, volume, comparison with sector and market, market_cap, pe, ps, pb, dividend_yield, growth, margin,
    earnings_in. Unknown is NaN. attrs: market, day, members, labels (the German name of every column).
    """
    return _frame(_ask("market", name=str(name)))


def prices(name, days=365, period="1d", start=None):
    """Candles of one instrument by name, ISIN, WKN or US symbol: open, high, low, close, volume by time.

    period: 1m (today), 5m (3 days back), 15m or 30m (7 days), 1h (14 days), 1d (10 years). Prices are adjusted for
    splits, not for dividends. attrs: name, isin, venue, currency (empty for an index, which is quoted in points), index
    (the one to compare a share with), last_finished (False while the last candle moves).
    """
    return _frame(_ask("prices", name=str(name), days=int(days), period=str(period), start=_day(start)), "time")


def closes(names, days=365, period="1d", start=None):
    """Closing prices of several instruments side by side, one column each, in the currency each trades in.

    Instruments without prices are left out, which is said below the result; attrs: currency and missing, both by name.
    """
    names = [names] if isinstance(names, str) else [str(name) for name in names]
    answer = _ask("closes", names=names, days=int(days), period=str(period), start=_day(start))
    frame = _frame(answer, "time")
    missing = frame.attrs.get("missing", {})
    for name, reason in list(missing.items())[:5]:
        _remark(f"Ohne {name}: {reason}")
    if len(missing) > 5:
        _remark(f"Ohne {len(missing) - 5} weitere, siehe attrs['missing'].")
    if frame.attrs.get("note"):
        _remark(frame.attrs["note"])
    return frame


def patterns(name, days=365, period="1d"):
    """Chart and candlestick patterns the program recognises in the finished candles of an instrument.

    pattern, direction (bullish, bearish, neutral), status (forming, confirmed, failed, expired), match (0 to 100, how
    well the shape fits, no hit rate), start, end, known (the candle whose close made it known: act on the next one at
    the earliest), resolved (when a formation was confirmed or ended).
    """
    return _frame(_ask("patterns", name=str(name), days=int(days), period=str(period)))


def track_record(market="", trend="", phase=""):
    """How often the patterns, indicator signals, strategies and setbacks the program knows were right in the past.

    One row per signal and number of trading days after it (1, 5, 10, 20, 60). Bought at the open of the next day,
    moves and shares in percent. mean, median, higher (share of the cases that stood higher), beside what comparable
    shares did over the same days without the signal: usual_mean, usual_higher. advantage = mean - usual_mean, with
    its 95 % range low to high; check_advantage is the advantage in a later time that was kept apart as a check, verdict
    sums it up. market: us, de, eur; trend of the share: up, sideways, down; phase of the market: rising, mixed, falling.
    attrs: situation, securities, from, check_from, to, costs (of buying and selling, in percent), rules (by id).
    """
    return _frame(_ask("track_record", market=str(market), trend=str(trend), phase=str(phase)))


def signals(where="", days=5):
    """Which share gave which signal within the newest trading days (at most 60), newest first.

    where: a market (us, de, eur), a share, or empty for all measured shares. day, name, isin, market, signal, id; id
    is the one of track_record.
    """
    return _frame(_ask("signals", where=str(where), days=int(days)))


def fundamentals(name, by="year"):
    """Figures of a company in base units, one column per figure (German names such as Umsatz, Ergebnis je Aktie).

    by: "year" (index: business year), "quarter" (US companies), "now" (last twelve months and current values). The
    column estimate marks years to come. attrs: name, isin, units by column.
    """
    return _frame(_ask("fundamentals", name=str(name), by=str(by)), "period")


def dividends(name):
    """Dividends of a share: period, day, amount, currency, note."""
    return _frame(_ask("dividends", name=str(name)))


def earnings(name):
    """The last reports of a company (at most 8) and what the price made of each, newest first.

    day (of the report), period, eps, eps_forecast, revenue, revenue_forecast, currency, surprise (in percent), verdict
    (besser als erwartet, schlechter als erwartet, wie erwartet or empty), session (the trading day that answered), move
    (of the price on it, in percent), two_days (True: the hour of the report is unknown, the move covers two trading
    days). attrs: name, isin, next (the day of the next report as text, empty when unknown), next_estimated (True while
    the company has not announced that day), note (what is missing).
    """
    frame = _frame(_ask("earnings", name=str(name)))
    # Without any reaction the column holds nothing, and nothing has no type.
    return frame.astype({column: "float64" for column in ("eps", "eps_forecast", "revenue", "revenue_forecast", "surprise", "move")})


def analysts(name):
    """Calls of analysts on a share, newest first: time, exact (False: only the day is known), house, advice (Kaufen,
    Halten, Verkaufen), before, change (up, same, down, new or empty), target, target_before, target_change, currency,
    headline. attrs: name, isin, consensus (how many say buy, hold, sell)."""
    return _frame(_ask("analysts", name=str(name)))


def insiders(name, days=365):
    """What managers and large owners of a company listed in the US bought and sold themselves, newest report first:
    time (when it became public), day (of the trade), person, role, kind (Kauf, Verkauf, Geplanter Verkauf,
    Optionsausübung, Zuteilung ...), shares, price, value, currency, shares_after. attrs: symbol, since (first report)."""
    return _frame(_ask("insiders", name=str(name), days=int(days)))


def product(name, days=None, touched=False):
    """What the sale of one warrant, knock-out or certificate brings, by WKN or ISIN: one row per price of the share or index
    behind it (from a fifth to three times the one now), one column per number of calendar days from now, the last day
    always among them. It is the program's own model, fitted to the prices of now; np.interp reads between the rows.

    days: a list, otherwise 0, 7, 30, 91. touched: as if the barrier had been touched before. None: does not apply.
    attrs: name, isin, wkn, kind, rises (False: gains when prices fall), underlying (for desk.prices), underlying_name,
    price (of the underlying now), price_currency, bid, ask, currency, strike, cap, barrier, watched (True: touching the
    barrier on the way counts), factor (of the daily moves), break_even (price of the underlying from which a purchase now
    pays on the last day), last_day (as text), days (until then), volatility (the one the price contains, in percent), stake
    (what the user usually puts into one trade), fee_buy, fee_sell and fee_share (one order of that size, of the product or
    of its share; all in euro, the payout on the last day is free), fees_assumed (True: the price list has no answer).
    """
    if days is not None:
        days = [int(day) for day in (days if hasattr(days, "__iter__") else [days])]
    frame = _frame(_ask("product", name=str(name), days=days, touched=bool(touched)), "underlying")
    frame.columns = [int(day) for day in frame.columns]
    return frame


def news(text="", days=3, limit=300):
    """Headlines the program has, newest first: time, headline, source, isins, countries.

    text: words that must all be in the headline, alternatives after a comma, or an ISIN.
    """
    return _frame(_ask("news", text=str(text), days=int(days), limit=int(limit)))


def events(days=14, text=""):
    """Dates to come, or past ones with negative days: time, exact (False: only the day is known), kind, title, name,
    isin, country, actual, forecast, previous, unit."""
    return _frame(_ask("events", days=int(days), text=str(text)))


def rates(days=60):
    """Interest rates of the central banks and of government bonds in percent, one column each, by day (at most 60)."""
    return _frame(_ask("rates", days=int(days)), "day")
