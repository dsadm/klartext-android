# Hinweise zu Drittanbieter-Komponenten

Klartext enthält oder nutzt die folgenden Werke Dritter. Ihre Lizenzen gelten zusätzlich zur MIT-Lizenz von Klartext.

## Blitztext

Teile der plattformunabhängigen Logik (Zahlen, Uhrzeiten und E-Mail-Adressen aus gesprochener Sprache, Halluzinationsfilter, Nachbearbeitung, Einfügen am Cursor, Prompts der Modi, Vorlagen für eigene Modi, Anweisungen und Aufteilung für Meeting-Zusammenfassungen, Wörterbuch-Austausch, Schweizer Schreibweise) und die zugehörigen Tests wurden aus Swift nach Kotlin portiert.

- Quelle: https://github.com/cmagnussen/blitztext-app
- Lizenz: MIT

Name, Logo, Icon und visuelle Identität von Blitztext sind nicht Teil dieser Lizenz und werden in Klartext nicht verwendet.

```text
MIT License

Copyright (c) 2026 Blitztext contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## sherpa-onnx

Lokale Spracherkennung auf dem Gerät.

- Quelle: https://github.com/k2-fsa/sherpa-onnx
- Lizenz: Apache License 2.0

## NVIDIA Parakeet TDT 0.6B v3 (int8, ONNX-Export von sherpa-onnx)

Das Spracherkennungsmodell. Es ist nicht in der App enthalten, sondern wird nach Zustimmung auf das Gerät geladen.

- Quelle: https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3 und https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8
- Lizenz: Creative Commons Attribution 4.0 (CC-BY-4.0), © NVIDIA Corporation

## Silero VAD (ONNX-Export von sherpa-onnx)

Erkennt Sprechpausen, damit lange Audios in Abschnitte geteilt werden können. Es ist nicht in der App enthalten, sondern wird nach Zustimmung auf das Gerät geladen.

- Quelle: https://github.com/snakers4/silero-vad und https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models
- Lizenz: MIT License, © Silero Team

## pyannote segmentation 3.0 (ONNX-Export von sherpa-onnx)

Findet in Meeting-Aufnahmen, wann jemand spricht und wann die Stimme wechselt (Sprecher-Erkennung). Es ist nicht in der App enthalten, sondern wird nach Zustimmung auf das Gerät geladen, fest auf eine Revision gepinnt und per SHA-256 geprüft.

- Quelle: https://huggingface.co/pyannote/segmentation-3.0 (Original) und https://huggingface.co/csukuangfj/sherpa-onnx-pyannote-segmentation-3-0 (Download)
- Lizenz: MIT License, © 2022 CNRS

## 3D-Speaker CAM++ (VoxCeleb, ONNX-Export von sherpa-onnx)

Stimm-Merkmale (Speaker Embedding), mit denen Klartext Sprecher in Meetings auseinanderhält. Es ist nicht in der App enthalten, sondern wird nach Zustimmung auf das Gerät geladen und per SHA-256 geprüft.

- Quelle: https://github.com/modelscope/3D-Speaker (Original), https://github.com/k2-fsa/sherpa-onnx/releases/tag/speaker-recongition-models und https://huggingface.co/csukuangfj/speaker-embedding-models (Download, fest auf eine Revision gepinnt)
- Lizenz: Apache License 2.0, © Alibaba, 3D-Speaker-Projekt

## llama.cpp und ggml

Lokales Sprachmodell auf dem Gerät (Anbieter „Auf dem Gerät“ und Labor). Wird beim Bauen aus dem Quell-Tarball des Tags `b13071` übersetzt (SHA-256 im Build geprüft) und als native Bibliothek in die App gepackt.

- Quelle: https://github.com/ggml-org/llama.cpp
- Lizenz: MIT, © 2023-2026 The ggml authors

## Gemma 3 1B und 4B Instruct (GGUF, Q4_K_M)

Gemma 3 4B ist das Sprachmodell des Anbieters „Auf dem Gerät“, 1B gibt es nur im Labor. Sie sind nicht in der App enthalten, sondern werden erst nach Zustimmung auf das Gerät geladen. Googles eigene Repositories auf Hugging Face sind hinter einer Anmeldung gesperrt (gated); Klartext lädt deshalb die ungesperrten GGUF-Umwandlungen derselben Gewichte vom llama.cpp-Projekt, fest auf eine Revision gepinnt und per SHA-256 geprüft.

- Quelle: https://huggingface.co/google/gemma-3-1b-it und https://huggingface.co/google/gemma-3-4b-it (Original), https://huggingface.co/ggml-org/gemma-3-1b-it-GGUF und https://huggingface.co/ggml-org/gemma-3-4b-it-GGUF (Download)
- Lizenz: Gemma Terms of Use (keine OSI-Lizenz), https://ai.google.dev/gemma/terms, mit der Prohibited Use Policy https://ai.google.dev/gemma/prohibited_use_policy. Gemma is provided under and subject to the Gemma Terms of Use found at ai.google.dev/gemma/terms.

## german-wordlist

Deutsche Wortliste, in der App enthalten. Damit erkennt das Wörterbuch echte Wörter und ersetzt sie nicht durch ähnliche Begriffe. Unverändert übernommen, Commit `1071d87d9535b57b80ec076c699f2578a28ee9dc`, SHA-256 `20095928ca70974fb5d86e44f10181cee16e2831b0d4b1a4ddd12c261aebc5e9`.

- Quelle: https://github.com/enz/german-wordlist
- Lizenz: CC0 1.0 Universal

## AOSP LatinIME, englische Wortliste

Englische Wortliste, in der App enthalten, für denselben Zweck. Übernommen aus `en_wordlist.combined.gz` (Version 54, SHA-256 `07682388185c285d307e341d1733331af8699f735b4137e9f22571017fab69d2`) und verändert: nur die kleingeschriebenen Einträge aus a–z, ohne Häufigkeiten. Beide Listen erzeugt `scripts/build-word-lists.py`.

- Quelle: https://android.googlesource.com/platform/packages/inputmethods/LatinIME/
- Lizenz: Apache License 2.0, © The Android Open Source Project

## Schriften

- **Fredoka**, © 2016 The Fredoka Project Authors, SIL Open Font License 1.1 – https://github.com/google/fonts/tree/main/ofl/fredoka
- **Nunito**, © 2014 The Nunito Project Authors, SIL Open Font License 1.1 – https://github.com/google/fonts/tree/main/ofl/nunito

## AndroidX, Jetpack Compose, Kotlin, Dagger/Hilt, OkHttp, kotlinx

Apache License 2.0.
