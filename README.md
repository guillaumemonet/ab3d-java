# Alien Breed 3D, in Java

*[Version française](README_fr.md)*

The Amiga game **Alien Breed 3D** (Team17 / Ocean, 1995) in Java, for PC and Android, run **from the original game files**.
The repository contains no game data.

The engine follows, routine by routine, the source code Team17 released in 1997 (see
[Origin of the sources](#origin-of-the-sources)): the same game logic, the same integer arithmetic, the same
drawing order. The picture is computed by the engine itself; the [amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit)
window (LWJGL) shows it, in step with the screen at 50 frames a second, and reads the keyboard.

## Screenshots

| | |
|---|---|
| ![The menu](docs/images/menu.png) | ![Level 1](docs/images/level_a.png) |
| ![Level 3](docs/images/level_c.png) | ![Level 4](docs/images/level_d.png) |
| ![The menu on Android](docs/images/android_menu.png) | ![Level 1 on Android, with the touch pad](docs/images/android_game.png) |

*These pictures are taken from this port running. The name, title, graphics and all original elements of Alien
Breed 3D remain the property of their respective authors and rights holders (Team17).*

## Playing

Download the latest version from the [Releases](../../releases) page:

- **PC (Windows)**: `AlienBreed3D-<version>-windows-x64.zip`, unzip it and run `AlienBreed3D\AlienBreed3D.exe`;
  Java is included.
- **Android**: `AlienBreed3D-<version>-android.apk`, to install (Android 8.0 or later).

The disks are not included: at the first start the program offers to import them (see [Game data](#game-data)).

## Buying the game

*Alien Breed 3D* is on sale again from Team17 in the **Alien Breed 35th Anniversary Collection** (2026):
[Steam page](https://store.steampowered.com/app/4870460/Alien_Breed_35th_Anniversary_Collection/).

**Compatibility with this port is not verified.** The port needs the images of the original Amiga disks (SPS
0624, see below). It is not known whether the collection provides them in a usable form (`.adf` or `.ipf` files
identical to the original disks), or whether the game only runs there in its own emulator. Buying the collection
supports the rights holders and gives you the right to play the game, but does not guarantee that this port will
run. Second-hand original disks work too.

## Game data

The port needs the **two disks of the original release**, which you must own. It is developed and tested on
**IPF** images of the unmodified original disks (the Software Preservation Society's preservation format); ADF
images taken from the same disks work too. Modified or cracked versions are not supported.

| Disk | SPS number | IPF file | Release |
|---|---|---|---|
| Disk 1 (volume `ab3d1`, the program) | SPS 0624 | `AlienBreed3D_Disk1of2.ipf` | 1995, Team17 / Ocean, AGA |
| Disk 2 (volume `ab3d2`, the levels) | SPS 0624 | `AlienBreed3D_Disk2of2.ipf` | 1995, Team17 / Ocean, AGA |

Images can be given as `.ipf`, `.adf`, `.adz` or `.zip`: they are recognised by their content, whatever their
name. At start-up the [amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit) launcher looks for them
in `-Dab3d.adf=<folder>`, `~/.amiga-ports/ab3d/adf`, `./adf` and `../adf`; if they are not there it offers to
**import** them. The port never downloads the game.

Nothing is extracted to disk: the disks are read in memory. They hold the sixteen levels, the sounds, sprites,
textures and title screen; the rest (palettes, font, 3D models, weapon tables…) is read from the program on disk
1, at the places listed in `src/main/resources/ab3d/abd-pk.properties`.

## Build and run

```
./gradlew run                      # PC; disks in ../adf, ~/.amiga-ports/ab3d/adf, or -Dab3d.adf=<folder>
./gradlew release                  # PC: build/release/AlienBreed3D-<version>-windows-x64.zip, Java included
./gradlew -p android assembleDebug # Android (Android SDK: ANDROID_HOME or android/local.properties)
```

Java 21; the Android SDK for the Android version. The start-up screen, disk reading, import and the window come from
[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit). In the window: **F11** (or Alt+Enter) for
full screen, **F12** to change the rendering (sharp, smooth, scanlines, CRT).

Launch options:

| Option | Effect |
|---|---|
| `-Dab3d.res=N` (1 to 12) | view detail: 1 gives the original picture (96×80), 6 the default extended mode (576×480) |
| `-Dab3d.pace=N` (1 to 15) | fiftieths of a second between two passes of the game loop (3 by default) |

## Manual

### The goal

You are a marine dropped into an overrun base. Each level ends when you reach **the exit room**; there is no
other condition, and no number of enemies to kill. The next level gives a **password**, written on the PASSWORD
line of the menu; dying earns nothing.

### The menu

- **PLAY GAME** starts the current level.
- **PASSWORD**: type a password to carry on further in.
- **CONTROL OPTIONS**: change the keys.
- **GRAPHICS**: **EXTENDED** (a view six times finer) or **ORIGINAL** (the original picture, pixel for pixel). The
  choice is kept, and the game plays exactly the same either way.

### Controls

These are the original game's keys, which can be changed in CONTROL OPTIONS.

| Key | Action |
|---|---|
| ← → arrows | turn |
| ↑ ↓ arrows | forward, back |
| `.` `/` | sidestep |
| Right Shift | run |
| Right Alt | fire |
| Space | open a door, call a lift, use a switch |
| `D` | crouch |
| `L` | look behind |
| `1` to `5` | choose a weapon |

On Android, and with a gamepad on PC:

| Button | Action |
|---|---|
| D-pad or stick | forward, back, turn |
| FIRE (A) | fire |
| OPEN (B) | open a door, call a lift, use a switch |
| GUN (X) | next weapon |
| RUN (Y) | run |
| L, R | sidestep |
| PAUSE (Start) | pause |
| MENU (Select) | leave the level |

In the menu, the D-pad picks a line and FIRE confirms it. The password is typed on a keyboard.

The marine has momentum: they speed up, slide a little when stopping, and turn with a slight lag.

### Doors

The levels have two kinds of door:

- **automatic doors** open as soon as you walk into them;
- **the others** open with **Space**, while you stand **against** the door. You must be pushing into it, or
  have just been: pressing Space one step away does nothing.

Some doors are **locked**: they open only once the right **key** has been picked up, or the right **switch**
used (Space, right next to the switch). The icons of the keys you hold light up on the panel. **Lifts** are
called and ridden the same way as doors.

### Weapons

| Key | Weapon |
|---|---|
| `1` | pulse rifle |
| `2` | shotgun |
| `3` | plasma gun |
| `4` | grenade launcher |
| `5` | rocket launcher |

Weapons and their ammunition are picked up in the levels. Vertical aim is automatic: the shot rises or falls
towards the enemy in front of you. Grenades and rockets explode, and their blast hurts whatever it reaches;
barrels explode too when shot.

### The panel

It shows your energy, the ammunition of the weapon in hand, and the keys. Medikits give back energy, clips give
ammunition.

### Enemies

Aliens, mutant marines, flying creatures, worms, trees that sow eyeballs, burning gas pipes, a robot… An enemy
that has not seen you yet prowls; once it spots you it chases, bites or shoots. Walls and steps block their
sight as well as their shots.

## How the code is organised

The game code (`src/main/java/ab3d`) follows the layout of the original sources: one class per routine or per
source file, named after the routine it carries over, and written as plain Java (no registers, no processor
emulation).

| Package | Contents | Matching original sources |
|---|---|---|
| `ab3d` | `Ab3dGame`: main loop, the fiftieth-of-a-second interrupt, hook-up to the kit's window | `jg.s`, `plr1control.s` |
| `ab3d.data` | reading the disks and the data: levels (`Level`, `Zone`, `FloorLine`, `ZoneGraph`), textures, sprites, 3D models, sounds, modules, menus, program tables | `loadlevel.s`, `loadfromdisk.s`, `wallchunk.s`, `controlloop.s`, `defs.s` |
| `ab3d.engine` | the engine: drawing (`WallDraw`, `FloorDraw`, `BitMapObj`, `PolyObj`, `PointRotation`, `OrderZones`), movement and collision (`MoveObject`, `Collision`), objects and enemies (`ObjectHandler`, `Enemy`, `AlienControl`, `Robot`, `Bullets`, `PlayerShot`), doors, lifts, switches, lights, sound | `objectmove`, `orderzones`, `aliencontrol.s`, `normalalien.s`, `robot.s`, `halfworm.s`, `tree.s`, `bigredthing.s`, `playershoot.s`, `anims`, the drawing file included by `jg.s` |
| `ab3d.game` | the player and the game: `Player` (controls, momentum), `Shell` and `OptionScreen` (menu), `Password`, `Hud` (panel), `ModPlayer` (music) | `plr1control.s`, `controlloop.s`, `titlecop.s`, `jg.s` |
| `ab3d.render` | turning the engine's picture into the screen image | `chunkyconvert.s` |
| `ab3d.desktop` (`src/desktop`) | PC start-up: the kit's launcher, LWJGL window, keyboard, sound | — |
| `ab3d.android` (`android/`) | Android app: the kit's game screen, touch pad, sound | — |

`HdView`, in `ab3d.engine`, computes the extended-mode view from the same geometry as the original drawing; in
ORIGINAL mode the original routines draw.

The game's tables (weapon data, animations, keys, level names, palettes…) are not copied into the repository:
they are read from the program on the player's disk.

## Origin of the sources

The source code of Alien Breed 3D (68000 assembly, written by Andy Clitheroe at Team17) was released by Team17 in
**March 1997** on the cover CD of **Amiga Format** magazine (AFCD11, issue 95), inside the source archive of
*Alien Breed 3D II*. The text that came with the CD described it so: *"the code's freeware […] the only thing you
can't do with it is release your own commercial game based on this code"*.

These sources were later taken up by John Girvin (AB3D-RTG), then gathered in the
[mheyer32/ab3d-rtg](https://github.com/mheyer32/ab3d-rtg) repository, which declares no licence. That tree was the
reference; the port follows the main program `jg.s` and the files it includes. The original source code is not
included in this repository.

Where the released sources and the game sold on disk disagree (a few tables, the credits screen), the port
follows the game as sold, which it reads from the player's disk.

## What is missing

Two-player mode, and the big alien (`biguglyalien.s`), present in the sources but brought in by no level. The
background music does not play, as in the original game; only the end-of-level jingles sound.

## Legal Notice & Game Assets

### Independent Engine Implementation

This project is an independent reimplementation of the *Alien Breed 3D* engine, designed to reproduce the
original game's behaviour on modern platforms.

The engine was written from the original source code released by Team17 (see
[Origin of the sources](#origin-of-the-sources)). That source code is not included in this repository, and the
port neither includes nor redistributes the original game's executables.

### Rights holders

The holders of the rights were researched in December 2026 (this is not legal advice):

- *Alien Breed 3D* was developed by **Team17 Software Limited** and published in 1995 by **Ocean Software**; the
  terms of the publishing contract are not public.
- The Team17 company is now **Team 17 Digital Limited** (Companies House no. 02621976), a subsidiary of
  **everplay group plc** (formerly Team17 Group plc). It holds the *Alien Breed* trade mark and republishes the
  game in 2026 in the *Alien Breed 35th Anniversary Collection*: it is the likely holder of the rights to the game.
- No sign was found of any right kept by Ocean or its successors (Infogrames, Atari).
- The 1997 Amiga Format text allows non-commercial use of the code, but it was written by the magazine's staff
  and says nothing of the game data; this project does not rely on it alone.

A request for permission for this non-commercial port, which carries no game data, is to be sent to Team 17
Digital Limited; this README will be updated with its answer. Until then, any request for removal will be
honoured without argument.

### Original Game Files

This project requires files from the original game in order to run.

**The original game files are not included in this project.**

Each user must obtain and supply their own game files from a legally authorised source. Before downloading or
using this engine, the user must confirm that they own a legally obtained copy of the original game.

The port is developed and tested only on preservation images of the unmodified original release (Software
Preservation Society IPF images, with their official SPS number). It relies on no cracked or modified version of
the game, and does not support them.

Neither the repository nor the PC and Android packages contain game data, and the port never downloads it. The tables the
original program contained are read from the player's disk; the repository records only their position
(`abd-pk.properties`), without any of their bytes.

Eloane Studio does not host, distribute or provide unauthorised copies of copyrighted game data.

### Screenshots

The screenshots in this README are taken from this port running, only to illustrate the project. The name,
title, graphics and all original elements of the game shown in them remain the property of their respective
authors and rights holders.

### Copyright & Trademarks

The names, trademarks, graphics, music and other proprietary elements of *Alien Breed 3D* remain the property of
their respective holders (Team17).

This project is an independent and unofficial implementation; it is not affiliated with, approved or endorsed by
the developers or publishers of the original game.

This project is strictly non-commercial. If a rights holder wishes it removed, simply open an *issue* or contact
the author.

### Preservation

This project aims to preserve the technical behaviour and playing experience of classic video games, while making
them accessible on modern systems.

The engine is provided for compatibility, preservation and educational purposes.

### License

The code of this repository is under the [MIT license](LICENSE). It covers neither the game data, which this
repository does not contain, nor the original source code it was written from, which stays with its rights holders
(see [Rights holders](#rights-holders)), nor the Eloane Studio name and logo: see
[branding/LICENSE.md](https://github.com/guillaumemonet/amiga-port-kit/blob/main/branding/LICENSE.md) in
amiga-port-kit. The libraries used by the port (amiga-port-kit, LWJGL) keep their own licenses.

## Credits

Original game: **Team17** (1995), Andy Clitheroe et al. Reference sources:
[mheyer32/ab3d-rtg](https://github.com/mheyer32/ab3d-rtg). Java version: **[Guillaume Monet](https://github.com/guillaumemonet)**,
[Eloane Studio](https://studio.eloane.fr/). Start-up screen and data reading:
[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit).
