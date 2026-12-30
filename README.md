# TickReel

[![GitHub Releases](https://img.shields.io/github/v/release/tep3i-dev/TickReel?label=GitHub%20Releases)](https://github.com/tep3i-dev/TickReel/releases)

**English** | [日本語](README.ja.md)

A Fabric mod that pauses Minecraft's ticks so you can **step redstone circuits forward and backward, one tick at a time**. Singleplayer only.

See at a glance which blocks changed and in what order, how long until each scheduled tick fires, and which pistons should have moved but didn't (quasi-connectivity).

https://github.com/user-attachments/assets/b759fb0f-22b1-4357-b4cf-2d9c9a54f547

Circuit: SacredRedstone's 3x3 piston door ([original video](https://www.youtube.com/watch?v=rH34dMlb1Q8), [how it works](docs/study/smallest-3x3.md) in Japanese)

## Features

![TickReel in action on a 3x3 piston door with nine colored door blocks, partway through opening: the middle column is being pushed down by the piston above it, the changed blocks are boxed and numbered in order, countdowns such as "in 1" sit on the circuit, the tick's events are at the bottom left, and the playback bar is at the bottom right](docs/images/overview_en.png)

- **Step and rewind**: Pause the world and move one tick forward or back. You can still walk around while it is paused
- **Play and reverse**: Replay the recording as often as you like at 0.25 to 20 ticks per second. Even random ticks turn out the same every time
- **Look back**: TickReel also records while the game runs normally, so you can rewind to something that just happened
- **Event list**: Shows everything that happened within a tick, in order
- **World overlays**: Draws the order of changes, signal direction and more on top of the circuit ([eight kinds](#world-overlays))
- **Redo from here**: Discard the recording after the current point and let the game compute it again, for example after changing the circuit

## Installation

Requirements (TickReel 1.0.0):

| | Required | Built with |
| --- | --- | --- |
| Minecraft (Java Edition) | 26.4.1 | 26.4.1 |
| [Fabric Loader](https://fabricmc.net/) | 0.20.1 or newer | 0.20.1 |
| [Fabric API](https://modrinth.com/mod/fabric-api) | for Minecraft 26.4.1 | 0.170.0+26.4.1 |
| Java | 25 or newer | 25 |
| (Optional) [Mod Menu](https://modrinth.com/mod/modmenu), to open the settings from the mod list | for Minecraft 26.4.1 | 22.0.0-rc.3 |

Forge and NeoForge are not supported.

1. Download the jar for your Minecraft version from [Releases](https://github.com/tep3i-dev/TickReel/releases) (for example, `tickreel-fabric-mc26.4.1-1.0.0.jar`)
2. Put it in your `.minecraft/mods` folder together with Fabric API, and start the game

## How to use

> **Back up any world you care about before using TickReel.** Rewinding changes the blocks and container contents in your actual world.
>
> - Your inventory and dropped items are not rewound, so items can be duplicated or lost
> - If you close the world while rewound, it is saved in that state. The recording is lost, so you cannot step forward to the later ticks after reopening it

1. Open a singleplayer world with cheats allowed
2. Press **M** to pause. The playback bar appears at the bottom right
3. Press **.** (period) to step one tick forward and **,** (comma) to step one tick back
4. Press **]** to play and **[** to play in reverse. Press again to pause
5. Press **M** again to resume normal ticking

Hold **Left Alt** to use the playback bar with the mouse.

If you get lost, press **I** for the cheat sheet. It explains the buttons, your current keys and the overlays.

![The "Controls" page of the cheat sheet: notes with the current keys sit to the left of the playback bar at the bottom right, tags explain the order numbers and the countdowns on the circuit and the event log at the bottom left, with the page buttons at the top left and "Change keys" and "Close" at the top right](docs/images/cheatsheet_en.png)

### Keys

| Key | Action |
|---|---|
| M | Pause / resume |
| . / , | Step 1 tick forward / back (Shift for 10) |
| ] / [ | Play / play in reverse (press again to pause) |
| = / - | Faster / slower playback |
| Home / End | Go to the oldest / latest record |
| N | Open the "Jump to tick" screen |
| Shift+B | Redo from here |
| Left Alt | Hold to use the playback bar with the mouse (can be changed to a toggle) |
| Alt+1–8 | Toggle world overlays |
| I | Open / close the cheat sheet |
| K | Open the settings screen |

You can rebind them on the "Keys" tab of the settings screen or in Minecraft's Key Binds screen. The pictures were taken with a Japanese keyboard layout: `@`, `[` and `^` there are the `[`, `]` and `=` keys in this table.

## World overlays

Toggle them with the playback bar's buttons or Alt+number. "Updates" and "Facing" start switched off.

| Alt+ | Overlay | What it shows |
|---|---|---|
| 1 | **Power** (red) | Wire signal strength, and which blocks give or receive power |
| 2 | **Direction** (yellow) | Which way the signal is flowing right now |
| 3 | **Order** | The blocks that changed this tick, numbered in order (①②③…) |
| 4 | **Updates** (orange, purple, blue) | Where neighbor and shape updates came from and went, and block events |
| 5 | **Wait** | Ticks left until a scheduled tick fires ("in n") |
| 6 | **Random** (green) | Blocks changed by a random tick |
| 7 | **BUD** (orange) | Pistons, dispensers and droppers whose power and state disagree (QC for quasi-connectivity) |
| 8 | **Facing** (pink) | Which way components face, and the delay of repeaters and the like |

The arrows of Direction, Updates and Facing have different shapes, so you can tell them apart.

![Animation: the lever of a 2x2 piston door is switched on and ticks are stepped while the overlays change. "Direction" shows rows of yellow chevrons (›››) running along the wires towards the pistons on both sides, "Updates" shows dotted arrows (a dot, a dashed line and a small head) and blue block-event rings, and "Facing" shows thick pink block arrows pointing from the four pistons to the door](docs/images/arrows_en.gif)

### How to read the symbols

The "Overlays" page of the cheat sheet explains these in the game, too.

![The "Overlays" page of the cheat sheet: Power, Direction, Order, Updates, Wait, Random, BUD and Facing, each with its number, a simple picture of a block and a short description, and the playback bar at the bottom right](docs/images/cheatsheet_modes_en.png)

#### Power

- Wires show their strength on a red plate. Parts that output power (repeaters, torches, levers and so on) read like ⚡15
- Powered blocks read S15 (strongly powered) or W15 (weakly powered)
- Parts that react to power, such as pistons, lamps and doors, read PWR

#### Direction

- Rows of chevrons (›››) point where the signal is going
- Parts that output in every direction, such as torches and levers, get a ring

![Power and Direction on a closed 2x2 piston door: wire strengths and red plates, rows of yellow chevrons on them running from the lever towards the pistons on both sides, PWR on all four pistons, and S15 on the block under the lever](docs/images/power_en.png)

#### Updates

- Dotted arrows run from a dot at the source to the block the update reached: orange for neighbor updates (NC), purple for shape updates (PP)
- Thick arrows changed something. Thin, faint ones arrived and did nothing
- Blue rings are block events

![Updates on a 2x2 piston door in the tick the lever was switched off: orange neighbor updates, each a dot at the source with a dashed line and a small head, run along the wires, with purple shape updates and blue block-event rings on the pistons](docs/images/flow_en.png)

#### Facing

- Thick block arrows point to the side a component outputs, pushes or ejects items to, whether or not it is powered
- Observers also get a ring and a dot on the face they watch. Components facing up or down are labelled UP or DOWN
- Repeaters, comparators and observers show their delay, such as "4t". t is a game tick, and one repeater step is 2t

#### Event list

- Neighbor and shape updates are numerous, so they are grouped at the end, with the ones that changed something first. Use `/treel events updates` to see all of them

## Settings

Press **K** or click **⚙** on the playback bar. You can also open the settings from [Mod Menu](https://modrinth.com/mod/modmenu). The game keeps running while they are open.

### All settings

"Reset to defaults" resets only the tab you are on.

#### Recording

![The Recording tab of the settings screen: fields for the radius, the history length and the memory limit](docs/images/settings_en.png)

| Setting | Range | Default |
|---|---|---|
| Radius | 1–32 chunks | 4 |
| Length | 1–72000 ticks | 600 (30 seconds) |
| Memory limit | 1–16384 MB | 256 (the oldest records are dropped beyond it) |

- Changes are **applied with "Done"**; Esc cancels. A value outside the range turns red and is clamped when applied
- Changing these inside a world requires cheats to be allowed. Values changed on the title screen take effect the next time you join a world

#### Display

![The Display tab: bar position, smaller bar, event log, mouse control and the display mode switches](docs/images/settings_view_en.png)

- Changes the bar's position and size, the event list, mouse control and the world overlays. These take effect as soon as you click them
- With mouse control set to "Toggle", each press of Left Alt opens or closes it (Esc also closes it)

#### Keys

![The Keys tab: each action with a button for its current key and a reset button](docs/images/settings_keys_en.png)

- Click a button, then press the key or mouse button to assign. Esc clears it
- A key shared with another action turns red and names that action
- Names of symbol keys depend on your keyboard layout (the picture shows a Japanese layout)

Settings are saved to `.minecraft/config/tickreel.json`, and keys to Minecraft's `options.txt`.

## Commands

You can also use `/treel` (alias `/tickreel`). Requires cheats to be allowed.

| Command | Action |
|---|---|
| `/treel freeze` | Pause / resume |
| `/treel step [n]` / `/treel back [n]` | Step n ticks forward / back (1 if omitted) |
| `/treel play` / `/treel reverse` / `/treel pause` | Play / play in reverse / pause |
| `/treel speed [0.25–20]` | Playback speed (ticks per second) |
| `/treel seek <tick>` | Move to that tick |
| `/treel branch` | Redo from here |
| `/treel events` | Print the current tick's events in chat |
| `/treel events updates` | Print all of the current tick's neighbor and shape updates in chat |
| `/treel config` | Show the settings |
| `/treel config radius <n>` | Recording radius in chunks (default 4, max 32) |
| `/treel config history <n>` | Recording length in ticks (default 600 = 30 seconds) |
| `/treel config memory <MB>` | Memory limit for the record (default 256 MB; the oldest records are dropped beyond it) |
| `/treel config corner <tl\|tr\|bl\|br>` | Corner for the playback bar (default: bottom right, br) |

## Limitations

- **Singleplayer only**. Nothing is recorded on multiplayer servers
- Only **blocks** are rewound (their states, container contents and scheduled ticks). Entities such as mobs, items and minecarts are not
- Only the loaded area around the player is recorded
- Pausing stops the whole world. You cannot pause just part of it

## Development

<details>
<summary>Building, testing and retaking the images</summary>

- Based on FabricMC/fabric-example-mod (26.4 branch)
- Builds with JDK 25 (`gradle/gradle-daemon-jvm.properties` runs Gradle on Java 25)
- Run: `./gradlew runClient`
- Build: `./gradlew build` → `build/libs/tickreel-fabric-mc<Minecraft version>-<mod version>.jar` (a compatibility table, `COMPATIBILITY.md`, is written next to it)
- Automated in-game tests: `./gradlew runClientGameTest` (everything except the screenshot runs). Pick tests by name with `-Pgametest=MovingPiston` (comma-separated for several)
- Retaking the images: `./gradlew runClientGameTest -Pgametest=shots`. The PNGs go to `build/run/clientGameTest/screenshots/`; copy `readme_*.png` to `docs/images/` and `study_*.png` to `docs/images/study/`, dropping the `readme_` / `study_` prefix
- Retaking the GIFs: run `./gradlew runClientGameTest -Pgametest=ReadmeClipShot`, then `bash docs/make-gifs.sh` (needs ffmpeg). It writes `arrows_*.gif` to `docs/images/`
- Retaking the video: run `./gradlew runClientGameTest -Pgametest=ReadmeVideoShot`, then `bash docs/make-video.sh` (needs ffmpeg). It writes 60fps `tickreel_*.mp4` to `build/video/`. The videos are not kept in the repository: attach them in the body of a GitHub issue and paste the resulting URLs at the top of the READMEs
- UI reference: `docs/ui-mock.html` (a prototype you can open in a browser, in Japanese)

</details>

## ♡ Support

TickReel is free and open source. If you like it, you can support it here.
Every feature is available to everyone, whether or not you support it.

- **GitHub Sponsors**: … coming soon

## License

- Code and images of this mod: MIT License ([LICENSE](LICENSE), Copyright (c) 2026 tep3i-dev)
- This is an unofficial mod. It is not an official Minecraft product, and it is not approved by or associated with Mojang or Microsoft
- Minecraft textures and other game assets visible in the screenshots are not covered by the MIT License (they belong to Mojang and Microsoft)
- Bundled font: the text on the settings screen is drawn with [PixelMplus 10](http://itouhiro.hatenablog.com/entry/20130602/font) (PixelMplus by the M+ FONTS PROJECT), converted to a bitmap font. It is under the M+ FONT LICENSE (free to use, no warranty), not the MIT License. The license texts are in `assets/tickreel/font/`
