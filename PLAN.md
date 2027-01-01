# Klartext – Plan Phase 1 (MVP)

Stand: 07.12.2026 · Paket `de.dsadm.klartext` · Referenz: Blitztext (MIT), lokal unter `reference/` (nicht im Git)

## Technische Entscheidungen

| Thema | Entscheidung | Warum |
|---|---|---|
| Sprache/Build | Kotlin 2.x, Gradle Kotlin DSL, Version Catalog (`libs.versions.toml`); Bauen mit JDK 21, Bytecode-Ziel Java 17; gemeinsame Library-Einstellungen im Convention-Plugin `klartext.android.library` (`build-logic/`) | Standard, reproduzierbar, SDK-Stände an einer Stelle |
| SDK | `minSdk 26`, `targetSdk 37`, `compileSdk 37.2` | Vorgabe ≥ 26 und aktuelles targetSdk; OkHttp 5.5 verlangt compileSdk ≥ 37 |
| ABIs | `arm64-v8a` (+ `x86_64` nur Debug für Emulator) | Parakeet 0.6B braucht 64-bit und ~1,5 GB RAM; hält APK klein |
| UI | Jetpack Compose + Material 3, **auch in der Tastatur** (ComposeView im `InputMethodService` mit eigenem Lifecycle-/SavedState-Owner) | Skill setzt Compose voraus; ein Theme für App und IME |
| Architektur | UDF: unveränderlicher `…Zustand` pro Screen als `StateFlow`, stateless `…Inhalt`-Composables, Android-freie ViewModels | Skill `architecture.md` |
| DI | Hilt (`:app`; `:ime` ab Ticket 2), `:core` ohne DI-Abhängigkeit | Skill |
| Navigation | Navigation 3 | Skill: neue Apps |
| Persistenz | DataStore (Einstellungen, Modus pro App, Wörterbuch als JSON) | Kleine Datenmengen, kein Room nötig |
| API-Key | AES-GCM-Schlüssel im **Android Keystore**, API-Key verschlüsselt (IV + Chiffretext) in privaten SharedPreferences, nie geloggt, nicht im gespeicherten Bildschirmzustand | `EncryptedSharedPreferences` ist deprecated; Keystore erfüllt die Vorgabe |
| Backup | `allowBackup=false` + `dataExtractionRules` schließen Key-Daten und Modell aus | Skill `core-quality.md` (Keystore-Daten sind auf neuem Gerät unlesbar) |
| Spracherkennung | sherpa-onnx (Android-AAR), Offline-Transducer, `sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8` | Vorgabe |
| Modell-Download | Einzeldateien (`encoder/decoder/joiner.int8.onnx`, `tokens.txt`) von fest gepinnter Revision, über Android **DownloadManager** in den app-eigenen Speicher, danach SHA-256-Prüfung pro Datei, erst dann „bereit“ | DownloadManager braucht **keine** zusätzlichen Berechtigungen (kein Foreground-Service, kein POST_NOTIFICATIONS) und überlebt Prozess-Tod; kein Entpacken nötig |
| Netzwerk (KI) | OkHttp + kotlinx.serialization, nur HTTPS; Klartext-HTTP nur für vom Nutzer eingetragene lokale Server (Ollama) über `network_security_config` nur für `localhost`, `127.0.0.1`, `10.0.2.2` (Emulator) und `*.local`; ein API-Key geht nie unverschlüsselt an einen fremden Host | Skill: kein app-weites Cleartext |
| Schriften | Fredoka (600/700) und Nunito (400/600/700) **gebündelt** als TTF in `res/font`, OFL-Lizenztext im Repo | Downloadable Fonts hängen an Play-Diensten; offline zuverlässiger |
| Berechtigungen | nur `RECORD_AUDIO`, `INTERNET` | Vorgabe; keine Analytics/Telemetrie |
| Ausrichtung | Hochformat-Telefon ist Ziel, Layout bleibt trotzdem resizable (keine Sperre) | Skill: bewusst entscheiden und dokumentieren |

## Module

