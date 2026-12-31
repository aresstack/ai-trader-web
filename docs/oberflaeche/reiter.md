# Reiter herausnehmen, zurücklegen und ordnen

Stand: 2026-12-31, Ticket #638. Gilt für die Fenster, deren Reiter zum Arbeitsbereich gehören: „Unternehmen“, „Optionsscheine“
und „Zertifikate“. Reiter, die nur etwas innerhalb eines Fensters umschalten, etwa in den Einstellungen, bleiben, wo sie sind.

## Bedienung

| Was | Mit der Maus | Ohne Maus |
|---|---|---|
| Reiter in ein eigenes Fenster | aus der Zeile ziehen und loslassen | Rechtsklick auf den Reiter oder Menü „…“ des Fensters, Strg+Umschalt+R |
| Reiter in ein anderes Fenster | auf dessen Titelleiste oder an eine Stelle seiner Reiter ziehen | Rechtsklick → „In „Unternehmen“ verschieben“ |
| Fenster mit einem einzigen Reiter zurück | an der Titelleiste auf das andere Fenster ziehen | Menü „…“ oder Strg+Umschalt+R |
| Reihenfolge ändern | in der Zeile ziehen | Rechtsklick, Strg+Umschalt+Bild auf und Bild ab |
| Abbrechen | Esc, solange man hält | |
| Rückgängig | der Hinweis unten in der Mitte | Strg+Z |

Loslassen kann man einen Reiter

- über einem Fenster der Mitte: Er bekommt die Hälfte dieses Fensters an der Seite, der die Maus am nächsten ist;
- über freier Fläche und über einer Seitenleiste;
- gleich unter seiner Zeile, über dem eigenen Fenster: Steht das an der Seite, kommt der Reiter in die Mitte, neben dem Programm kommt
  er neben sein Fenster;
- neben dem Programm, auch auf einem anderen Bildschirm: Dort steht er dann in einem eigenen Fenster.

Solange man zieht, hängt sein Name an der Maus, und der Platz ist zu sehen: eine Vorschau in der Mitte, ein Strich zwischen den
Reitern, die blaue Titelleiste. Fenster, die ihn nehmen, haben so lange einen blauen Strich an ihrer Oberkante. Wo nichts
geschieht, ist der Name blass.

Die Tasten meinen das Fenster, dem sich der Nutzer zuletzt zugewandt hat, und dort den vorderen Reiter. In einem schmalen Fenster ersetzt
eine Liste die Reiter; ein Rechtsklick auf sie meint ebenfalls den vorderen. Ein Berater macht dasselbe mit `view_window` und
„herauslösen“ oder „zurücklegen“, siehe [Zeigen und Bedienen](../architecture/berater-praesentation.md).

## Was gilt

- **Ein Reiter nimmt alles mit.** Ansicht, Filter, Sortierung, Auswahl und geladene Zahlen bleiben, nichts wird noch einmal abgerufen.
- **Kein Reiter zeigt etwas anderes, weil ein anderer gegangen ist.** Die Ansichten von „Unternehmen“ zeigen immer die Firma ihres
  Fensters; das neue Fenster beginnt mit derselben Firma und derselben Kette. Eine Suche nach Scheinen behält ihre Aktie und ihre Kette.
- **Eine Ausnahme bei der Kette ohne Farbe:** Zeigen der herausgenommene Reiter und der, der danach vorn steht, verschiedene Aktien, wird
  eine solche Kette durchgestrichen. Sonst zeigten beide Fenster sofort dasselbe, und wer einen Reiter herausnimmt, will vergleichen.
  Farben bleiben. Rückgängig verknüpft wieder.
- **Der letzte Reiter bleibt**, denn sein Fenster gehört ihm schon. In ein anderes Fenster legen kann man ihn; das leere geht dabei zu.
- **Zurückgelegt ist wie nie herausgenommen.** Kommt er in sein altes Fenster zurück oder schließt man sein neues, stehen alle Fenster
  wieder wie vorher, auch wenn sie für ihn zusammengerückt waren. Hat der Nutzer inzwischen eines verschoben, bleibt das so, und die
  Nachbarn nehmen den frei gewordenen Platz.
- **Wohin er passt:** in ein Fenster derselben Art. Eine Ansicht von „Unternehmen“ nur, wo sie fehlt.
- **Schließen.** Schließt man ein Fenster „Unternehmen“, dem Ansichten fehlen, gehen seine Ansichten in das Fenster, zu dem sie am
  ehesten gehören: gleiche Kette, dann gleiche Aktie, dann das mit den meisten. Keine Ansicht geht verloren. Ein vollständiges nimmt
  alle mit. Eine Suche nach Scheinen schließt mit ihrem Fenster. Rückgängig holt in jedem Fall alles zurück.
- **Fenster mit nur einer Ansicht** haben keine Zeile mit Reitern und heißen überall wie diese Ansicht („Analysten“), mit ihrem Symbol.
- **Zwei Fenster nebeneinander suchen für sich**, wie zwei Reiter. Mit dem Fenster der anderen Art teilt das zuletzt benutzte den Satz.
- **Nach einem Neustart** steht alles wieder so da, auch die Reihenfolge und der Platz auf einem anderen Bildschirm.
  „Anordnung zurücksetzen“ macht aus den Teilen wieder ein ganzes Fenster „Unternehmen“.

Wo das neue Fenster steht und was mit Fenstern neben dem Programm geschieht, sagt [Wo Fenster stehen](fensterplaetze.md).

## Im Code

| Was | Wo |
|---|---|
| Regeln: wer wohin darf, was mit Ketten geschieht, der Weg zurück | `TabMoves` im Kern, Befehle `TakeOutTab` und `MoveTab`, Ziele `WindowPlace` |
| feste Ansichten eines Fensters | `FixedViews`, bei „Unternehmen“ `PanelSettings.CompanySettings` |
| Reiter mit eigener Aktie und Kette | `PanelTab` |
| wo man loslassen kann, für Reiter und ganze Fenster | `DropTargets` |
| der Griff mit der Maus, Menüs und Tasten | `TabDrag`, `TabMenu` |
| die Zeile | `TabStrip`, darüber `TabRow` (Suchen) und `research.company.TabRow` (Ansichten) |
| was ein Reiter mitnimmt | `Luggage`, `WorkspacePanel.leave` und `enter`, vermittelt von `PanelRegistry` |

Ein Reiter heißt überall wie in `PanelState.tabNames()`. Alles oben gilt deshalb für jede Fensterart gleich.

**Reiter eines weiteren Fensters herausnehmbar machen.** Zeigen alle dasselbe Wertpapier, setzt ihre Einstellung `FixedViews` um, und
`JsonWorkspaceStore` schreibt wie bei „Unternehmen“, welche in diesem Fenster stehen. Hat jeder Reiter sein eigenes Wertpapier, kommt die
Fensterart in `PanelKind.tabbed()`, gespeichert wird dann von selbst. Das Fenster gibt mit `tabStrip()` seine Zeile her und mit `leave`
und `enter` den Inhalt eines Reiters weiter. Maus, Menüs, Tasten, Berater und Rückgängig kommen in beiden Fällen von selbst.

Tests: `TabMoveTest` im Kern, `TabDragTest` und `TabMenuTest` mit echter Maus, `CompanyTabsApartTest` und `FinderTabsApartTest` für den
Inhalt, `WindowOutsideTest` und `WindowsOutsideTest` für Fenster neben dem Programm.
