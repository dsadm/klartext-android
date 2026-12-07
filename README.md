# klartext

**Gesagt. Geschrieben.**

Klartext ist eine Diktier-Tastatur für Android. Du hältst den Mikrofon-Knopf, sprichst und lässt los – der Text steht an der Cursorposition, in jeder App.

Die Spracherkennung läuft lokal auf deinem Gerät (Parakeet über sherpa-onnx). Dein Audio verlässt das Gerät nie. Nur in den Modi Sauber, Gelassen und Locker geht der erkannte Text an den Anbieter, den du selbst einrichtest.

> Status: in Entwicklung (Phase 1). Noch kein Release.

## Was Klartext kann (Phase 1)

- **Eigene Tastatur** mit großem Mikrofon-Knopf: halten und sprechen oder einmal tippen zum Starten und Stoppen.
- **Lokale Spracherkennung** mit Parakeet TDT 0.6B v3. Das Modell (~600 MB) lädst du einmal nach Zustimmung, am besten im WLAN.
- **Nachbearbeitung**: Zahlen, Uhrzeiten und E-Mail-Adressen werden richtig geschrieben, Fantasietext aus Stille wird gefiltert, Leerzeichen und Großschreibung passen zum Text um den Cursor.
- **Vier Modi**
  - *Wörtlich* – genau das Gesagte
  - *Sauber* – ohne Füllwörter, mit Satzzeichen
  - *Gelassen* – aus Ärger wird eine ruhige, wirksame Nachricht
  - *Locker* – mit passenden Emojis
- *Sauber*, *Gelassen* und *Locker* nutzen deinen eigenen Anbieter: OpenAI, Anthropic, Gemini, Mistral, OpenRouter oder ein OpenAI-kompatibler Server wie Ollama. Dein API-Key liegt verschlüsselt im Android Keystore.
- **Modus pro App**, z. B. WhatsApp → Locker, Gmail → Sauber.
- **Wörterbuch** für eigene Schreibweisen und feste Ersetzungen.
- In **Passwortfeldern** wird nie diktiert.

Keine Analytics, keine Telemetrie. Berechtigungen: Mikrofon und Internet (nur für den Modell-Download und deinen eigenen Anbieter).

## Roadmap

**Phase 2 – später**

- „Teilen mit Klartext“ für Audiodateien und WhatsApp-Sprachnachrichten
- Verlauf der letzten Texte, verschlüsselt und nur lokal
- Lokales Sprachmodell (Gemma über MediaPipe/llama.cpp) bzw. Gemini Nano, wo verfügbar
- Meetings im Raum mit Sprecher-Trennung

**Nicht geplant**

- Mitschnitt von Online-Meetings: Android sperrt die Audio-Aufnahme anderer Call-Apps.

## Bauen

Voraussetzungen: JDK 21, Android SDK mit Platform 37.2.

```bash
./gradlew assembleDebug     # APK unter app/build/outputs/apk/debug/
./gradlew test              # Unit-Tests
```

## Projektaufbau

| Modul | Inhalt |
|---|---|
| `:app` | Einstellungen und Einrichtung (Jetpack Compose) |
| `:ime` | Die Tastatur (`InputMethodService`) |
| `:core` | Textlogik in reinem Kotlin, mit Tests |
| `:stt` | Spracherkennung mit sherpa-onnx, Modell-Download |
| `:ai` | Clients für die Anbieter |
| `:designsystem` | Farben, Schriften, Formen |

## Lizenz und Herkunft

MIT, siehe [LICENSE](LICENSE). Teile der Textlogik werden aus [Blitztext](https://github.com/cmagnussen/blitztext-app) (MIT) portiert; Details und weitere Komponenten in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Klartext ist ein eigenständiges Projekt und steht in keiner Verbindung zu Blitztext.
