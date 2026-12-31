# Wie oft hätte sich so ein Schein gelohnt?
# Für Optionsscheine, Knock-outs und Zertifikate: Der Basiswert bewegt sich von jetzt an wie in jedem gleich langen Zeitraum der letzten zehn Jahre. Gekauft wird zum Briefkurs, verkauft zum Geldkurs, und die Gebühren gehen davon ab.
wert = "WKN"

FRISTEN = {7: "nach einer Woche", 14: "nach zwei Wochen", 30: "nach einem Monat", 91: "nach drei Monaten", 182: "nach sechs Monaten", 365: "nach einem Jahr"}
t = desk.product(wert, days=list(FRISTEN))
schein, art, aktie, jetzt, letzter = (t.attrs[was] for was in ("name", "kind", "underlying_name", "price", "days"))
if art == "Express-Zertifikat":
    raise desk.DataError("Ein Express-Zertifikat kann an mehreren Tagen vorzeitig enden. Dafür passt diese Rechnung nicht.")
steigt, faktor, barriere = t.attrs["rises"], t.attrs["factor"], t.attrs["barrier"] if t.attrs["watched"] else None
endet = "Turbo" in art
kauf, waehrung = t.attrs["ask"] or t.attrs["bid"], t.attrs["price_currency"] or "Punkte"
# Ein Index kostet keine Währung, sondern Punkte, und kaufen kann man nur einen ETF auf ihn.
wer, selbst = (aktie, aktie + " selbst") if t.attrs["price_currency"] else (f"der {aktie}", f"einem ETF auf den {aktie}")
stellen = 4 if jetzt < 2 else 2 if jetzt < 1000 else 0
# Gebühren als Teil des Einsatzes; ohne Einsatz sind sie nicht bekannt.
einsatz = t.attrs["stake"]
kaufen, verkaufen, aktienorder = (t.attrs[was] / einsatz if einsatz else 0 for was in ("fee_buy", "fee_sell", "fee_share"))
danach = desk.product(wert, days=list(FRISTEN), touched=True) if barriere else None

p = desk.prices(t.attrs["underlying"], days=3650)
if not p.attrs["last_finished"]:
    p = p.iloc[:-1]
if len(p) < 120:
    raise desk.DataError(f"Von {aktie} gibt es erst {len(p)} Handelstage. Das reicht für diese Frage nicht.")
kurs, hoch, tief, dauer = p["close"].to_numpy(), p["high"].to_numpy(), p["low"].to_numpy(), (p.index[-1] - p.index[0]).days
trend = np.log(kurs[-1] / kurs[0]) / (len(kurs) - 1)
# Bei einem Faktor-Zertifikat kommen über längere Zeit Zinsen dazu, die hier fehlen.
fristen = [frist for frist in t.columns if 0 < frist <= min(91 if faktor else 365, dauer / 4)]
if not fristen:
    raise desk.DataError(f"{schein} läuft heute aus.")


def verlauf(frist, ohne_trend=False):
    """Von jedem früheren Tag aus: Wo stünde der Kurs nach der Frist, und wie weit ginge er bis dahin schlimmstenfalls?"""
    n = max(1, round(frist * (len(kurs) - 1) / dauer))
    gerade = np.exp(-trend * np.arange(len(kurs))) if ohne_trend else np.ones(len(kurs))
    k = kurs * gerade
    weg = pd.Series(tief * gerade).rolling(n).min() if steigt else pd.Series(hoch * gerade).rolling(n).max()
    return n, k, jetzt * k[n:] / k[:-n], jetzt * weg.to_numpy()[n:] / k[:-n]


def netto(erloes, kaufen, verkaufen):
    """Gewinn oder Verlust in Prozent, wenn der Verkauf vor Gebühren dieses Vielfache des Einsatzes bringt."""
    return (np.maximum(erloes - verkaufen, 0) / (1 + kaufen) - 1) * 100


def wert_bei(ziel, tabelle, frist):
    """Was ein Verkauf bringt, wenn der Basiswert dort steht. Über die Tabelle hinaus geht es geradeaus weiter."""
    x, y = tabelle.index.to_numpy(), tabelle[frist].to_numpy()
    return np.interp(ziel, x, y) + np.maximum(ziel - x[-1], 0) * (y[-1] - y[-2]) / (x[-1] - x[-2])


