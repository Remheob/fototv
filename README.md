# FotoTV

Android-TV-App (ab Android 9). Sie zeigt Fotos vom Handy, vom USB-Stick oder direkt vom iPhone-Bildschirm.

**Installieren:** Am Fernseher in der App „Downloader" eingeben: `github.com/Remheob/fototv/raw/main/tv.apk`

**iPhone ohne Hochladen:** FotoTV öffnen. Am iPhone im Kontrollzentrum „Bildschirmsynchronisierung" antippen und FotoTV wählen. Den Namen in dieser Liste ändert die Handy-Seite. Beenden mit der Zurück-Taste am Fernseher oder am iPhone.

**Fotos hochladen:** FotoTV öffnen, QR-Code mit dem Handy scannen, Fotos auswählen.

**Ganzes Album mit einem Tipp:** Ein Kurzbefehl auf dem iPhone schickt jedes Foto eines Albums per `POST` an `/upload?album=NAME`. Die Handy-Seite zeigt die Schritte und die Adresse. Vorhandene Fotos erkennt FotoTV am Inhalt.

**Videos:** laufen in der Diashow mit, vom Handy oder vom Stick. Die kurzen Clips zu Live Photos bleiben außen vor.

**Datum und Ort:** stehen klein in der Diashow, wenn sie im Foto gespeichert sind. Die Ortsliste liegt in der App, keine Position verlässt den Fernseher.

**Bilderrahmen:** Nach fünf Minuten Ruhe zeigt FotoTV gemischte Fotos. In den Einstellungen des Fernsehers lässt sich „FotoTV Bilderrahmen“ auch als Bildschirmschoner wählen.

**Was liegt auf dem Fernseher?** Die Handy-Seite zeigt alle Alben und Fotos und den freien Speicher. Fotos lassen sich dort einzeln löschen. Bereits vorhandene Fotos überträgt FotoTV nicht noch einmal.

**Update:** Gibt es eine neue Version, erscheint auf der Startseite „Update auf …“. FotoTV fragt dafür bei jedem Start `version.txt` in diesem Repo ab.

**Vom USB-Stick:** Stick einstecken, in FotoTV auswählen, „Diashow starten".

**Einstellungen:** Während der Diashow auf der Fernbedienung nach oben drücken.

## Bauen

1. `NDK=… native/build.sh` baut die AirPlay-Bibliothek. Fertige Fassungen liegen in `native/lib`.
2. `KEY=… ./build.sh` baut `out/fototv.apk`. Die nötigen Pakete stehen im Skript. Für Updates einer installierten App braucht es denselben Schlüssel, er liegt nicht im Repo.
3. Neue Version: Nummer und Name in `version.txt` erhöhen und zusammen mit `tv.apk` veröffentlichen.
4. Tests: `mvn test` in `test`, Empfangstest in `native/test`.

## Lizenz

FotoTV steht unter der [GPL-3.0](LICENSE). Enthalten sind:

- [android-airplay-server](https://github.com/jqssun/android-airplay-server) von jqssun, GPL-3.0. Übernommen ist der native Teil, geändert laut `native/*.patch`. `NativeBridge.java`, `AirPlay.java` und `Video.java` bauen auf dessen Kotlin-Code auf.
- [UxPlay](https://github.com/FDH2/UxPlay) GPL-3.0, darin playfair (GPL-3.0), Code aus ShairPlay und AirplayServer (LGPL-2.1+) und llhttp (MIT)
- [FFmpeg](https://ffmpeg.org) und [libplist](https://github.com/libimobiledevice/libplist), LGPL-2.1+
- Ortsliste `assets/orte.txt` nach [GeoNames](https://www.geonames.org), CC BY 4.0, über [all-the-cities](https://github.com/zeke/all-the-cities) (MIT), gekürzt und teils eingedeutscht
- [OpenSSL](https://www.openssl.org), [Oboe](https://github.com/google/oboe) und [ZXing](https://github.com/zxing/zxing), Apache 2.0

Kommt vom iPhone kein Bild an, zeigt der Fernseher den Ablauf. Während der Übertragung blendet ihn die Taste „hoch“ ein. Alles steht unter `http://<TV-Adresse>:8080/protokoll`.

FotoTV gehört nicht zu Apple. AirPlay und iPhone sind Marken von Apple Inc.
