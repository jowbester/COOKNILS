# Kochbuch-Server auf dem Heimserver (Proxmox)

Der Server hält alle Daten: Rezepte, Kategorien, Wochenplan und Einkaufsliste sind gemeinsam.
Tagebuch, Ziele, Favoriten und der KI-Schlüssel gehören jeder Person selbst.
Die Android-App und die Weboberfläche (für das iPhone) greifen beide darauf zu.
Erreichbar ist alles nur im Heimnetz.

Das fertige Docker-Image baut GitHub automatisch: `ghcr.io/jowbester/cooknils:latest`.
Es enthält den Server, die Weboberfläche und die Texterkennung für Fotos (Tesseract).

## 1. Container in Proxmox anlegen (LXC)

1. In Proxmox: *local → CT-Vorlagen → Vorlagen* → **debian-13-standard** (oder 12) herunterladen.
2. *Erstelle CT*:
   - Hostname `kochbuch`, Passwort vergeben
   - Vorlage: die Debian-Vorlage
   - Disk 8 GB, 2 Kerne, 2048 MB RAM
   - Netzwerk: DHCP ist okay, besser eine **feste IP** (z. B. `192.168.178.50/24`, Gateway = Router)
   - *Unprivilegierter Container* angehakt lassen
3. Vor dem ersten Start: *Optionen → Features* → **keyctl** und **Nesting** anhaken (nötig für Docker).
4. Container starten, *Konsole* öffnen und als `root` anmelden.

## 2. Docker installieren

```bash
apt update && apt install -y curl
```

```bash
curl -fsSL https://get.docker.com | sh
```

## 3. Kochbuch starten

```bash
mkdir -p /opt/kochbuch && cd /opt/kochbuch
```

```bash
curl -fsSLO https://raw.githubusercontent.com/jowbester/cooknils/main/deploy/compose.yaml
```

```bash
docker compose up -d
```

> Das Image ist zunächst **privat** (GitHub-Pakete sind standardmäßig privat). Entweder auf GitHub unter
> *Profil → Packages → cooknils → Package settings → Change visibility* auf **Public** stellen
> (es enthält keine Daten, nur das Programm) – oder auf dem Server einmalig anmelden:
> `docker login ghcr.io -u jowbester` mit einem Token (*Settings → Developer settings → Personal access tokens*,
> Recht `read:packages`) als Passwort.

## 4. Einrichten

1. Im Browser `http://<IP-des-Containers>:8080` öffnen.
2. Beim ersten Aufruf legst du dein Konto an (Verwaltungsrechte).
3. *Einstellungen → Benutzer → Benutzer anlegen*: Konto für deine Frau.
4. **Bisherige Daten übernehmen – vor dem App-Update!** In der jetzigen Android-App
   *Einstellungen → Sicherung → Exportieren*. Die neue App-Version arbeitet nur noch mit dem Server
   und zeigt die alten Daten auf dem Handy nicht mehr an. Die ZIP-Datei dann im Browser unter
   *Einstellungen → ZIP einlesen* hochladen (oder nach dem Update in der App unter *Einstellungen → ZIP einlesen*).
   Rezepte werden gemeinsam, Tagebuch, Ziele und eigene Lebensmittel landen bei der Person, die importiert –
   also mit deinem Konto einlesen.

## 5. HTTPS mit eigener Subdomain (empfohlen)

Ohne HTTPS geht alles, außer: Live-Barcode-Scanner (es bleibt das Foto vom Barcode), „Bildschirm bleibt an“
im Kochmodus und „Einfügen“ aus der Zwischenablage. Mit HTTPS fühlt sich die App auf dem iPhone wie eine echte App an.

Die Idee: `kochbuch.deine-domain.de` zeigt auf die **interne** IP. Von außen ist dadurch nichts erreichbar,
es wird kein Port im Router geöffnet, deine Mail ist nicht betroffen (die MX-Einträge bleiben unverändert).
Das Zertifikat holt der Proxy per **DNS-Challenge** bei Let's Encrypt.

1. Beim Domain-Anbieter einen DNS-Eintrag anlegen: Typ **A**, Name `kochbuch`, Wert `192.168.178.50`
   (die IP des Containers).
2. Fritzbox: *Heimnetz → Netzwerk → Netzwerkeinstellungen → DNS-Rebind-Schutz* → `kochbuch.deine-domain.de` eintragen.
   (Sonst blockiert die Fritzbox Namen, die auf interne Adressen zeigen.)
3. `http://<IP>:81` öffnen (Nginx Proxy Manager, steht schon in der `compose.yaml`).
   Erste Anmeldung: `admin@example.com` / `changeme`, danach eigene Daten setzen.
4. *SSL Certificates → Add → Let's Encrypt*: Domain `kochbuch.deine-domain.de`, **Use a DNS Challenge**,
   deinen Domain-Anbieter auswählen und dessen API-Zugangsdaten eintragen.
5. *Hosts → Proxy Hosts → Add*: Domain `kochbuch.deine-domain.de`, Forward `kochbuch` Port `8080`,
   **Websockets Support** an; Tab *SSL*: das Zertifikat wählen, *Force SSL* an.
