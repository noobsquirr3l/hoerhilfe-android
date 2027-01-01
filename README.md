# Tabletop Hearing (Android)

**Kein Hörgerät, aber man versteht sich wieder am Tisch.**
*Not a hearing aid, but it helps you hear each other at the table.*

Bis Version 0.15 hieß die App „Hörhilfe-Test“; Repository, Quelle und App-ID heißen weiter `hoerhilfe`.

**Für einen geselligen Abend am Küchentisch, an dem niemand schreien muss.**

Karten spielen, Kaffee trinken, erzählen: Wer schlecht hört, steckt einen Kopfhörer **mit Kabel** ans Handy und legt es auf
den Tisch. Die App macht die Stimmen lauter und deutlicher, dämpft das Rauschen dahinter und kann die eigene Stimme leiser
machen, damit man sich nicht selbst im Ohr dröhnt.

- **Kostenlos, ohne Konto, ohne Internet.** Alles läuft auf dem Handy, die App speichert keinen Ton.
- **Ein altes Handy genügt oft:** ab Android 8, 64 Bit. Erprobt auf drei Handys, das älteste von 2015.
- **Sieben Sprachen:** Deutsch, Englisch, Französisch, Arabisch, Persisch, Swahili, Chinesisch.

**Installieren:** https://noobsquirr3l.github.io/hoerhilfe-android/ (mit QR-Code für F-Droid)

Ein Prototyp, **kein Medizinprodukt** und kein Ersatz für ein Hörgerät oder einen Hörtest.

## So geht es am Küchentisch

1. **Ruhe schaffen:** Fernseher und Radio aus. Je stiller der Raum, desto besser klingt es.
2. **Handy in die Mitte legen,** auf ein gefaltetes Tuch oder ein Kissen. Sonst klopft jede Karte, die auf den Tisch
   fällt, im Ohr. Das Mikrofon bleibt frei. Sitzt jemand weit weg oder spricht leise, das Handy näher zu dieser Person legen.
3. **Kopfhörer einstecken** (Klinke oder USB-C) und die Lautstärke am Handy **leise** stellen.
4. **„Einschalten“** antippen, die Voreinstellung **„Gespräch“** wählen und langsam lauter stellen.
5. **Einmal „Meine Stimme lernen“:** Wer den Kopfhörer trägt, liest den kurzen Text laut vor, die anderen sind so lange
   still. Danach hört man sich selbst leiser. An einem anderen Tisch am besten neu lernen.

Dann das Handy liegen lassen und Karten geben. Es läuft auch mit ausgeschaltetem Bildschirm weiter.

**Für die Runde:** normal reden, nicht schreien, und möglichst einer nach dem anderen.

## Wo es gut geht und wo nicht

| Ort | |
|---|---|
| Küchentisch, Kartenrunde, Besuch im Wohnzimmer | dafür ist die App gemacht |
| Fernsehen | geht, mit der Voreinstellung „Fernsehen“ |
| Mehrere reden gleichzeitig | alle werden lauter, die App sucht niemanden heraus |
| Gaststätte, Feier, Gespräche am Nebentisch | schwierig: Auch fremde Stimmen werden lauter |
| Handy in der Tasche | geht nicht, das Mikrofon hört vor allem Rascheln |

## Wenn etwas stört

Die Kurzfassung steht auch in der App hinter „Hilfe“. Die Regler dafür stehen hinter „Mehr Einstellungen“.

- **Es klappert oder der Ton hat Löcher:** Handy weicher oder weiter weg legen.
- **Es klingt blechern:** „Klang wärmer“ aufdrehen oder „Stimme deutlicher“ zurücknehmen.
- **Leise Wörter fehlen:** „Stille leiser“ ausschalten.
- **Die eigene Stimme wird nicht mehr erkannt:** dort neu lernen, wo das Handy jetzt liegt.
- **Der Ton ist zu leise:** Eine dicke Handyhülle dämpft das Mikrofon. Abnehmen oder „Stimme lauter“ höher stellen.
- **Es rauscht oder surrt bei „Fernsehen“:** „Gespräch“ wählen, das unterdrückt viel mehr.
- **Es pfeift:** Kopfhörer und Handy weiter auseinander, etwas leiser stellen.

## Alle Einstellungen

**Voreinstellung:** „Gespräch“ rauscht weniger, „Fernsehen“ lässt mehr Musik und Geräusche durch. Beim Verstellen eines Reglers
springt die Auswahl auf „Eigene Einstellungen“.

Bis auf „Stimme lauter“ steht alles hinter „Mehr Einstellungen“, ganz unten auch die Messwerte:

- **Rauschfilter**: aus = nur Verstärker, dafür 30 ms weniger Verzögerung. Gut zum Vergleichen.
- **Leise Sprache erkennen**: macht Leises vor dem Rauschfilter lauter und danach wieder leiser. Ohne das hält der Filter
  einen leisen Fernseher sekundenlang oder ganz für Geräusch.
- **Stille leiser**: nimmt die Verstärkung zurück, solange nur Grundrauschen da ist. Fehlen leise Wörter, ausschalten.
- **Leise Laute anheben**: regelt vier Frequenzbereiche getrennt, damit leise Konsonanten neben lauten Vokalen nicht
  untergehen (Mehrband-Kompressor). Zum Vergleichen beim Zuhören umschalten.
- **Umgebung dämpfen**: wie stark alles außer Sprache leiser wird. Ganz rechts klingt es künstlicher.
  Weiter links bleibt vom Fernseher mehr übrig. Die Stimmerkennung hört immer den voll gefilterten Ton.
- **Stimme lauter**: Verstärkung. Lautes wird automatisch weniger verstärkt.
- **Stimme deutlicher**: hebt die Höhen an, in denen die Konsonanten liegen.
- **Klang wärmer**: Klangregler ganz am Ende, hebt nur die tiefen Töne an (unter etwa 350 Hz). Ändert nichts am Filter und an
  der Stimmerkennung, und die Lautstärkegrenze gilt weiter.
- **Direkter Ton (Oboe)**: anderer Weg zu Mikrofon und Kopfhörer, der die Verzögerung senken soll. Lässt sich im
  laufenden Betrieb umschalten. „Tonweg“ zeigt, was das Handy wirklich gewährt; „exklusiv, schnell“ ist am besten. Geht es
  nicht, nimmt die App den bisherigen Weg und sagt es dort.

**Eigene Stimme leiser:** einmal „Meine Stimme lernen“ antippen und den Text laut vorlesen, bis 100 % erreicht sind (zehn
Sekunden Sprache). Das Handy soll dabei dort liegen, wo es später liegt, und nur du sprichst; der Kopfhörer bleibt so lange
still. Danach zeigt „Es spricht“, wen die App erkennt. Gespeichert werden ein Stimmabdruck aus 192 Zahlen, die übliche
Lautstärke und die Stimmhöhe, keine Aufnahme.

**Eigene Stimme entfernen:** Schalter hinter „Mehr Einstellungen“, bei neuen Installationen an. Ein eigenes kleines Netz nimmt nur
die gelernte Stimme heraus, auch wenn beide gleichzeitig sprechen, statt alles leiser zu machen. Bei laufendem Fernseher klappt
das besser als „Eigene Stimme leiser“. Der Ton kommt dadurch 10 ms später. Vorher in Ruhe „Meine Stimme lernen“, ohne Musik und
Fernseher: Das Netz kennt nur den Stimmabdruck, und ein schlechter macht es wirkungslos. Deshalb prüft die App ihn nach dem Lernen
und nimmt sonst „Eigene Stimme leiser“, ebenso für eine Weile, wenn das Handy zu langsam war. Unter dem Schalter steht
immer, ob das Netz läuft, und wenn nicht, warum. Auf dem Galaxy S10e braucht das Netz 2 ms je Häppchen; langsamere Handys könnten stottern. Es passt nicht
zu jeder Stimme, und ähnliche fremde Stimmen können mit verschwinden.

Wird der Kopfhörer abgezogen, schaltet es sich aus, sonst würde der Lautsprecher ins Mikrofon pfeifen.

**Sprachen:** Deutsch, Englisch, Französisch, Arabisch, Persisch, Swahili und Chinesisch (vereinfacht). Die App folgt der
Sprache des Handys, bei jeder anderen Sprache erscheint Englisch. Ab Android 13 lässt sich die Sprache der App in den
Android-Einstellungen auch einzeln wählen. Die Texte stehen in `app/src/main/res/values*/strings.xml`; eine weitere Sprache ist
ein weiterer Ordner (und die Zahl in `LanguagesTest`, der auf fehlende Texte prüft). Die Übersetzungen hat noch niemand
geprüft, der die Sprache als Muttersprache spricht.

## Bekannte Grenzen

- **Eigene Stimme:** Sie kommt verzögert im Kopfhörer an. Die Verzögerung steht in der App: 30 ms vom Netz, dazu das, was
  das Handy selbst braucht. Der angezeigte Wert beruht auf Zeitstempeln von Android und ist ungefähr.
