# dg-tempo — Coyote 3.0 beat-sync

☕ Like the app? It's free — but a lot of tokens were burned testing it. Consider a crypto donation:

[![Cryptocurrency & Bitcoin donation button by NOWPayments](https://nowpayments.io/images/embeds/donation-button-white.svg)](https://nowpayments.io/donation?api_key=ca26d24c-1521-4563-9cea-a3a9d9098647)

## Android app (native Java) — `android-app/`

**DG Tempo** turns whatever you are watching or listening to into pulses on your DG-Lab gear. Pair
it with a Coyote 3.0 e-stim box, an Opossum vibrator, or both, then pick where the music comes from:
share the phone's own audio and scroll through dance videos on TikTok, RedNote or your local
library, or switch to the microphone and let the room, a speaker system or a dance floor drive it.
The app listens for the kick, locks onto the tempo, works out which beat is the downbeat, and
fires on the beat with the official DG-Lab waveform library, at a strength that rises with the
BPM. The Opossum can simply buzz on every kick, while the Coyote can be held back until the beat
is solid, limited to a tempo range, fired only once per bar, put on a timer that lands on the
tempo's high point, or given a random level between your base and max so no two shocks feel the
same. With phone audio on, it can also watch the video itself and fire on the dancers' moves. A
hard cap is written into the Coyote, every device has its own on/off switch, output stops the
moment the music stops, and a small picture-in-picture window keeps the BPM, the next level and a
"shock incoming" bar in view while you keep scrolling.

**DG Tempo** 把你正在看、正在听的一切变成 DG-Lab 设备上的脉冲。连接郊狼 3.0 电击主机、负鼠震动器，或两者一起，
然后选择音乐来源：共享手机自身的声音，一边刷抖音、小红书或本地视频里的舞蹈，一边跟着节奏走；或者切换到麦克风，
让房间里的音乐、音箱或舞池来驱动。App 会捕捉鼓点、锁定节奏、判断哪一拍是强拍，并用 DG-Lab 官方波形库在节拍上输出，
强度随 BPM 升高而增强。负鼠可以简单地在每个鼓点上震动；郊狼则可以等到节拍足够稳定才输出、限定在某个 BPM 区间、
每小节只输出一次、按定时器在节奏最高点触发，或者在你设定的基础与最大强度之间随机取值，让每一次电击都不一样。
开启手机内部音频后，它还能"看"视频画面，随舞者的动作触发。硬上限会直接写入郊狼主机，每个设备都有独立的开关，
音乐一停输出立刻停止，小窗（画中画）则会在你继续刷视频时一直显示 BPM、下一次的强度和"即将电击"的进度条。

**No device yet?** _Try without a device_ on the Connect page adds a simulated Coyote, YokoNex and Opossum. They run
through the same code as real ones, up to the Bluetooth link, where the frames are dropped. They are never saved.

No web layer: a foreground service owns the audio thread, the tempo tracker and the 100 ms BLE frame loop, so it keeps pulsing while you watch
videos in other apps or the screen is off. UI in 28 languages,
the same set as sneakersdance.com: follows the phone's language, or pick one top-right.

```bash
cd android-app
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew testDebugUnitTest assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk  (copy also kept at ../dg-tempo-debug.apk)
# wireless install: python3 -m http.server 3001 in a folder with the APK, open http://<laptop-ip>:3001 on the phone
```

**Sharing the screen.** When Android asks what to share, choose **Entire screen**; sharing a
single app often does not work. Nothing from the screen leaves the phone: audio is analysed for
beats and, if screen movement is on, frames are compared to each other in memory at 80×80 while
the mini window is showing. Nothing from the screen is stored or sent anywhere. The source is here; build it
yourself if you want to be sure.

The app has four pages: **Connect**, **Source**, **Control** and **Settings**. ARM / STOP stays at the
bottom of every page.

**Step 1 — connect.** Close the DG-Lab app, SCAN, CONNECT each device. Each connected device
has a _Pulses ON/OFF_ switch so you can mute one while keeping it connected. The app shows the
pairing recipes: Coyote → power off, on, turn wheels A and B in opposite directions until the
wolf eye blinks 5×. If that still fails, as a last resort: power off, on, and turn both wheels
downward without pressing them in. That resets the Coyote's Bluetooth, so the DG-Lab app forgets it too. Opossum → press power 5× until the Bluetooth icon is yellow. Connects retry
3× automatically and the log decodes GATT status codes (133 = scan running / held elsewhere).

Several boxes can run at once, including several of the same kind. They are numbered (Coyote 1,
Coyote 2) and can be renamed. How many fit depends on the phone's Bluetooth chip, often about 7, and
earbuds and watches count too. Connecting a box stops the output until you ARM again.

**Step 2 — source.** Music, gyro or the Chalk Cage game. For music, _Phone audio_ captures what the phone itself plays (videos, music apps)
via Android playback capture: full bass, no room noise, keeps working when you switch apps.
Android asks for screen/audio capture consent. DRM apps (Netflix etc.) deliver silence; YouTube,
browsers and local players work. _Microphone_ is for a real speaker system or the dance floor.
The mic cannot hear the bass of the phone's own speaker, which is why pulses stopped when
switching to a video before this option existed.

**Step 3 — control.** One tab per kind of device, then one button per box. All boxes fire together, but
each has its own strength, feel and on/off switch. The trigger rules ("When it fires") are shared: one
set for the e-stim boxes (Coyote and YokoNex), one for the Opossums. A new e-stim box starts at the
lowest level. _Copy feel_ copies everything except strength from another box of the same kind.

Per box: a waveform picker with the **official DG-Lab
library** (24 Coyote waveforms, 20 Opossum waveforms, from `dungeonlab-open/dglab-kit`, GPL-3.0)
plus the simple flat pulse. Two play modes: _on each beat_ (the waveform restarts at every beat /
downbeat and runs for "Pulse length", up to 3 s) or _continuous_ (loops like the official app
while strength still follows tempo). Coyote max strength is a hard limit written into the box as
its BF soft cap. Opossum strength is fixed or tempo-mapped.

**YokoNex (役次元) e-stim, gen 1 and gen 2 — not yet tested on hardware.** Fires on the Coyote's triggers
(beat, timer, movement, dips, cage) with its own dials: level 0-276, frequency 1-100 Hz, pulse width
0-100 µs. The box stores no strength limit, so the app clamps every command to the MAX dial, and it
sends OFF when frames stop. What the box does if the Bluetooth link drops mid-pulse is undocumented:
check that off-body first. Gen 1 frames are only sent to a box named exactly `YYC-DJ`, because a gen 2
box can read them as level 256+. Protocol: [YCY-YOKONEX-OpenSource](https://github.com/YCY-YOKONEX/YCY-YOKONEX-OpenSource).

**Settings.** Language, latency compensation, BPM range for the strength map, background options, reset,
_How it works_ (the app explained) and _Log_ (selectable text with a _Copy all_ button). Settings
persist; updating from a version with one box per kind keeps that box and its dials.

**Live data on another screen.** For scrolling without the mini window: Settings → _Show live data on
another screen_ gives a QR code and an address for any browser on the
same Wi-Fi, or on the phone's hotspot. The page shows the BPM, each box's level, cap and countdown, pushed
over a WebSocket ([MirrorServer.java](android-app/app/src/main/java/com/sneakersdance/dgtempo/MirrorServer.java)).
It is view only, off until switched on, and stops when the app quits. The address ends in a 128-bit random code,
new each time, and wrong guesses are limited to one per second. The connection is plain HTTP, so use a network you trust.
In Chalk Cage the page also shows the current command, the gesture to copy with its countdown, and can speak
them after one tap on _Tap for sound_. _Show the camera on
another screen_ adds the camera picture (about 10 a second). It is a separate switch, off at every start, and each
screen has to be allowed on the phone by comparing a number. The pictures are encrypted (ChaCha20) with a key in the
part of the link after `#`, which browsers do not send, so someone recording the Wi-Fi traffic cannot see them
([CameraShare.java](android-app/app/src/main/java/com/sneakersdance/dgtempo/CameraShare.java)). Someone able to alter
the traffic could still change the page itself: only HTTPS prevents that.

**Gestures (Chalk Cage).** _Follow the gestures_ shows poses picked from a library (basic,
playful, challenging, discipline). Each has a time limit (3 s by default); a miss shocks for the set time, and further misses
during the shock add to it, up to 60 s. With dance mode on as well the player must also keep dancing, and a missed
gesture stays, adding to the shock each time the limit runs out, until it is recognised. Or choose _Shock until it is right_: hold each gesture, and being off it shocks until it is corrected. _Make a new one_ adds poses the judge can tell from every pose already there
([GestureLib.java](android-app/app/src/main/java/com/sneakersdance/dgtempo/GestureLib.java)).

The notification shows live BPM, lock, per-device strength and audio level, and has a STOP
action. Tap _Allow background_ once so the phone does not kill the service off-screen.

## Release pipeline (GitHub Actions → Vercel Blob → sneakersdance.com)

`.github/workflows/android-release.yml` runs on every push to `main` that touches `android-app/`
(or manually via *Run workflow*). It:

1. sets the version to `1.0.<run number>` (`versionCode` = 1000 + run number) and passes it to Gradle;
2. runs the unit tests and builds a **release** APK, signed with the keystore from the GitHub
   environment (falls back to the runner's throwaway debug key with a warning);
3. uploads it to Vercel Blob as `dg-tempo/dg-tempo-v<version>.apk` (fixed name, overwrite allowed);
4. calls `POST https://sneakersdance.com/api/apk/ci` with a shared secret so the site swaps its
   homepage download link and deletes the previous blob (only one APK is ever stored);
5. checks that <https://www.sneakersdance.com/dg-tempo/latest.txt> shows the new version. The site serves that
   file from the record saved in step 4. The app reads it when Settings is opened and offers the download if it
   is out of date. The request carries nothing about the phone or the app;
6. publishes a GitHub release `v<version>` with the APK attached (that is the version history).

**To ship a build:** push to `main`. Every run gets a new version from its run number, so nothing
needs bumping by hand. Local builds are `1.0.0-dev`; the version shows at the bottom of the app.

**GitHub environment `prod`** (Settings → Environments → prod):

| kind   | name                        | value |
|--------|-----------------------------|-------|
| secret | `BLOB_READ_WRITE_TOKEN`     | Vercel Blob read-write token |
| secret | `APK_PUBLISH_SECRET`        | long random string; the same value goes into the Vercel project env as `APK_PUBLISH_SECRET` |
| secret | `ANDROID_KEYSTORE_B64`      | `base64 -i <keystore> \| tr -d '\n'` |
| secret | `ANDROID_KEYSTORE_PASSWORD` | keystore password |
| secret | `ANDROID_KEY_ALIAS`         | key alias |
| secret | `ANDROID_KEY_PASSWORD`      | key password |
| var    | `SITE_URL`                  | optional, default `https://sneakersdance.com` |

**Generate the release key and secrets once** with `scripts/make-release-keys.sh`. It creates a
fresh 4096-bit RSA keystore (nothing shared with any other project or identity) under `keys/`
(gitignored, mode 700) and writes all five values ready to paste into `keys/github-secrets.txt`.
Back that folder up somewhere private: Android only installs an update over an existing app if
both are signed with the same key, so losing the keystore means every phone must uninstall and
reinstall once. The same applies to the first CI build: phones that still have a laptop-built
debug APK must uninstall it once before installing the CI-signed one.
