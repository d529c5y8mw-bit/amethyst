# Amethyst Familienlabor

Experimentelles Android-Modul für Wegwerfkonten. Keine Freigabe für Familieninhalte.
Die bisherige WSS-Testvariante der Haupt-App und dieses Tor-Modul verwenden
verschiedene Pakete. Nur dieses Modul enthält den hier beschriebenen Familienkreis.
Es startet weder die Haupt-App noch deren Feed-, Medien- und Push-Dienste.

## Lokaler Aufbau

Auf einer Entwicklungsmaschine mit eingerichtetem und lizenziertem Android-SDK
37.1, Build Tools 37.0.0 und JDK 21 vom Projektverzeichnis aus ausführen.

```sh
./gradlew :family:testDebugUnitTest :family:assembleDebug
```

Der Debug-Build ist für Tests vorgesehen. Die App legt einen neuen Testschlüssel
pro Installation an. Der private Schlüssel und die Einladung werden lokal mit
AES-GCM unter einem Android-Keystore-Schlüssel verschlüsselt. Es gibt keinen
Export und keine Wiederherstellung. Löschen der App-Daten führt zu einer neuen
Identität. Keine vorhandenen privaten Nostr-Schlüssel eingeben.

## Marmot mit Testgeräten prüfen

1. Auf jedem Gastgerät „Neues Marmot-Schlüsselpaket erstellen“ wählen und
   nur dieses öffentliche Paket vertraulich an die Gruppenleitung übermitteln.
   Die öffentlichen Schlüssel auf einem zweiten Weg vergleichen.
2. Auf dem Gerät der Gruppenleitung eine WS-Adresse des Tor-v3-Testrelays
   und pro Gast ein signiertes JSON-Paket auf einer eigenen Zeile eintragen.
   Den Wert von pubkey separat prüfen. Die Liste signieren und die erzeugte
   Einladung vertraulich weitergeben. Sie enthält die Adresse, alle
   öffentlichen Schlüssel und die verschlüsselten Marmot-Willkommensnachrichten.
3. Auf jedem Gastgerät den unabhängig geprüften öffentlichen Schlüssel der
   Gruppenleitung und die Einladung einfügen. Die Zwischenablage kann
   synchronisiert werden. Alte Einladungen aus dem ersten Prototyp sind ungültig.
4. Über Tor verbinden, einen erfundenen Beitrag und ein kleines Testfoto
   senden, antworten, erneut verbinden und beide Geräte neu starten.
   Eine Bestätigung zeigt die Annahme durch das Relay. Die Zustellung an
   alle Teilnehmer muss separat geprüft werden.
5. Mit einem fremden Gerät Lese- und Schreibrechte am Testrelay prüfen.
   Auch Netzwerkverkehr bei Tor-Ausfall, Umleitung und Neustart kontrollieren.
   Die temporären Signaturschlüssel von Marmot können mit einer festen
   Liste erlaubter Autoren kollidieren. Keine produktiven Schutzregeln lockern.
6. Bei Änderungen zuerst das Senden in der alten Gruppe beenden. Für alle
   verbleibenden Mitglieder frische Pakete besorgen, eine neue Gruppe erstellen
   und überall die neue Einladung übernehmen. Alte Geräte können weiterhin
   Nachrichten in der alten Gruppe senden und lesen.

## Grenzen

Das Familienlabor verwendet Marmot 3.5.0 und MLS 1.6.0. Pro Beitrag wird ein
Gruppenereignis vom Typ 445 versendet. Der Relay-Betreiber sieht unter anderem
Gruppenkennung, Zeitpunkt und Größe. Die lokale Einladung vom Typ 8751 und
das Textformat für Foto und Antwort sind projektspezifisch. Ein direkter
Austausch mit anderen Clients wurde nicht geprüft. Alte Nachrichten vom Typ
8752 werden nicht übernommen. Keine automatische Entfernung oder Migration.

Zwei bis zwölf Geräte, bis zu 3000 Textbytes und 30000 JPEG-Bytes pro Beitrag.
Der Verlauf hält höchstens 80 Einträge im Arbeitsspeicher. Bereits gelesene
Nachrichten werden nach Prozessende nicht aus einem lokalen Archiv geladen.
Die App speichert MLS-Zustand und Schlüsselpakete verschlüsselt über den
Android Keystore. Sichere Löschung alter Zustände, Wiederanlauf nach Abstürzen,
Schutz gegen Zurücksetzen, Android-Netzwerkverkehr und echte Tor-Verbindungen
sind noch zu prüfen. Keine geprüfte Freigabe für persönliche Daten.
