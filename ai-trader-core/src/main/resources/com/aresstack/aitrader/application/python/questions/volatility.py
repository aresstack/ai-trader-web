# Schwankt der Kurs zurzeit stärker als üblich?
# Die Schwankung der letzten 20 Handelstage gegen die der letzten fünf Jahre. Von ihr hängt ab, ob Optionsscheine gerade teuer sind.
wert = "SAP"

p = desk.prices(wert, days=1825)
name, kurs = p.attrs["name"], p["close"]
wer = name if p.attrs["currency"] else f"der {name}"  # ein Index
taeglich = np.log(kurs).diff()
schwankung = (taeglich.rolling(20).std() * 252 ** 0.5 * 100).dropna()
if len(schwankung) < 120:
    raise desk.DataError(f"Von {name} gibt es erst {len(p)} Handelstage. Das reicht für diese Frage nicht.")
if kurs.nunique() < 10:
    raise desk.DataError(f"Der Kurs von {name} hat sich in dieser Zeit so gut wie nicht bewegt.")

jetzt, ueblich = schwankung.iloc[-1], schwankung.median()
ruhiger, unruhiger = (schwankung < jetzt).mean() * 100, (schwankung > jetzt).mean() * 100
stand = "viel stärker als" if ruhiger >= 90 else "stärker als" if ruhiger >= 65 else "so stark wie" if ruhiger > 35 else "schwächer als" if ruhiger > 10 else "viel schwächer als"
am_tag, sonst = taeglich.abs().tail(20).mean() * 100, taeglich.abs().mean() * 100
print(f"{wer[0].upper() + wer[1:]} schwankt zurzeit {stand} üblich: im Schnitt {am_tag:.1f} % am Tag, über die Jahre sind es {sonst:.1f} %. "
      + ("So unruhig war der Kurs in diesen Jahren noch nie.\n" if unruhiger == 0 else "So ruhig war der Kurs in diesen Jahren noch nie.\n" if ruhiger == 0
         else f"Unruhiger war der Kurs an {'weniger als einem' if unruhiger < 1 else f'{unruhiger:.0f}'} von 100 Tagen.\n"))
print(f"Aufs Jahr gerechnet sind das {jetzt:.0f} %, üblich sind {ueblich:.0f} %. Das ist die Zahl zum Vergleich mit der impliziten Volatilität eines Scheins: "
      f"Liegt sie beim Schein deutlich höher, ist er im Vergleich dazu teuer.\n")
aehnlich = schwankung.between(jetzt * 0.85, jetzt * 1.15)
spaeter = schwankung.shift(-60)[aehnlich].dropna()
if len(spaeter) >= 30:
    dann = spaeter.median()
    print("Schwankte der Kurs früher einmal so stark wie jetzt, "
          + (f"waren es 60 Handelstage später üblicherweise nur noch {dann:.0f} %. Beruhigt er sich auch diesmal, verlieren Optionsscheine an Wert, selbst wenn er stehen bleibt."
             if dann < jetzt * 0.9 else
             f"waren es 60 Handelstage später üblicherweise {dann:.0f} %. Wird er auch diesmal unruhiger, gewinnen Optionsscheine an Wert, selbst wenn er stehen bleibt."
             if dann > jetzt * 1.1 else f"blieb es 60 Handelstage später üblicherweise dabei ({dann:.0f} %)."))

fig, ax = plt.subplots()
ax.plot(schwankung, label="Schwankung")
ax.axhspan(*schwankung.quantile([0.1, 0.9]), color="gray", alpha=0.15, linewidth=0, label="an 8 von 10 Tagen")
ax.axhline(ueblich, color="C1", label="üblich")
ax.set(title=f"{name}: Schwankung der letzten 20 Handelstage", ylabel="% im Jahr", ylim=(0, None))
ax.legend()
