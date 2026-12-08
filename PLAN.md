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
:app    Anwendung: Einstellungen, Assistent, Theme; bindet :ime ein (eine APK)
```

Abhängigkeiten: `app → ime → data, stt, ai, core`; `data → core, ai`; `stt, ai → core`. Gemeinsames Theme (Farben, Schriften, Formen) liegt in einem kleinen `:designsystem`-Modul, damit App und Tastatur dasselbe nutzen.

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