- **Stimmerkennung:** Der Stimmabdruck braucht nach jeder Pause etwa 0,3 Sekunden. Bis dahin entscheiden Lautstärke,
  Stimmhöhe und Pausenlänge; im Zweifel bleibt es laut, direkt nach der eigenen Stimme höchstens 5 dB leiser, damit ein
  kurzes „ja“ des Gegenübers nicht untergeht. Nur nach Pausen bis zu einer Viertelsekunde bleibt es 15 dB leiser, bis etwas
  gegen die eigene Stimme spricht. Gemessen an 26 Gesprächen (seit 0.11): 22 statt 35 Lautstärkesprünge je Minute, dafür
  18 statt 5 von 118 kurzen Antworten mehr als 10 dB zu leise. Die App lernt nebenbei auch die Stimme des Gegenübers (nur im Speicher, bis zum
  Ausschalten) und vergleicht beide.
- **Nicht jede Stimme klappt gleich gut.** In 52 zusammengesetzten Testgesprächen (Englisch, 26 Stimmen) war die eigene
  Stimme im Schnitt 73 % der hörbaren Zeit voll abgesenkt, je nach Stimme 45 bis 86 % (Version 0.3: 70 bis 72 %). 7 von 224
  kurzen Antworten gingen unter (0.3: 12). „Wiedererkennung“ nach dem Lernen zeigt, wie gut das Netz eine Stimme fassen
  kann; bei den Testaufnahmen lag sie zwischen 0,45 und 0,62.
- **Eigene Stimme neben laufendem Fernseher:** wird schlechter erkannt, im Testaufbau (`werkzeuge/baue_fernsehen.py`,
  `TelevisionTest`) 47 % der Zeit, wenn sie am Handy 3 dB lauter ist als der Fernseher, 70 % bei 10 dB. Den Fernseher hält die
  App etwa 10 % der Zeit für die eigene Stimme. Es hilft, wenn das Handy näher bei dir liegt.
- Das Rauschfilter-Netz erkennt Sprache, nicht die richtige Person: Gespräche am Nebentisch bleiben hörbar.
- Bluetooth ist absichtlich gesperrt (zu große Verzögerung).
- Der Ausgang ist auf -6 dB unter Vollausschlag begrenzt. Wie laut das am Ohr ist, hängt von Kopfhörer und
  Handy-Lautstärke ab.
- Erprobt auf drei Handys, alle mit LineageOS: Galaxy S6 edge (2015), Moto G7 Plus und Galaxy S10e (beide 2019). Auf dem
  S6 edge und dem Moto läuft auch der direkte Tonweg. Nur auf dem Moto ist ein hohes Klingeln zu hören, auf beiden Tonwegen; bei
  „Gespräch“ fällt es kaum auf, bei „Fernsehen“ deutlich. Die Ursache ist noch offen. Im Emulator sagen Verzögerung und Aussetzer nichts aus.

## Bauen

    cd /workspace/subrepos/hoerhilfe-android && ./gradlew -PnurHandy assembleRelease

Das APK liegt danach unter `app/build/outputs/apk/release/app-release.apk`. Aufs Handy kopieren und antippen (Android fragt
einmal, ob Apps aus dieser Quelle erlaubt sind).

Bitte nicht das Debug-APK nehmen: Android bremst es stark aus, das gibt Aussetzer. Fehlt der Signaturschlüssel (siehe
unten), entsteht eine lokale Fassung mit eigener App-ID (`….lokal`), die sich neben der aus F-Droid installieren lässt.

## Technik

- `AudioEngine.kt` Mikrofon und Kopfhörer, `NoiseFilter.kt` das Netz, `VoiceBooster.kt` Verstärker und Begrenzer,
  `Effects.kt` Mehrband-Kompressor, ohne zusätzliche Pufferung.