6. Ab jetzt: `https://kochbuch.deine-domain.de`.

## 6. Auf dem iPhone

Safari → `https://kochbuch.deine-domain.de` → anmelden → *Teilen → Zum Home-Bildschirm*.
Unter *Einstellungen → Safari-Lesezeichen & Sammeln* stehen zwei Lesezeichen:
„Ins Kochbuch“ importiert das gerade geöffnete Rezept, „Rezepte sammeln“ holt alle Rezepte einer Seite
(z. B. aus dem Chefkoch-Kochbuch) auf einmal.

## 7. Android-App

Die App ist ab Version 1.0 ein reiner Client: Sie speichert nichts mehr selbst, sondern zeigt die Daten vom Server.

1. Vorher die Sicherung exportieren (siehe Schritt 4), dann das Update über Obtainium installieren.
2. Beim Start Serveradresse eingeben, z. B. `http://192.168.178.50:8080` oder `https://kochbuch.deine-domain.de`,
   dazu Name und Passwort deines Kontos.
3. Änderungen erscheinen sofort auf allen Geräten (auch in der Weboberfläche), ohne neu zu laden.

Texterkennung von Fotos, Barcode-Scanner und der Chefkoch-Sammler laufen weiter auf dem Handy; Link-Import,
KI-Erkennung, PDFs und Sammel-Import erledigt der Server. Ohne WLAN zu Hause zeigt die App einen Hinweis
„Keine Verbindung“.

## 8. Home Assistant

Der Server schickt jeden Abend um **23:30 Uhr** die Tagessummen jeder Person per MQTT an Home Assistant:
kcal, Eiweiß, Kohlenhydrate und Fett. Mit „Jetzt senden“ geht es auch sofort (Stand: bis jetzt heute Eingetragenes).

1. In Home Assistant das Add-on **Mosquitto broker** installieren und starten
   (*Einstellungen → Add-ons → Add-on-Store*). Die **MQTT**-Integration schlägt Home Assistant danach selbst vor.
2. Einen Benutzer für das Kochbuch anlegen, z. B. `kochbuch` (*Einstellungen → Personen → Benutzer*).
   Der Mosquitto-Broker akzeptiert Home-Assistant-Benutzer als MQTT-Login.
3. Im Kochbuch mit einem Verwaltungs-Konto: *Einstellungen → Home Assistant (MQTT)*
   - Broker-Adresse: IP von Home Assistant, z. B. `192.168.178.20` (Port 1883 wird ergänzt; mit TLS: `mqtts://…`)
   - Benutzername und Passwort aus Schritt 2
   - „Täglich um 23:30 Uhr senden“ einschalten, **Speichern**, dann einmal **Jetzt senden**
4. In Home Assistant erscheint je Person ein Gerät **Kochbuch Nils**, **Kochbuch Anna** … mit den Sensoren
   Kalorien (kcal), Eiweiß, Kohlenhydrate und Fett (g), z. B. `sensor.kochbuch_nils_kalorien`.
   Der Kalorien-Sensor hat zusätzlich die Attribute `date` (Tag der Werte) und `goal_kcal` (Tagesziel).

Die Werte bleiben stehen, bis zum nächsten Senden. Am Morgen zeigt der Sensor also noch den Vortag; `date` sagt, welcher Tag
es ist. Die Uhrzeit richtet sich nach `TZ` in der `compose.yaml` (Europe/Berlin). Wird eine Person gelöscht, verschwinden ihre
Sensoren beim nächsten Senden. Ob das Senden geklappt hat, steht in den Einstellungen unter dem Abschnitt.

| MQTT-Thema | Inhalt |
|---|---|
| `kochbuch/person_<id>/state` | `{"date":"2026-12-21","kcal":1834,"protein":95.3,"carbs":180.2,"fat":60.1,"goal_kcal":2000}` |
| `homeassistant/sensor/kochbuch_<id>/<wert>/config` | MQTT-Discovery für Home Assistant |

Alle Nachrichten werden gespeichert (retained) gesendet, damit Home Assistant die Werte auch nach einem Neustart kennt.

## Pflege

- **Update:** `cd /opt/kochbuch && docker compose pull && docker compose up -d`
- **Sicherung:** in Proxmox *Datacenter → Backup* einen Zeitplan für den Container anlegen. Zusätzlich
  jederzeit in der App *Einstellungen → Exportieren* (ZIP mit allen Rezepten und Fotos).
- **Logs:** `docker logs kochbuch`
- **Passwort vergessen:** eine andere Person mit Verwaltungsrechten setzt es unter *Einstellungen → Benutzer* neu.

## Technik

| | |
|---|---|
| Daten | SQLite und Fotos im Docker-Volume `kochbuch-daten` (`/data` im Container) |
| Port | 8080 (Umgebungsvariable `PORT`) |
| Texterkennung | Tesseract (Deutsch + Englisch), Fotos werden auf dem Server ausgelesen |
| KI-Erkennung | optional, eigener API-Schlüssel pro Person (Einstellungen) |
| Home Assistant | MQTT, täglich 23:30 Uhr und auf Knopfdruck (Einstellungen, nur Verwaltung) |
| Lokal bauen | `docker build -t kochbuch .` im Repository |
