# Wie tief fällt der Kurs, bevor er dreht?
# Alle größeren Rückgänge der letzten zehn Jahre: wie tief sie gingen, wie lange sie dauerten und wann das alte Hoch wieder erreicht war.
wert = "SAP"

p = desk.prices(wert, days=3650)
name, kurs, tage = p.attrs["name"], p["close"].to_numpy(), p.index
if len(p) < 120:
    raise desk.DataError(f"Von {name} gibt es erst {len(p)} Handelstage. Das reicht für diese Frage nicht.")


def rueckgaenge(mindestens):
    """Jeder Rückgang als Hoch und Tief. Er ist vorbei, sobald der Kurs vom Tief aus um ebenso viel Prozent gestiegen ist."""
    fertig, hoch, tief = [], 0, None
    for i, k in enumerate(kurs):
        if tief is None:
            if k >= kurs[hoch]:
                hoch = i
            elif k <= kurs[hoch] * (1 - mindestens / 100):
                tief = i
        elif k < kurs[tief]:
            tief = i
        elif k >= kurs[tief] * (1 + mindestens / 100):
            fertig.append((hoch, tief))
            hoch, tief = i, None
    return fertig, hoch, tief


# So große Rückgänge wie möglich, aber genug davon, um etwas daraus zu lernen.
for mindestens in (30, 25, 20, 15, 12, 10, 8, 6, 5, 4, 3, 2):
    fertig, hoch, tief = rueckgaenge(mindestens)
    if len(fertig) >= 10:
        break
if len(fertig) < 3:
    raise desk.DataError(f"{name} ist in dieser Zeit kaum gefallen. Daraus lässt sich nichts ablesen.")


def erholung(hoch, tief):
    wieder = np.flatnonzero(kurs[tief:] >= kurs[hoch])
    return wieder[0] if len(wieder) else np.nan


faelle = pd.DataFrame([{"Hoch am": tage[h], "Tief am": tage[t], "Rückgang %": (1 - kurs[t] / kurs[h]) * 100,
                        "Tage bis zum Tief": t - h, "Tage zurück zum Hoch": erholung(h, t)} for h, t in fertig])
tiefe, abwaerts = faelle["Rückgang %"], faelle["Tage bis zum Tief"]
zurueck = faelle["Tage zurück zum Hoch"].fillna(np.inf)


def dauer(handelstage):
    if handelstage < 8:
        return f"{handelstage:.0f} Handelstage"
    return f"{handelstage / 5:.0f} Wochen" if handelstage < 42 else f"{handelstage / 21:.0f} Monate"


print(f"Fällt der Kurs von {name} um mindestens {mindestens} %, ist üblicherweise nach {tiefe.median():.0f} % Schluss. "
      f"Vier von fünf Rückgängen endeten, bevor {tiefe.quantile(0.8):.0f} % verloren waren.\n")
print(f"Bis zum Tief dauerte es üblicherweise {dauer(abwaerts.median())}.", end=" ")
haelfte, viele = np.quantile(zurueck, [0.5, 0.75], method="higher")
if np.isfinite(haelfte):
    print(f"Von dort zurück zum alten Hoch brauchte jeder zweite Fall höchstens {dauer(haelfte)}, "
          + (f"drei von vier höchstens {dauer(viele)}.\n" if np.isfinite(viele) else "mehr als jeder vierte hat es bis heute nicht geschafft.\n"))
else:
    print("Das alte Hoch hat der Kurs nach mehr als der Hälfte der Fälle bis heute nicht wieder erreicht.\n")

stand = (1 - kurs[-1] / kurs[hoch]) * 100
if tief is None:
    print(f"Zurzeit steht er {stand:.1f} % unter dem letzten Hoch vom {tage[hoch]:%d.%m.%Y}. So ein Rückgang läuft gerade nicht.\n")
else:
    bisher = (1 - kurs[tief] / kurs[hoch]) * 100
    tiefer = tiefe[tiefe > bisher]
    print(f"Zurzeit läuft so ein Rückgang: Seit dem {tage[hoch]:%d.%m.%Y} ging es bis zu {bisher:.0f} % abwärts, jetzt sind es {stand:.0f} %. "
          + (f"Von {len(faelle)} früheren gingen {len(tiefer)} noch tiefer, üblicherweise bis {tiefer.median():.0f} %.\n" if len(tiefer)
             else f"Tiefer ging es bei keinem der {len(faelle)} früheren.\n"))
print(f"Gezählt sind {len(faelle)} Rückgänge aus {(tage[-1] - tage[0]).days / 365.25:.0f} Jahren.")

fig, ax = plt.subplots()
ax.plot(tage, kurs, label="Kurs")
gefallen = np.full(len(kurs), np.nan)
for h, t in fertig + ([(hoch, tief)] if tief is not None else []):
    gefallen[h:t + 1] = kurs[h:t + 1]
ax.plot(tage, gefallen, color="C1", linewidth=2.2, label="Rückgang")
if kurs.max() > 4 * kurs.min():
    ax.set_yscale("log")
    ax.yaxis.set_major_locator(plt.LogLocator(subs=(1, 2, 5)))
    ax.yaxis.set_major_formatter(plt.ScalarFormatter())
    ax.yaxis.set_minor_locator(plt.NullLocator())
ax.set(title=f"{name}: Rückgänge von mindestens {mindestens} %", ylabel="Kurs in " + (p.attrs.get("currency") or "Punkten"))
ax.legend()
plt.show()

show(faelle.iloc[::-1].head(15), "Die letzten Rückgänge")
