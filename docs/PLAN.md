# Plan: Tabletop Hearing mit Stummschalten

Stand: 31. Dezember 2026, abgeglichen mit Version 0.29 (`ae9bb90`)

Tabletop Hearing macht Mitmenschen am Tisch über Handy-Mikro und Kabelkopfhörer lauter und klarer. Das Netz nimmt die eigene Stimme heraus und ist ab Werk an. Wen der Rest der eigenen Stimme stört, der schaltet mit einem Tipp stumm. Sicherheit hat in jeder Phase Vorrang vor Funktion und Aussehen.

## Abgleich mit dem vorhandenen Code

Der Plan baut die bestehende App um, er ist kein Neubau. Bei Widersprüchen gilt dieser Abschnitt.

### Schon da, bitte behalten

| Baustein | Wo |
| --- | --- |
| Oboe mit Rückfall auf AudioRecord/AudioTrack | `SoundPath.kt`, `ClassicSoundPath.kt`, `direct_sound.cpp` |
| Rauschfilter DeepFilterNet3 mit 10 ms Verzögerung, auf langsamen Handys die Fassung mit 30 ms | `NoiseFilter.kt` |
| Mehrband-Kompressor (ab Werk an), Höhenanhebung, De-Esser | `Effects.kt`, `VoiceBooster.kt`, `DeEsser.kt` |
| Limiter bei -6 dBFS | `VoiceBooster.kt`, noch einmal in `Warmth.kt` |
| „Eigene Stimme entfernen“: Netz mit Schalter, ab Werk an, mit Selbstprüfung und Pause bei Überlast | `VoiceEraser.kt`, `OwnVoice.kt`, `AudioEngine.kt` |
| Aus beim Abziehen des Kopfhörers, Bluetooth gesperrt | `ListeningService.kt`, `AudioEngine.kt` |

### Lücken gegenüber den festen Regeln

| Heute | Ziel |
| --- | --- |
| Kein Stummschalten, keine Headset-Taste | Knopf „Stumm schalten“ und Taste schalten um |
| Ton läuft nach „Einschalten“ sofort mit der letzten Verstärkung | Start stumm, dann weich einblenden |
| „Stimme lauter“ springt frei von 0 bis 30 dB | lauter höchstens eine Stufe pro 5 Sekunden, leiser sofort |
| „Empfohlene Einstellungen“ setzt die Verstärkung in einem Schritt auf 12 dB | auch dieser Knopf hebt nur stufenweise an, senken darf er sofort |
| -6 dBFS begrenzt nur digital; der Pegel am Ohr hängt von Handy und Kopfhörer ab | persönliches Maximum und fester Deckel |
| Handy-Lautstärke, Klingelton und Wecker werden nicht beachtet | Ersteinrichtung wie unten |
| Nur Handy-Mikrofon | Wechsel zum Headset-Mikrofon |

### Arbeitspakete

Ein Paket ist ein Pull Request, in dieser Reihenfolge:

1. **Stummschalten im Tonweg.** Weiche Blende, Start stumm. Fertig, wenn ein Test zeigt: stumm ergibt nach der Blende nur Nullen, das Umschalten macht keinen Sprung, und die Obergrenze gilt weiter.
2. **Knopf „Stumm schalten“ und Headset-Taste.** Beide zeigen denselben Zustand. Fertig, wenn es auf S10e und G7 auch bei ausgeschaltetem Bildschirm klappt.
3. **Sichere Verstärkung.** Eine gemeinsame Begrenzung für Regler, „Empfohlene Einstellungen“ und Start. Fertig, wenn kein Weg schneller als eine Stufe pro 5 Sekunden lauter wird.
4. **Netz und Knopf unabhängig halten.** Der Schalter „Eigene Stimme entfernen“ bleibt, wie er ist, ab Werk an. Fertig, wenn der Knopf mit und ohne Netz gleich arbeitet und die Erkennung nie von selbst stumm schaltet.
5. **Ersteinrichtung** und persönliches Maximum.
6. **Mikrofonwechsel**, danach die neue Oberfläche.

