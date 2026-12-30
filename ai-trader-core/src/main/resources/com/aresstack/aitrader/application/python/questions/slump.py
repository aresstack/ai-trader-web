# Wie ging es nach einem Tag mit starkem Minus weiter?
# Alle Tage mit mehr als 5 % Minus aus zehn Jahren und was danach kam, verglichen mit beliebigen Tagen. Fällt der Kurs selten so stark, gilt eine kleinere Schwelle.
wert = "SAP"

p = desk.prices(wert, days=3650)
if not p.attrs["last_finished"]:
    p = p.iloc[:-1]
name, kurs = p.attrs["name"], p["close"]
tag = kurs.pct_change() * 100
danach = pd.DataFrame({tage: (kurs.shift(-tage) / kurs - 1) * 100 for tage in (1, 5, 10, 20, 60)})


def rutsche(schwelle):
    """Die Tage mit so viel Minus. Folgen mehrere aufeinander, zählt nur der erste der nächsten 20 Handelstage."""
    gezaehlt = []
    for stelle in np.flatnonzero(tag <= -schwelle):
        if not gezaehlt or stelle - gezaehlt[-1] >= 20:
            gezaehlt.append(stelle)
    return gezaehlt


for schwelle in (5, 4, 3, 2.5, 2, 1.5, 1):
    faelle = rutsche(schwelle)
    if danach[20].iloc[faelle].notna().sum() >= 8:
        break
nach = danach.iloc[faelle]
n = nach[20].notna().sum()
grenze = f"{schwelle:g} %".replace(".", ",")
if n < 5:
    raise desk.DataError(f"Von {name} gibt es erst {len(p)} Handelstage. Das reicht für diese Frage nicht." if len(p) < 250
                         else f"{name} ist in dieser Zeit fast nie an einem Tag um mehr als {grenze} gefallen. Daraus lässt sich nichts ablesen.")
hoeher, sonst = (nach[20].dropna() > 0).sum(), (danach[20].dropna() > 0).mean() * 100
print(f"20 Handelstage nach einem Tag mit mehr als {grenze} Minus stand {name} in {hoeher} von {n} Fällen höher, üblicherweise {nach[20].median():+.1f} %. "
      f"Nach einem beliebigen Tag sind es {sonst:.0f} von 100 Fällen und {danach[20].median():+.1f} %.\n")

# Wie oft bringen ebenso viele zufällig gewählte Tage einen mindestens so großen Unterschied?
unterschied = nach[20].mean() - danach[20].mean()
zufall = np.random.default_rng(1).choice(danach[20].dropna(), (20_000, n)).mean(axis=1) - danach[20].mean()
oft = (np.abs(zufall) >= abs(unterschied)).mean() * 100
if oft >= 10:
    print(f"Verlassen kann man sich darauf nicht: Ebenso viele zufällig gewählte Tage weichen in {oft:.0f} von 100 Versuchen mindestens so stark ab.\n")
else:
    print(f"Mit Zufall ist das schwer zu erklären: Ebenso viele zufällig gewählte Tage weichen nur in {'weniger als einem' if oft < 1 else f'{oft:.0f}'} von 100 Versuchen so stark ab.\n")
if schwelle < 5:
    selten = (tag <= -5).sum()
    print(f"Mehr als 5 % Minus an einem Tag gab es in dieser Zeit {'nie' if selten == 0 else 'nur einmal' if selten == 1 else f'nur {selten}-mal'}. Das ist zu selten, deshalb zählen hier schon Tage mit mehr als {grenze}.\n")
letzter = faelle[-1]
print(f"Zuletzt gab es so einen Tag am {kurs.index[letzter]:%d.%m.%Y} mit {tag.iloc[letzter]:.1f} %. Seitdem steht der Kurs {(kurs.iloc[-1] / kurs.iloc[letzter] - 1) * 100:+.1f} %.")

wege = pd.DataFrame({stelle: (kurs.iloc[stelle:stelle + 61].to_numpy() / kurs.iloc[stelle] - 1) * 100 for stelle in faelle if stelle + 60 < len(kurs)})
fig, ax = plt.subplots()
ax.fill_between(wege.index, wege.quantile(0.25, axis=1), wege.quantile(0.75, axis=1), color="C0", alpha=0.2, label="die Hälfte der Fälle")
ax.plot(wege.median(axis=1), label=f"nach mehr als {grenze} Minus")
ax.plot(range(61), [((kurs.shift(-t) / kurs - 1) * 100).median() for t in range(61)], label="nach einem beliebigen Tag")
ax.axhline(0, color="gray", linewidth=0.8)
ax.set(title=f"{name}: der Weg nach einem Tag mit mehr als {grenze} Minus", xlabel="Handelstage danach", ylabel="Veränderung %")
ax.legend(loc="upper left")
plt.show()

show(pd.DataFrame({"üblich %": nach.median(), "sonst üblich %": danach.median(), "gestiegen in % der Fälle": (nach > 0).sum() / nach.notna().sum() * 100,
                   "sonst in % der Fälle": (danach > 0).sum() / danach.notna().sum() * 100, "Fälle": nach.notna().sum()}).rename(index=lambda t: f"{t} Handelstage" if t > 1 else "1 Handelstag"),
     "So ging es weiter")
show(pd.DataFrame({"Tag": kurs.index[faelle], "Minus %": tag.iloc[faelle].to_numpy(), "5 Tage danach %": nach[5].to_numpy(), "20 Tage danach %": nach[20].to_numpy(),
                   "60 Tage danach %": nach[60].to_numpy()}).iloc[::-1].head(12), "Die letzten Fälle")
