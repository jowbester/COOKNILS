# Kochbuch

Eigene Android-App zum Sammeln und Organisieren von Kochrezepten – mit Server für den Heimserver und Weboberfläche fürs iPhone ([Anleitung](docs/SERVER.md)).

Ab Version 1.0 liegen alle Daten auf dem Kochbuch-Server: Rezepte, Wochenplan und Einkaufsliste sind gemeinsam, jede Person hat ihr eigenes Tracking. Die App und die Weboberfläche zeigen Änderungen sofort an.

## Funktionen

- **Kategorien**: Salat, Hauptgericht, Süßes, Soßen – frei erweiterbar, umbenennbar, sortierbar
- **Import per Link**: Chefkoch und alle Seiten mit schema.org-Rezeptdaten; im Browser einfach *Teilen → Kochbuch*
- **Foto-Scan**: Texterkennung auf dem Handy (offline, kostenlos) oder optional per KI mit eigenem API-Schlüssel (Anthropic, OpenRouter oder jede OpenAI-kompatible API)
- **Portionen umrechnen**: Mengen werden automatisch skaliert, auch bei gescannten Rezepten
- **Bring!**: offizieller Bring-Import für Web-Rezepte, Zutatenliste teilen für alle anderen
- **Kochmodus**: Display bleibt an; im Querformat links Zutaten, rechts Zubereitung
- **Nährwerte**: kcal, Eiweiß, Kohlenhydrate und Fett pro Portion – automatisch aus Chefkoch/schema.org, per KI oder aus Kochbuch-Text („450 kcal, 20 g E …“), selbst eintragbar oder aus den Zutaten berechnet (jede Zutat einem Lebensmittel aus [Open Food Facts](https://openfoodfacts.org) oder einem eigenen zuordnen)
- **Kalorien-Tracking** (Tab unten): Tagebuch mit Tagesziel für kcal und Makros (in %), Suche in eigenen Lebensmitteln und Open Food Facts, Barcode-Scanner (offline), Favoriten (per Stern merken – stehen oben in der Auswahl), Schnelleintrag, Rezepte anteilig eintragen („wie viel % hast du gegessen?“), Kalender mit Verlauf; Antippen eines Eintrags zeigt bei Produkten von Open Food Facts Nutri-Score, NOVA-Gruppe (Verarbeitungsgrad), gesättigte/ungesättigte Fettsäuren, Zucker, Ballaststoffe, Salz sowie Zutaten, Allergene und Zusatzstoffe; Produkte, die es bei Open Food Facts nicht gibt, kann die KI aus Fotos der Verpackung (vorne/hinten) komplett anlegen – Nährwerte, Zutaten, Allergene, NOVA-Einschätzung
- **Sicherung**: Export/Import als ZIP (recipes.json im schema.org-Format + Fotos, inkl. Tracking-Daten)

## Installation über Obtainium

1. [F-Droid](https://f-droid.org) installieren, darin **Obtainium** installieren
2. In Obtainium *App hinzufügen* → `https://github.com/jowbester/cooknils`
3. Obtainium installiert die neueste Version und meldet Updates

## Neue Version veröffentlichen

Neue Versionsnummer in `version.txt` eintragen und auf `main` pushen – die GitHub Action baut die signierte APK und veröffentlicht sie als Release `vX.Y.Z`.

Benötigte Repository-Secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Server und Weboberfläche

- `core/` – gemeinsame Logik (Zutaten, Nährwerte, Einkaufsliste) und das API-Format
- `server/` – Ktor-Server mit SQLite, Login, Importen und Texterkennung (`./gradlew -p server test`)
- `web/` – Weboberfläche (Svelte), wird ins Server-Image eingebaut (`npm run dev` mit laufendem Server auf Port 8080)
- `Dockerfile`, `deploy/compose.yaml` – Image und Start auf dem Heimserver, siehe [docs/SERVER.md](docs/SERVER.md)

Das Docker-Image baut die Action „Server“ bei jedem Push auf `main` nach `ghcr.io/jowbester/cooknils`.
