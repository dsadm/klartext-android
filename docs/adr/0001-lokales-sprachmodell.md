# 0001 Lokales Sprachmodell: Gemma 3 4B über llama.cpp

Status: angenommen (2026-12-08), Grundlage für Ticket 19

## Kontext

Phase 2 soll Sauber, Gelassen und Locker auch ohne Cloud-Anbieter ermöglichen. Gemini Nano (ML Kit GenAI) fiel weg, weil ML Kit Nutzungsdaten an Google schickt („Keine Telemetrie“). Ticket 15 hat llama.cpp (CPU, `b13071`) mit Gemma 3 1B und 4B (Q4_K_M) auf dem Zielgerät gemessen, siehe `docs/labor/`.

## Entscheidung

- **Modell: Gemma 3 4B Q4_K_M.** 1B ist schneller (16 Token/s), verändert aber bei längeren Texten den Sinn oder bricht ab. 4B schreibt brauchbares Deutsch.
- **Laufzeit: llama.cpp auf der CPU**, beste Bibliothek je nach Chip-Stufe zur Laufzeit gewählt. Keine Google-Bibliothek, keine Netzwerkverbindung außer dem einmaligen Modell-Download (Zustimmung, gepinnte Revision, SHA-256).
- **Anbieter „Auf dem Gerät“** neben den Cloud-Anbietern, ehrlich beschriftet als langsam (15–30 s je Absatz).
- **Wartezeit kürzen:** Den festen Systemprompt je Modus einmal vorrechnen und den KV-Zustand wiederverwenden; nur der diktierte Text wird pro Anfrage verarbeitet. Erwartung: erstes Token in 2–4 s statt 10–13 s.
- **Speicher:** Modell erst bei Bedarf laden, nach 2 Minuten ohne Anfrage freigeben.
- **Lange Arbeiten** (Teilen, Meeting-Zusammenfassung) laufen sichtbar im Vordergrund, sonst drosselt Android stark (gemessen: 4× langsamer).
- 1B wird nicht angeboten.

## Folgen

- APK +22 MB durch native Bibliotheken, Download 2,5 GB nach Zustimmung.
- Gelassen braucht Prompt-Anpassungen für kleine Modelle (keine Vorrede, Anrede beibehalten, keine Anführungszeichen); der RewriteGuard fängt Ausreißer ab und liefert dann den wörtlichen Text.
- Messung mit vorgerechnetem Prompt (docs/labor/2026-12-08-gemma-3-4b-cache.md): erstes Token ~4 s, Absatz 15–20 s, kurzer Satz in der Tastatur etwa 7 s. Das Ziel „unter 3 s“ aus PLAN.md ist damit nicht erreichbar. Der Anbieter bleibt trotzdem in der Tastatur wählbar, weil er ausdrücklich gewählt wird und der Anbieter-Text die Wartezeit nennt; Standard bleibt Wörtlich bzw. ein Cloud-Anbieter. Hauptnutzen: Teilen und Meetings.
- Die Anpassungen an Gelassen und das Entfernen umschließender Anführungszeichen gelten für alle Anbieter; sie schaden großen Modellen nicht.
