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

Der Mund folgt dem Ton, den man hört, nicht dem Text, der geschrieben wird.

1. Die Sprachbibliothek meldet jeden Satz in dem Augenblick, in dem er zu klingen beginnt, zusammen mit seinem
   Ton, und meldet, wenn der Ton vorbei ist, ausgespielt oder mittendrin abgebrochen
   (`AdvisorVoice.Sounding`, in der Bibliothek `Sounding`). Das gilt für jede Stimme gleich: Piper, Orpheus, Qwen.
2. `LipSync` liest die Schreibung des Satzes nach Regeln (sch, ie, ei, au, eu, w wie in „Wasser“, unbetonte
   Endungen, Zahlen ausgeschrieben wie gesprochen) und ordnet jedem Laut eine von sechs Mundformen und eine Art
   zu: Pause, Vokal, Zischlaut, Verschlusslaut, klingender Laut. Kein Wörterbuch, kein Netz, kein Modell.
3. `MouthFit` legt diese Laute auf den Ton: Der Ton wird in Hundertstelsekunden zerlegt, jede mit Lautstärke und
   Zischanteil. Die Laute werden in ihrer Reihenfolge so darauf verteilt, dass Pausen auf Stille fallen, Vokale
   auf die lauten und Zischlaute auf die zischenden Stellen, und jeder Laut nahe bei seiner üblichen Länge
   bleibt. Leise Gesprochenes öffnet den Mund weniger. Das dauert je Satz einige Millisekunden.
4. `Performance` spielt die Mundformen von dem Augenblick an ab, in dem der Ton beginnt, mit der eigenen Uhr des
   Tons und nicht mit der des Bildes, und schließt den Mund, sobald der Ton endet, die Stimme unterbrochen oder
   aufgelegt wird. Der Mund läuft dem Ton 40 ms voraus (`Performance.MOUTH_LEADS`), weil Lippen einen Laut formen,
   bevor man ihn hört, und das Bild einen Augenblick nach dem Zeichnen auf dem Schirm ist.

Die Meldung geht vom Thread der Stimme geradewegs zur Figur (`AdvisorCall.onSound`, `AdvisorScene.sounds`),
nicht über den UI-Thread: Jeder Umweg dort würde den Mund nachhinken lassen, wenn das Fenster beschäftigt ist.

Prüfen ohne Lautsprecher:
- `gradlew :ai-trader-adapter-avatar:mouthFitPreview -Pwav=<satz.wav> -Psentence="<Satz>"` druckt Lautstärke,
  Zischanteil und die verteilten Laute.
- `gradlew :ai-trader-adapter-avatar:speakingPreview -Pfigure=avatars/politik.glb -Plines=<datei> -Pout=<datei>`
  zeichnet die Figur beim Sprechen aufgenommener Sätze Bild für Bild (25 je Sekunde, rohes BGRA 800 × 800);
  mit `ffmpeg` und dem Ton wird daraus ein Film.

Offen: Auf einem Rechner mit Lautsprechern noch nicht gesehen. Wie lange Windows vom Abspielbefehl bis zum
ersten Ton braucht, ist nicht gemessen; läuft der Mund dort sichtbar vor oder nach, ist `MOUTH_LEADS` die
Stellschraube.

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
