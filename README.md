# SkyTrack

Ghost profit tracker for Hypixel SkyBlock (Fabric, Minecraft 26.3).

- Profit per hour, drops, kills, Magic Find, Combat and pet XP in The Mist
- Live Bazaar and NPC prices, with Bazaar tax
- Movable HUD: drag to move, mouse wheel to resize
- Timers for God Potion and Booster Cookie
- What the pet gains in value through XP
- Forge Flipper: profit of all forge recipes, with the real forge time while Kinetic of the Gemstone
  Gauntlet is running
- Forge shopping list: pick 1 to 7 slots, click a material to copy the amount and open the Bazaar
- Boxes around ghosts in line of sight, colored by health
- Hit feedback: marks and sounds at the crosshair for hits, crits, abilities and kills, with kill streak and own .wav files

## Commands

- `/st` or `/skytrack` opens the settings; all commands work with both
- `/skytrack goal 500m` (or `1.5b`) sets a coin goal, `/skytrack goal off` removes it
- `/skytrack hud`, `/skytrack reset`, `/skytrack pause`

## Install

Put the jar from [`release`](release) into the `mods` folder. Fabric API is required.

## Updates

SkyTrack looks at `release/latest.json` when the game starts. A newer version is downloaded, checked
against its SHA-256 and installed when the game closes. Turn it off in the settings under "Auto Update".

To publish a version: add `release/skytrack-<version>.jar`, then update `version` and `sha256` in
`release/latest.json`.

The bundled Poppins font is licensed under the SIL Open Font License, see
`src/main/resources/assets/skytrack/font/OFL.txt`.

## Data

- Bazaar and NPC prices: public Hypixel API, every 30 seconds
- Auction prices: [EliteSkyblock](https://eliteskyblock.com), every 2 minutes and only while needed
- Forge recipes: [NotEnoughUpdates-REPO](https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO), MIT license,
  see `src/main/resources/assets/skytrack/forge-LICENSE.txt`