### Regeln für Agenten

- **Nicht nebenbei veröffentlichen:** Ein Push auf `main`, der `app/build.gradle.kts`, `fdroid/**`, `fastlane/**` oder den Workflow ändert, baut und verteilt die App. Versionsnummern ändern nur Menschen.
- App-ID, Signatur, Lizenz und das fehlende Internet-Recht bleiben unangetastet.
- Neue Texte brauchen alle sieben Sprachen, `LanguagesTest` prüft das.
- Tests, die Limiter, Deckel oder Stummschalten prüfen, werden nicht gelockert, damit etwas durchläuft.
- Der Reviewer prüft zuerst die festen Regeln, dann den Rest.
- Was nur am echten Handy prüfbar ist, wird als offen gemeldet, nicht als erledigt. Der Emulator zählt nicht für Latenz und Aussetzer.
- Keine Stimmaufnahmen ins Repository.

## Netz und Stummschalten

Beides gehört in die App. Das Netz ist bequem: Niemand muss tippen, und Zwischenrufe bleiben hörbar. Der Knopf ist sicher: Er wirkt immer, auch wenn das Netz pausiert, die Stimme nicht gelernt ist oder ein Rest stört.

Was der Knopf dem Netz voraus hat:

- **Ähnliche Stimmen sind egal.** Mutter und Tochter klingen fast gleich. Der Filter löscht dann leicht die Falsche, der Knopf nie.
- **Fehler sind harmlos.** Vergessenes Stummschalten heißt: eigene Stimme hörbar, vom Limiter begrenzt. Ein Filterfehler heißt: Mutter fehlt mitten im Satz.
- **Es wirkt ab der ersten Silbe.** Kein Anlernen, keine Anlaufzeit, kein Stolpern.
- **Es rechnet fast nichts.** Die Leistung alter Handys bleibt für Rauschminderung und kurze Latenz frei.
- **Verzögerung stört weniger.** Am lästigsten ist sie bei der eigenen Stimme, und die ist stumm.
- **Es funktioniert überall gleich.** Jede Sprache, jeder Dialekt, jedes Alter, ohne Stimmprobe und ohne gespeicherte Stimmdaten.
- **Es ist prüfbar.** Ob stumm wirklich stumm ist, zeigt ein einfacher Test. Bei einem Netz bleibt immer die nächste unbekannte Stimme.

Der Preis: Man muss tippen und hört solange auch die anderen nicht über die App.

### Prüfung des Netzes

Auf einem Handy war die eigene Stimme laut Code-Kommentar ganz weg. Offen ist der schwere Fall: ähnliche Stimmen. Geprüft wird mit Stimmen, die nicht im Training waren:

| Prüfung | Netz besteht, wenn |
| --- | --- |
| Ähnliche Stimmen: echte Verwandtenpaare | höchstens 1 von 20 Sätzen der anderen Person wird unverständlich |
| Eigene Stimme | sie ist nie lauter als die anderen am Tisch |
| Erste 2 Sekunden nach dem Start | kein lauter Ausreißer |
| Beide reden gleichzeitig | die andere Person bleibt verständlich |
| Moto G7, 30 Minuten | keine Aussetzer |

Das Netz bleibt ab Werk an. Fällt es bei ähnlichen Stimmen durch, bekommt der Schalter einen Hinweis, und die Hilfe empfiehlt für diesen Fall den Knopf.

### Netz an und aus

- Ein Schalter in den Einstellungen, ab Werk an, wie bisher.
- Das Netz sitzt immer vor dem Limiter.
- Es nimmt nur die eigene Stimme heraus und schaltet nie den ganzen Ton ab. Das macht nur der Knopf.
- „Du sprichst“ ist eine Anzeige. Sie wechselt erst nach etwa einer halben Sekunde, damit sie nicht flackert; der Ton reagiert sofort.
- Kommt das Handy nicht mit, pausiert das Netz und die App sagt es.

