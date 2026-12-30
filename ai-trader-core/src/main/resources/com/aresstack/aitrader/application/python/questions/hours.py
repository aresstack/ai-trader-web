# Wann bewegt sich der Kurs am meisten?
# Der Abstand zwischen Hoch und Tief jeder Stunde (letzte zwei Wochen) und jedes Wochentags (letzte fünf Jahre).
from scipy import stats

wert = "SAP"

p = desk.prices(wert, days=1825)
name = p.attrs["name"]
wer = name if p.attrs["currency"] else f"der {name}"  # ein Index
spanne = (p["high"] / p["low"] - 1) * 100
if len(p) < 60:
    raise desk.DataError(f"Von {name} gibt es erst {len(p)} Handelstage. Das reicht für diese Frage nicht.")


def balken(werte, titel):
    fig, ax = plt.subplots()
    ax.bar(werte.index, werte, width=0.65, color=["C1" if w == werte.max() else "C0" for w in werte])
    ax.set(title=titel, ylabel="Hoch über Tief %")
    plt.show()


try:
    stunden = desk.prices(wert, days=14, period="1h")
    weite = (stunden["high"] / stunden["low"] - 1) * 100
    je_stunde = weite.groupby(stunden.index.strftime("%H:%M")).agg(["median", "size"]).query("size >= 5")["median"]
    voll, ruhig, stellen = je_stunde.idxmax(), je_stunde.idxmin(), 1 if je_stunde.min() >= 0.5 else 2
    print(f"Am meisten bewegt sich {wer} in der Stunde ab {voll} Uhr: üblicherweise {je_stunde.max():.{stellen}f} % zwischen Hoch und Tief. "
          f"Am ruhigsten ist es ab {ruhig} Uhr mit {je_stunde.min():.{stellen}f} %.\n")
    print(f"Das sind die letzten {stunden.index.normalize().nunique()} Handelstage.", end=" ")
    balken(je_stunde, f"{name}: So weit geht es in einer Stunde")
except (desk.DataError, ValueError):
    print("Kurse für jede Stunde gibt es hier gerade nicht, nur die der Tage.\n")

tage = {nummer: spanne[p.index.dayofweek == nummer] for nummer in range(5)}
je_tag = pd.Series({tag: tage[nummer].median() for nummer, tag in enumerate(["Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag"])})
zufall = stats.kruskal(*tage.values()).pvalue
print(f"Unter den Wochentagen ist der {je_tag.idxmax()} mit {je_tag.max():.2f} % am bewegtesten und der {je_tag.idxmin()} mit {je_tag.min():.2f} % am ruhigsten. "
      + ("Der Unterschied ist so klein, dass er Zufall sein kann." if zufall > 0.05 else "Der Unterschied ist zu groß für Zufall." if je_tag.max() > 1.15 * je_tag.min()
         else "Der Unterschied ist messbar, aber zu klein, um danach zu handeln."))
balken(je_tag, f"{name}: So weit geht es an einem Tag")
