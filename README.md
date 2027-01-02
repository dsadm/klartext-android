# klartext

**Gesagt. Geschrieben.**

Klartext ist eine Diktier-Tastatur für Android. Du hältst den Mikrofon-Knopf, sprichst und lässt los – der Text steht an der Cursorposition, in jeder App.

Die Spracherkennung läuft lokal auf deinem Gerät (Parakeet über sherpa-onnx). Dein Audio verlässt das Gerät nie. Nur erkannter Text geht an den Anbieter, den du selbst einrichtest, und das nur in den umschreibenden Modi und wenn du ein Meeting zusammenfassen lässt – oder an gar keinen, wenn du das Sprachmodell auf dem Gerät nutzt.

> Status: in Entwicklung, Phase 2 abgeschlossen. Testversionen als APK unter [Releases](https://github.com/dsadm/klartext-android/releases).

## Was Klartext kann

### Tastatur

- **Eigene Tastatur** mit großem Mikrofon-Knopf: halten und sprechen oder einmal tippen zum Starten und Stoppen.
- **Lokale Spracherkennung** mit Parakeet TDT 0.6B v3. Das Modell (~670 MB) lädst du einmal nach Zustimmung, am besten im WLAN.
- **Nachbearbeitung**: Zahlen, Uhrzeiten und E-Mail-Adressen werden richtig geschrieben, Fantasietext aus Stille wird gefiltert, Leerzeichen und Großschreibung passen zum Text um den Cursor.
- **Vier Modi**
  - *Wörtlich* – genau das Gesagte
  - *Sauber* – ohne Füllwörter, mit Satzzeichen; Ton wählbar (formell, neutral, locker)
  - *Gelassen* – aus Ärger wird eine ruhige, wirksame Nachricht
  - *Locker* – lockerer Ton, mit Emojis in einstellbarer Menge (aus, wenig, mittel, viel)
- **Eigene Modi** aus einem Namen und einer Anweisung, z. B. „Als E-Mail“ oder „Ins Englische“. Vier Vorlagen zum Übernehmen und Anpassen sind dabei. Eigene Modi stehen überall zur Wahl, wo es die eingebauten gibt.
- *Sauber*, *Gelassen*, *Locker* und eigene Modi nutzen deinen eigenen Anbieter: OpenAI, Anthropic, Gemini, Mistral, OpenRouter oder ein OpenAI-kompatibler Server wie Ollama. Dein API-Key liegt verschlüsselt auf dem Gerät (Schlüssel im Android Keystore) und kommt nicht ins Backup. Zum Anbieter geht nur der erkannte Text, nie das Audio und nie der übrige Text im Feld. Klappt der Anbieter nicht, fügt Klartext den wörtlichen Text ein.
- **Modus pro App**, z. B. WhatsApp → Locker, Gmail → Sauber.
- **Wörterbuch** für eigene Schreibweisen und feste Ersetzungen, auch über mehrere Zeilen, z. B. eine Signatur.
- **Nicht erkannte Diktate**: Scheitert die Erkennung mit einem Fehler oder liefert sie trotz Sprache keinen brauchbaren Text, bleibt die Aufnahme bis zu 24 Stunden verschlüsselt auf dem Gerät (höchstens fünf). In der App kannst du sie noch einmal abschreiben oder löschen.
- In **Passwortfeldern** wird nie diktiert.

### Teilen mit Klartext

Eine Sprachnachricht (z. B. aus WhatsApp) oder eine Audiodatei (.opus, .ogg, .m4a, .mp3, .wav) an Klartext teilen: Klartext schreibt sie auf dem Gerät ab, auch lange Aufnahmen. Danach kannst du den Modus wählen, den Text kopieren oder weiterteilen. Für lange Audios lädt Klartext einmal ein kleines Modell zur Pausen-Erkennung (Silero VAD, ~0,6 MB) nach Zustimmung.

### Verlauf

Die letzten Texte aus Tastatur und Teilen, zum erneuten Kopieren. Standardmäßig **aus**. Eingeschaltet bleiben Einträge 7 Tage und werden dann automatisch gelöscht; du kannst einzelne oder alle sofort löschen.

### Sprachmodell auf dem Gerät

Als Anbieter für Sauber, Gelassen, Locker, eigene Modi und Zusammenfassungen gibt es „Auf dem Gerät“: Gemma 3 4B läuft über llama.cpp auf dem Prozessor deines Telefons, ganz ohne Cloud. Das Modell (~2,5 GB) lädst du einmal nach Zustimmung zu den Gemma-Nutzungsbedingungen. Es ist langsam (etwa 15–30 Sekunden je Absatz, ein kurzer Satz in der Tastatur 7–14 Sekunden) und braucht viel Arbeitsspeicher; es wird erst bei Bedarf geladen und nach zwei Minuten ohne Anfrage wieder freigegeben. Gut geeignet für Teilen und Meetings, in der Tastatur eher für Geduldige. Messungen und Abwägung: [ADR 0001](docs/adr/0001-lokales-sprachmodell.md).

### Meetings im Raum

Klartext nimmt ein Gespräch im Raum auf (auch über Stunden), mit Benachrichtigung und Stopp-Knopf, solange die Aufnahme läuft. Danach schreibt es die Aufnahme auf dem Gerät ab und trennt die Sprecher („Sprecher 1“, „Sprecher 2“ …, umbenennbar). Die Abschrift kannst du als Text teilen. Für die Sprecher-Erkennung lädt Klartext einmal zwei kleine Modelle (~36 MB) nach Zustimmung. Das Abschreiben dauert, und die Seite muss dabei offen bleiben.

Auf Wunsch schreibt dein Anbieter aus der Abschrift eine **Zusammenfassung** mit Entscheidungen und To-dos. Lange Meetings liest er in Teilen. Bevor eine Abschrift zum ersten Mal an einen Cloud-Anbieter geht, fragt Klartext nach deiner Zustimmung, denn damit gehen auch Aussagen anderer Personen hinaus. Mit „Auf dem Gerät“ bleibt alles auf dem Telefon, dauert bei langen Meetings aber viele Minuten; Klartext nennt die geschätzte Wartezeit.

## Datenschutz

Die vollständige Erklärung steht in [docs/datenschutz/index.html](docs/datenschutz/index.html).

- **Audio verlässt das Gerät nie.** Diktate, geteilte Sprachnachrichten und Meetings werden auf dem Gerät abgeschrieben.
- **Zum Anbieter geht nur Text**, und nur mit einem Cloud-Anbieter: in Sauber, Gelassen, Locker und eigenen Modi der erkannte Text mit der Anweisung und deinen Wörterbuch-Begriffen, beim Zusammenfassen die Abschrift mit den Sprechernamen, erst nach Zustimmung. Nie das Audio, nie der übrige Text im Feld. Mit „Auf dem Gerät“ geht gar nichts weg.
- **API-Keys** liegen verschlüsselt auf dem Gerät (Schlüssel im Android Keystore) und kommen nicht ins Backup.
- **Verlauf**: standardmäßig aus; eingeschaltet AES-GCM-verschlüsselt mit einem Keystore-Schlüssel, nicht im Backup, nach 7 Tagen gelöscht.
- **Nicht erkannte Diktate**: nur wenn die Erkennung mit einem Fehler oder trotz Sprache ohne brauchbaren Text endet, AES-GCM-verschlüsselt mit einem Keystore-Schlüssel, nicht im Backup, nach 24 Stunden gelöscht, sobald Tastatur oder App das nächste Mal geöffnet wird.
- **Geteilte Audios** werden nur gelesen, nicht gespeichert.
- **Zwischenablage**: Nur wenn das Textfeld weg ist, bis der Text fertig ist (z. B. beim langsamen Modell auf dem Gerät), legt Klartext ihn dort ab, als vertraulich markiert, damit er nicht verloren geht.
- **Meetings**: Die Aufnahme liegt verschlüsselt im privaten Speicher der App und wird nach erfolgreicher Abschrift gelöscht, außer du schaltest „Audio behalten“ ein. Abschrift und Zusammenfassung sind ebenfalls verschlüsselt und werden mit dem Meeting gelöscht.
- **Modelle** (Spracherkennung, Pausen, Sprecher, Gemma) sind nicht in der App enthalten. Klartext lädt sie erst nach deiner Zustimmung, fest auf eine Version gepinnt, prüft sie per SHA-256 und legt sie dann im privaten Speicher der App ab, wo keine andere App sie verändern kann.
- **Keine Analytics, keine Telemetrie, keine Werbung.** Abstürze notiert Klartext nur lokal, damit du sie bei Bedarf selbst in einen Fehlerbericht kopieren kannst.

**Berechtigungen**

| Berechtigung | Wofür |
|---|---|
| Mikrofon | Diktieren und Meetings aufnehmen |
| Internet | Nur für Modell-Downloads und deinen eigenen Cloud-Anbieter |
| Vordergrund-Dienst (Mikrofon) | Meeting-Aufnahme, die auch bei ausgeschaltetem Bildschirm weiterläuft |
| Benachrichtigungen | Nur während einer Meeting-Aufnahme (mit Stopp); erst beim ersten Meeting erfragt |

## Roadmap

Details in [PLAN.md](PLAN.md).

**Nicht geplant**

- Mitschnitt von Online-Meetings: Android sperrt die Audio-Aufnahme anderer Call-Apps.

## Bauen

Voraussetzungen: JDK 21, Android SDK mit Platform 37.2.

```bash
./gradlew assembleDebug     # APK unter app/build/outputs/apk/debug/
./gradlew test              # Unit-Tests
```

Releases baut GitHub Actions: ein Tag wie `v0.1.1` pushen, der Workflow testet, baut eine signierte APK und hängt sie ans Release (z. B. für Obtainium). Der Signaturschlüssel liegt nur als Repository-Secret vor, nie im Repo. Dasselbe Release baut auch das App-Bundle für den Play Store; Anleitung für den geschlossenen Test: [docs/play-store.md](docs/play-store.md).

### Eigener Server (Ollama, LM Studio)

Wähle „Eigene Adresse“ und trag die Adresse ein, z. B. `http://localhost:11434/v1`. Unverschlüsseltes `http` erlaubt Android nur für `localhost`, `127.0.0.1`, `10.0.2.2` (Emulator) und Namen mit `.local`; alles andere braucht `https`. Ein API-Key wird nie unverschlüsselt an einen anderen Rechner geschickt.

## Auf dem Gerät testen

1. `./gradlew installDebug`, dann Klartext öffnen – der Einrichtungs-Assistent führt durch Tastatur, Mikrofon und Modell.
2. In einer App ein Textfeld antippen, Mikrofon-Knopf halten, sprechen, loslassen. Kurz tippen startet, nochmal tippen stoppt.
3. In einem Passwortfeld erscheint der Hinweis, dass dort nicht diktiert wird.
4. Mit Anbieter: Modus *Sauber* wählen und diktieren. Ohne Netz kommt der wörtliche Text plus Hinweis.
5. Teilen: in WhatsApp eine Sprachnachricht lange drücken → Teilen → Klartext.
6. Meetings: in Klartext „Meetings“ öffnen, aufnehmen, stoppen, abschreiben und zusammenfassen lassen.
7. Eigener Modus: in Klartext „Eigene Modi“ eine Vorlage übernehmen, in der Tastatur wählen und diktieren.

Hinweis: Parakeet braucht ein 64-Bit-Gerät mit etwa 1,5 GB freiem RAM, das Modell „Auf dem Gerät“ deutlich mehr (getestet auf einem Pixel 10 Pro XL).

## Projektaufbau

| Modul | Inhalt |
|---|---|
| `:app` | Einstellungen und Einrichtung (Jetpack Compose); ViewModel-Tests auf der JVM über kleine Nahtstellen (`ModelFiles`, `Sealer`, `KeyVault` …) |
| `:ime` | Die Tastatur (`InputMethodService`) |
| `:core` | Textlogik in reinem Kotlin, mit Tests |
| `:stt` | Spracherkennung mit sherpa-onnx, lange Audios, Meeting-Aufnahme und Sprecher-Erkennung, Modell-Download |
| `:ai` | Clients für die Anbieter, Schlüsselspeicher |
| `:llm` | Sprachmodell auf dem Gerät: llama.cpp (JNI), Gemma-Download, Labor |
| `:data` | Einstellungen (DataStore), Verlauf und aufbewahrte Diktate, von App und Tastatur geteilt |
| `:text` | Klartext: vom gehörten zum fertigen Text (Nachbearbeitung und Schreibschritt), für Tastatur, Teilen und Meeting |
| `:meeting` | Gespeicherte Meetings: öffnen, abschreiben, Abschrift speichern, zusammenfassen, Audio behalten |
| `:designsystem` | Farben, Schriften, Formen |

## Lizenz und Herkunft

MIT, siehe [LICENSE](LICENSE). Teile der Textlogik wurden aus [Blitztext](https://github.com/cmagnussen/blitztext-app) (MIT) portiert; Details und weitere Komponenten in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Klartext ist ein eigenständiges Projekt und steht in keiner Verbindung zu Blitztext.
