# klartext

**Gesagt. Geschrieben.**

Klartext ist eine Diktier-Tastatur für Android. Du hältst den Mikrofon-Knopf, sprichst und lässt los – der Text steht an der Cursorposition, in jeder App.

Die Spracherkennung läuft lokal auf deinem Gerät (Parakeet über sherpa-onnx). Dein Audio verlässt das Gerät nie. Nur in den Modi Sauber, Gelassen und Locker geht der erkannte Text an den Anbieter, den du selbst einrichtest.

> Status: in Entwicklung (Phase 1). Noch kein Release.

## Was Klartext kann (Phase 1)

- **Eigene Tastatur** mit großem Mikrofon-Knopf: halten und sprechen oder einmal tippen zum Starten und Stoppen.
- **Lokale Spracherkennung** mit Parakeet TDT 0.6B v3. Das Modell (~670 MB) lädst du einmal nach Zustimmung, am besten im WLAN.
- **Nachbearbeitung**: Zahlen, Uhrzeiten und E-Mail-Adressen werden richtig geschrieben, Fantasietext aus Stille wird gefiltert, Leerzeichen und Großschreibung passen zum Text um den Cursor.
- **Vier Modi**
  - *Wörtlich* – genau das Gesagte
  - *Sauber* – ohne Füllwörter, mit Satzzeichen
  - *Gelassen* – aus Ärger wird eine ruhige, wirksame Nachricht
  - *Locker* – lockerer Ton, mit Emojis in einstellbarer Menge (aus, wenig, mittel, viel)
- *Sauber*, *Gelassen* und *Locker* nutzen deinen eigenen Anbieter: OpenAI, Anthropic, Gemini, Mistral, OpenRouter oder ein OpenAI-kompatibler Server wie Ollama. Dein API-Key liegt verschlüsselt auf dem Gerät (Schlüssel im Android Keystore) und kommt nicht ins Backup. Zum Anbieter geht nur der erkannte Text, nie das Audio und nie der übrige Text im Feld. Klappt der Anbieter nicht, fügt Klartext den wörtlichen Text ein.
- **Modus pro App**, z. B. WhatsApp → Locker, Gmail → Sauber.
- **Wörterbuch** für eigene Schreibweisen und feste Ersetzungen.
- In **Passwortfeldern** wird nie diktiert.

Keine Analytics, keine Telemetrie. Berechtigungen: Mikrofon und Internet (nur für den Modell-Download und deinen eigenen Anbieter).

## Roadmap

**Phase 2 – in Planung** (Details in [PLAN.md](PLAN.md))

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

Releases baut GitHub Actions: ein Tag wie `v0.1.1` pushen, der Workflow testet, baut eine signierte APK und hängt sie ans Release (z. B. für Obtainium). Der Signaturschlüssel liegt nur als Repository-Secret vor, nie im Repo.

### Eigener Server (Ollama, LM Studio)

Wähle „Eigene Adresse“ und trag die Adresse ein, z. B. `http://localhost:11434/v1`. Unverschlüsseltes `http` erlaubt Android nur für `localhost`, `127.0.0.1`, `10.0.2.2` (Emulator) und Namen mit `.local`; alles andere braucht `https`. Ein API-Key wird nie unverschlüsselt an einen anderen Rechner geschickt.

## Auf dem Gerät testen

1. `./gradlew installDebug`, dann Klartext öffnen – der Einrichtungs-Assistent führt durch Tastatur, Mikrofon und Modell.
2. In einer App ein Textfeld antippen, Mikrofon-Knopf halten, sprechen, loslassen. Kurz tippen startet, nochmal tippen stoppt.
3. In einem Passwortfeld erscheint der Hinweis, dass dort nicht diktiert wird.
4. Mit Anbieter: Modus *Sauber* wählen und diktieren. Ohne Netz kommt der wörtliche Text plus Hinweis.

Hinweis: Parakeet braucht ein 64-Bit-Gerät mit etwa 1,5 GB freiem RAM.

## Projektaufbau

| Modul | Inhalt |
|---|---|
| `:app` | Einstellungen und Einrichtung (Jetpack Compose) |
| `:ime` | Die Tastatur (`InputMethodService`) |
| `:core` | Textlogik in reinem Kotlin, mit Tests |
| `:stt` | Spracherkennung mit sherpa-onnx, Modell-Download |
| `:ai` | Clients für die Anbieter, Schlüsselspeicher |
| `:data` | Einstellungen (DataStore), von App und Tastatur geteilt |
| `:text` | Klartext: vom gehörten zum fertigen Text (Nachbearbeitung und Schreibschritt), für Tastatur, Teilen und Meeting |
| `:meeting` | Gespeicherte Meetings: öffnen, abschreiben, Abschrift speichern, Audio behalten |
| `:designsystem` | Farben, Schriften, Formen |

## Lizenz und Herkunft

MIT, siehe [LICENSE](LICENSE). Teile der Textlogik wurden aus [Blitztext](https://github.com/cmagnussen/blitztext-app) (MIT) portiert; Details und weitere Komponenten in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Klartext ist ein eigenständiges Projekt und steht in keiner Verbindung zu Blitztext.