def ergebnisse(frist, ohne_trend=False):
    """Gewinn oder Verlust in Prozent für jeden dieser Zeiträume, und ob der Kurs vorher die Barriere berührt hätte."""
    n, k, ziel, weitester = verlauf(frist, ohne_trend)
    dann, beruehrt = wert_bei(ziel, t, frist), np.zeros(len(ziel), bool)
    if faktor:
        # Es vervielfacht die Bewegung jedes einzelnen Tages.
        summe = np.append(0, np.log1p(np.maximum(faktor * (k[1:] / k[:-1] - 1), -0.999)).cumsum())
        dann = kauf * np.exp(summe[n:] - summe[:-n]) - (kauf - (t.attrs["bid"] or kauf))
    if barriere:
        beruehrt = weitester <= barriere if steigt else weitester >= barriere
        dann = np.where(beruehrt, wert_bei(ziel, danach, frist), dann)
    # Am letzten Tag zahlt die Bank aus, das kostet nichts.
    return netto(dann / kauf, kaufen, 0 if frist == letzter else verkaufen), beruehrt


def schwelle(noetig):
    """Der Kurs, ab dem die Auszahlung am letzten Tag so viel bringt; None, wenn das jeder Kurs tut oder keiner."""
    kurse, bringt = t.index.to_numpy(), t[letzter].to_numpy()
    if not steigt:
        kurse, bringt = kurse[::-1], bringt[::-1]
    i = (bringt > noetig).argmax()
    return np.interp(noetig, bringt[i - 1:i + 1], kurse[i - 1:i + 1]) if i else None


def hundert(faelle):
    return np.mean(faelle) * 100


def betrag(prozent):
    return f"ein Plus von {prozent:.0f} %" if prozent >= 0.5 else f"ein Minus von {-prozent:.0f} %" if prozent <= -0.5 else "weder Plus noch Minus"


# Bis zum letzten Tag, längstens ein Jahr; ohne letzten Tag einen Monat.
frist = 30 if letzter is None and 30 in fristen else fristen[-1]
ergebnis, beruehrt = ergebnisse(frist)
# Nach einem Knock-out kann etwas übrig bleiben, und die Gebühren können auch ohne ihn alles kosten.
gelohnt, verloren = hundert(ergebnis > 0), hundert(beruehrt if endet else ergebnis <= -99)
dieser = "dieses" if art.lower().endswith("zertifikat") else "diese" if art.endswith("anleihe") else "dieser"
bis = f"bis zum letzten Tag, dem {pd.Timestamp(t.attrs['last_day']):%d.%m.%Y}, gehalten" if frist == letzter else FRISTEN[frist] + " verkauft"
print(f"In {gelohnt:.0f} von 100 früheren Zeiträumen hätte sich {dieser} {schein} gelohnt, jetzt gekauft und {bis}. "
      f"Im Schnitt wäre es {betrag(ergebnis.mean())} gewesen, "
      + (f"in {verloren:.0f} von 100 ein {'Knock-out' if endet else 'Totalverlust'}.\n" if verloren >= 0.5
         else f"in jedem zehnten schlechter als {np.quantile(ergebnis, 0.1):+.0f} %.\n"))

grenze = schwelle(kauf * (1 + kaufen)) if frist == letzter else None
if grenze:
    noch = (grenze > jetzt) == steigt
    print(f"Dafür {'muss' if noch else 'darf'} {wer} bis dahin {'mindestens' if noch else 'höchstens'} um {abs(grenze / jetzt - 1) * 100:.1f} % "
          f"{'steigen' if grenze > jetzt else 'fallen'}, auf {grenze:,.{stellen}f} {waehrung}.\n")
elif frist == letzter and t[letzter].max() <= kauf * (1 + kaufen):
    bringt = t[letzter].iloc[::1 if steigt else -1]
    rand = bringt.index[-1]
    if 0 < bringt.max() == bringt.iloc[:-1].max():
        print("Selbst im besten Fall zahlt die Bank am letzten Tag weniger aus, als der Kauf mit Gebühr kostet.\n")
    else:
        # Mehr wird es noch, nur reicht die Tabelle nicht so weit.
        print(f"Dafür müsste {wer} bis dahin um mehr als {abs(rand / jetzt - 1) * 100:.0f} % {'steigen' if steigt else 'fallen'}, "
              f"auf {'über' if steigt else 'unter'} {rand:,.{stellen}f} {waehrung}.\n")
if endet:
    print(f"Der Knock-out kommt, sobald {wer} {barriere:,.{stellen}f} {waehrung} berührt, das sind {abs(barriere / jetzt - 1) * 100:.1f} % {'weniger' if steigt else 'mehr'} als jetzt.\n")
