# Texture Hub (Fabric, Minecraft 26.4.1)

Client-Mod. Oeffnen: Button **"Texture Hub"** oben links im Hauptmenue und im Pausemenue.

## Funktionen
1. **Texturepacks entdecken & laden** - die meistgeladenen Resource Packs von Modrinth
   (Faithful, Bare Bones, Fresh Animations ...), Suche, Klick = Download + sofort aktiv.
2. **Pixel-Editor** - 16/32/64 px, Stift, Radierer, Fuellen, Pipette, Hex-Farbe, Palette,
   Undo. "Laden" holt eine vorhandene Textur (z.B. `diamond_sword`) als Vorlage.
   "Speichern" schreibt ins eigene Pack und laedt es sofort.
3. **Mixer** - Quelle (Vanilla oder ein installiertes Pack) waehlen, Linksklick auf eine
   Textur uebernimmt sie ins eigene Pack, Rechtsklick entfernt sie. "Alle gefilterten
   uebernehmen" kopiert viele auf einmal. Mit "Mix anwenden" wird neu geladen.

Das eigene Pack liegt in `.minecraft/resourcepacks/TextureHub_MeinPack`
(pack.mcmeta mit Resource-Pack-Format 104 fuer 26.4).

## Bauen
Voraussetzung: **JDK 25** (Gradle muss ebenfalls mit Java 25 laufen).
1. `gradle wrapper --gradle-version 9.9.4` (oder gradlew-Dateien aus der Fabric-Vorlage kopieren)
2. `./gradlew build`
3. `build/libs/texturehub-1.1.0+26.4.1.jar` in den `mods`-Ordner, dazu Fabric API 0.170.0+26.4.1.

26.x ist unobfuskiert: es gibt keine Yarn-Mappings mehr, der Code nutzt die Mojang-Namen.
Loom-Plugin: `net.fabricmc.fabric-loom`.

## Einfachster Weg zur fertigen Mod
- **Ohne Installation:** Projekt auf GitHub hochladen -> Reiter "Actions" -> "Mod bauen" -> "Run workflow".
  Danach unter "Artifacts" die fertige `texturehub-mod` (die .jar) herunterladen.
- **Lokal:** JDK 25 + Gradle 9.9.4 installieren, dann `build.bat` (Windows) oder `./build.sh` doppelklicken/ausfuehren.
- Die Datei `texturehub-1.1.0+26.4.1.jar` (nicht `-sources`) plus Fabric API in `.minecraft/mods`.
