# Testfälle aus Blitztext

Unveränderte Kopien aus `shared/text-rules/fixtures/` von <https://github.com/cmagnussen/blitztext-app>, Commit `47d7d7ddf7f6e1a33cfc72bfceea106355510ef4` (Version 1.21.1 plus Genitiv-Korrektur), MIT-Lizenz, siehe `THIRD_PARTY_NOTICES.md`. `BlitztextFixturesTest` führt sie aus.

## Bewusste Abweichungen

Blitztext fragt Apples Spracherkennung, Klartext zählt häufige Funktionswörter (`LanguageGuess`). So geht kein Text an einen fremden Dienst, und es braucht kein weiteres Modell. Ohne bekannte Funktionswörter gilt ein Text als Deutsch, weil die meisten Diktate deutsch sind. Der Test schlägt an, sobald eine dieser Abweichungen verschwindet.

| Eingabe | Blitztext | Klartext | Warum |
|---|---|---|---|
| „Budget update“, „FYI“, „Feedback“, „Meeting“, „Need assistance?“, „Schedule quarterly planning.“ | Englisch | Deutsch | kein Funktionswort; einzelne Wörter wie „Meeting“ sind auch im Deutschen üblich |
| „Der Sprint review is tomorrow.“ | Deutsch | Englisch | „is“ und „tomorrow“ überwiegen „der“ |
| „Find us at blackboat.com“ | bleibt | „us@blackboat.com“ | zu wenig Text vor dem „at“, um Englisch zu erkennen |
| „More info at blackboat.com“ | bleibt | „info@blackboat.com“ | wie oben |
| „Technical inquiries: contact support at example.com.“ | bleibt | „support@example.com“ | wie oben |
| „Questions regarding shipments? Contact logistics at example.com.“ | bleibt | „logistics@example.com“ | wie oben |
| „Need assistance? Contact support at example.com.“ | bleibt | „support@example.com“ | wie oben |
| „Further questions? Contact support at example.com.“ | bleibt | „support@example.com“ | wie oben |
| „Subscription renewals: email billing at example.com.“ | bleibt | „billing@example.com“ | wie oben |
| „Kindly remit CHF 12500,50 promptly.“ | bleibt | „CHF 12’500.50“ | nicht als Englisch erkannt; nur mit Schweizer Schreibweise |
| „Veuillez régler CHF 12500,50 avant vendredi.“ | bleibt | „CHF 12’500.50“ | nicht als Französisch erkannt; nur mit Schweizer Schreibweise |

## Nicht übernommen

- `TranscriptParagraphService.json`: Automatische Absätze gibt es in Klartext nicht.
- `recognition/` und `metrics/`: prüfen die Erkennung von Whisper und Messwerte, keine der portierten Textregeln.
