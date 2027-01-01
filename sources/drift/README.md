# Drift: a quiet home screen for Android TV

A minimal launcher for the **NVIDIA Shield (2019)** and **Chromecast with Google TV**, and the TV's screensaver too.
Aerial footage plays behind a big thin clock and one row of favourites. There are no ads, no recommendation rows and no profiles.

**New here? Start with [Getting started](https://andrewf13.github.io/Andrew-s-Playground/drift/).** It covers installing Drift, the Home button, the screensaver and music.

**[Download Drift 3.0 (APK, 400 KB)](https://andrewf13.github.io/Andrew-s-Playground/downloads/drift.apk)** for Android TV 9 or newer. There's no account. Each TV keeps its own settings.

![Drift's home screen](docs/screens/home.jpg)

| Other apps, one press down | Settings, beside the live view | The screensaver |
|---|---|---|
| ![Other apps](docs/screens/other-apps.jpg) | ![Settings](docs/screens/settings.jpg) | ![Screensaver](docs/screens/screensaver.jpg) |

## What it does

| | |
|---|---|
| **One shelf** | Your favourites, over the view. Starts as SmartTube, Kodi, Tuner and Qobuz, picked up automatically. Press Down and the other apps come up, ending with *All apps*, *Screensaver* and *Settings*. |
| **Drift as the screensaver** | When another app is left alone, the TV can show Drift's view, clock and song instead of another screensaver. See [Drift as the TV's screensaver](#drift-as-the-tvs-screensaver). |
| **Scenes** | Pick a mood in one press: Everything, Earth & sea, Cities, Space or Calm. *Custom* lets you tick themes (Nature, Sea & beaches, Cities, Space, Abstract, Fireplace) and sources (Apple, Amazon, Jetson Creative). One source failing never blanks the screen. |
| **Aerial background** | Aerial videos from Apple TV, Amazon and Jetson Creative, streamed without sound in 1080p (4K is an option). The place each clip was filmed shows top-right. |
| **Fade** | After 45 s with no input, everything except the clock, song and place fades away. The first button press only brings the screen back. It never launches anything. |
| **Network chip** | Ethernet or Wi‑Fi, plus a live round-trip time to 1.1.1.1, re-checked every 30 s while you're on the home screen. Green under 60 ms, amber above that or when there's no internet. |
| **Now playing** | Track, artist, album and album art (long names scroll) from Qobuz (or any player) under the clock, staying visible while the screen is faded. See [Now playing](#now-playing). |
| **OLED burn-in protection** | The clock and the top-right text move to a new spot every minute, much further once the screen has faded. Static text is also dimmed while faded, and a *Still* background swaps to a new frame every five minutes. |
| **Three clock fonts** | Modern (Roboto Thin), Geometric (Outfit) and Serif (Fraunces). See `docs/fonts.png`. |
| **Opens on a picture** | Drift keeps the last view it showed and opens on it while the video loads. |
| **TV inputs** | On TVs with HDMI inputs (e.g. a Sony Bravia), each source appears as a tile at the start of the apps row and in All apps, named as in the Source menu (e.g. *SHIELD, HDMI 1*). Unplugged inputs are dimmed. They can be favourited or hidden like apps. |
| **Screensaver button** | Fades to the view straight away, looking just as the screensaver does. |

### Remote controls

- **OK**: open the app.
- **Hold OK** (or **Menu** on the Shield remote): app options.
  - *Move*: reorder a favourite with ◀ ▶, then press OK.
  - *Add to / remove from favourites*.
  - *Hide* (not for favourites): removes the app from the home row and All apps. Hidden apps are listed under the **Hidden apps** tile at the end of All apps, where *Show again* brings them back.
  - *App info*.
  - *Uninstall*.
- **Back**: closes whatever is open. On the home screen it returns to the first favourite.
- **Menu** on anything that isn't an app: opens Settings.
- **Home** while already home: goes back to the first favourite.
- **Hold Home:** All apps. Needs the Home button helper.

### Night listening (dim mode)

Settings → Clock and screen → **Fade to** chooses what happens after *Fade after* with no input:

| Option | What you see |
|---|---|
| **The view** (default) | The aerial video with the clock, as before |
| **Dark with music** | If something is playing, the screen goes almost black and the aerial stops. Only the album art, title and artist remain, faintly, with an even fainter clock. With no music, it fades to the aerial as usual. |
| **Dark** | The near-black screen every time |

Any button brings everything back.
On OLED, the faint text drifts further than usual (about ±60dp) every minute, so an hour-long album doesn't mark the screen.
Rows don't wrap: at the first or last tile, Left or Right gives it a small nudge.

### Why it's fast

- It has no dependencies: no AndroidX, Compose or Leanback. The APK is about 400 KB.
- The app list loads once, off the main thread, and stays in memory. It reloads only when apps are installed or removed.
- The window background is already the dusk gradient, so there is no white flash on cold start.
- The video plays on a hardware `SurfaceView` and is **fully released whenever another app is on screen**. Drift never holds a decoder or bandwidth while SmartTube, Kodi or Tuner is playing. It also never requests audio focus, so Qobuz keeps playing on the home screen.

## Install

The easy way is in [Getting started](https://andrewf13.github.io/Andrew-s-Playground/drift/#install). From a PC on the same network, with **Developer options → Network debugging** turned on for the TV:

```bash
adb connect <tv-ip>:5555
adb install -r drift.apk   # the download above
```

Published releases are all signed with the same key, so a newer one installs over the old one and your favourites are kept. From 2.8 on, Drift offers each new version itself: choose *Update now* in **Settings → System**. On 2.2 or older, install the latest once by hand.

## Make it the home screen (no computer needed)

The first time Drift opens, it offers a short **Home button** wizard. You can also open it from **Settings → Home and apps → Home button**. Everything in it is done with the remote.

1. **Set Drift as the home app.** This is Android's official "default home" request. It's shown only where the TV supports it; some builds honour it and Google TV ignores it.
2. **Turn on the Home button helper.** This opens Settings → Accessibility; choose **Drift Home button** and switch it on.
   - **What it does:** it intercepts only the Home button and opens Drift directly, so the built-in home screen never appears. As a fallback (for example after a reboot), if the built-in home screen does come to the front, Drift brings itself back. Holding Home opens All apps.
   - **What it can see:** only the Home key (every other button passes straight through), the built-in home screen appearing, and the player link in music notifications. It can't read anything on screen. Popular TV launchers such as Projectivy use the same approach.
   - **If the switch is greyed out:** Android blocks accessibility for some sideloaded apps. Go to Settings → Apps → Drift → ⋮ → **Allow restricted settings**, then try again.

When you come back from Android's screens, Drift checks the result and closes the wizard if Home now opens Drift.

### With ADB (optional, cleanest result)

Disabling the stock launcher removes even the split-second flash. This needs adb.

- **Shield:** turn on *Developer options → Network debugging*, then `adb connect <ip>:5555`.
- **Chromecast with Google TV (newer builds):** port 5555 is closed even with USB debugging on, which is the "connection refused" error. Use *Developer options → Wireless debugging → Pair device with pairing code*, then run `adb pair <ip>:<pair-port> <code>` and `adb connect <ip>:<port>` with the port shown on screen.

**Chromecast with Google TV**
```bash
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
adb shell cmd package set-home-activity --user 0 com.drift.launcher/.MainActivity
```

**NVIDIA Shield**
```bash
adb shell pm disable-user --user 0 com.google.android.tvlauncher
adb shell cmd package set-home-activity --user 0 com.drift.launcher/.MainActivity
```

**Check it** (should print `com.drift.launcher/.MainActivity`):
```bash
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1
```

Press Home. Drift appears, and pressing Home while already on Drift jumps back to the first favourite.

- **Button Mapper:** if it's installed, make sure it isn't remapping Home, or it overrides all of this.
- **Undo:** `adb shell pm enable com.google.android.apps.tv.launcherx`, plus `…tungsten.setupwraith` on the Chromecast or `com.google.android.tvlauncher` on the Shield.
- **After a Google TV system update:** an update can re-enable the stock launcher. If Home suddenly goes to Google TV again, run the same commands again.

What you give up on Google TV: the *For you* tab, Google TV profiles and the watchlist.
Search with the Assistant button, the YouTube and Netflix buttons, casting and Settings all still work.
Android settings is under **Settings → System → Android settings** in Drift.

## Drift as the TV's screensaver

When another app is left alone (a paused film, say), the TV starts its screensaver. That can be Drift, with the same view, clock and song as the home screen.

| Button | What it does |
|---|---|
| Left or Right | Another view |
| Home | Opens Drift, with the view and clock staying where they are. Needs the Home button helper; without it, Home just ends the screensaver. |
| Volume, play/pause | Work as usual, and the screensaver stays |
| Anything else | Back to your app |

### Turning it on

Open **Settings → Screensaver → Use Drift**. What you see there depends on the TV:

1. **The TV has Android's screensaver menu, like the Shield.** Choose *Open the menu* and pick Drift. No computer needed.
2. **The menu is missing or doesn't list Drift.** Most Google TV devices, including the Chromecast, hide other apps' screensavers. Leave that page open and run this once from a computer:
   ```bash
   adb shell pm grant com.drift.launcher android.permission.WRITE_SECURE_SETTINGS
   ```
   Drift notices, and turns itself on. From then on **Use Drift** is an ordinary on/off switch. Off puts back the screensaver the TV had before.

Drift uses that permission only to change the screensaver. It lasts through updates, but not through uninstalling Drift.

- **How long the TV waits** is set in Android, not in Drift.
- **Show** chooses what's on it: Everything, Clock only, or Only the view.
- **At night** it follows *Fade to*, so it can go nearly black with the song still showing.

### While Drift's home screen is showing

Drift keeps the TV awake, and its own fade is the screensaver. After *Stay on at home* hours with no input (4 h by default) it lets go, and the TV's screensaver and sleep timer take over, so a TV left on doesn't run for ever.

To stop the system screensaver everywhere (not recommended on OLED):
```bash
adb shell settings put secure screensaver_enabled 0     # undo: … screensaver_enabled 1
```

## Aerials

- **Why Apple needs a relay:** Apple's aerial server is HTTPS-only and uses Apple's own root certificate, which Android doesn't include. Drift trusts that certificate for `apple.com` only, and passes Apple videos to the player through a small relay inside the app.
- **Where the video list comes from:**
  1. Videos you copy into the Aerials folder (see below).
  2. Each source (Amazon, Jetson Creative, Apple), fetched and cached weekly on its own. Apple's list comes from Aerial Views' scene-tagged tvOS 26 list, then Apple's own list, then your installed **Aerial Dream**.
  3. A built-in clip, as a last resort. Drift tries the sources again after a minute.
- **Seamless transitions:** about 45 seconds before a clip ends, the next one is opened in a second player with no picture, and fills its buffer. At the end, the last frame fades into the new view.
- **Only while Drift is in front:** playback stops the moment anything covers Drift, including Google TV's Settings side panel, so it never competes for memory.
- **Checking what happened:** **Settings → System** shows how many clips loaded and from where, plus the last error. If the background stays plain, read that line first.
- **Offline or instant start:** copy `.mov` or `.mp4` files into
  `Android/data/com.drift.launcher/files/Aerials/`, for example with
  `adb push Greenland.mov /sdcard/Android/data/com.drift.launcher/files/Aerials/`.
  Local files take priority and are played with no network at all.

## Now playing

Android only shares what's playing with apps that have *notification access*. To grant it:

1. Open **Settings → Music**, then choose **Allow now playing**.
2. Choose **Open notification access**. Android's own screen opens with Drift selected.
3. Switch Drift on, then press Back. Drift notices the change and turns now playing on.

Drift doesn't read your notifications. It only uses this access to read the media sessions: title, artist and album art.

- **TVs without that screen, such as the Shield:** now playing works through the **Drift Home button** accessibility helper instead. If you've already switched it on for the Home button, there's nothing to do.
  - **How it works:** when a music player posts its playback notification, the helper keeps only that notification's link to the player (its media session). Android's own media controls use the same link.
  - **What it ignores:** every other notification, and anything on screen.
  - **If music was already playing when Drift started:** Drift asks the last few players it showed. If nothing appears within half a minute, stop and start the music once. Drift remembers only those apps' names, on the TV.
- **Without the helper:** you can allow it once from a computer instead:
  ```bash
  adb shell cmd notification allow_listener com.drift.launcher/com.drift.launcher.MediaListener
  ```
- **Low-memory TVs:** Android doesn't allow notification access on low-memory TV models at all. There, Drift uses the helper too.

## Settings

Settings is a panel on the right, with the view and clock live beside it, so you see each change as you make it. OK opens a topic and Back returns. On a setting with choices, Left and Right step through them.

| Topic | Setting | Options |
|---|---|---|
| **Background** | Scenes | Everything (nature, sea, cities, space), Earth & sea, Cities, Space, Calm (abstract, fireplace), Custom |
| | Background | Video, Still (one real frame), Plain |
| | Video quality | 1080p (default, lightest on the Chromecast), 4K |
| | Match time of day | Off (default), On: night scenes at night, sunsets in the evening |
| | Next view | Skips to the next one |
| **Clock and screen** | Clock | TV's setting, 24-hour, 12-hour |
| | Clock font | Modern, Geometric, Serif |
| | Fade after | 20 s, 45 s, 2 min, 5 min, Never |
| | Fade to | The view, Dark with music, Dark |
| | Burn-in protection | Off, On (default) |
| | Stay on at home | Off, 1 h, 4 h (default), 8 h |
| **Screensaver** | Use Drift | Off, On, or Set up the first time |
| | Show | Everything (default), Clock only, Only the view |
| | Preview | Shows it now |
| **Music** | Now playing | Off, Any player, Qobuz only |
| **Home and apps** | Home button | Opens the Home button wizard |
| | Show hidden apps | Shown when any apps are hidden |
| **System** | Check for updates | Sideload builds only |
| | Android settings | Opens Android settings |
| | Status lines | Clips loaded and from where, the last error and last crash |

**Scenes → Custom** lists each theme with where its clips come from, then a tick for each source. At least one theme and one source stay on.

## Build

```bash
cd sources/drift
gradle assembleSideloadRelease   # self-updating build, as published on the Playground
gradle bundlePlayRelease         # Google Play (no self-update, no install permission)
```

There are two variants: **sideload** (updates itself from the Playground) and **play** (no self-update and no install permission, as Google Play requires). Builds from this source are signed with the standard debug key unless you pass `-PdriftKeystore=… -PdriftKeyPassword=…`. A debug-signed build can't update, or be updated by, the published APK.

## Notes

- **Crash log:** if Drift ever crashes, the error is kept for a week and shown as *Last crash* in **Settings → System**, so it can be reported without adb.
- **Tuner** is matched by its app name ("Tuner") because its package name isn't in this repo. If it doesn't show up as a favourite, hold OK on it and choose *Add to favourites*.
- The bundled fonts are Outfit and Fraunces, both under the SIL Open Font License. Their licences are in `app/src/main/assets/fonts/`. They're subset to Latin; other scripts fall back to the system font.
- The release signing key isn't in this repo. Builds without it use the standard debug key, which works but won't install over the published APK. Uninstall that first.