```
:core   reines Kotlin (JVM), portierte Logik + JUnit-Tests – keine Android-Abhängigkeit
:stt    Android-Library: sherpa-onnx-Anbindung, Audioaufnahme (16 kHz mono PCM), Modellverwaltung/Download/Prüfsumme
:ai     Kotlin/Android-Library: Anbieter-Clients (OpenAI, Anthropic, Gemini, Mistral, OpenRouter, OpenAI-kompatibel), Key-Speicher
:ime    Android-Library: InputMethodService, Tastatur-UI, Diktier-Ablauf
:data   Android-Library: Einstellungen in DataStore (Wörterbuch, Modus pro App, Anbieter-Konfiguration ohne Key), von App und Tastatur geteilt
:text   Android-Library: Klartext – Nachbearbeitung und Schreibschritt hinter einer Schnittstelle, für Tastatur, Teilen und Meeting
:meeting Android-Library: Meetings – öffnen, abschreiben, Abschrift speichern, Sprecher umbenennen, Audio behalten hinter einer Schnittstelle
:app    Anwendung: Einstellungen, Assistent, Theme; bindet :ime ein (eine APK)
```

Abhängigkeiten: `app → ime → text, data, stt, ai, core`; `app → text, meeting`; `meeting → stt, text`; `text → data`; `data → core, ai`; `stt, ai → core`. Gemeinsames Theme (Farben, Schriften, Formen) liegt in einem kleinen `:designsystem`-Modul, damit App und Tastatur dasselbe nutzen.

## Portierung `:core` (1:1 aus Swift)

| Swift | Kotlin | Plattform-Abhängigkeit → Ersatz |
|---|---|---|
| `SpokenNumbers`, `SpokenTime` | `de.dsadm.klartext.core.transcription` | keine |
| `SpokenEmailAddress` | dto. | `NaturalLanguage`-Tokenizer → eigener Wort-Tokenizer |
| `HallucinationFilter` | dto. | `AVFoundation` (Audiolänge/Stimmanteil) → Parameter `voicedSeconds: Double` von `:stt`; `NLLanguageRecognizer` → `LanguageGuess` (s. u.) |
| `InventedDeadlineFilter`, `RewriteGuard`, `ModePrompts` | `…core.ai` | keine; Prompts eingedeutscht/an die vier Modi angepasst |
| `PromptLanguage` | dto. | `NLLanguageRecognizer` → `LanguageGuess`: Stoppwort-Zählung Deutsch/Englisch, Fallback Deutsch (gleiches Verhalten wie im Original dokumentiert) |
| `SwissSpelling`, `DictionaryTransfer` | `…core.support` | `Codable` → kotlinx.serialization, gleiches JSON-Format |
| `TranscriptPostProcessor`, `InsertionFitter` | `…core.text` | Unicode-Skalare (`[UInt32]`) → Codepoints (`IntArray`) |

Tests: `SpokenNumbersTests`, `SpokenTimeTests`, `SpokenEmailAddressTests`, `TranscriptPostProcessorTests`, `RewriteGuardTests`, `InventedDeadlineFilterTests`, `SwissSpellingTests`, `DictionaryTransferTests` 1:1 als JUnit 5. Wo ein Test eine Apple-Eigenschaft prüft (z. B. Spracherkennung durch NL), wird er auf `LanguageGuess` umgestellt und im Test kommentiert. Für `InsertionFitter` und `HallucinationFilter` gibt es im Original keine eigenen Testdateien – ich schreibe dafür neue Tests anhand der Fälle aus `DictationEdgeTests`/`DictationRunTests`.

## Modi

| Modus | Weg | Prompt-Quelle |
|---|---|---|
| Wörtlich | nur Nachbearbeitung (lokal) | – |
| Sauber | Anbieter | `textImprovement` (neutral) |
| Gelassen | Anbieter | `dampfAblassen` |
| Locker | Anbieter | `emoji` (Dichte „mittel“) |

