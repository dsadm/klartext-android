# Klartext

Diktier-Tastatur für Android: aus gesprochener Sprache wird fertiger Text, in der Tastatur, beim Teilen von Sprachnachrichten und in Meetings.

## Sprache

**Diktat**:
Ein Durchgang in der Tastatur: Mikrofon halten oder antippen, sprechen, und der Klartext landet am Cursor des Felds, in dem diktiert wurde.
_Avoid_: Dictation, Aufnahme

**Klartext**:
Der Weg vom gehörten Text zum fertigen Text: erst die Nachbearbeitung, dann in jedem Modus außer Wörtlich der Schreibschritt. Gilt gleich für Diktat, Teilen und Meeting.
_Avoid_: Feinschliff, Polieren, Polish

**Nachbearbeitung**:
Die lokale Bereinigung des gehörten Texts: Füllwörter, Wörterbuch, Zahlen, Uhrzeiten, E-Mail-Adressen, Schweizer Schreibweise. Läuft immer, auch in Wörtlich.
_Avoid_: Post-Processing, Bereinigung

**Schreibschritt**:
Das Umschreiben des nachbearbeiteten Texts im gewählten Modus durch den Anbieter. In jedem Modus außer Wörtlich.
_Avoid_: Rewrite, KI-Schritt

**Rückfall**:
Wenn der Schreibschritt nicht möglich ist oder scheitert, bleibt der nachbearbeitete wörtliche Text, und der Grund wird in einem Satz genannt.
_Avoid_: Fallback, Fehlertext

**Meeting**:
Ein längeres Gespräch, in der App aufgenommen, aus dem eine Abschrift mit Sprechern wird.
_Avoid_: Besprechung, Sitzung

**Aufnahme**:
Das verschlüsselt gespeicherte Audio eines Meetings.
_Avoid_: Recording, Audiodatei

**Abschrift**:
Der gespeicherte Text eines Meetings, als Abschnitte je Sprecher.
_Avoid_: Transcript, Protokoll

**Zusammenfassung**:
Der vom Anbieter geschriebene Text zu einer Abschrift: Zusammenfassung, Entscheidungen und To-dos. Entsteht nur auf Knopfdruck und wird beim Meeting gespeichert.
_Avoid_: Summary, Protokoll

**Zustimmung**:
Die Erlaubnis, Abschriften an genau einen Anbieter unter einer Adresse zu senden. Ein anderer Anbieter oder eine andere Adresse braucht eine neue; „Auf dem Gerät“ braucht keine.

**Aufbewahrtes Diktat**:
Das Audio eines Diktats, dessen Erkennung mit einem Fehler endete, zum erneuten Abschreiben in der App; danach an seiner Stelle der Text. Verschlüsselt und nach 24 Stunden abgelaufen.
_Avoid_: Entwurf, Verlauf

**Sprecher**:
Eine in der Abschrift erkannte Stimme: „Sprecher 1“ oder ein selbst vergebener Name.
_Avoid_: Speaker

**Audio behalten**:
Die Einstellung, die die Aufnahme nach der Abschrift aufhebt. Ist sie aus, verschwindet die Aufnahme, sobald eine lesbare Abschrift gespeichert ist.

**Modus**:
Was aus dem Gesagten wird: ein eingebauter Modus oder ein eigener Modus. Jeder hat eine feste Kennung, die in Einstellungen und Verlauf steht.
_Avoid_: Stil

**Eingebauter Modus**:
Wörtlich, Sauber, Gelassen oder Locker. Immer da, nicht löschbar.

**Eigener Modus**:
Ein vom Nutzer angelegter Modus aus Name und Anweisung. Läuft immer über den Schreibschritt. Wird er gelöscht, gilt für seine Apps der Standard-Modus; war er selbst der Standard-Modus, gilt Wörtlich.
_Avoid_: Custom-Modus, benutzerdefinierter Modus

**Vorlage**:
Ein fertiger Name mit Anweisung zum Übernehmen. Danach ist es ein gewöhnlicher eigener Modus.

**Ton**:
Wie förmlich Sauber schreibt: formell, neutral oder locker. Kein Modus.

**Anbieter**:
Wer den Schreibschritt ausführt und Meetings zusammenfasst: ein Cloud-Dienst mit eigenem API-Schlüssel oder „Auf dem Gerät“.
_Avoid_: Provider, KI-Dienst
