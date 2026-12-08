# Android skills (übernommen)

Quelle: https://github.com/android/skills @ 3b5552a (2026-12-08), Apache-2.0 (`ANDROID-SKILLS-LICENSE.txt`).
Unverändert kopiert; Auswahl nach Relevanz für Klartext:

- `android-jni-security` – llama.cpp-Bridge (`llm/src/main/cpp`, `LlamaBridge.kt`)
- `anr-audit-and-fix` – IME/STT auf dem Main-Thread, ANR-Stacks
- `android-intent-security`, `android-permissions-security` – ShareActivity, IME-Service, RECORD_AUDIO
- `r8-analyzer` – Keep-Rules (sherpa-onnx, JNI, Serialization)
- `jetpack-compose-performance` – Tastatur-UI
- `testing-setup` – Teststrategie

Aktualisieren: Repo klonen und Ordner neu kopieren (oder `/plugin marketplace add android/skills` für alle).
Hinweis: Wir haben kein adb aus dem Container – Geräte-Schritte in den Skills entfallen, stattdessen CI + Absturzbericht.