Immer danach: `RewriteGuard` + `InventedDeadlineFilter`. Fehler im Schreibschritt → wörtlicher Text wird eingefügt, Hinweis in einem Satz in der Tastatur (z. B. „Anbieter nicht erreichbar, ich habe den wörtlichen Text eingefügt.“). Ohne eingerichteten Anbieter sind die drei KI-Pillen sichtbar; ein Diktat darin fügt den wörtlichen Text ein und erklärt in einem Satz, dass ein Anbieter fehlt – Tipp darauf öffnet die App.

Standard-Modelle (in der App änderbar): OpenAI `gpt-6-luna`, Anthropic `claude-opus-5-5`, Gemini `gemini-3.5-flash-lite`, Mistral `mistral-small-latest`, OpenRouter `openai/gpt-6-luna`, eigene Adresse `llama3.2` (Ollama). Zum Anbieter geht nur der erkannte Text, nie der übrige Feldinhalt.

## Tickets (vertikale Scheiben)

Die Ports aus Blitztext kommen jeweils mit ihren Tests in dem Ticket, in dem sie im Diktat wirksam werden. Nach jedem Ticket: `./gradlew assembleDebug`, `./gradlew test`, Commit, kurzer Bericht.

| # | Ticket | Blockiert durch |
|---|---|---|
| 1 | Projektgerüst: Module, Lizenzen, README | – |
| 2 | Tastatur mit Branding (Pillen, Mikro-Knopf, ABC/Leertaste/Löschen, Icon, Schriften, Passwortfelder) | 1 |
| 3 | Modell laden (Zustimmung, Download, SHA-256) | 1 |
| 4 | Erstes Diktat Wörtlich (Halten/Tippen → Parakeet → `commitText`) | 2, 3 |
| 5 | Einfügen passend zum Cursor (`InsertionFitter`) | 4 |
| 6 | Zahlen, Uhrzeiten, E-Mail-Adressen | 4 |
| 7 | Halluzinationen und Stottern filtern | 4 |
| 8 | Wörterbuch (Schreibweisen, Ersetzungen, Import/Export, Schweizer Schreibweise) | 7 |
| 9 | Anbieter einrichten (OpenAI-kompatibel) und Modus Sauber, Fallback auf wörtlich | 4 |
| 10 | Modi Gelassen und Locker | 9 |
| 11 | Anthropic und Gemini | 9 |
| 12 | Modus pro App | 9 |
| 13 | Einrichtungs-Assistent | 2, 3 |
| 14 | Abschluss-Review Phase 1 nach Android-Skill | 5–13 |

Phase 1 gilt erst als fertig, wenn alle `:core`-Tests grün sind und Ticket 14 abgeschlossen ist.

## Was ich hier nicht prüfen kann

- **Kein Gerät/Emulator im Container**: Ich baue und teste Unit-Tests; Erkennungsqualität, Latenz und Tastatur-Verhalten musst du auf einem echten Gerät prüfen. Ich liefere dafür eine kurze Checkliste im README.
- Rechtlich: Die Parakeet-Lizenz (CC-BY-4.0) verlangt Namensnennung – kommt in THIRD_PARTY_NOTICES und in „Über Klartext“.

---

# Phase 2

Stand: 01.01.2027 · Status Phase 1: fertig, Version 0.1.8 läuft auf dem Pixel 10 Pro XL.
Status Phase 2: fertig. Tickets 15–21 und 23 erledigt (16 mit 17 umgesetzt), 22 (optional) zurückgestellt und für 0.2 als #18 und #19 umgesetzt. Dazu die Issues #1–#10 aus dem ANR-/JNI-Audit, den Modul-Umbauten und dem Abschluss-Review (#10: ViewModel-Tests über kleine Nahtstellen). Version 0.1.22 läuft auf dem Pixel 10 Pro XL: Labor, Umschreiben und der Umzug der Modelle nach innen (#3) sind auf dem Gerät geprüft. Der native Absturz aus 0.1.20 kam aus der Sprechertrennung (R8 hatte die vom nativen Code gesuchte Callback-Methode entfernt) und ist behoben.

Seit 0.1.22:

- **0.1.23** (27.12.2026): geschlossener Test im Play Store vorbereitet, Schritte in `docs/play-store.md`. Die CI prüft den Release-Build auf Namen, die nativer Code sucht.
- **0.1.24** (01.01.2027): Das Wörterbuch ersetzt echte Wörter nicht mehr durch ähnliche Begriffe (#11), mit gebündelter Wortliste für Deutsch und Englisch (APK ca. 2,2 MB größer, ca. 7 MB Heap). Auf dem Gerät noch nicht geprüft, auch nicht die Ladezeit beim ersten Diktat.
- **0.1.25** (01.01.2027): Kurze deutsche Diktate mit „will“, „an“ oder „also“ gelten nicht mehr als Englisch (#21, PR #23). Grenze: Kurze englische Sätze mit diesen Wörtern können als Deutsch gelten, wenn ihr Verb nicht in der Liste steht („Peter also sent an invoice.“); kurze deutsche mit englischen Wörtern gelten zum Teil weiter als Englisch („Peter will Call an Montag.“). Auf dem Gerät noch nicht geprüft.
- **0.1.26** (01.01.2027): Wechselt die Antwort im Schreibschritt eindeutig von Deutsch zu Englisch oder umgekehrt, kommt es zum Rückfall (#22). Bei kurzen und gemischten Texten bleibt die Antwort stehen. Mit einem echten Anbieter und auf dem Gerät noch nicht geprüft.
- **0.1.27** (01.01.2027): Textregeln auf dem Stand von Blitztext 1.21.1 (#12, PR #26): Genitiv-s, Großschreibung nach Füllwörtern, Punkt nach Ersetzungen, unsichtbare Zeichen, Leerzeichen am Ende mehrzeiliger Felder. Blitztexts Testfälle laufen in `:core` mit, bewusste Abweichungen stehen in `core/src/test/resources/blitztext/README.md`. #12 bleibt offen bis zum Gerätetest: mehrere Diktate hintereinander in einem Chat und in einem mehrzeiligen Feld.

**0.2.0** (vorbereitet am 01.01.2027, Branch `feature/version-0.2`, noch nicht veröffentlicht):

- Wörterbuch: Ersetzungen bearbeiten und mehrzeilig schreiben (#13).
- Ton für Sauber: formell, neutral, locker (#14).
- Modus als eingebauter oder eigener Modus mit fester Kennung (#15), eigene Modi in Tastatur, Teilen, Apps und als Standard, mit vier Vorlagen (#16, #17).
- Meeting-Zusammenfassung mit Zustimmung je Anbieter und Adresse (#18), lange Meetings in Teilen, auch auf dem Gerät (#19).
- Aufnahmen nicht erkannter Diktate bis zu 24 Stunden, höchstens fünf (#20).

Auf dem Gerät noch nicht geprüft. Für #19 fehlt die Messung mit Gemma (Meetings von etwa 10 und 60 Minuten, Ergebnis nach `docs/labor/`); die angezeigte Wartezeit ist bis dahin aus den Messungen in `docs/labor/2026-12-08-gemma-3-4b-cache.md` geschätzt.

Offen: Gerätetests zu #12, #16, #19 und #20.

## Entscheidungen

| Thema | Entscheidung | Warum |
|---|---|---|
| Umfang | Teilen mit Klartext, Verlauf, lokales Sprachmodell, Meetings im Raum | Wahl des Nutzers, Reihenfolge nach Aufwand und Risiko |
| Lokales Sprachmodell | **Gemma über llama.cpp** (eigenes Modul `:llm`, nativer Build mit NDK/CMake, llama.cpp-Quellen gepinnt), GGUF-Modell nach Zustimmung laden und per SHA-256 prüfen; als Anbieter-Art „Auf dem Gerät“ | Gemini Nano über ML Kit verworfen: ML Kit sendet Nutzungsdaten an Google (Gerät, App, Latenz, Installations-Kennung) ohne Abschaltmöglichkeit – widerspricht „keine Telemetrie“. llama.cpp ist quelloffen und sendet nichts |
| Lange Audios | Datei dekodieren (MediaExtractor/MediaCodec → 16 kHz mono), mit Silero-VAD in Sprachabschnitte teilen, abschnittsweise Parakeet | Parakeet ist für kurze Stücke gedacht; VAD schneidet an Pausen statt mitten im Wort |
| Zusatzmodelle | Silero-VAD, pyannote-Segmentierung und Sprecher-Embedding: wie Parakeet gepinnt, mit Zustimmung geladen, SHA-256-geprüft | Gleiche Regeln wie Phase 1 |
| Berechtigungen | neu nur für Meetings: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS` (Laufzeit-Abfrage erst beim ersten Meeting) | Zustimmung des Nutzers; Benachrichtigung nur während einer Aufnahme |
| Verlauf | standardmäßig **aus**; eingeschaltet 7 Tage, dann automatisch gelöscht; AES-GCM mit Keystore-Schlüssel, nicht im Backup. Ausschalten löscht alles, fragt aber vorher, wenn Einträge da sind (geändert in 23) | Wahl des Nutzers; Diktate sind privat |
| Meeting-Audio | nur app-privat, verschlüsselt, wird nach erfolgreicher Abschrift gelöscht (Option „Audio behalten“ aus) | Audio verlässt das Gerät nie und bleibt nur so lange wie nötig |
| Meeting-Abschrift (21) | Sprecher mit sherpa-onnx `OfflineSpeakerDiarization` (pyannote-Segmentierung 3.0 + 3D-Speaker CAM++, zusammen ~34 MB, ein Download mit Zustimmung). Das Audio wird in **10-Minuten-Blöcken** gelesen (Schnitt an der leisesten Stelle der letzten 5 s), pro Block Sprecher finden, über Stimm-Merkmale blockübergreifend zuordnen, dann Parakeet pro Sprecher-Abschnitt (≤ 25 s, ein Sprecher pro Abschnitt). Speicher ~40 MB Audio unabhängig von der Länge, also auch 3 h ohne Deckel. Nachbearbeitung wie Wörtlich pro Beitrag. Abschrift AES-GCM im Meeting-Ordner; Bildschirm bleibt beim Abschreiben an, kein weiterer Dienst-Typ; Zurück bricht ab, fragt aber vorher (geändert in 23; die laufende Sprecher-Erkennung eines Blocks lässt sich in sherpa-onnx nicht unterbrechen und endet erst noch), im Hintergrund läuft es gedrosselt weiter | Ganzes 3-h-Meeting als Float wären ~690 MB im Java-Heap; Abschnitte pro Sprecher verhindern Sprecherwechsel mitten im Text und ersparen die Pausenerkennung als drittes Modell |
| Eigene Modi (#15–#17) | Name und Anweisung, gespeichert mit fester Kennung; die Antwort darf länger sein und die Sprache wechseln, der übrige `RewriteGuard` gilt. Gelöschter Modus: seine Apps folgen dem Standard, der Verlauf behält den Namen | Übersetzen und E-Mails sind die naheliegenden Zwecke; ein fehlender Modus darf kein Diktat blockieren |
| Meeting-Zusammenfassung (#18, #19) | Nur auf Knopfdruck. Cloud erlaubt, aber erst nach Zustimmung je Anbieter und Adresse, geprüft in `Summaries` selbst. Zeichen pro Anfrage: Cloud 60.000, eigene Adresse 6.000, auf dem Gerät 5.000; darüber erst Notizen je Teil, dann die Zusammenfassung. Werden die Notizen nicht kürzer, endet es mit einem Hinweis statt einer Kürzung. Fristen werden gegen die ganze Abschrift geprüft. AES-GCM im Meeting-Ordner (`.kms`) | Aussagen anderer Personen gehen hinaus; Ollama schneidet zu lange Texte still ab; Gemma hat 4096 Token Kontext |
| Aufbewahrte Diktate (#20) | Nur bei Fehler der Erkennung oder plötzlich fehlendem Modell, höchstens 24 Stunden und fünf Stück, AES-GCM mit Keystore-Schlüssel; Ablauf bei jedem Öffnen von Tastatur oder App | Gesagtes lässt sich nicht wiederholen, soll aber nicht länger liegen als nötig |
| Sharing | Klartext nimmt Audio per `ACTION_SEND` an; nichts wird gespeichert, außer der Verlauf ist an | Kein neuer Speicherort für fremde Sprachnachrichten |

### Risiko lokales Modell (vor dem Bau prüfen)

- **Geschwindigkeit und Speicher**: Ein 1-B-Modell (Q4, ~0,8 GB) ist schnell, schreibt Deutsch aber holprig; ein 4-B-Modell (Q4, ~2,5 GB) schreibt besser, braucht aber deutlich mehr RAM und Zeit. Parakeet belegt schon ~0,7 GB.
- **Tastatur**: Ob Umschreiben in der Tastatur schnell genug ist (Ziel: unter ~3 s für einen Absatz), zeigt nur das Gerät.
- **Lizenz**: Gemma steht unter den Gemma-Nutzungsbedingungen (nicht OSI); Klartext lädt das Modell nur herunter, bündelt es nicht, und zeigt die Bedingungen vor dem Download.

Darum beginnt Phase 2 mit einem Spike auf dem echten Gerät: llama.cpp bauen, Gemma 1B und 4B laden, die Sauber/Gelassen/Locker-Prompts auf deutschen Beispielen laufen lassen, Zeit und Speicher messen. Ergebnis als ADR. `RewriteGuard` und `InventedDeadlineFilter` laufen danach wie bei jedem Anbieter.

## Tickets Phase 2

| # | Ticket | Blockiert durch |
|---|---|---|
| 15 | **Spike lokales Modell**: Modul `:llm` mit llama.cpp (JNI), versteckter Test-Screen („Labor“) – Gemma 1B/4B laden, Modus-Prompts auf Deutsch, Tokens/s, RAM, Aufruf aus der Tastatur. Ergebnis als ADR in `docs/adr/` | – |
| 16 | **Lange Audios in `:stt`**: Datei dekodieren und auf 16 kHz mono umrechnen, Silero-VAD (Download + SHA-256), Abschnitte transkribieren und zusammensetzen, Fortschritt, Abbrechen | – |
| 17 | **Teilen mit Klartext**: Share-Ziel für Audio (WhatsApp-Sprachnachrichten, .opus/.ogg/.m4a/.mp3/.wav), Ergebnis-Screen mit Modus-Wahl, Kopieren, Weiterteilen | 16 |
| 18 | **Verlauf**: verschlüsselter Speicher, Schalter (aus), 7-Tage-Löschung, Liste mit Kopieren/Löschen/Alles löschen; Tastatur und Teilen schreiben hinein | – |
| 19 | **Lokales Modell als Anbieter „Auf dem Gerät“**: Umsetzung nach ADR aus 15, Modell-Download mit Zustimmung und SHA-256, Fallback-Meldungen in einem Satz | 15 |
| 20 | **Meeting-Aufnahme**: Vordergrund-Dienst mit Mikrofon-Typ, Benachrichtigung mit Stopp, Laufzeit-Rechte, verschlüsselte Aufnahme in app-privatem Speicher | – |
| 21 | **Meeting-Abschrift mit Sprechern**: sherpa-onnx Speaker Diarization (Modelle laden + SHA-256), Abschrift „Sprecher 1/2…“ zum Umbenennen, Teilen als Text, Audio danach löschen | 16, 20 |
| 22 | *Ersetzt durch #18 und #19.* **Meeting-Zusammenfassung** (optional): über eigenen Anbieter oder lokal, mit dem Zusammenfassungs-Prompt und `InventedDeadlineFilter` aus Blitztext | 19, 21 |
| 23 | Abschluss-Review Phase 2 nach Android-Skill, README und Datenschutz-Abschnitt aktualisieren | 17–21 (22 zurückgestellt) |

TDD-Nahtstellen (Vorschlag): Resampler und Abschnitts-Zusammensetzung (16), Verlaufs-Ablauf/Löschregel (18), Prompt-Aufbau und Ausgabe-Bereinigung des lokalen Modells (19), Sprecher-Zuordnung der Textabschnitte (21). Compose-UI und Gerätedienste werden auf dem Gerät geprüft.

Releases: nach jedem Ticket eine Testversion über den Tag-Workflow, damit du auf dem Pixel prüfen kannst.
