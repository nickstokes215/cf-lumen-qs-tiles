# CF.lumen QS Tiles

[Русский](README.md)

Two Quick Settings tiles for CF.lumen on Android. There is no interface of its own, and no icon in the app list either. The package is free and installed by hand.

CF.lumen (`eu.chainfire.lumen`) is a separate app by Chainfire. It has not been updated for a long time and has been abandoned for years, but it still works. I use it all the time. Modes have to be switched with buttons in the notification shade, and that is awkward. I wanted the same thing, only faster, straight from Quick Settings. That is why this package exists: two tiles, and no extra screens.

The original CF.lumen app: [Google Play](https://play.google.com/store/apps/details?id=eu.chainfire.lumen), [4PDA](https://4pda.to/forum/index.php?showtopic=592594), [XDA-Developers](https://xdaforums.com/t/app-5-0-2020-12-22-cf-lumen-v3-74.2711912/).

Root access is required (SuperSU, Magisk, KernelSU, APatch). Without it the tiles cannot read CF.lumen’s settings and cannot send the command that changes them. The notification listener, which is how a tile presses Disable, Enable, Sleep and Wake, is granted with root as well.

Source: [repository](https://github.com/nickstokes215/cf-lumen-qs-tiles). Build: [release 1.00](https://github.com/nickstokes215/cf-lumen-qs-tiles/releases/tag/1.00).

## Tiles

A tile’s title does not change. The line under it does. On OxygenOS, changing the title removes the tile from the shade.

| Tile | Short press | Long press |
|---|---|---|
| Screen. A sun, a crescent with stars, or a sun with a moon | Night or day | Automatic mode |
| CF.lumen, a thick crescent | Pause for 60 minutes. If it says «Выкл.» — turn the filter back on | Switch the filter off entirely. Press again to turn it back on |

Night is the red filter. Day is a warm 2700 K tint, not automatic mode: at night, automatic mode turns the red filter straight back on, so a short press looks as if it did nothing. Automatic mode is CF.lumen’s master mode Automatic. If the daytime filter is disabled there, the screen stays untinted until sunset. After sunset it uses the sundown temperature, and during sleep hours it uses red.

While the filter is on, a short press on «CF.lumen» presses the Disable button in the notification: a 60-minute pause, and the tile shows the minutes left. Another press ends the pause. The Enable button does not undo a full switch-off, so when the line says «Выкл.» a short press turns the last mode back on with its own command.

The command strings can be replaced with `/sdcard/lumen-qs.conf` without rebuilding. See `lumen-qs.conf.example`.

## Install

Android 7.0 or newer. Older systems have no Quick Settings tiles, so the requirement cannot go lower.

Install over a copy that is already there:

```bash
su -c pm install -r /sdcard/Download/cf-lumen-qs-tiles_1.00.apk
```

The version people see is 1.00. The internal build counter was not changed for this release: a phone rejects a package whose counter is lower than the one already installed. How the commands were found, and which mistakes not to repeat, is in `ЖУРНАЛ.md` (Russian). `discover-cf-lumen.sh` is kept: it once listed what CF.lumen contains. It is not part of the installed package.

The signature is a universal developer key, not a personal key and not a store key. Install by hand. The terms for the source are in [LICENSE](LICENSE). The English text is a translation; the Russian original is the one that counts. See [LICENSE.en.md](LICENSE.en.md).

## About

The Grok neural network was used for the build.

The idea of these two tiles, and what each one should do, is mine. I said what I wanted: night and day from the Screen tile, an hour’s pause and a full switch-off from the CF.lumen tile, with no interface of its own and no icon in the app list. From there, Grok carried the text, the code and the build.

CF.lumen does not document how another program should change the filter. From a listing taken off the phone, Grok worked out the notification buttons and the old commands: which one blanks the filter for 60 minutes, which one turns it back on, and which string switches it off entirely. It built a hidden package, put two tiles on it, and rewrote them several times. A short press stopped switching the filter off forever and became a pause that counts the minutes down. A long press became a full switch-off that can be undone. It redrew the day, night and automatic icons until the shade showed those, and not a stale picture it had remembered. The comments in the code, and the words on this page, are its work too.

What to keep was my decision. Root is required. Extra screens are not. This is not a Chainfire product and not a replacement for CF.lumen.
