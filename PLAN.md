# Klartext – Plan Phase 1 (MVP)

Stand: 07.12.2026 · Paket `de.dsadm.klartext` · Referenz: Blitztext (MIT), lokal unter `reference/` (nicht im Git)

## Technische Entscheidungen

| Thema | Entscheidung | Warum |
|---|---|---|
| Sprache/Build | Kotlin 2.x, Gradle Kotlin DSL, Version Catalog (`libs.versions.toml`), JDK 21 | Standard, reproduzierbar |
| SDK | `minSdk 26`, `targetSdk 36`, `compileSdk 36` | Vorgabe ≥ 26; Skill: aktuelles targetSdk, Predictive Back, Edge-to-Edge |
| ABIs | `arm64-v8a` (+ `x86_64` nur Debug für Emulator) | Parakeet 0.6B braucht 64-bit und ~1,5 GB RAM; hält APK klein |
| UI | Jetpack Compose + Material 3, **auch in der Tastatur** (ComposeView im `InputMethodService` mit eigenem Lifecycle-/SavedState-Owner) | Skill setzt Compose voraus; ein Theme für App und IME |
| Architektur | UDF: unveränderlicher `…Zustand` pro Screen als `StateFlow`, stateless `…Inhalt`-Composables, Android-freie ViewModels | Skill `architecture.md` |
| DI | Hilt (`:app`, `:ime`), `:core` ohne DI-Abhängigkeit | Skill |
| Navigation | Navigation 3 | Skill: neue Apps |
| Persistenz | DataStore (Einstellungen, Modus pro App, Wörterbuch als JSON) | Kleine Datenmengen, kein Room nötig |
| API-Key | AES-GCM-Schlüssel im **Android Keystore**, Key verschlüsselt in DataStore | `EncryptedSharedPreferences` ist deprecated; Keystore erfüllt die Vorgabe |
| Backup | `allowBackup=false` + `dataExtractionRules` schließen Key-Daten und Modell aus | Skill `core-quality.md` (Keystore-Daten sind auf neuem Gerät unlesbar) |
| Spracherkennung | sherpa-onnx (Android-AAR), Offline-Transducer, `sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8` | Vorgabe |
| Modell-Download | Einzeldateien (`encoder/decoder/joiner.int8.onnx`, `tokens.txt`) von fest gepinnter Revision, über Android **DownloadManager** in den app-eigenen Speicher, danach SHA-256-Prüfung pro Datei, erst dann „bereit“ | DownloadManager braucht **keine** zusätzlichen Berechtigungen (kein Foreground-Service, kein POST_NOTIFICATIONS) und überlebt Prozess-Tod; kein Entpacken nötig |
| Netzwerk (KI) | OkHttp + kotlinx.serialization, nur HTTPS; Klartext-HTTP nur für vom Nutzer eingetragene lokale Server (Ollama) über `network_security_config` für `localhost`/private Adressen | Skill: kein app-weites Cleartext |
| Schriften | Fredoka (600/700) und Nunito (400/600/700) **gebündelt** als TTF in `res/font`, OFL-Lizenztext im Repo | Downloadable Fonts hängen an Play-Diensten; offline zuverlässiger |
| Berechtigungen | nur `RECORD_AUDIO`, `INTERNET` | Vorgabe; keine Analytics/Telemetrie |
| Ausrichtung | Hochformat-Telefon ist Ziel, Layout bleibt trotzdem resizable (keine Sperre) | Skill: bewusst entscheiden und dokumentieren |

## Module

```
:core   reines Kotlin (JVM), portierte Logik + JUnit-Tests – keine Android-Abhängigkeit
:stt    Android-Library: sherpa-onnx-Anbindung, Audioaufnahme (16 kHz mono PCM), Modellverwaltung/Download/Prüfsumme
:ai     Kotlin/Android-Library: Anbieter-Clients (OpenAI, Anthropic, Gemini, Mistral, OpenRouter, OpenAI-kompatibel), Key-Speicher
:ime    Android-Library: InputMethodService, Tastatur-UI, Diktier-Ablauf
:app    Anwendung: Einstellungen, Assistent, Theme; bindet :ime ein (eine APK)
```

Abhängigkeiten: `app → ime → stt, ai, core`; `stt, ai → core`. Gemeinsames Theme (Farben, Schriften, Formen) liegt in einem kleinen `:designsystem`-Modul, damit App und Tastatur dasselbe nutzen.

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