### Testaufnahmen ähnlicher Stimmen

Mann und Frau sind der leichteste Fall. Ergebnisse daraus sagen nichts über ähnliche Stimmen.

1. **Ähnliche Fremde:** aus den Teststimmen Paare gleichen Geschlechts bilden und per Sprecher-Embedding die ähnlichsten 20 auswählen.
2. **Verwandte aus der Ferne:** Sie nehmen 20 Alltagssätze in ruhigem Raum mit einer Aufnahme-App auf und schicken sie als Datei, nicht als Sprachnachricht.
3. **Am Tisch nachstellen:** Aufnahme über einen Lautsprecher in 1 Meter Abstand abspielen, selbst dazu live ins Headset sprechen.

Alle Beteiligten stimmen vorher zu. Die Aufnahmen bleiben privat und kommen nicht ins Repository.

## Feste Regeln

1. Der Limiter ist die letzte Stufe vor der Ausgabe. Er ist ab dem ersten Build drin und nicht abschaltbar.
2. Über dem persönlichen Maximum liegt ein fester Deckel, den niemand verstellen kann.
3. Jeder Regler startet ganz unten. Lauter geht nur schrittweise, höchstens eine Stufe pro 5 Sekunden. Leiser geht sofort.
4. Die App startet stumm und blendet Ton weich ein.
5. Bei Fehler, Absturz oder gezogenem Kopfhörer: Stille, nie ungefilterter Ton.
6. Neuer Code läuft zuerst mit dem Kopfhörer auf dem Tisch, erst danach im Ohr.

## Ersteinrichtung

Reihenfolge: zuerst die Schreckmomente entschärfen, dann die Gesprächslautstärke, dann den Klang.

### 1. Klingelton und Wecker

Ziel: Kein Anruf und kein Wecker schrillt mit voller Lautstärke ins Ohr.

1. Kopfhörer einstecken. Die App merkt sich die bisherigen Lautstärken für Klingelton und Wecker und stellt beide auf die niedrigste Stufe.
2. Sie spielt den eigenen Klingelton über den normalen Android-Klingelweg ab, also dort, wo er auch bei einem Anruf herauskommt.
3. Frage: „Wo hörst du es klingeln?“ Kopfhörer, Lautsprecher oder beides. Das unterscheidet sich je nach Handy und Headset.
4. Bei „nur Lautsprecher“ ist dieser Schritt fertig. Sonst stufenweise lauter stellen bis: **„So laut möchte ich es höchstens hören.“** Die App speichert eine Stufe darunter.
5. Dasselbe mit dem Weckton.

Die Werte gelten nur, solange die App läuft und der Kopfhörer steckt. Danach stellt die App die alten Lautstärken wieder her, auch beim nächsten Start nach einem Absturz. Sonst verpasst jemand Anrufe oder verschläft.

Tipps im selben Schritt: ansteigende Lautstärke für Klingelton und Wecker einschalten, falls das Handy das kann, und auf Wunsch „Nicht stören“ während der Nutzung.

### 2. Gesprächslautstärke

1. Die App prüft, ob die Medienlautstärke auf null steht, und bittet sonst darum.
2. Eine mittellaute Stimme spricht Alltagssätze. Der Mensch stellt stufenweise lauter.
3. **„So möchte ich hören“** wird die Reglermitte.
4. **„So laut möchte ich es höchstens hören“** wird das persönliche Maximum, gespeichert wird eine Stufe darunter.

### 3. Klang

Je Ohr getrennt, mit gefilterten Alltagsklängen in wenigen Bändern:

- Klänge mit Rhythmus, etwa Zwitschern, Geschirr oder einzelne Wörter, damit Tinnitus sie nicht vortäuscht.
- Ab und zu Stille als Gegenprobe.
- Am Ende ein ganzer Satz zur Kontrolle.

