#!/usr/bin/env python3
"""Work out the expected results of the check run "Stimmt das?" without the program.

Nothing here is taken from the program. Every result follows from the definition of the figure and, wherever there
are two ways, by another one than the program goes: quantities and break-even prices by trying one after the other,
options by adding up what they pay over everything the price can do until the last day, barriers by taking out the
paths that touched them, sold pieces one by one, indicators from the bars as their inventors described them. Results
printed in textbooks are checked on the way; the script stops when it misses one.

All securities, prices and amounts are invented, apart from the examples of the textbooks.

Usage: recalculate.py [<directory>]     writes cases.csv and prices.csv, by default where the tests read them
"""

import math
import random
import statistics
import sys
from dataclasses import dataclass, replace
from datetime import date, timedelta
from fractions import Fraction
from pathlib import Path

TARGET = Path(__file__).resolve().parents[2] / "ai-trader-analysis/src/test/resources/known-results"

cases = []


def rounded(value, digits):
    """Commercial rounding: a half goes away from zero. A result counts as right when it agrees to the last digit."""
    scaled = abs(Fraction(value)) * 10 ** digits
    whole = math.floor(scaled + Fraction(1, 2))
    text = str(whole).rjust(digits + 1, "0")
    sign = "-" if value < 0 and whole else ""
    return sign + (text[:-digits] + "." + text[-digits:] if digits else text)


def cents(amount):
    return Fraction(rounded(amount, 2))


def case(area, title, calculation, given, expected):
    """expected: name -> (value, digits)"""
    number = 1 + sum(1 for earlier in cases if earlier[0] == area)
    cases.append((area, str(number), title, calculation, " ".join(f"{key}={value}" for key, value in given.items()),
                  " ".join(f"{key}={rounded(value, digits)}" for key, (value, digits) in expected.items())))


def published(printed, value):
    """Stops when a result printed in a textbook is missed."""
    digits = len(printed.split(".")[1]) if "." in printed else 0
    if rounded(value, digits) != printed:
        raise SystemExit(f"The textbook says {printed}, this script {value}.")


# ── Costs ────────────────────────────────────────────────────────────────────────────────────────────────────────────

@dataclass(frozen=True)
class Tariff:
    percent: str = "0"
    fixed: str = "0"
    minimum: str = "0"
    maximum: str = "1000000"
    venue: str = "0"
    # A sale from this volume on is free of charge.
    free_from: str = ""

    def given(self):
        names = {"percent": self.percent, "fixed": self.fixed, "minimum": self.minimum, "maximum": self.maximum,
                 "venue": self.venue, "freeFrom": self.free_from}
        return {key: value for key, value in names.items() if value not in ("", "0", "1000000")}

    def fee(self, volume, sale=False, per_euro=Fraction(1)):
        """In the currency of the volume; the tariff is written in euros."""
        if sale and self.free_from and volume >= Fraction(self.free_from) * per_euro:
            return Fraction(0)
        charge = Fraction(self.fixed) * per_euro + volume * Fraction(self.percent) / 100
        charge = min(max(charge, Fraction(self.minimum) * per_euro), Fraction(self.maximum) * per_euro)
        return cents(charge) + cents(Fraction(self.venue) * per_euro)


def costs():
    broker = Tariff(percent="0.25", minimum="4.90", maximum="59.90")
    base = Tariff(percent="0.25", fixed="4.90", minimum="9.90", maximum="59.90", venue="2.50")

    def fee(title, tariff, volume, per_euro=None):
        given = {"volume": volume, **tariff.given()}
        if per_euro:
            given["dollarsPerEuro"] = per_euro
        case("Kosten", title, "fee", given, {"fee": (tariff.fee(Fraction(volume), per_euro=Fraction(per_euro or 1)), 2)})

    fee("Prozentgebühr zwischen Mindest- und Höchstbetrag", broker, "10000")
    fee("Kleine Order: es gilt der Mindestbetrag", broker, "1234.56")
    fee("Große Order: es gilt der Höchstbetrag", broker, "50000")
    fee("Ein halber Cent wird aufgerundet", broker, "5002")
    fee("Grundgebühr, Prozente und Entgelt des Börsenplatzes", base, "7777.78")
    fee("Dollar-Order: Mindestgebühr zum Wechselkurs", broker, "1500", "1.25")

    def size(title, tariff, budget, ask, per_euro=None):
        """Tries every number of pieces."""
        rate = Fraction(per_euro or 1)
        best = max(pieces for pieces in range(1, int(Fraction(budget) * rate / Fraction(ask)) + 2)
                   if cents(pieces * Fraction(ask) / rate) + tariff.fee(cents(pieces * Fraction(ask) / rate)) <= Fraction(budget))
        volume = cents(best * Fraction(ask) / rate)
        given = {"budget": budget, "ask": ask, **tariff.given()}
        if per_euro:
            given["dollarsPerEuro"] = per_euro
        case("Kosten", title, "size", given, {"pieces": (best, 0), "volume": (volume, 2), "fee": (tariff.fee(volume), 2)})

    size("Stückzahl für 2.000 Euro, Gebühr eingerechnet", broker, "2000", "1.23")
    size("Stückzahl eines billigen Scheins für 10.000 Euro", base, "10000", "0.37")
    size("Stückzahl einer US-Aktie für 5.000 Euro", broker, "5000", "187.40", "1.25")

    def break_even(title, tariff, pieces, bought, tick):
        """Tries every price of the grid from zero on."""
        cost = pieces * Fraction(bought) + tariff.fee(pieces * Fraction(bought))
        step = Fraction(tick)
        price = step
        while pieces * price - tariff.fee(pieces * price, sale=True) < cost:
            price += step
        case("Kosten", title, "breakEven", {"pieces": pieces, "bought": bought, "tick": tick, **tariff.given()},
             {"price": (price, 3), "surplus": (pieces * price - tariff.fee(pieces * price, sale=True) - cost, 2)})

    break_even("Gewinnschwelle nach Kauf- und Verkaufsgebühr", broker, 750, "0.87", "0.01")
    break_even("Gewinnschwelle bei Prozentgebühr und feinem Preisraster", base, 24000, "0.642", "0.001")
    break_even("Gewinnschwelle an der Grenze zum gebührenfreien Verkauf",
               Tariff(fixed="3.90", free_from="1000"), 500, "1.98", "0.01")

    # Two purchases, two sales at different limits, the rest at the bid.
    tariff = broker
    pieces = [Fraction(12_50 * 100 + 490, 100 * 100)] * 100 + [Fraction(1180 * 200 + 590, 100 * 200)] * 200
    expected = {}
    total = Fraction(0)
    for name, sold, limit in (("first", 150, "14.20"), ("second", 90, "15.65")):
        volume = sold * Fraction(limit)
        net = volume - sum(pieces[:sold]) - tariff.fee(volume, sale=True)
        pieces = pieces[sold:]
        expected[name] = (net, 2)
        total += net
    expected["total"] = (total, 2)
    expected["restAtBid"] = (len(pieces) * Fraction("13.90"), 2)
    case("Kosten", "Verkauf in zwei Schritten, die ältesten Stücke zuerst", "exit",
         {"lots": "100:1254.90,200:2365.90", "sales": "150:14.20,90:15.65", "bid": "13.90", **tariff.given()}, expected)


