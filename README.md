# Piper — a desk companion built from a Mabu 2 robot

Mabu was a small tabletop health-coaching robot made by Catalia Health. The company is gone and its
cloud backend with it, so the robots are now bricks with a nice face. This project turns one into
**Piper**: a talking, listening, expressive desk companion powered by Claude, without rooting the
tablet or replacing the original electronics.

![Piper](docs/photos/piper.jpg)

**▶ [Watch Piper in action](https://www.youtube.com/shorts/cbg2w9lsb0A)** (YouTube Short)

![architecture](docs/architecture.svg)

![Piper's face](docs/screens/face-talking.png)

A tour of the screen and every setting: [docs/ui.md](docs/ui.md).

## How it works

| Part | What it does |
|---|---|
| **Stock Mabu tablet** (Android 8.1, locked by Esper MDM) | Runs the Piper app: an animated "cloud" face, voice in and out, and the brain. Sideloaded, no root. |
| **ESP32** wired to the head's motor board | Replaces the tablet's old motor link. Drives the 7 motors (both eyelids, eyes left/right and up/down, neck nod, pan and tilt) and takes commands over Wi-Fi. |
| **A PC on the same network** (optional) | Runs a tiny update server, so the tablet can pull new app versions, face-page updates and settings, and send back its event log. |

The motor protocol (57600 baud UART, Fletcher-16 framed packets) was reverse-engineered from the
factory diagnostic app — see [docs/motor-protocol.md](docs/motor-protocol.md).

## What Piper can do

- **Conversation:** Claude (Sonnet by default) with a deadpan, curious, maker/mad-scientist personality you can rewrite in settings. Optional live web search.
- **Voice:** wake word ("hey Piper", on-device with Vosk) with a quick spoken "Yes?", Groq Whisper or Google speech-to-text, and Google Cloud voices (Chirp 3 HD, then WaveNet, then the built-in voice, staying inside the free tiers).
- **Expressive motion:** emotion gestures, blinking, eyes that lead the head, talking motion, naps, a sleep/wake routine and face tracking.
- **Memory:** notes about you (lasting facts, what's going on lately, open threads to ask about) plus a one-line diary per conversation.
- **Everyday tools:** weather, news briefings (NPR, BBC, AP), Google Calendar (read-only links), reminders and timers that fire even from the sleep screen, live radio, podcasts and any station from the Radio Browser directory.
- **Controls:** mic mute, tap to hush, volume buttons, a tabbed settings page, and a control page on the ESP32 for servo sliders, centre trims and restart.

## Repository layout

```
tablet/mabu_face.html        the face page: UI, conversation, voice, memory, radio, reminders (one file)
android/                     the Android wrapper app (WebView + native mic, wake word, speech)  — see android/README.md
firmware/mabu_companion_fw/  ESP32 firmware (Arduino). Copy secrets.example.h to secrets.h first
firmware/test-sketches/      early bring-up and joint-mapping sketches
hardware/esp32-bracket.stl   3D-printable bracket that holds the ESP32 inside Mabu
server/                      the PC update server (Python 3, no dependencies)
settings/                    blank settings template — fill in your own keys
docs/                        motor protocol, wiring, hardware and access notes, photos
```

## Getting started

1. **Get into the tablet.** See [docs/hardware-and-access.md](docs/hardware-and-access.md): the factory app's settings tile opens full Android settings, and sideloading is allowed.
2. **Wire the ESP32** to the head's motor board and the 5 V rail: [docs/hookup-guide.md](docs/hookup-guide.md) (photos in [docs/photos.md](docs/photos.md)). Print [hardware/esp32-bracket.stl](hardware/esp32-bracket.stl) to mount it.
3. **Flash the firmware.** Copy `firmware/mabu_companion_fw/secrets.example.h` to `secrets.h`, add your Wi-Fi, and upload with the Arduino IDE (ESP32 core). After the first USB upload it updates over Wi-Fi as "piper". Open the ESP32's address in a browser for the control page.
4. **Install the app.** Download the APK from the [Releases](../../releases) page and sideload it.
5. **Settings.** Copy `settings/mabu_settings.template.txt` to `mabu_settings.txt` and fill in your keys (Claude, and optionally Groq and Google Cloud). Either put it on the tablet and use *Import settings*, or let the update server deliver it.
6. **(Optional) update server.** Make a folder with `piper_update_server.py`, a `Tablet App` folder (APK + `mabu_face.html`) and a `Settings` folder (`mabu_settings.txt`). Edit `ALLOWED` in the script to your tablet's IP, run it, and put `http://<your-pc>:8765` into Settings › Home on the tablet.

### Security notes
- **Run the update server only on your own home network.** The tablet fetches updates and your settings file (which holds your API keys) from it over plain HTTP, unencrypted. Never run it on a shared, work, school or public network, and keep its `ALLOWED` list down to your tablet's address.
- **Keep your keys out of the repo.** `secrets.h` and `mabu_settings.txt` are git-ignored; don't force-add them, and don't post screenshots of the settings page with keys showing.
- **Keep your signing key private.** If you build the app yourself, `build.sh` creates `piper-release.keystore`. Back it up (updates must be signed with the same key) and never commit or share it.
- The app's built-in web server listens only on the tablet itself (127.0.0.1), and the ESP32's control page has no password, so keep the robot on a trusted network too.

### Previewing the face page on a PC
In the `tablet` folder run `python -m http.server 8000` and open `http://localhost:8000/mabu_face.html`. Voice and motors need the tablet app, but the UI and chat work in a browser.

### Notes for contributors
The tablet's WebView is Chrome 61, so the page must stay **ES2017** (no `?.`, `??`, object spread or optional catch) and avoid newer CSS (`gap` in flexbox, `inset`, `clamp()`). One unsupported construct kills the whole page.

## Not included
- The original Mabu/Catalia software (the factory app, firmware or animation tables). Those belong to their makers; the docs describe how to reach and back up what's on your own unit.
- Any keys, Wi-Fi details or personal data.

## Credits
Built by Emiliobot with Claude (Anthropic). MIT licensed — see [LICENSE](LICENSE). The Android app bundles Vosk and JNA under the Apache License 2.0; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
