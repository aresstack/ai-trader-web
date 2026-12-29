# Berater als 3D-Figur

Ein Berater kann im Gespräch als dreidimensionale Figur erscheinen, die in Echtzeit gezeichnet wird: Sie
blinzelt, nickt beim Zuhören, schaut beim Nachdenken zur Seite und bewegt beim Sprechen den Mund zu den Lauten
des Textes. Wo es keine Figur gibt oder der Rechner sie nicht zeichnen kann, bleibt das Standporträt.

**Stand:** Im Programm steht der Berater als Standporträt da; während eines Anrufs (Hörer am Namen des Beraters) steht er als Figur da, nach dem Auflegen wieder als Porträt. Kann ein Rechner die Figur nicht zeichnen, bleibt das Porträt und der Anruf läuft weiter.

## Aufbau

| Teil | Ort | Aufgabe |
| --- | --- | --- |
| `AvatarStage` | `ai-trader-adapter-avatar` | Zeichnet die Figur mit jMonkeyEngine in ein unsichtbares Bild und reicht jedes fertige Bild weiter. Kein JavaFX. |
| `Performance` | `ai-trader-adapter-avatar` | Verhalten der Figur aus Gesprächszustand und gesprochenem Text. Reine Rechnung, ohne Engine testbar. |
| `LipSync` | `ai-trader-adapter-avatar` | Deutscher Text zu Mundformen in der Reihenfolge und ungefähr im Tempo des Sprechens. |
| `AdvisorFigure` | `ai-trader-desktop`, `demo.ui.fx.assistant` | JavaFX-Knoten, der die Bilder zeigt; meldet sich als `AdvisorPresence` an. |

Die Gesprächsansicht kennt nur `AdvisorPresence`. Die Figur ist damit austauschbar, ohne ein Fenster anzufassen.

## Regeln

- **Die Mimik hängt nur am Gespräch**, nie an Kursen, Gewinnen oder Verlusten. Ein besorgtes oder erfreutes
  Gesicht könnte sonst Entscheidungen beeinflussen. `Performance` bekommt deshalb nichts außer Zustand und Text.
- **In Ruhe wird nichts gezeichnet.** Nach dem Gespräch kehrt die Figur in die Ruhehaltung zurück, das letzte
  Bild bleibt stehen, und der Thread der Engine schläft. Chart und Kurse teilen sich mit der Figur nichts: Sie
  hat einen eigenen Thread und einen eigenen Zeichenkontext.
- **Eine Engine für das ganze Programm.** Sie startet mit der ersten Figur und endet mit dem Programm
  (`AdvisorFigure.shutdown()` in `AiTraderApplication.stop()`), weil ihr Thread das Programm sonst am Leben
  hielte. Mehrfaches Starten und Beenden in einem Lauf ist nicht zuverlässig und wird vermieden.
- **Eine Figur zur Zeit.** Eine neue Figur löst die vorige ab; deren letztes Bild bleibt bei ihrem Fenster.
- **Durchsichtiger Grund, feste Bildgröße.** Jedes Bild ist 640 × 800 Punkte mit durchsichtigem Hintergrund;
  der Knoten passt es in jede Fläche ein, unten bündig.
- **macOS:** Dort verlangt das Fenstersystem der Engine den ersten Thread des Programms, den JavaFX belegt.
  Die Figur ist dort abgeschaltet, es bleibt das Standporträt.

## Lippenbewegung

`LipSync` liest die Schreibung nach Regeln (sch, ie, ei, au, eu, w wie in „Wasser“, unbetonte Endungen) und
ordnet jedem Laut eine von sechs Mundformen zu. Kein Wörterbuch, kein Netz, kein Modell, also keine laufenden
Kosten. Ein Satz bewegt den Mund erst, wenn er vollständig ist, so wie die Stimme auch erst ganze Sätze spricht.

Offen: Die Figur nutzt noch nicht, dass die Sprachausgabe den Beginn jedes Satzes meldet (`AdvisorVoice.speak(voice, saying)`). Reihenfolge und Tempo der
Mundformen stimmen deshalb, der genaue Einsatz ist geschätzt (`Performance.VOICE_LEAD`). Für lippengenaue
Bewegung müsste sie sich an diese Meldung hängen.

## Modelle

Ein Modell liegt als glTF-Binärdatei unter `ai-trader-adapter-avatar/src/main/resources/avatars/<berater-id>.glb`.
Erwartet werden der Knoten `HeadPivot` (Kopfdrehung) und die Gesichtsformen `eyeBlink`, `jawOpen`,
`viseme_AA`, `viseme_EE`, `viseme_OO`, `viseme_FV`, `viseme_MBP`, `viseme_UH`. Fehlt etwas davon, bleibt nur
dieser Teil unbewegt. Ein Berater ohne Datei erscheint als Standporträt.

`politik.glb`, `handel.glb` und `forschung.glb` sind auf dem freien MakeHuman-Grundkörper (CC0) gebaut, das Gesicht trägt die Farbe des eigenen
Porträts. Bauweg, Anforderungen an eine Figur, Lizenz jedes Bausteins und bekannte Schwächen stehen in
[tools/advisor-figures/README.md](../../tools/advisor-figures/README.md); dort liegen auch die Blender-Datei
und der Vergleich mit dem Porträt. Der Kopf darf ein Knoten `HeadPivot` oder ein gleichnamiges Gelenk im
Skelett sein.

## Fremde Bestandteile

| Bestandteil | Lizenz |
| --- | --- |
| jMonkeyEngine 3.8.1 (`jme3-core`, `-desktop`, `-plugins`, `-lwjgl3`) | BSD 3-Clause |
| LWJGL 3.3.6 mit GLFW | BSD 3-Clause (GLFW: zlib/libpng) |
| Gson (glTF-Leser der Engine) | Apache 2.0 |
| MakeHuman-Grundkörper, Formen und Teile in den Figuren | CC0 |

Die Bibliotheken machen das Programmpaket etwa 13 MB größer. Der Tonteil der Engine ist ausgeschlossen, die
Figur gibt selbst keinen Ton aus.

## Tests

`PerformanceTest` und `LipSyncTest` laufen überall. `AvatarStageTest` und `AdvisorFigureTest` zeichnen
wirklich und laufen mit `AITRADER_FX_TEST=1` unter Xvfb; ohne OpenGL werden sie übersprungen.