# ── Derivatives ──────────────────────────────────────────────────────────────────────────────────────────────────────

def legendre(order):
    """Nodes and weights of the rule of Gauss and Legendre."""
    rule = []
    for i in range(1, order + 1):
        x = math.cos(math.pi * (i - 0.25) / (order + 0.5))
        for _ in range(100):
            before, now = 1.0, x
            for k in range(2, order + 1):
                before, now = now, ((2 * k - 1) * x * now - (k - 1) * before) / k
            slope = order * (x * now - before) / (x * x - 1)
            step = now / slope
            x -= step
            if abs(step) < 1e-15:
                break
        rule.append((x, 2 / ((1 - x * x) * slope * slope)))
    return rule


RULE = legendre(32)


def area_under(function, edges, pieces=10):
    """Adds up a function between the edges; it has to be smooth from each edge to the next."""
    edges = sorted(edges)
    total = 0.0
    for left, right in zip(edges, edges[1:]):
        half = (right - left) / pieces / 2
        for i in range(pieces):
            middle = left + (2 * i + 1) * half
            total += half * sum(weight * function(middle + x * half) for x, weight in RULE)
    return total


@dataclass(frozen=True)
class Market:
    spot: float
    volatility: float
    rate: float
    # What the underlying pays out per year as a share of its price.
    paid: float
    years: float

    @property
    def deviation(self):
        return self.volatility * math.sqrt(self.years)

    @property
    def drift(self):
        return self.rate - self.paid - self.volatility ** 2 / 2


def worth(payoff, market, levels=(), below=None, above=None, weight=lambda z: 1):
    """What a payoff on the last day is worth today: its average over every price the underlying can end at, discounted.

    levels: prices at which the payoff has a corner or a jump
    below, above: a barrier; paths that touched it count nothing. Each of them has a mirrored twin that ends on the
                  other side, which gives their number.
    """
    centre = market.drift * market.years
    low, high = centre - 12 * market.deviation, centre + 12 * market.deviation
    barrier = below or above
    wall = math.log(barrier / market.spot) if barrier else 0
    if below:
        low = max(low, wall)
    if above:
        high = min(high, wall)

    def chance(x):
        value = math.exp(-((x - centre) / market.deviation) ** 2 / 2)
        if barrier:
            value -= math.exp(2 * market.drift * wall / market.volatility ** 2 - ((x - 2 * wall - centre) / market.deviation) ** 2 / 2)
        return value / (market.deviation * math.sqrt(2 * math.pi))

    corners = [math.log(level / market.spot) for level in levels if level > 0]
    edges = [low, high] + [corner for corner in corners if low < corner < high]
    total = area_under(lambda x: payoff(market.spot * math.exp(x)) * chance(x) * weight((x - centre) / market.deviation), edges)
    return math.exp(-market.rate * market.years) * total


def call(strike):
    return lambda price: max(0.0, price - strike)


def put(strike):
    return lambda price: max(0.0, strike - price)


def delta(payoff, market, levels):
    return worth(payoff, market, levels, weight=lambda z: z / (market.spot * market.deviation))


def gamma(payoff, market, levels):
    return worth(payoff, market, levels, weight=lambda z: (z * z - z * market.deviation - 1) / (market.spot * market.deviation) ** 2)


def wanted_volatility(payoff, market, levels, price):
    """Halves the range until the volatility gives the price; for payoffs that only gain by it."""
    low, high = 0.01, 3.0
    for _ in range(60):
        middle = (low + high) / 2
        if worth(payoff, replace(market, volatility=middle), levels) < price:
            low = middle
        else:
            high = middle
    return (low + high) / 2


def textbooks():
    """Printed results the functions above have to meet."""
    # Hull, Options, Futures, and Other Derivatives: a call and a put, an index, two dividends, sensitivities.
    stock = Market(42, 0.2, 0.1, 0, 0.5)
    published("4.76", worth(call(40), stock, [40]))
    published("0.81", worth(put(40), stock, [40]))
    published("51.83", worth(call(900), Market(930, 0.2, 0.08, 0.03, 2 / 12), [900]))
    left = 40 - 0.5 * math.exp(-0.09 * 2 / 12) - 0.5 * math.exp(-0.09 * 5 / 12)
    published("3.67", worth(call(40), Market(left, 0.3, 0.09, 0, 0.5), [40]))
    published("0.235", wanted_volatility(call(20), Market(21, 0.2, 0.1, 0, 0.25), [20], 1.875))
    hedge = Market(49, 0.2, 0.05, 0, 0.3846)
    published("0.522", delta(call(50), hedge, [50]))
    published("0.066", gamma(call(50), hedge, [50]))
    # Haug, The Complete Guide to Option Pricing Formulas: barrier options that pay back 3 when they end worthless.
    haug = Market(100, 0.25, 0.08, 0.04, 0.5)

    def paid_when_touched(barrier):
        wall = math.log(barrier / haug.spot)
        return area_under(lambda t: math.exp(-haug.rate * t) * abs(wall) / (haug.volatility * math.sqrt(2 * math.pi * t ** 3))
                          * math.exp(-(wall - haug.drift * t) ** 2 / (2 * haug.volatility ** 2 * t)), [1e-9, 0.01, haug.years], 20)

    alive = worth(put(110), haug, [110], below=95)
    published("2.6252", alive + 3 * paid_when_touched(95))
    published("11.9752", worth(put(110), haug, [110]) - alive + 3 * worth(lambda price: 1, haug, below=95))
    published("2.3580", worth(call(100), haug, [100], above=105) + 3 * paid_when_touched(105))


