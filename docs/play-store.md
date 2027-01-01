# Klartext im Play Store: geschlossener Test

Stand der Google-Regeln: 27.12.2026. Texte und Grafiken für den Store-Eintrag liegen in [`play/`](../play).

## Vor dem ersten Upload

- [ ] Play-Console-Konto vorhanden und verifiziert
- [ ] GitHub Pages aktiv (Branch `main`, Ordner `/docs`); <https://dsadm.github.io/klartext-android/datenschutz/> öffnet sich ohne Anmeldung
- [ ] Neuer Versions-Tag gepusht. Das App-Bundle liegt danach im Release-Lauf unter „Artifacts“ als `klartext-play-bundle` (darin `app-release.aab`)
- [ ] Video für die Mikrofon-Deklaration aufgenommen (siehe unten)

Der `versionCode` kommt aus dem Tag (0.1.23 → 123) und muss bei jedem Upload steigen.

## 1. App anlegen

Name `Klartext: Diktier-Tastatur`, Standardsprache Deutsch, App, kostenlos. Eine kostenlose App lässt sich später nicht auf kostenpflichtig umstellen.

## 2. Signaturschlüssel wählen, vor dem ersten Release

Google erzeugt für neue Apps standardmäßig einen eigenen Schlüssel. Dann passen Play-Version und GitHub-APK nicht zusammen: Wer wechselt, muss Klartext deinstallieren und verliert Einstellungen, Modelle und Meetings.

**Empfehlung:** den vorhandenen Schlüssel verwenden. Beim Release unter „Play App-Signatur“ → „Schlüssel ändern“ eine Kopie des eigenen Signaturschlüssels nach Googles Anleitung (PEPK-Werkzeug) verschlüsselt hochladen. Danach muss die Console diesen SHA-256-Fingerabdruck zeigen:

```text
F8:EC:8E:7F:83:62:A9:64:7F:F7:52:96:31:3D:FC:C7:18:AD:14:B5:3E:94:93:F2:C2:26:D3:B3:B7:D2:10:E7
```

Ändern lässt sich das nur, bis ein Release im offenen Test oder in der Produktion ausgerollt ist.

## 3. App-Inhalte

| Formular | Antwort |
|---|---|
| Datenschutzerklärung | `https://dsadm.github.io/klartext-android/datenschutz/` |
| Werbung | Nein |
| App-Zugriff | Alle Kernfunktionen ohne Anmeldung nutzbar. Hinweis für die Prüfer siehe unten |
| Altersfreigabe | Kategorie Dienstprogramm/Produktivität, Fragebogen wahrheitsgemäß ausfüllen |
| Zielgruppe | Ab 18, nicht für Kinder |
| News, Gesundheit, Finanzen, Behörden | Jeweils nein |

**Hinweis für die Prüfer (Englisch):**

> No account is needed. Open the app and follow the setup: enable the Klartext keyboard, select it, allow the microphone and download the speech model (about 670 MB). Then open any text field, hold the yellow button and speak. The modes Clean, Calm and Casual, the user's own modes and meeting summaries are optional: they need the user's own API key or the on-device model. Verbatim works without either.

## 4. Datensicherheit

| Frage | Antwort |
|---|---|
| Erhebt oder teilt die App Nutzerdaten? | Ja |
| Datentyp | App-Aktivitäten → Andere von Nutzern erstellte Inhalte |
| Erhoben oder geteilt? | Erhoben |
| Nur kurzzeitig verarbeitet? | Nein (für den Anbieter können wir das nicht zusichern) |
| Erforderlich? | Nein, Nutzer entscheiden selbst |
| Zweck | App-Funktionalität |
| Bei der Übertragung verschlüsselt? | Nein, siehe unten |
| Können Nutzer die Löschung verlangen? | Nein, wir haben keine Daten. Beim Anbieter gilt dessen Verfahren |

Warum so:

