# Wie tief fällt der Kurs, bevor er dreht?
# Alle größeren Rückgänge der letzten zehn Jahre: wie tief sie gingen, wie lange sie dauerten und wann das alte Hoch wieder erreicht war.
wert = "SAP"

p = desk.prices(wert, days=3650)
name, kurs, tage = p.attrs["name"], p["close"].to_numpy(), p.index
wer = name if p.attrs["currency"] else f"der {name}"  # ein Index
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
    if handelstage < 42:
        return f"{handelstage / 5:.0f} Wochen"
    return f"{handelstage / 21:.0f} Monate" if handelstage < 504 else f"{handelstage / 252:.0f} Jahre"


print(f"Fällt {wer} um mindestens {mindestens} %, ist üblicherweise nach {tiefe.median():.0f} % Schluss. "
      f"Vier von fünf Rückgängen endeten, bevor {tiefe.quantile(0.8):.0f} % verloren waren.\n")
print(f"Bis zum Tief dauerte es üblicherweise {dauer(abwaerts.median())}.", end=" ")
haelfte, viele = np.quantile(zurueck, [0.5, 0.75], method="higher")
if np.isfinite(haelfte):
    print("Von dort zurück zum alten Hoch "
          + (f"brauchte jeder zweite Fall höchstens {dauer(haelfte)}, mehr als jeder vierte hat es bis heute nicht geschafft.\n" if np.isinf(viele)
             else f"brauchten drei von vier Fällen höchstens {dauer(viele)}.\n" if dauer(viele) == dauer(haelfte)
             else f"brauchte jeder zweite Fall höchstens {dauer(haelfte)}, drei von vier höchstens {dauer(viele)}.\n"))
else:
    print("Das alte Hoch hat der Kurs nach mehr als der Hälfte der Fälle bis heute nicht wieder erreicht.\n")


def unter(stelle):
    return (1 - kurs[-1] / kurs[stelle]) * 100


if tief is not None:
    bisher = (1 - kurs[tief] / kurs[hoch]) * 100
    tiefer = tiefe[tiefe > bisher]
    stand = (f"Zurzeit läuft so ein Rückgang: Seit dem {tage[hoch]:%d.%m.%Y} ging es "
             + (f"{bisher:.0f} % abwärts, und tiefer als jetzt stand der Kurs seitdem nicht. " if tief == len(kurs) - 1
                else f"bis zu {bisher:.0f} % abwärts, jetzt sind es {unter(hoch):.0f} %. ")
             + (f"Tiefer ging es bei keinem der {len(faelle)} früheren." if tiefer.empty
                else f"Von {len(faelle)} früheren ging nur einer noch tiefer, bis {tiefer.iloc[0]:.0f} %." if len(tiefer) == 1
                else f"Von {len(faelle)} früheren gingen {len(tiefer)} noch tiefer, üblicherweise bis {tiefer.median():.0f} %."))
elif unter(hoch) >= 1:
    stand = f"Zurzeit steht der Kurs {unter(hoch):.1f} % unter dem letzten Hoch vom {tage[hoch]:%d.%m.%Y}. Ein Rückgang von {mindestens} % ist das noch nicht."
else:
    stand = "Zurzeit läuft kein solcher Rückgang."
# Nach einem langen Abstieg in mehreren Stufen ist der höchste Stand viel weiter weg als das letzte Hoch.
spitze = kurs.argmax()
if unter(spitze) >= max(mindestens, unter(hoch) + 1):
    stand += f" Gegenüber dem höchsten Stand dieser Jahre vom {tage[spitze]:%d.%m.%Y} liegt der Kurs {unter(spitze):.0f} % tiefer."
print(stand + "\n")
print(f"Gezählt sind {len(faelle)} Rückgänge aus {(tage[-1] - tage[0]).days / 365.25:.0f} Jahren. "
      f"Zu Ende ist einer, sobald der Kurs vom Tief aus wieder um {mindestens} % gestiegen ist.")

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
