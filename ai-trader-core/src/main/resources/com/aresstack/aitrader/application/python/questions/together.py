# Laufen die Werte im Gleichschritt?
# Vergleicht die Wochen der letzten zwei Jahre, jeden Wert mit jedem. Werte, die gemeinsam fallen, verteilen kein Risiko.
liste = "DAX"

alle = desk.members(liste)
werte = alle.head(60).copy()
gleichnamig = werte["name"].duplicated(keep=False)  # zwei Aktien derselben Firma
werte.loc[gleichnamig, "name"] += " (" + werte["isin"] + ")"
kurse = desk.closes(werte["isin"].tolist(), days=730).rename(columns=dict(zip(werte["isin"], werte["name"])))
wochen = kurse.ffill(limit=5).resample("W-FRI").last().pct_change(fill_method=None)
wochen = wochen.loc[:, wochen.notna().sum() >= 26]
n = wochen.shape[1]
if n < 2:
    raise desk.DataError(f"In „{liste}“ stehen keine zwei Werte mit Kursen aus einem halben Jahr.")

gleich = wochen.corr(min_periods=26)
paare = gleich.where(np.triu(np.ones(gleich.shape, bool), 1)).stack().dropna().sort_values()
schnitt = paare.mean()
wie = "fast im Gleichschritt" if schnitt > 0.65 else "oft gemeinsam" if schnitt > 0.4 else "nur teilweise gemeinsam" if schnitt > 0.2 else "weitgehend unabhängig voneinander"
unabhaengig = n / (1 + (n - 1) * max(schnitt, 0))
print(f"Die {n} Werte aus „{liste}“ laufen {wie}. Sie verteilen das Risiko etwa so wie {unabhaengig:.1f} Werte, die nichts miteinander zu tun haben.\n")
(a, b), (c, d) = paare.index[-1], paare.index[0]
print(f"Am ähnlichsten laufen {a} und {b} ({paare.iloc[-1]:.2f}), am wenigsten miteinander zu tun haben {c} und {d} ({paare.iloc[0]:.2f}). "
      f"1 heißt genau gleich, 0 heißt unabhängig; im Schnitt sind es {schnitt:.2f}.")
if len(alle) > len(werte):
    print(f"\nVerglichen sind die ersten {len(werte)} von {len(alle)} Werten.")

# Ähnliche nebeneinander, damit Gruppen zu sehen sind.
from scipy.cluster import hierarchy
from scipy.spatial.distance import squareform
if n > 2:
    abstand = 1 - gleich.fillna(schnitt).clip(-1, 1)
    folge = hierarchy.leaves_list(hierarchy.linkage(squareform(abstand.to_numpy(), checks=False), "average"))
    gleich = gleich.iloc[folge, folge]
fig, ax = plt.subplots(figsize=(8, 7))
bild = ax.imshow(gleich, cmap="desk_diverging", vmin=-1, vmax=1)
kurz = [name if len(name) <= 24 else name[:23] + "…" for name in gleich.columns]
ax.set_xticks(range(n), kurz, rotation=90 if n > 12 else 45, ha="center" if n > 12 else "right")
ax.set_yticks(range(n), kurz)
if n <= 15:
    for zeile in range(n):
        for spalte in range(n):
            ax.text(spalte, zeile, f"{gleich.iloc[zeile, spalte]:.1f}".replace(".", ","), ha="center", va="center", fontsize=8)
fig.colorbar(bild, shrink=0.8)
ax.set_title(f"So ähnlich laufen die Werte aus „{liste}“")
plt.show()

je_wert = pd.DataFrame({"mit den anderen": (gleich.sum() - 1) / (n - 1), "am ähnlichsten": [gleich[w].drop(w).idxmax() for w in gleich]})
show(je_wert.sort_values("mit den anderen"), "Wer am wenigsten mitläuft, steht oben")