- Zwei Tonwege hinter `SoundPath.kt`: `ClassicSoundPath.kt` (AudioRecord und AudioTrack) und `DirectSoundPath` mit
  `app/src/main/cpp/direct_sound.cpp` über [Oboe](https://github.com/google/oboe) 1.11.2 (Apache 2.0). Zum Bauen braucht es
  zusätzlich NDK 27.3.13750724 und CMake 3.31.5: `sdkmanager "ndk;27.3.13750724" "cmake;3.31.5"`.
  Der Ton läuft dort über Rückrufe: Schreibt eine App ohne Java selbst, verweigert Android den schnellen Weg (so in 0.8).
- In der App zählt „Aussetzer“, wie oft der Kopfhörer leer lief, „übersprungen“, wie viele Häppchen von 10 ms zum Aufholen
  wegfielen. Version 0.5 wollte Rückstand am üblichen Stau des Handys messen; auf dem echten Handy stotterte das extrem und
  ist deshalb wieder draußen.
- Netz: [DeepFilterNet3](https://github.com/Rikorose/DeepFilterNet) (MIT/Apache 2.0) über
  [android-deepfilternet](https://github.com/KaleyraVideo/AndroidDeepFilterNet) 0.0.8 (Apache 2.0).
- `app/src/main/res/raw/deep_filter_mobile_model` ersetzt das gleichnamige Modell der Bibliothek. Einziger Unterschied:
  In `config.ini` stehen `conv_lookahead` und `df_lookahead` auf 2 statt 0, wie im Original. Mit 0 springt die Verzögerung
  mitten im Satz zwischen 10 und 30 ms. `NoiseFilterTest` prüft das.

- `OwnVoiceDetector.kt` entscheidet, wer spricht (Lautstärke und `PitchTracker.kt` sofort, Stimmabdruck ab 0,3 s), `OwnVoice.kt` lernt
  und rechnet in einem eigenen Thread, `VoiceRecognizer.kt` und `SpeakerFeatures.kt` sind das Netz und seine Eingabe.
- Stimmerkennung: [3D-Speaker CAM++](https://github.com/modelscope/3D-Speaker) (Apache 2.0), als
  `app/src/main/assets/stimmerkennung.onnx`, aus den Modellen von [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx).
- `VoiceEraser.kt` rechnet „Eigene Stimme entfernen“ mit `app/src/main/assets/stimme_entfernen.onnx`: selbst trainiert
  mit [LibriSpeech](https://www.openslr.org/12/) (CC BY 4.0), umgewandelt mit `werkzeuge/stimme_entfernen_exportieren.py`.
  Das Netz der Versuchs-App (`app/src/versuch`) übte außerdem mit Geräuschen und Musik aus [MUSAN](https://www.openslr.org/17/)
  (CC BY 4.0, David Snyder, Guoguo Chen, Daniel Povey) und [DEMAND](https://zenodo.org/records/1227121) (CC BY 4.0).
- ONNX Runtime (MIT) absichtlich in 1.23.2: Version 1.32 meldet Nutzungsdaten an Microsoft und verlangt Internet.
- `werkzeuge/` baut aus LibriSpeech-Aufnahmen (dev-clean-2, nach `ausgabe/sprache`) Testgespräche nach
  `ausgabe/gespraeche`; `ConversationTest` misst damit. Ohne diese Dateien überspringen sich `ConversationTest` und
  `OwnVoiceTest`; letzterer braucht sie auf dem Gerät unter `/data/local/tmp/gespraeche`.

Tests ohne Handy, und mit laufendem Emulator:

    cd /workspace/subrepos/hoerhilfe-android && ./gradlew testDebugUnitTest
    cd /workspace/subrepos/hoerhilfe-android && ./gradlew -PreleaseTesten connectedReleaseAndroidTest

Der Emulator hat keine Kopfhörer; dort die App so öffnen (geht nur im Debug-APK):

    adb shell am start -n io.github.noobsquirr3l.hoerhilfe.lokal/playground.hoerhilfe.MainActivity --ez ohne_kopfhoerer true

## Veröffentlichen über F-Droid

Eine eigene F-Droid-Quelle auf GitHub Pages, getrennt von Hörstübchen und nicht der offizielle Katalog von f-droid.org.
GitHub testet, baut und signiert (`.github/workflows/fdroid.yml`), `fdroid/make_repo.py` macht daraus Quelle und Startseite.

**Einmal einrichten:**

1. Signaturschlüssel anlegen:

       cd /workspace/subrepos/hoerhilfe-android && bash fdroid/schluessel_anlegen.sh

   Er liegt dann in `/workspace/subrepos/hoerhilfe-android-schluessel`. Den Ordner sichern und nie veröffentlichen: Ohne ihn
   nimmt kein Handy mehr ein Update an.
2. Auf GitHub **Settings → Pages → Source: „GitHub Actions“** wählen.
3. **Settings → Secrets and variables → Actions → New repository secret**: Name `ANDROID_SIGNING`, als Wert den ganzen Inhalt
   von `PRIVAT-github-secret.txt` aus dem Schlüsselordner.
4. Pushen, oder **Actions → „F-Droid-Quelle veröffentlichen“ → Run workflow**.

Die Quelle steht danach unter https://noobsquirr3l.github.io/hoerhilfe-android/.

**Versuchs-App:** „Tabletop Versuch“ steht als zweite App in der Quelle und lässt sich neben der normalen installieren. Sie probiert
neue Netze aus: Netz und Name liegen in `app/src/versuch`, ihre Werte in `app/build.gradle.kts` unter `create("versuch")`. Für einen
neuen Versuch dort `experiment` um 1 erhöhen, committen, pushen; die normale App bleibt, wie sie ist.

**Neue Version:** in `app/build.gradle.kts` `versionCode` um 1 und `versionName` erhöhen, committen, pushen.