elif barriere:
    print(f"In {hundert(beruehrt):.0f} von 100 hätte {wer} vorher die Barriere bei {barriere:,.{stellen}f} {waehrung} berührt"
          + (", damit wäre der Bonus verloren.\n" if "Bonus" in art else ".\n"))

jahre = dauer / 365.25
im_jahr, ohne = ((kurs[-1] / kurs[0]) ** (1 / jahre) - 1) * 100, hundert(ergebnisse(frist, ohne_trend=True)[0] > 0)
if abs(ohne - gelohnt) >= 3:
    print(f"{wer[0].upper() + wer[1:]} ist in dieser Zeit im Schnitt um {abs(im_jahr):.0f} % im Jahr {'gestiegen' if im_jahr > 0 else 'gefallen'}. "
          f"Ohne diesen Trend wären es {ohne:.0f} statt {gelohnt:.0f} von 100 gewesen.\n")
if steigt:
    direkt = netto(verlauf(frist)[2] / jetzt, aktienorder, aktienorder)
    print(f"Mit {selbst} hätte es sich in {hundert(direkt > 0):.0f} von 100 gelohnt, im Schnitt wäre es {betrag(direkt.mean())} gewesen.\n")
if not einsatz:
    gebuehren = "Gebühren sind nicht abgezogen."
elif not kaufen and not verkaufen:
    gebuehren = f"Gebühren fallen bei {einsatz:.0f} € Einsatz nicht an."
else:
    je_order = " und ".join(f"{t.attrs[was]:.2f} € für den {order}" for was, order in (("fee_buy", "Kauf"), ("fee_sell", "Verkauf")) if t.attrs[was])
    gebuehren = (f"Gebühren sind abgezogen, bei {einsatz:.0f} € Einsatz {'angenommene ' if t.attrs['fees_assumed'] else ''}{je_order}"
                 + (", die Auszahlung am letzten Tag ist frei." if letzter and verkaufen else "."))
print(f"Gerechnet ist mit {len(ergebnis)} Zeiträumen aus {jahre:.0f} Jahren. Sie überschneiden sich, ganz verschieden sind nur {dauer // frist}. "
      f"Was ein Verkauf{' vor dem letzten Tag' if letzter else ''} bringt, ist geschätzt.\n\n{gebuehren}"
      + (" Umgerechnet ist mit dem Wechselkurs von heute." if waehrung not in ("Punkte", t.attrs["currency"]) else ""))

unten, oben = max(-100, ergebnis.min()), max(5, np.quantile(ergebnis, 0.98))
breite = next(b for b in (1, 2, 5, 10, 20, 25, 50, 100, 200, 500, 1000, 10_000) if (oben - unten) / b <= 24)
kanten = np.arange(np.floor(unten / breite) * breite, oben + breite, breite)
anteil = np.histogram(ergebnis.clip(max=kanten[-1]), kanten)[0] / len(ergebnis) * 100
fig, ax = plt.subplots()
for gruppe, wahl in (("gelohnt", kanten[:-1] >= 0), ("nicht gelohnt", kanten[:-1] < 0)):
    ax.bar(kanten[:-1][wahl], anteil[wahl], breite * 0.92, align="edge", label=gruppe)
ax.set(title=f"{schein}: Ergebnis {'am letzten Tag' if frist == letzter else FRISTEN[frist]}",
       xlabel="Ergebnis in %" + (", ganz rechts auch alles darüber" if ergebnis.max() > kanten[-1] else ""), ylabel="So viele von 100 Zeiträumen")
ax.legend()
plt.show()

zeilen = {}
for lang in fristen:
    e, b = ergebnisse(lang)
    zeilen["am letzten Tag" if lang == letzter else FRISTEN[lang]] = {
        "gelohnt von 100": hundert(e > 0), "ausgeknockt von 100" if endet else "Barriere berührt von 100": hundert(b),
        "Totalverlust von 100": 0 if endet else hundert(e <= -99), "im Schnitt %": e.mean(),
        "8 von 10 ab %": np.quantile(e, 0.1), "8 von 10 bis %": np.quantile(e, 0.9)}
tabelle = pd.DataFrame(zeilen).T.rename_axis("verkauft").round() + 0.0
show(tabelle.loc[:, tabelle.abs().max() > 0], "Je nachdem, wann verkauft wird")
