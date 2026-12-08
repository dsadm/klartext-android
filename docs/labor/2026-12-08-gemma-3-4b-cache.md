# Labor: Gemma 3 4B mit wiederverwendetem Prompt (0.1.12)

Pixel 10 Pro XL, Android 17, armv9.0-Backend, 4 Threads, Kontext 4096, `swa_full`. Laden 4,09 s, Speicher 5,4 GB.

| Beispiel | Modus | wiederverwendet | erstes Token | Token/s | gesamt |
|---|---|---|---|---|---|
| Kurz | Sauber | 0 / 397 | 9,81 s | 7,9 | 13,10 s |
| Absatz | Sauber | 365 / 483 | 3,39 s | 7,7 | 18,49 s |
| Wutrede | Sauber | 365 / 464 | 3,70 s | 7,7 | 15,72 s |
| Kurz | Gelassen | 5 / 502 | 12,61 s | 7,7 | 16,00 s |
| Absatz | Gelassen | 470 / 588 | 3,79 s | 7,7 | 18,51 s |
| Wutrede | Gelassen | 470 / 569 | 4,17 s | 5,5 | 18,57 s |
| Kurz | Locker | 8 / 406 | 10,85 s | 7,6 | 14,13 s |
| Absatz | Locker | 374 / 492 | 3,46 s | 7,6 | 20,40 s |
| Wutrede | Locker | 374 / 473 | 3,63 s | 7,8 | 18,28 s |

## Einschätzung

- Wiederverwenden wirkt: erstes Token 3,4–4,2 s statt 10–13 s. Ein Absatz ist in 15–20 s fertig statt 23–30 s.
- Jetzt bremst die Erzeugung selbst (~7,7 Token/s): 100 Token Antwort ≈ 13 s.
- In der Tastatur wird die Anweisung beim Sprechen vorgerechnet; ein kurzer Satz sollte damit in etwa 6–7 s fertig sein.
- Sauber und Locker: gut. Gelassen ist schlechter geworden: die Regel „du bleibt du, Sie bleibt Sie“ ließ das Modell mit „Sie,“ beginnen, und die Wutrede wurde einmal beantwortet statt umgeschrieben („Ich verstehe Ihre Frustration …“). Regel in 0.1.13 neu formuliert (aus Sicht der sprechenden Person, nicht antworten, keine vorangestellte Anrede).

## Zweiter Lauf (gemeldet als 0.1.13)

Gelassen lieferte Wort für Wort dieselben Texte mit denselben Token-Zahlen (502 rein bei „Kurz · Gelassen“) wie 0.1.12. Mit der neuen Regel wäre die Anweisung länger gewesen, also lief vermutlich noch 0.1.12. Ab 0.1.14 steht die App-Version im Bericht.

Zwei Läufe waren stark gebremst: „Kurz · Gelassen“ 57,6 s bis zum ersten Token (0,6 Token/s) und „Absatz · Locker“ 616,6 s, danach Speicher 3,2 GB statt 5,5 GB. Das passt zu App im Hintergrund oder Display aus: Android drosselt und lagert das Modell aus.

## Dritter Lauf (neue Gelassen-Regel, Bericht noch ohne Versionszeile, also 0.1.13)

Gelassen-Anweisung jetzt 533 statt 502 Token, die neue Regel wirkt:

- Kurz: „du“ bleibt, kein „Sie,“ mehr, aber erfundener Zusatz („vor meiner Ankunft …, damit wir effizient arbeiten können“).
- Absatz: gut, „du“ bleibt, endet als Bitte.
- Wutrede: bleibt in der Sicht des Sprechers (antwortet nicht mehr). Sprachfehler („dies Monat“, „sich dies zunutze machen“, „Zusammenarbeit in Betracht ziehen“).

Locker „Kurz“/„Absatz“ mit 2,1 bzw. 3,7 Token/s gedrosselt, wohl Wärme nach mehreren Läufen; Speicher blieb bei 5,5 GB.
Fazit: Sauber und Locker brauchbar, Gelassen brauchbar mit gelegentlichen Fehlern. Warm 4 s bis zum ersten Token, Absatz 15–20 s.