Der Schritt heißt „Klang einstellen“, nicht Hörtest. Höhen werden angehoben und begrenzt. Höhen tiefer zu legen ist ein Versuch nach Version 1.

### Jeder weitere Start

- Frage beim Einstecken: „Dieselben Kopfhörer wie beim Einrichten?“ Bei Nein neu einrichten.
- Steht der Regler zu hoch, senkt die App ihn sofort. Steht er zu tief, zeigt eine Animation, wohin er gehört.
- Neu einrichten braucht zwei Bestätigungen. Das alte Profil bleibt, bis das neue fertig ist.

## Bedienung

- **Stumm schalten:** großer runder Knopf, Tippen schaltet um. Er heißt und arbeitet mit und ohne Netz gleich. Stumm ist an Farbe und großem Wort erkennbar, nach einer Weile vibriert das Handy kurz.
- **Headset-Taste:** schaltet genauso um.
- **Lautstärke:** Regler oben, Position einstellbar.
- **Mikrowechsel:** Knopf links daneben, Handy oder Headset. Ausgabe bleibt immer der Kopfhörer.
- **Einstellungen:** hinter der Rückfrage „Einstellungen öffnen?“.

## Entwürfe

Bilder zur Orientierung, keine Vorgabe auf den Pixel. Schrift: Atkinson Hyperlegible.

| Zuhören | Du sprichst, von selbst erkannt | Stumm | Netz aus |
| --- | --- | --- | --- |
| ![Zuhören](entwuerfe/1-zuhoeren.png) | ![Du sprichst, von selbst erkannt](entwuerfe/2-du-sprichst.png) | ![Stumm](entwuerfe/3-stumm.png) | ![Netz aus](entwuerfe/4-netz-aus.png) |

| Variante: große Fläche | Einstellungen | Bei jedem Start |
| --- | --- | --- |
| ![Variante: große Fläche](entwuerfe/5-variante-flaeche.png) | ![Einstellungen](entwuerfe/6-einstellungen.png) | ![Bei jedem Start](entwuerfe/11-start.png) |

| 1 Klingelton | 2 Gespräch | 3 Klang | 4 Stimme lernen |
| --- | --- | --- | --- |
| ![1 Klingelton](entwuerfe/7-klingelton.png) | ![2 Gespräch](entwuerfe/8-gespraech.png) | ![3 Klang](entwuerfe/9-klang.png) | ![4 Stimme lernen](entwuerfe/10-stimme-lernen.png) |

Tisch oder große Fläche entscheiden Tester zwischen 70 und 90. In der Einrichtung fehlen noch der Weckton, die Frage, wo es klingelt, und „So laut höchstens“ für Gespräche.

## Technik

