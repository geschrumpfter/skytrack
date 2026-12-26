# SkyTrack

Ghost profit tracker for Hypixel SkyBlock (Fabric, Minecraft 26.3).

- Profit per hour, drops, kills, Magic Find, Combat and pet XP in The Mist
- Live Bazaar and NPC prices, with Bazaar tax
- Movable HUD: drag to move, mouse wheel to resize
- `/skytrack` opens the settings

## Install

Put the jar from [`release`](release) into the `mods` folder. Fabric API is required.

## Updates

SkyTrack looks at `release/latest.json` when the game starts. A newer version is downloaded, checked
against its SHA-256 and installed when the game closes. Turn it off in the settings under "Auto Update".

To publish a version: add `release/skytrack-<version>.jar`, then update `version` and `sha256` in
`release/latest.json`.

The bundled Poppins font is licensed under the SIL Open Font License, see
`src/main/resources/assets/skytrack/font/OFL.txt`.
