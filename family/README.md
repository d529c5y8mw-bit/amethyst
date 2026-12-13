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

## Test mit zwei Geräten

1. Auf beiden Geräten jeweils den öffentlichen Testschlüssel direkt vergleichen.
   Im Testrelay müssen die Testkonten nach dessen Regeln schreiben dürfen.
   Bestehende Rechte auf einem produktiven Server unverändert lassen.
2. Auf dem ersten Gerät unter „Kreis verwalten“ die WS-Adresse eines
   Tor-v3-Testrelays und den öffentlichen Hex-Schlüssel des zweiten Geräts
   eintragen. Der eigene Schlüssel wird automatisch ergänzt. Die Liste signieren.
3. Die Einladung unter „Kreis und Einladung“ vertraulich weitergeben. Sie
   enthält die Relay-Adresse und die öffentlichen Schlüssel aller Mitglieder.
   Auf dem zweiten Gerät den separat geprüften Schlüssel des ersten Geräts
   und die Einladung einfügen. Die Zwischenablage kann synchronisiert werden.
4. Auf beiden Geräten über Tor verbinden. Einen erfundenen Text und ein
   Testbild senden, antworten und erneut verbinden. Eine Bestätigung bedeutet
   nur, dass das Relay alle Kopien angenommen hat.
5. Mit einem dritten, fremden Konto den Zugriff prüfen. Lese- und
   Schreibberechtigung des Relays jeweils separat testen. Beim Ausfall von
   Tor, nach Neustart und bei Umleitungsversuchen den Netzwerkverkehr
   kontrollieren. Keine Freigabe ohne echte Gerätetests.
6. Bei Änderungen zuerst das Senden auf allen Geräten stoppen. Die neue Liste
   signieren und die Einladung auf jedem verbleibenden Gerät übernehmen.
   Der Wechsel erfolgt manuell. Ein Gerät mit alter Liste verschlüsselt weiter
   für alte Empfänger. Frühere Kopien können nicht zurückgerufen werden.

## Protokoll und Grenzen

Der Prototyp verwendet ein eigenes Nachrichtenformat mit signierter Einladung
(Kind 8751, außerhalb des Relays) und signierten Einzelkopien (Kind 8752).
Er ist kein allgemeiner NIP-17-Client. Quartz übernimmt NIP-44 und die
Signaturen. Der verschlüsselte Inhalt bindet die Einladung, Absender,
Empfänger, Zeit, Beitragskennung, Antwortbezug, JPEG und Text. Das Relay
sieht öffentliche Schlüssel, Zeitpunkte, Größen und Kommunikationsbeziehungen.
Es gibt keine Forward Secrecy. Eine Kompromittierung der langfristigen
Schlüssel kann auch alte Inhalte betreffen. Das Format ist nicht unabhängig
sicherheitsgeprüft.

Bis zu zwölf Konten, 3000 Textbytes und 30000 JPEG-Bytes pro Beitrag.
Fotos werden neu kodiert und direkt mitverschlüsselt. Der Verlauf enthält
höchstens 80 Einträge und wird beim Verbinden vom Relay geladen.
Keine externe Vorschau, kein Medienserver, keine Hintergrundzustellung.
Der StartOS-Endpunkt muss das WebSocket-Protokoll über Tor anbieten.
Akzeptiert werden nur WS-Adressen mit der Form eines v3-Onion-Namens und
optionalem Port. Arti muss die Adresse validieren und erreichen können.
Ein lokaler SOCKS-Test allein belegt keine funktionsfähige Tor-Verbindung.
Die Schnittstelle erlaubt NIP-42-Challenges, erzwingt aber keine Rechte
auf dem Server. Amber und die Übernahme bestehender Konten sind nicht integriert.