- **Erhoben** heißt bei Google: Daten verlassen das Gerät. Das gilt für den Text an den selbst eingerichteten Anbieter, auch wenn er nie bei uns ankommt. Google behandelt den Fall „eigener API-Schlüssel“ nicht ausdrücklich; das ist die vorsichtige Auslegung.
- **Nicht geteilt:** Der Nutzer richtet den Anbieter selbst ein und löst jede Übertragung aus. Dafür sieht Google eine Ausnahme vor.
- **Meetings:** Auch die Abschrift geht nur auf Knopfdruck und nach ausdrücklicher Zustimmung an den Anbieter. Sie enthält Aussagen anderer Personen; die Antworten oben bleiben gleich.
- **Audio nicht angeben:** Es wird nur auf dem Gerät verarbeitet.
- **Verschlüsselung:** Alle vorgegebenen Anbieter laufen über HTTPS. Klartext erlaubt aber `http` zu einem eigenen Server unter `.local`. Damit ist „alles verschlüsselt“ streng genommen falsch. Wer hier „Ja“ angeben will, muss diese Ausnahme erst aus `network_security_config.xml` entfernen.

## 5. Vordergrund-Dienst (Mikrofon)

Typ Mikrofon, Anwendungsfall Audioaufnahme im Hintergrund. Pflicht ist ein Link zu einem Video, das zeigt, wie der Nutzer die Aufnahme startet.

**Beschreibung (Englisch):**

> The user starts a meeting recording by tapping the record button on the Meetings screen. The recording must continue while the screen is off, because meetings can last for hours. A notification with a stop button is shown for the whole recording. Audio is stored encrypted on the device, transcribed on the device and never uploaded.

**Folge, wenn das System den Dienst verzögert oder unterbricht (Englisch):**

> The recording would start late or have gaps, and part of the conversation would be lost. It cannot be repeated.

**Video:** Bildschirmaufnahme, etwa 30 Sekunden: Klartext öffnen → Meetings → Aufnahme starten → Bildschirm aus und wieder an → Benachrichtigung zeigen → Stopp. Als nicht gelistetes YouTube-Video hochladen. Keine privaten Benachrichtigungen im Bild.

## 6. Store-Eintrag

- Texte: `play/de-DE/` und `play/en-US/`
- Icon: `play/grafik/icon-512.png`, Vorstellungsgrafik: `play/grafik/feature-1024x500.png`
- Screenshots: `play/grafik/screenshots/`. Das deutsche Tastaturbild fehlt noch: auf einem deutsch eingestellten Telefon aufnehmen, ohne private Daten im Bild, und als erstes Bild hochladen
- Kategorie: Produktivität
- Kontakt-E-Mail: Pflicht und öffentlich sichtbar. Nimm eine Adresse, die du veröffentlichen willst

## 7. Geschlossenen Test starten

1. Testen → Geschlossener Test → Track verwalten → Länder wählen.
2. Tester als E-Mail-Liste oder Google-Gruppe eintragen, Feedback-Adresse angeben.
3. Release erstellen, `app-release.aab` hochladen, Hinweise aus `release-notes.txt` einfügen.
4. Zur Prüfung senden. Den Teilnahme-Link zeigt Google erst an, wenn die App den Status „Veröffentlicht“ hat.

## 8. Danach: Produktion

Bei privaten Entwicklerkonten, die nach dem 13.11.2023 angelegt wurden, müssen mindestens **12 Tester 14 Tage am Stück** angemeldet sein, bevor du den Produktionszugriff beantragen kannst. Lade ein paar mehr ein, falls jemand abspringt. Google fragt beim Antrag nach Beteiligung und Rückmeldungen; sammle sie von Anfang an.

## Quellen

- [Testanforderungen für neue private Konten](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en)
- [Geschlossenen Test einrichten](https://support.google.com/googleplay/android-developer/answer/9845334?hl=en)
- [Play App-Signatur](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en)
- [Datensicherheit](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en)
- [Vordergrund-Dienste](https://support.google.com/googleplay/android-developer/answer/13392821?hl=en)
- [App-Inhalte](https://support.google.com/googleplay/android-developer/answer/9859455?hl=en)
- [Store-Grafiken](https://support.google.com/googleplay/android-developer/answer/9866151?hl=en)
- [KI-generierte Inhalte](https://support.google.com/googleplay/android-developer/answer/14094294?hl=en): Produktivitäts-Apps, die eine bestehende Funktion mit KI verbessern, sind ausgenommen. Umgeschriebene Diktate nennt Google nicht ausdrücklich.
