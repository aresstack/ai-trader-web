# Was geschah nach den letzten Quartalszahlen?
# Wie der Kurs am Handelstag nach jedem Bericht reagierte, was danach kam und wann die nächsten Zahlen kommen.
wert = "SAP"

berichte = desk.earnings(wert).dropna(subset=["move"])
if berichte.empty:
    raise desk.DataError("Zu den früheren Berichten fehlen die Kurse, deshalb ist nicht bekannt, wie der Kurs reagiert hat.")
p = desk.prices(wert, days=1095)
name, kurs = berichte.attrs["name"], p["close"]
jetzt, waehrung = kurs.iloc[-1], p.attrs.get("currency") or "Punkte"
gewoehnlich = (kurs.pct_change().abs() * 100).median()


def danach(tag, handelstage):
    """Veränderung in Prozent vom Schluss dieses Tages an."""
    stelle = kurs.index.searchsorted(pd.Timestamp(tag))
    return (kurs.iloc[stelle + handelstage] / kurs.iloc[stelle] - 1) * 100 if stelle + handelstage < len(kurs) else np.nan


berichte["5 Tage danach %"] = [danach(tag, 5) for tag in berichte["session"]]
berichte["20 Tage danach %"] = [danach(tag, 20) for tag in berichte["session"]]
bewegung, spaeter = berichte["move"], berichte["20 Tage danach %"]
ueblich = bewegung.abs().median()
rauf, runter = (bewegung > 0).sum(), (bewegung < 0).sum()
print(f"Nach Quartalszahlen bewegte sich {name} üblicherweise um {ueblich:.1f} %, an einem gewöhnlichen Tag sind es {gewoehnlich:.1f} %. "
      f"Von {len(berichte)} Berichten trieben {rauf} den Kurs nach oben und {runter} nach unten.\n")
staerkste = berichte.loc[bewegung.abs().idxmax()]
print(f"Die größte Reaktion waren {staerkste['move']:+.1f} % nach den Zahlen vom {staerkste['day']:%d.%m.%Y}.", end=" ")
enttaeuscht = ((bewegung < 0) & (berichte["verdict"] == "besser als erwartet")).sum()
if enttaeuscht:
    print(f"{'Einmal' if enttaeuscht == 1 else f'{enttaeuscht}-mal'} fiel der Kurs, obwohl die Zahlen besser waren als erwartet.", end=" ")
bekannt = spaeter.notna()
if bekannt.sum() >= 3:
    weiter = (np.sign(spaeter[bekannt]) == np.sign(bewegung[bekannt])).sum()
    print(f"In {weiter} von {bekannt.sum()} Fällen lief er in den 20 Handelstagen danach weiter in dieselbe Richtung.", end="")
print("\n")
naechster = berichte.attrs.get("next")
if naechster:
    tage = (pd.Timestamp(naechster) - desk.now().normalize()).days
    print(f"Die nächsten Zahlen kommen {'heute' if tage == 0 else 'morgen' if tage == 1 else f'am {pd.Timestamp(naechster):%d.%m.%Y}, in {tage} Tagen'}. "
          f"Eine übliche Reaktion führt von {jetzt:,.2f} auf {jetzt * (1 - ueblich / 100):,.2f} oder {jetzt * (1 + ueblich / 100):,.2f} {waehrung}.")

fig, ax = plt.subplots()
folge = berichte.iloc[::-1]
ax.bar([f"{tag:%d.%m.%y}" for tag in folge["day"]], folge["move"], color=["C0" if m > 0 else "C1" for m in folge["move"]], width=0.6)
ax.axhspan(-gewoehnlich, gewoehnlich, color="gray", alpha=0.2, linewidth=0, label="gewöhnlicher Tag")
ax.axhline(0, color="gray", linewidth=0.8)
ax.set(title=f"{name}: Kurs am Handelstag nach den Zahlen", ylabel="Veränderung %")
ax.legend()
plt.show()

spalten = berichte[["day", "period", "verdict", "surprise", "move", "5 Tage danach %", "20 Tage danach %"]]
show(spalten.loc[:, [(spalten[name].notna() & (spalten[name] != "")).any() for name in spalten]], "Die Berichte")