Immer danach: `RewriteGuard` + `InventedDeadlineFilter`. Fehler im Schreibschritt → wörtlicher Text wird eingefügt, Hinweis in einem Satz in der Tastatur (z. B. „Anbieter nicht erreichbar, ich habe den wörtlichen Text eingefügt.“). Ohne eingerichteten Anbieter sind die drei KI-Pillen sichtbar, aber ein Tipp erklärt „Richte zuerst einen Anbieter ein.“ mit Sprung in die Einstellungen.

## Meilensteine

Nach jedem: `./gradlew assembleDebug`, `./gradlew test`, Commit(s), kurzer Bericht.

| # | Meilenstein | Ergebnis / Abnahme |
|---|---|---|
| M0 | Gerüst | Gradle-Projekt mit 5 (+1) Modulen, Version Catalog, LICENSE (MIT), THIRD_PARTY_NOTICES.md (Blitztext, sherpa-onnx Apache-2.0, Parakeet CC-BY-4.0, Fredoka/Nunito OFL), README (Deutsch, inkl. Roadmap Phase 2 und „nicht geplant“), leere App baut |
| M1 | `:core`-Portierung | Alle oben genannten Klassen + Tests, `./gradlew :core:test` grün |
| M2 | Tastatur-Grundgerüst mit Branding | Theme (Farben, Fredoka/Nunito, Formen), Adaptive Icon in drei Varianten (Standard, auf Gelb, monochrom), Wortmarke als Composable, IME mit Modus-Pillen, Mikrofon-Knopf (88/104 dp, Halten + Tippen), ABC/Leertaste/Löschen; Passwortfelder → Hinweis statt Mikro. Mikro liefert noch Platzhalter |
| M3 | sherpa-onnx + Parakeet | Zustimmungsdialog (~600 MB, WLAN-Hinweis), Download mit SHA-256, Aufnahme → Erkennung → Nachbearbeitung → `InsertionFitter` (Text um den Cursor über `getTextBeforeCursor/AfterCursor`) → `commitText`. Modell wird beim Öffnen der Tastatur vorgewärmt |
| M4 | Modi über API | Sechs Anbieter, Key im Keystore, Verbindungstest, Fallback auf wörtlich mit Ein-Satz-Fehler |
| M5 | Modus pro App, Wörterbuch | Zuordnung über `EditorInfo.packageName` (Vorbelegung WhatsApp → Locker, Gmail → Sauber), Wörterbuch (Schreibweisen + Ersetzungen) inkl. Import/Export im Blitztext-Format |
| M6 | Einrichtungs-Assistent | Schritte: Tastatur aktivieren → als Eingabemethode wählen → Mikrofon erlauben → Modell laden → (optional) Anbieter. Erkennt erledigte Schritte selbst. Abschluss: Skill-Review aller Screens (Kontrast hell/dunkel, 200 % Schrift, TalkBack, Strings) |

Phase 1 gilt erst als fertig, wenn `:core`-Tests grün sind und M0–M6 gebaut haben.

## Was ich hier nicht prüfen kann

- **Kein Gerät/Emulator im Container**: Ich baue und teste Unit-Tests; Erkennungsqualität, Latenz und Tastatur-Verhalten musst du auf einem echten Gerät prüfen. Ich liefere dafür eine kurze Checkliste im README.
- Rechtlich: Die Parakeet-Lizenz (CC-BY-4.0) verlangt Namensnennung – kommt in THIRD_PARTY_NOTICES und in „Über Klartext“.

## Offene Punkte für dich

1. **GitHub**: `gh` ist im Container nicht angemeldet. Bitte `gh auth login` ausführen (oder `GH_TOKEN` setzen), dann lege ich `klartext-android` öffentlich an und pushe.
2. **Toolchain**: Im Container fehlen JDK und Android SDK. Ich würde JDK 21 und die Android-Command-Line-Tools nach `~/android-sdk` installieren und dabei die SDK-Lizenzen akzeptieren (`sdkmanager --licenses`).
3. **minSdk 26** reicht technisch; realistisch läuft Parakeet erst ab Mittelklasse-Geräten mit ≥ 4 GB RAM. Ich zeige auf zu schwachen Geräten einen Hinweis statt abzustürzen.
