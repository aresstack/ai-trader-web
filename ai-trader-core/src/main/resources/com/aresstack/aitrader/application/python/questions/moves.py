# Wie weit bewegt sich der Kurs in einer Woche, einem Monat, drei Monaten?
# Alle Zeiträume dieser Länge aus den letzten fünf Jahren, umgerechnet auf den Kurs von jetzt. Hilft bei Basispreis und Laufzeit.
wert = "SAP"

p = desk.prices(wert, days=1825)
name, kurs = p.attrs["name"], p["close"]
jetzt, waehrung = kurs.iloc[-1], p.attrs["currency"] or "Punkte"
wer = name if p.attrs["currency"] else f"der {name}"  # ein Index
stellen = 4 if jetzt < 2 else 2 if jetzt < 1000 else 0
laengen = {"1 Woche": 5, "2 Wochen": 10, "1 Monat": 21, "2 Monate": 42, "3 Monate": 63}
laengen = {text: tage for text, tage in laengen.items() if len(kurs) >= tage * 8}
if "1 Monat" not in laengen:
    raise desk.DataError(f"Von {name} gibt es erst {len(p)} Handelstage. Das reicht für diese Frage nicht.")
if kurs.nunique() < 10:
    raise desk.DataError(f"Der Kurs von {name} hat sich in dieser Zeit so gut wie nicht bewegt.")


def bewegung(tage):
    """Veränderung in Prozent nach so vielen Handelstagen, für jeden Tag, an dem man hätte einsteigen können."""
    return ((kurs.shift(-tage) / kurs - 1) * 100).dropna()


def oft(treffer):
    anteil = treffer.mean() * 100
    return "nie" if anteil == 0 else f"in {'weniger als einem' if anteil < 0.5 else f'{anteil:.0f}'} von 100 Fällen"


faelle = {text: bewegung(tage) for text, tage in laengen.items()}
unten, oben = faelle["1 Monat"].quantile([0.1, 0.9])
print(f"Nach einem Monat stand {wer} in 8 von 10 Fällen zwischen {unten:+.1f} % und {oben:+.1f} %. "
      f"Vom Kurs jetzt ({jetzt:,.{stellen}f} {waehrung}) aus sind das {jetzt * (1 + unten / 100):,.{stellen}f} bis {jetzt * (1 + oben / 100):,.{stellen}f} {waehrung}. "
      "Ein Basispreis außerhalb davon braucht in dieser Zeit also eine ungewöhnliche Bewegung.\n")
laengste, weit = list(faelle.items())[-1]
print(f"Nach {laengste.replace('Monate', 'Monaten')} stand der Kurs {oft(weit >= 10)} mindestens 10 % höher und {oft(weit <= -10)} mindestens 10 % tiefer.\n")
taeglich = kurs.pct_change()
unruhe = taeglich.tail(20).std() / taeglich.std()
if not 0.8 <= unruhe <= 1.25:
    print(f"Zurzeit schwankt der Kurs {'' if unruhe > 1 else 'nur '}{unruhe:.1f}-mal so stark wie im Schnitt dieser Jahre. Die Spannen können also "
          f"{'weiter' if unruhe > 1 else 'enger'} ausfallen als hier.")

stufen = [0.1, 0.25, 0.5, 0.75, 0.9]
voraus = pd.bdate_range(kurs.index[-1], periods=laengen[laengste] + 1)
band = pd.DataFrame([bewegung(tage).quantile(stufen) if tage else pd.Series(0.0, stufen) for tage in range(len(voraus))]).set_index(voraus)
band = jetzt * (1 + band / 100)
fig, ax = plt.subplots()
ax.plot(kurs.tail(90), label="Kurs")
ax.fill_between(voraus, band[0.1], band[0.9], color="C1", alpha=0.18, label="8 von 10 Fällen")
ax.fill_between(voraus, band[0.25], band[0.75], color="C1", alpha=0.3, label="die Hälfte der Fälle")
ax.plot(band[0.5], color="C1", label="Mitte")
ax.set(title=f"{name}: So weit ging es bisher in {laengste.replace('Monate', 'Monaten')}", ylabel=f"Kurs in {waehrung}")
ax.legend(loc="upper left")
plt.show()

spannen = pd.DataFrame({text: weiten.quantile([0.1, 0.5, 0.9]) for text, weiten in faelle.items()}).T
show(pd.DataFrame({"von %": spannen[0.1], "Mitte %": spannen[0.5], "bis %": spannen[0.9],
                   f"{waehrung} von": jetzt * (1 + spannen[0.1] / 100), f"{waehrung} bis": jetzt * (1 + spannen[0.9] / 100)}), "Acht von zehn Fällen lagen dazwischen")
show(pd.DataFrame({f"{grenze:+d} %": {text: ((weiten >= grenze) if grenze > 0 else (weiten <= grenze)).mean() * 100 for text, weiten in faelle.items()}
                   for grenze in (-20, -10, -5, 5, 10, 20)}), "In so vielen von 100 Fällen ging es mindestens so weit")