def derivatives():
    textbooks()

    def direct(title, calculation, market, given, expected):
        case("Derivate", title, calculation, {"spot": market.spot, "volatility": market.volatility, "rate": market.rate,
                                              "yield": market.paid, "years": round(market.years, 10), **given}, expected)

    stock = Market(42, 0.2, 0.1, 0, 0.5)
    direct("Lehrbuch (Hull): Call und Put auf eine Aktie", "option", stock, {"strike": 40},
           {"call": (worth(call(40), stock, [40]), 6), "put": (worth(put(40), stock, [40]), 6)})
    index = Market(930, 0.2, 0.08, 0.03, round(2 / 12, 10))
    direct("Lehrbuch (Hull): Index-Call mit laufender Dividende", "option", index, {"strike": 900},
           {"call": (worth(call(900), index, [900]), 5)})
    haug = Market(100, 0.25, 0.08, 0.04, 0.5)
    alive = worth(put(110), haug, [110], below=95)
    direct("Lehrbuch (Haug): Put mit Barriere darunter", "barrierPut", haug, {"strike": 110, "barrier": 95},
           {"alive": (alive, 6), "awake": (worth(put(110), haug, [110]) - alive, 6)})
    direct("Lehrbuch (Haug): Call mit Barriere darüber", "barrierCall", haug, {"strike": 100, "barrier": 105},
           {"alive": (worth(call(100), haug, [100], above=105), 6)})

    def product(title, kind, days, market, given, expected, dollars=None, bid=None, ask=None):
        rest = {"kind": kind, "days": days, "spot": market.spot, "volatility": market.volatility, "rate": market.rate, **given}
        if dollars:
            rest["dollarsPerEuro"] = dollars
        if bid:
            rest.update(bid=bid, ask=ask)
        case("Derivate", title, "product", {key: value for key, value in rest.items() if value is not None}, expected)

    # Warrants on a share in New York, in euros: one tenth of the share, 1.25 dollars per euro.
    days = 200
    piece = 0.1 / 1.25
    share = Market(187.40, 0.28, 0.04, 0, days / 365)
    value = worth(call(190), share, [190]) * piece
    slope = delta(call(190), share, [190]) * piece
    product("Call-Schein auf eine US-Aktie in Euro: Wert, Delta und Hebel", "CLASSIC_CALL", days, share, {"strike": 190, "ratio": 0.1},
            {"value": (value, 4), "intrinsic": (0, 4), "timeValue": (value, 4), "delta": (slope, 5),
             "omega": (slope * share.spot / value, 2)}, dollars="1.25")
    bend = gamma(call(190), share, [190]) * piece
    tomorrow = worth(call(190), replace(share, years=(days - 1) / 365), [190]) * piece
    wilder = worth(call(190), replace(share, volatility=0.29), [190]) * piece
    product("Call-Schein: was ein Tag kostet und was mehr Schwankung bringt", "CLASSIC_CALL", days, share, {"strike": 190, "ratio": 0.1},
            {"gamma": (bend, 6), "theta": (tomorrow - value, 6), "vega": (wilder - value, 6)}, dollars="1.25")

    held = Market(96.50, 0.24, 0.02, 0, 120 / 365)
    value = worth(put(104), held, [104]) * 0.1
    product("Put-Schein im Geld: innerer Wert, Zeitwert und Delta", "CLASSIC_PUT", 120, held, {"strike": 104, "ratio": 0.1},
            {"value": (value, 4), "intrinsic": (Fraction("0.75"), 4), "timeValue": (value - 0.75, 4),
             "delta": (delta(put(104), held, [104]) * 0.1, 5)})

    # A dividend of 3.20 in 75 days: whoever holds the warrant does not get it, the share falls by it.
    left = held.spot - 3.20 * math.exp(-held.rate * 75 / 365)
    product("Call-Schein über den Dividendentag hinweg", "CLASSIC_CALL", 120, held,
            {"strike": 100, "ratio": 0.1, "dividend": "3.20", "dividendInDays": 75},
            {"value": (worth(call(100), replace(held, spot=left), [100]) * 0.1, 4)})

    # The volatility behind a price: the price is worked out for a known one, the program has to find it again.
    def quoted(title, kind, payoff, levels, market, term, given, known, ratio, dollars=None):
        middle = Fraction(rounded(worth(payoff, market, levels) * ratio / float(dollars or 1), 6))
        product(title, kind, term, replace(market, volatility=known), given, {"impliedVolatility": (market.volatility, 4)},
                dollars=dollars, bid=rounded(middle - Fraction("0.01"), 6), ask=rounded(middle + Fraction("0.01"), 6))

    quoted("Implizite Volatilität aus Geld- und Briefkurs eines Call-Scheins", "CLASSIC_CALL", call(190), [190],
           replace(share, volatility=0.3125), days, {"strike": 190, "ratio": 0.1}, None, 0.1, "1.25")
    quoted("Implizite Volatilität eines Discount-Calls", "DISCOUNT_CALL",
           lambda price: call(90)(price) - call(110)(price), [90, 110], Market(100, 0.2650, 0.02, 0, 180 / 365), 180,
           {"strike": 90, "cap": 110, "ratio": 0.1}, 0.25, 0.1)
    # 0.95 euros for a tenth of a share are 11.875 dollars per share.
    product("Gewinnschwelle eines Call-Scheins am letzten Tag", "CLASSIC_CALL", days, share, {"strike": 190, "ratio": 0.1},
            {"breakEven": (190 + Fraction("0.95") * Fraction("1.25") * 10, 3)}, dollars="1.25", bid="0.93", ask="0.95")

    calm = Market(100, 0.22, 0.025, 0, 250 / 365)

    def capped(price, strike=95, cap=115):
        return min(max(price - strike, 0.0), cap - strike)

    product("Discount-Call: Wert und höchste Auszahlung", "DISCOUNT_CALL", 250, calm, {"strike": 95, "cap": 115, "ratio": 0.1},
            {"value": (worth(capped, calm, [95, 115]) * 0.1, 4), "maxPayout": (2, 4)})
    product("Discount-Put: Wert und höchste Auszahlung", "DISCOUNT_PUT", 250, calm, {"strike": 105, "cap": 85, "ratio": 0.1},
            {"value": (worth(lambda price: min(max(105 - price, 0.0), 20.0), calm, [85, 105]) * 0.1, 4), "maxPayout": (2, 4)})
    product("Discount-Zertifikat: Wert und höchste Auszahlung", "DISCOUNT_CERTIFICATE", 250, calm, {"cap": 98, "ratio": 1},
            {"value": (worth(lambda price: min(price, 98.0), calm, [98]), 4), "maxPayout": (98, 4)})
    product("Outperformance-Zertifikat: anderthalbfach über dem Startkurs", "OUTPERFORMANCE_CERTIFICATE", 250, calm,
            {"strike": 100, "participation": "1.5", "ratio": 1},
            {"value": (worth(lambda price: price if price < 100 else 100 + 1.5 * (price - 100), calm, [100]), 4)})
    # Before the barrier is touched the bonus counts, afterwards only the share; both end at the cap.
    share_part = worth(lambda price: min(price, 120.0), calm, [120])
    bonus_part = worth(lambda price: max(0.0, 112 - price), calm, [112], below=78)
    product("Bonus-Zertifikat mit Cap: Wert vor dem letzten Tag", "BONUS_CERTIFICATE", 250, calm,
            {"bonus": 112, "barrier": 78, "cap": 120, "ratio": 1}, {"value": (share_part + bonus_part, 4), "maxPayout": (120, 4)})
    # The reverse level is 200: it pays 200 less the price, at least 200 less 88 while the price stays below 122.
    product("Reverse-Bonus-Zertifikat mit Cap", "REVERSE_BONUS_CERTIFICATE", 250, calm,
            {"strike": 200, "bonus": 88, "barrier": 122, "cap": 80, "ratio": 1},
            {"value": (worth(lambda price: min(max(200 - price, 0.0), 120.0), calm, [80, 200])
                       + worth(lambda price: max(0.0, price - 88), calm, [88], above=122), 4)})
    interest = 1000 * (1 + Fraction("0.08") * Fraction(250, 365))
    product("Aktienanleihe, Barriere zählt nur am letzten Tag", "REVERSE_CONVERTIBLE", 250, calm,
            {"strike": 100, "barrier": 80, "nominal": 1000, "coupon": "0.08", "barrierAtEnd": "true"},
            {"value": (worth(lambda price: float(interest) - (10 * (100 - price) if price < 80 else 0), calm, [80]), 3)})
    whole = worth(lambda price: float(interest), calm) - 10 * (worth(put(100), calm, [100]) - worth(put(100), calm, [100], below=80))
    product("Aktienanleihe, Barriere zählt jeden Tag", "REVERSE_CONVERTIBLE", 250, calm,
            {"strike": 100, "barrier": 80, "nominal": 1000, "coupon": "0.08"}, {"value": (whole, 3)})
    product("Kapitalschutz-Zertifikat mit Cap", "CAPITAL_PROTECTION", 250, calm,
            {"strike": 100, "cap": 125, "nominal": 1000, "protection": "0.95", "participation": "0.8"},
            {"value": (worth(lambda price: 950 + 8 * min(max(price - 100, 0.0), 25.0), calm, [100, 125]), 3)})

    def express(market, barrier, coupon, observed, last, level=100):
        """Ends early on each observed day on which the share stands at the level or above; its yield counts from today.

        Works back from the last day. Below the level the value is known at the nodes of the integration rule, the only
        places the day before asks for, so nothing is read off between two of them.
        """
        def redeemed(day):
            return 1000 * (1 + coupon * day / 365)

        def held_to_the_end(price):
            left = replace(market, spot=price, years=(last - observed[-1]) / 365)
            return worth(lambda end: redeemed(last) if end >= barrier else 10 * end, left, [barrier])

        bottom, top, pieces = math.log(barrier) - 7 * market.volatility * math.sqrt(last / 365), math.log(level), 12
        half = (top - bottom) / pieces / 2
        nodes = [(bottom + (2 * i + 1) * half + x * half, weight * half) for i in range(pieces) for x, weight in RULE]

        def before(place, days, day, later):
            """The value at a logarithmic price so many days before an observed one."""
            step = replace(market, years=days / 365)
            centre, deviation = place + step.drift * step.years, step.deviation
            over = redeemed(day) * math.erfc((top - centre) / deviation / math.sqrt(2)) / 2
            under = sum(weight * value * math.exp(-((node - centre) / deviation) ** 2 / 2) for (node, weight), value in zip(nodes, later))
            return math.exp(-market.rate * step.years) * (over + under / (deviation * math.sqrt(2 * math.pi)))

        values = [held_to_the_end(math.exp(node)) for node, _ in nodes]
        for earlier, day in reversed(list(zip(observed, observed[1:]))):
            values = [before(node, day - earlier, day, values) for node, _ in nodes]
        return before(math.log(market.spot), observed[0], observed[0], values)

    for title, last, observed, barrier, coupon in (
            ("Express-Zertifikat mit zwei Tagen vorzeitiger Rückzahlung", 540, [180, 360], 70, "0.07"),
            ("Express-Zertifikat, drei Jahre lang jedes Vierteljahr beobachtet", 1095, [91 * i for i in range(1, 12)], 60, "0.065")):
        product(title, "EXPRESS_CERTIFICATE", last, replace(calm, years=last / 365),
                {"strike": 100, "barrier": barrier, "nominal": 1000, "coupon": coupon, "observed": ",".join(map(str, observed))},
                {"value": (express(calm, barrier, float(coupon), observed, last), 2)})

    # Knock-out products are worth their distance to the strike.
    product("Turbo Long auf eine US-Aktie: innerer Wert, Hebel und Gewinnschwelle", "TURBO_LONG", None, Market(187.40, 0.28, 0.04, 0, 1),
            {"strike": "151.25", "barrier": "155", "ratio": 0.1},
            {"value": (Fraction("36.15") / 10 / Fraction("1.25"), 4), "omega": (Fraction("187.40") / Fraction("36.15"), 2),
             "breakEven": (Fraction("151.25") + Fraction("2.95") * Fraction("1.25") * 10, 3)}, dollars="1.25", bid="2.91", ask="2.95")
    # Thirty days of interest on the strike at 2.5 points above the market rate.
    interest = Fraction("151.25") * Fraction("0.065") * 30 / 365
    product("Turbo Long ohne Laufzeitende: was 30 Tage kosten", "TURBO_LONG", None, Market(187.40, 0.28, 0.04, 0, 1),
            {"strike": "151.25", "barrier": "155", "ratio": 0.1, "after": 30},
            {"later": ((Fraction("36.15") - interest) / 10, 3)}, bid="3.605", ask="3.625")
    for title, price, paid in (("Auszahlung am letzten Tag in Euro, durch den Cap begrenzt", "171.30", Fraction("2.5") / Fraction("1.25")),
                               ("Auszahlung am letzten Tag in Euro, zwischen Basispreis und Cap", "152.75", Fraction("1.275") / Fraction("1.25")),
                               ("Auszahlung am letzten Tag: der Mindestbetrag wird nicht umgerechnet", "139", Fraction("0.001"))):
        case("Derivate", title, "payout", {"kind": "DISCOUNT_CALL", "days": 100, "strike": 140, "cap": 165, "ratio": 0.1, "minimum": "0.001",
                                           "price": price, "dollarsPerEuro": "1.25"}, {"payout": (paid, 4)})

    # A factor product day by day would ripple with every day; many small steps up and down show what is left of it.
    def growth(factor, change, volatility, rate, term, steps=400_000):
        years = term / 365
        each, jump = math.log(change) / steps, volatility * math.sqrt(years / steps)
        up, down = (1 + factor * (math.exp(each + sign * jump) - 1) - (factor - 1) * rate * years / steps for sign in (1, -1))
        return (up * down) ** (steps // 2)

    for title, factor, change in (("Faktor 5 Long: 60 Tage hin und her ohne Ergebnis", 5, "1"),
                                  ("Faktor 3 Short: der Basiswert fällt in 60 Tagen um 12 Prozent", -3, "0.88")):
        case("Derivate", title, "factor", {"factor": factor, "change": change, "volatility": "0.25", "rate": "0.03", "days": 60},
             {"growth": (growth(factor, float(change), 0.25, 0.03, 60), 4)})


# ── Depot ────────────────────────────────────────────────────────────────────────────────────────────────────────────

def depot(bars):
    # Pieces are sold one by one, each with its own cost, the oldest first.
    bookings = [("buy", 100, "12.50", "4.90"), ("buy", 200, "11.80", "5.90"), ("sell", 150, "14.20", "5.33"),
                ("buy", 80, "13.45", "4.90"), ("sell", 175, "12.05", "5.27")]
    pieces, cash, results = [], Fraction(10000), []
    for kind, quantity, price, fee in bookings:
        amount = quantity * Fraction(price)
        if kind == "buy":
            pieces += [(amount + Fraction(fee)) / quantity] * quantity
            cash -= amount + Fraction(fee)
        else:
            results.append(cents(amount - Fraction(fee) - sum(pieces[:quantity])))
            pieces = pieces[quantity:]
            cash += amount - Fraction(fee)
    case("Depot", "Käufe und Teilverkäufe: die ältesten Stücke zuerst, Gebühren eingerechnet", "ledger",
         {"start": 10000, "bookings": ",".join(":".join(map(str, booking)) for booking in bookings)},
         {"firstResult": (results[0], 2), "secondResult": (results[1], 2), "realised": (sum(results), 2), "cash": (cash, 2),
          "pieces": (len(pieces), 0), "cost": (sum(pieces), 2)})

    # Euros are changed into dollars on the day of each purchase; what those dollars are worth later is the currency part.
    purchases = [("2026-01-12", 50, "4000.00", "1.25"), ("2026-02-10", 25, "2250.00", "1.20")]
    bought = [Fraction(cost) * Fraction(rate) / quantity for _, quantity, cost, rate in purchases for _ in range(quantity)]
    paid = [Fraction(cost) / quantity for _, quantity, cost, _ in purchases for _ in range(quantity)]
    given = {"purchases": ",".join(":".join(map(str, purchase[:3])) for purchase in purchases)}
    now, worth_now = Fraction("1.16"), Fraction("7180.50")
    exchange = sum(bought) / now - sum(paid)
    case("Depot", "US-Aktie im Depot: was der Kurs und was der Dollar gebracht hat", "currencyHeld",
         {**given, "value": "7180.50", "dollarsPerEuro": "2026-01-12:1.25,2026-02-10:1.20,2026-03-02:1.16"},
         {"price": (worth_now - sum(paid) - exchange, 2), "exchange": (exchange, 2)})
    first, second = Fraction("1.30"), Fraction("1.10")
    exchange = sum(bought[:30]) / first - sum(paid[:30]) + sum(bought[30:65]) / second - sum(paid[30:65])
    case("Depot", "US-Aktie in zwei Schritten verkauft: was der Dollar gebracht hat", "currencySold",
         {**given, "sales": "2026-02-16:30,2026-02-27:35",
          "dollarsPerEuro": "2026-01-12:1.25,2026-02-10:1.20,2026-02-16:1.30,2026-02-27:1.10"}, {"exchange": (exchange, 2)})

    # Prices in euros, dollars and pence; 1.25 dollars and 0.80 pounds per euro.
    held = [("EUR", 120, "31.50", "34.85"), ("USD", 40, "150.10", "172.40"), ("GBp", 900, "2.95", "261.5")]
    unit = {"EUR": Fraction(1), "USD": 1 / Fraction("1.25"), "GBp": 1 / Fraction("0.80") / 100}
    values = [quantity * Fraction(price) * unit[currency] for currency, quantity, _, price in held]
    cost = sum(quantity * Fraction(average) for _, quantity, average, _ in held)
    case("Depot", "Depotwert aus Kursen in Euro, Dollar und Pence", "depotValue",
         {"positions": ",".join(":".join(map(str, position)) for position in held), "dollarsPerEuro": "1.25", "poundsPerEuro": "0.80"},
         {"euros": (values[0], 2), "dollars": (values[1], 2), "pence": (values[2], 2), "cost": (cost, 2), "profit": (sum(values) - cost, 2)})

    # Trades: day opened, day closed, stake, result, costs in it.
    trades = [(0, 3, 1000, "84.10", "9.80"), (1, 9, 1500, "-212.40", "11.30"), (4, 6, 800, "35.00", "9.80"), (8, 12, 2000, "-96.75", "14.90"),
              (10, 15, 700, "-41.20", "9.80"), (16, 21, 1200, "310.60", "9.90"), (17, 18, 900, "0", "9.80"), (22, 30, 1600, "128.35", "12.20")]
    # In the order in which they were closed.
    closed = sorted(trades, key=lambda trade: trade[1])
    course = [Fraction(0)]
    for trade in closed:
        course.append(course[-1] + Fraction(trade[3]))
    gains = [Fraction(trade[3]) for trade in trades if Fraction(trade[3]) > 0]
    losses = [-Fraction(trade[3]) for trade in trades if Fraction(trade[3]) < 0]
    charges = sum(Fraction(trade[4]) for trade in trades)
    given = {"trades": ",".join(":".join(map(str, trade)) for trade in trades)}
    case("Depot", "Trefferquote, Gewinnfaktor und größter Rückgang", "performance", given,
         {"net": (course[-1], 2), "hitRate": (Fraction(len(gains), len(gains) + len(losses)), 4), "profitFactor": (sum(gains) / sum(losses), 4),
          "averageWin": (sum(gains) / len(gains), 2), "averageLoss": (-sum(losses) / len(losses), 2),
          "drawdown": (max(course[i] - course[j] for i in range(len(course)) for j in range(i, len(course))), 2)})
    case("Depot", "Gebundenes Kapital und Anteil der Kosten", "performance", given,
         {"capital": (max(sum(stake for opened, over, stake, _, _ in trades if opened <= day < over) for day in range(31)), 2),
          "costShare": (charges / (course[-1] + charges) * 100, 2)})

    closes = [float(bar[4]) for bar in bars]
    changes = [math.log(b / a) for a, b in zip(closes, closes[1:])]

    def yearly(days, until):
        return statistics.stdev(changes[until - days:until]) * math.sqrt(252)

    case("Depot", "Schwankung im Jahr, gemessen über 20, 60 und 250 Tage", "volatility", {"bars": len(bars)},
         {f"days{days}": (yearly(days, len(changes)), 6) for days in (20, 60, 250)})
    past = [yearly(60, len(changes) - back) for back in range(250)]
    tenths = statistics.quantiles(past, n=10, method="inclusive")
    case("Depot", "Schwankung heute gegen die letzten zwölf Monate", "volatilityCompared", {"bars": len(bars), "days": 60},
         {"calm": (tenths[0], 6), "usual": (statistics.median(past), 6), "wild": (tenths[8], 6),
          "calmerDays": (sum(1 for value in past if value < past[0]), 0)})
    # Two thirds of the measured slope and a third of the market's own, as Blume proposed.
    levels = [float(bar[6]) for bar in bars][-251:]
    recent = closes[-251:]
    market = [b / a - 1 for a, b in zip(levels, levels[1:])]
    share = [max(-0.1, min(0.1, b / a - 1)) for a, b in zip(recent, recent[1:])]
    slope = statistics.linear_regression(market, share).slope
    case("Depot", "Beta und Gleichlauf mit dem Index über 250 Tage", "beta", {"bars": len(bars)},
         {"beta": (0.67 * slope + 0.33, 6), "correlation": (statistics.correlation(market, share), 6)})

    # Forty days before the last one the share is split into four. Whoever repairs that finds the unsplit prices again.
    case("Depot", "Aktiensplit 4 zu 1: Kurse davor durch vier, Schwankung unverändert", "split",
         {"bars": len(bars), "splitBefore": 40, "newShares": 4},
         {"closeBefore": (Fraction(bars[-41][4]), 2), "days60": (yearly(60, len(changes)), 6)})

    # An index that really holds so many shares of each member: what a member earns is its contribution.
    holds = [40, 25, 110]
    prices = [["100", "102", "101", "104.5"], ["212", "208", "209", "207"], ["31.40", "31.90", "32.75", "32.20"]]
    level = [sum(count * Fraction(course[i]) for count, course in zip(holds, prices)) for i in range(4)]
    weights = [float(count * Fraction(course[-1]) / level[-1]) for count, course in zip(holds, prices)]
    case("Depot", "Index: wie viele Punkte jeder Titel beigetragen hat", "contributions",
         {"index": ",".join(str(float(value)) for value in level), "members": "|".join(",".join(course) for course in prices),
          "weights": ",".join(f"{weight:.12f}" for weight in weights)},
         {**{f"member{i + 1}": (holds[i] * (Fraction(course[-1]) - Fraction(course[0])), 4) for i, course in enumerate(prices)},
          "unexplained": (0, 4)})
    sizes = [("EUR", 120), ("USD", 310), ("EUR", 85), ("USD", 47)]
    euros = [Fraction(size) / (Fraction("1.25") if currency == "USD" else 1) for currency, size in sizes]
    case("Depot", "Indexgewichte aus Börsenwerten in Euro und Dollar", "weights",
         {"sizes": ",".join(f"{currency}:{size}" for currency, size in sizes), "dollarsPerEuro": "1.25"},
         {f"member{i + 1}": (value / sum(euros), 6) for i, value in enumerate(euros)})


# ── Indicators ───────────────────────────────────────────────────────────────────────────────────────────────────────

def wilder(values, period):
    """Wilder's average: the plain one of the first values, then each new value counts one part in so many."""
    averages = [None] * (period - 1) + [sum(values[:period]) / period]
    for value in values[period:]:
        averages.append((averages[-1] * (period - 1) + value) / period)
    return averages


def rsi(closes, period):
    """One value per close, None until enough of them are known."""
    moves = [b - a for a, b in zip(closes, closes[1:])]
    up = wilder([max(0.0, move) for move in moves], period)
    down = wilder([max(0.0, -move) for move in moves], period)
    return [None] + [None if gain is None else 100 * gain / (gain + loss) for gain, loss in zip(up, down)]


def exponential(values, period):
    """Every value counts, each by a fixed share less than the one after it."""
    part = 2 / (period + 1)
    weights = [(1 - part) ** (len(values) - 1 - i) for i in range(len(values))]
    return sum(weight * value for weight, value in zip(weights, values)) / sum(weights)


def ranges(high, low, close):
    return [high[0] - low[0]] + [max(high[i], close[i - 1]) - min(low[i], close[i - 1]) for i in range(1, len(close))]


def directional(high, low, close, period):
    """Wilder's +DI, -DI and ADX, one value per bar."""
    true = ranges(high, low, close)[1:]
    plus, minus = [], []
    for i in range(1, len(close)):
        up, down = high[i] - high[i - 1], low[i - 1] - low[i]
        plus.append(up if up > down and up > 0 else 0.0)
        minus.append(down if down > up and down > 0 else 0.0)
    span, rise, fall = wilder(true, period), wilder(plus, period), wilder(minus, period)
    up = [None] + [None if s is None else 100 * r / s for s, r in zip(span, rise)]
    down = [None] + [None if s is None else 100 * f / s for s, f in zip(span, fall)]
    apart = [100 * abs(a - b) / (a + b) for a, b in zip(up, down) if a is not None]
    trend = wilder(apart, period)
    return up, down, [None] * (len(close) - len(trend)) + trend


def supertrend(high, low, close, period, factor):
    """The band the price has not closed beyond; a band only ever moves towards the price."""
    average = wilder(ranges(high, low, close), period)
    upper = lower = None
    rising = True
    for i in range(period - 1, len(close)):
        middle, reach = (high[i] + low[i]) / 2, factor * average[i]
        before = close[i - 1]
        upper = middle + reach if upper is None or before > upper else min(upper, middle + reach)
        lower = middle - reach if lower is None or before < lower else max(lower, middle - reach)
        rising = close[i] >= lower if rising else close[i] > upper
    return lower if rising else upper


def parabolic(high, low, close, step, most):
    """Wilder's stop and reverse."""
    rising = close[1] > close[0]
    stop, extreme, speed = (low[0], high[0], step) if rising else (high[0], low[0], step)
    stops = [None, stop]
    for i in range(2, len(close)):
        stop += speed * (extreme - stop)
        stop = min(stop, low[i - 1], low[i - 2]) if rising else max(stop, high[i - 1], high[i - 2])
        if (low[i] < stop) if rising else (high[i] > stop):
            rising = not rising
            stop, extreme, speed = extreme, (high[i] if rising else low[i]), step
        elif (high[i] > extreme) if rising else (low[i] < extreme):
            extreme, speed = (high[i] if rising else low[i]), min(speed + step, most)
        stops.append(stop)
    return stops


# The example of the chart school of StockCharts for the relative strength index.
CHART_SCHOOL = [44.3389, 44.0902, 44.1497, 43.6124, 44.3278, 44.8264, 45.0955, 45.4245, 45.8433, 46.0826, 45.8931, 46.0328, 45.6140, 46.2820,
                46.2820, 46.0028, 46.0328, 46.4116, 46.2222, 45.6439, 46.2122, 46.2521, 45.7137, 46.4515, 45.7835, 45.3548, 44.0288, 44.1783,
                44.2181, 44.5672, 43.4205, 42.6628, 43.1314]


def indicators(bars):
    strength = rsi(CHART_SCHOOL, 14)
    for printed, value in zip(("70.53", "66.32", "66.55", "69.41", "66.36", "57.97"), strength[14:]):
        published(printed, value)
    published("37.77", strength[-1])
    case("Indikatoren", "Lehrbuch (StockCharts): Relative-Stärke-Index vom ersten Wert an", "rsiOfCloses",
         {"period": 14, "closes": ",".join(map(str, CHART_SCHOOL))},
         {"first": (strength[14], 2), "second": (strength[15], 2), "last": (strength[-1], 2)})

    high, low, close = ([float(bar[column]) for bar in bars] for column in (2, 3, 4))
    volume = [int(bar[5]) for bar in bars]
    n = len(close)

    def indicator(title, kind, expected, bar=n - 1, **parameters):
        case("Indikatoren", title, "indicator", {"kind": kind, "bar": bar, **parameters}, expected)

    def mean(values):
        return sum(values) / len(values)

    indicator("Gleitender Durchschnitt über 20 Tage", "SMA", {"value": (mean(close[-20:]), 6)}, period=20)
    indicator("Exponentieller Durchschnitt über 20 Tage", "EMA", {"value": (exponential(close, 20), 6)}, period=20)
    indicator("Gewichteter Durchschnitt über 14 Tage", "WMA",
              {"value": (sum((i + 1) * value for i, value in enumerate(close[-14:])) / sum(range(1, 15)), 6)}, period=14)
    width = 2 * statistics.pstdev(close[-20:])
    indicator("Bollinger-Bänder, zwei Abweichungen über 20 Tage", "BOLLINGER",
              {"upper": (mean(close[-20:]) + width, 6), "lower": (mean(close[-20:]) - width, 6)}, period=20, deviations=2)
    indicator("Relative-Stärke-Index über 14 Tage", "RSI", {"value": (rsi(close, 14)[-1], 6)}, period=14)
    macd = [exponential(close[:i + 1], 12) - exponential(close[:i + 1], 26) for i in range(n - 300, n)]
    indicator("MACD 12/26/9 mit Signallinie", "MACD", {"macd": (macd[-1], 6), "signal": (exponential(macd, 9), 6),
                                                       "histogram": (macd[-1] - exponential(macd, 9), 6)}, fast=12, slow=26, signal=9)
    average = wilder(ranges(high, low, close), 14)
    indicator("Durchschnittliche Tagesspanne (ATR) über 14 Tage", "ATR", {"value": (average[-1], 6)}, period=14)
    indicator("Durchschnittliche Tagesspanne (ATR) kurz nach Beginn der Kurse", "ATR", {"value": (average[14], 6)}, bar=14, period=14)
    plus, minus, trend = directional(high, low, close, 14)
    indicator("Trendstärke (ADX) mit +DI und -DI über 14 Tage", "ADX",
              {"adx": (trend[-1], 6), "plusDi": (plus[-1], 6), "minusDi": (minus[-1], 6)}, period=14)
    indicator("Trendstärke (ADX) kurz nach Beginn der Kurse", "ADX",
              {"adx": (trend[30], 6), "plusDi": (plus[30], 6), "minusDi": (minus[30], 6)}, bar=30, period=14)

    def fast(i, period=10):
        top, bottom = max(high[i - period + 1:i + 1]), min(low[i - period + 1:i + 1])
        return 100 * (close[i] - bottom) / (top - bottom)

    slow = [mean([fast(i - back) for back in range(3)]) for i in range(n - 3, n)]
    indicator("Stochastik langsam 10/3/3", "STOCHASTIC_SLOW", {"k": (slow[-1], 6), "d": (mean(slow), 6)}, period=10, smoothing=3, signal=3)
    indicator("Williams %R über 10 Tage", "WILLIAMS_R", {"value": (fast(n - 1) - 100, 6)}, period=10)
    typical = [(h + l + c) / 3 for h, l, c in zip(high, low, close)][-20:]
    spread = mean([abs(value - mean(typical)) for value in typical])
    indicator("Commodity Channel Index über 20 Tage", "CCI", {"value": ((typical[-1] - mean(typical)) / (0.015 * spread), 6)}, period=20)
    indicator("Änderungsrate über 12 Tage in Prozent", "ROC", {"value": (100 * (close[-1] / close[-13] - 1), 6)}, period=12)
    indicator("Momentum über 14 Tage", "MOMENTUM", {"value": (close[-1] - close[-15], 6)}, period=14)
    flow = sum(volume[i] * ((close[i] > close[i - 1]) - (close[i] < close[i - 1])) for i in range(1, n))
    indicator("On-Balance-Volumen", "OBV", {"value": (flow, 0)})
    placed = sum(volume[i] * (2 * close[i] - high[i] - low[i]) / (high[i] - low[i]) for i in range(n) if high[i] > low[i])
    indicator("Akkumulation und Distribution", "ACCUMULATION_DISTRIBUTION", {"value": (placed, 2)})
    indicator("Standardabweichung über 10 Tage", "STANDARD_DEVIATION", {"value": (statistics.pstdev(close[-10:]), 6)}, period=10, deviations=1)
    moves = [math.log(b / a) for a, b in zip(close[-20:], close[-19:])]
    indicator("Historische Volatilität aus 20 Schlusskursen", "HISTORICAL_VOLATILITY", {"value": (100 * statistics.stdev(moves), 6)}, period=20)
    since_high = min(back for back in range(26) if high[n - 1 - back] == max(high[-26:]))
    since_low = min(back for back in range(26) if low[n - 1 - back] == min(low[-26:]))
    indicator("Aroon über 25 Tage", "AROON", {"up": (100 * (25 - since_high) / 25, 4), "down": (100 * (25 - since_low) / 25, 4)}, period=25)
    indicator("Supertrend 10/3", "SUPERTREND", {"line": (supertrend(high, low, close, 10, 3), 6)}, period=10, multiplier=3)
    stops = parabolic(high, low, close, 0.02, 0.2)
    indicator("Parabolic SAR", "PARABOLIC_SAR", {"value": (stops[-1], 6)}, step=0.02, maximum=0.2)
    h, l, c = (Fraction(bars[-2][column]) for column in (2, 3, 4))
    pivot = (h + l + c) / 3
    indicator("Pivot-Punkte aus dem Tag davor", "PIVOT_POINTS",
              {"pivot": (pivot, 4), "r1": (2 * pivot - l, 4), "s1": (2 * pivot - h, 4), "r2": (pivot + h - l, 4), "s2": (pivot - h + l, 4)})


# ── Prices ───────────────────────────────────────────────────────────────────────────────────────────────────────────

def invented(count=520):
    """Trading days of a share and an index: day, open, high, low, close, volume, index."""
    source = random.Random(19)

    def chance():
        return sum(source.random() for _ in range(12)) - 6

    bars = []
    day, close, level = date(2024, 2, 28), 80.0, 4000.0
    while len(bars) < count:
        day += timedelta(days=1)
        if day.weekday() > 4:
            continue
        # Calm and wild times take turns.
        wild = 1 + 0.6 * math.sin(len(bars) / 45 + 1.5)
        market = 0.0003 + 0.009 * wild * chance()
        level *= math.exp(market)
        first = round(close * math.exp(0.004 * chance()), 2)
        last = round(close * math.exp(1.3 * market + 0.011 * wild * chance()), 2)
        top = round(max(first, last) * (1 + 0.006 * wild * source.random()), 2)
        bottom = round(min(first, last) * (1 - 0.006 * wild * source.random()), 2)
        traded = int(100_000 * wild * (0.5 + source.random()))
        bars.append((day.isoformat(), f"{first:.2f}", f"{top:.2f}", f"{bottom:.2f}", f"{last:.2f}", str(traded), f"{level:.2f}"))
        close = last
    return bars


def write(path, header, rows):
    path.write_text("\n".join([header] + [";".join(row) for row in rows]) + "\n", encoding="utf-8")
    print(path, len(rows))


def main():
    target = Path(sys.argv[1]) if len(sys.argv) > 1 else TARGET
    target.mkdir(parents=True, exist_ok=True)
    bars = invented()
    costs()
    derivatives()
    depot(bars)
    indicators(bars)
    write(target / "prices.csv", "day;open;high;low;close;volume;index", bars)
    write(target / "cases.csv", "area;number;title;calculation;given;expected", cases)


if __name__ == "__main__":
    main()
