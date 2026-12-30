# Kommt die Bewegung vom Markt oder von der Aktie selbst?
# Vergleich mit dem Index, zu dem die Aktie gehört, zum Beispiel dem DAX: wie stark sie mitgeht und wie viel der letzten Bewegung ihre eigene war.
wert = "SAP"

p = desk.prices(wert, days=1095)
name = p.attrs["name"]
index = p.attrs["index"] or ("S&P 500" if p.attrs["currency"] == "USD" else "DAX")
kurse = pd.concat({name: p["close"], index: desk.prices(index, days=1095)["close"]}, axis=1).ffill().dropna()
if len(kurse) < 200:
    raise desk.DataError(f"Von {name} gibt es erst {len(p)} Handelstage. Das reicht für diese Frage nicht.")

# Wochen statt Tage: Die Börsen schließen nicht zur selben Zeit.
wochen = (kurse.resample("W-FRI").last().pct_change() * 100).dropna()
beta = wochen.cov().loc[name, index] / wochen[index].var()
anteil = wochen.corr().loc[name, index] ** 2 * 100

zeilen = {}
for text, tage in {"1 Woche": 5, "1 Monat": 21, "3 Monate": 63, "1 Jahr": 252}.items():
    if len(kurse) > tage:
        aktie, markt = (kurse.iloc[-1] / kurse.iloc[-1 - tage] - 1) * 100
        zeilen[text] = {f"{name} %": aktie, f"{index} %": markt, "davon Markt %": beta * markt, "eigene Bewegung %": aktie - beta * markt}
tabelle = pd.DataFrame(zeilen).T
aktie, _, markt, eigen = tabelle.loc["1 Monat"]
richtung = "gestiegen" if aktie > 0 else "gefallen"
if abs(aktie) < 1:
    urteil = "Im letzten Monat hat sich der Kurs kaum verändert"
elif np.sign(eigen) != np.sign(aktie):
    urteil = f"Dass {name} im letzten Monat um {abs(aktie):.1f} % {richtung} ist, kam vom Markt"
elif abs(eigen) > 2 * abs(markt) or np.sign(markt) != np.sign(aktie):
    urteil = f"Dass {name} im letzten Monat um {abs(aktie):.1f} % {richtung} ist, kam vor allem von der Aktie selbst"
elif abs(markt) > 2 * abs(eigen):
    urteil = f"Dass {name} im letzten Monat um {abs(aktie):.1f} % {richtung} ist, kam vor allem vom Markt"
else:
    urteil = f"Dass {name} im letzten Monat um {abs(aktie):.1f} % {richtung} ist, kam teils vom Markt, teils von der Aktie selbst"
print(f"{urteil}: {markt:+.1f} Punkte erklärt der {index}, {eigen:+.1f} sind ihre eigene Bewegung.\n")
print(f"Bewegt sich der {index} in einer Woche um 1 %, sind es bei {name} üblicherweise {beta:.1f} %. "
      f"Der Markt erklärt {anteil:.0f} % ihrer Bewegungen, gemessen an {len(wochen)} Wochen. "
      + ("Sie geht also eigene Wege." if anteil < 25 else "Sie hängt also stark am Markt." if anteil > 50 else "Beides zählt also."))

jahr = kurse.tail(252)
ax = (jahr / jahr.iloc[0] * 100).plot()
ax.set(title=f"{name} gegen den {index}", ylabel="vor einem Jahr = 100", xlabel="")
plt.show()

show(tabelle, "Woher die Bewegung kam")