| Thema | Entscheidung |
| --- | --- |
| Audio | Oboe wie vorhanden, mit dem bisherigen Tonweg als Ersatz; nur Kabelkopfhörer |
| Signalweg | Mikro → Netz für die eigene Stimme (Schalter, ab Werk an) → Rauschfilter → Verstärker und Mehrband-Kompression → Klang → Stummschalten mit weicher Blende → Limiter |
| Denoiser | DeepFilterNet3 bleibt; RNNoise oder GTCRN nur als Vergleich, falls Rechenzeit oder Verzögerung auf dem G7 nicht reichen |
| Android | ab Version 8 wie bisher (`minSdk` 26) |
| Root | nicht nötig |
| Testgeräte | Galaxy S10e als Hauptgerät, Moto G7 als Untergrenze; später Galaxy S6 Edge und Huawei P30 |
| Klänge | nur CC0, zum Beispiel aus [FSD50K](https://zenodo.org/record/4060432), Bänder per Python geschnitten |
| Lizenz | heute Apache 2.0, GPLv3 gewünscht (siehe „Noch offen“); kostenlos über F-Droid |

## Der feste Deckel

Richtwert ist die [ITU-Empfehlung H.871](https://www.itu.int/dms_pubrec/itu-t/rec/h/T-REC-H.871-201907-I!!SUM-HTM-E.htm): dauerhaft höchstens 95 dBA, wenn die App die Wochendosis nicht messen kann.

Für den JBL T110 nennt der Hersteller [96 dB bei 1 mW und 16 Ohm](https://global.jbl.com/JBL+T110.html). Daraus ergibt sich für einen Sinuston bei 1 kHz rechnerisch:

| Pegel am Ohr | Spannung am Kopfhörer |
| --- | --- |
| 80 dB | rund 20 mV |
| 95 dB | rund 113 mV |

Das lässt sich mit einem Multimeter mit feinem Wechselspannungsbereich bei angestecktem Kopfhörer grob nachmessen. Sitz im Ohr und Bauteilstreuung machen mehrere dB aus, deshalb deutlich darunter bleiben. Fremde Kopfhörer können lauter sein: Für sie gilt ein niedrigerer Deckel.

## Texte in der App

**Was die App ist**

> Tabletop Hearing ist ein Gesprächsverstärker für den Alltag: Er macht Gespräche am Tisch lauter und klarer. Die App ist kein Medizinprodukt, kein Hörtest und kein Ersatz für ein Hörgerät oder eine andere Hörhilfe.

Englisch:

> Tabletop Hearing is a conversation enhancer for everyday use. It makes conversations at the table louder and clearer. It is not a medical device, not a hearing test and not a replacement for a hearing aid or any other hearing device.

**Hinweis für Deutschland**

> Du hörst öfter schlecht? Bei ärztlich festgestelltem Hörverlust bezahlt die gesetzliche Krankenkasse ein Hörgerät. Für Modelle ohne Mehrkosten zahlst du nur eine kleine Zuzahlung. Der erste Schritt ist ein Termin in der HNO-Praxis. [Mehr dazu beim GKV-Spitzenverband](https://www.gkv-spitzenverband.de/gkv_spitzenverband/presse/pressemitteilungen_und_statements/pressemitteilung_2293952.jsp)

**Warnhinweis**

> Hörst du plötzlich schlechter oder nur auf einem Ohr schlecht? Geh bitte schnell zum Arzt.

Keinen Betrag in die App schreiben: Laut [TK](https://www.tk.de/techniker/versicherung/tk-leistungen/weitere-leistungen/hilfsmittel/hoergeraete-erwachsene-kinder-2001140) steigt die Zuzahlung 2027 von höchstens 10 auf höchstens 15 Euro pro Gerät.

## Veröffentlichung

Tabletop Hearing bleibt kostenlos auf F-Droid, künftig möglichst unter GPLv3. Der Play Store kommt nur infrage, wenn sich genug Tester und Spenden finden.

- **Verkauf:** Die GPLv3 erlaubt einen Preis, etwa 99 Cent im Play Store. Käufer dürfen die App samt Quellcode aber kostenlos weitergeben.
- **Haftung:** Freie Software ist von der neuen [EU-Produkthaftung](https://eur-lex.europa.eu/eli/dir/2024/2853/en) ausgenommen, solange sie außerhalb einer Geschäftstätigkeit angeboten wird. Ein Preis gefährdet diese Ausnahme.
- **Aufwand im Play Store:** 25 Dollar einmalig und für neue private Konten ein [Test mit 12 Personen über 14 Tage](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en-GB).
- **Android-Regeln:** Google will 2027 weltweit nur noch Apps verifizierter Entwickler ohne Umwege installieren lassen. Den Stand für F-Droid vor dem Release prüfen.

### Spenden und Hilfe

- **Spendenlink:** freiwillig, ohne Gegenleistung, im „Über“-Bildschirm und im F-Droid-Eintrag. Nie während eines Gesprächs einblenden.
- **Spendenziel Play Store:** Einmalgebühr und 12 Tester. Wer nicht spenden mag, kann testen.
- **F-Droid-Hilfe:** kurze Anleitung mit Bildern, auch für Angehörige, die das Handy einrichten.

Text für die Projektseite:

> Tabletop Hearing ist kostenlos und bleibt es auf F-Droid. Du möchtest die App im Play Store? Dafür brauchen wir 12 Tester und die Anmeldegebühr. Du kannst mittesten oder uns einen Kaffee ausgeben. Versprechen können wir den Play Store nicht. Bei der Installation über F-Droid helfen wir gern.

## Phasen

| Phase | Inhalt | Weiter, wenn |
| --- | --- | --- |
| 0. Messen | Latenz auf S10e und G7, Headset-Taste, Weg des Klingeltons | Ton läuft stabil, Verhalten je Gerät ist notiert |
| 1. Sicherer Kern | Mikro, Limiter, Mute, sofort leiser, Deckel | Limiter hält bei Klatschen, Rückkopplung und Absturz |
| 2. Nutzen | Vorhandener Rauschfilter und Höhenanhebung, 20 Sätze bei Küchenlärm | Mit App klar mehr verstanden als ohne |
| 3. Einrichtung | Klingelton, Gespräch, Klang | Zwei Durchläufe ergeben ähnliche Werte, alte Lautstärken kommen immer zurück |
| 4. Oberfläche | Knopf, Regler, Mikrowechsel, Animationen | Tester ab 70 bedienen sie ohne Hilfe |
| 5. Release | Längere Nutzertests, Feueralarm-Test, Lizenzen, Texte | Keine offenen Sicherheitsfehler, rechtliche Einordnung geklärt |

Scheitert Phase 2, wird der Ansatz geändert, bevor Arbeit in Klänge und Oberfläche fließt.

### Phase 0 im Einzelnen

Alles einmal auf dem S10e und einmal auf dem G7, mit dem JBL T110 und zuerst mit dem Kopfhörer auf dem Tisch.

- [ ] Android-Version und Kopfhörer notieren
- [ ] Latenz mit OboeTester messen, je fünfmal
- [ ] 30 Minuten Ton durchlaufen lassen, Aussetzer zählen
- [ ] Prüfen, ob die Headset-Taste in der App ankommt, auch bei gesperrtem Bildschirm
- [ ] Notieren, wo Klingelton und Wecker mit Headset herauskommen
- [ ] Handy-Mikro und Headset-Mikro vergleichen: gleicher Satz, 1 Meter Abstand, Küchenlärm
- [ ] Google Sound Amplifier mit denselben Sätzen anhören

Richtwert: unter 50 ms Gesamtlatenz ohne Denoiser. Liegt das G7 deutlich darüber, wird zuerst der Audioweg verbessert.

## Noch offen

- [ ] Rechtliche Einordnung: Über „Medizinprodukt“ entscheidet vor allem die [Zweckbestimmung](https://www.vde.com/topics-de/health/beratung/medizinische-software-und-medical-apps), nicht allein ein Hinweistext. Name, Beschreibung und F-Droid-Eintrag müssen dazu passen. Vor dem Release beim BfArM oder einer Beratungsstelle nachfragen.
- [ ] Lizenzwechsel von Apache 2.0 zu GPLv3: entscheiden die Inhaber, nicht die Agenten. Schon veröffentlichte Fassungen bleiben unter Apache 2.0.
- [ ] Eigene F-Droid-Quelle behalten oder zusätzlich in den offiziellen Katalog (dann muss alles aus freiem Quellcode baubar sein)
- [ ] Namen „Tabletop Hearing“ auf Marken und gleichnamige Apps prüfen
- [ ] Android-Version des P30 prüfen
- [ ] Deckel für unbekannte Kopfhörer festlegen
- [ ] Googles Sound Amplifier als Vergleich testen
