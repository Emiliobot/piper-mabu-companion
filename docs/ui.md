# Piper's screen and settings

Screenshots are from the face page running in a desktop browser at the tablet's size (1280×800), so a few details differ on the tablet: the app version shows as "v?" and the voice list shows the browser's voices.

## The face

![Piper idle](screens/face-idle.png)

Piper's face is a soft, drifting **cloud**. It breathes slowly when she's idle and changes colour and motion with her mood (calm blues and teals, warm green when she's pleased, and so on) and pulses while she's listening or thinking.

**Tap the cloud to talk.** Tap again while she's talking to hush her (stops her mid-sentence and ends the conversation). Or just say **"hey Piper"**: she answers with a quick "Yes?" or "What's up?" and listens.

**Left column — quick buttons** (big touch targets with a dead zone around them, so near-misses don't start the mic):
- **Weather:** a one- or two-sentence briefing for your ZIP code (live data from Open-Meteo, no web search).
- **News:** the top three stories from NPR, BBC and AP, one sentence each.
- **Radio:** opens the radio menu (below). The icon glows blue while something is playing.
- **Calendar** (only shown when calendar links are set): what's left today and anything notable tomorrow.

**Right column:**
- **⋯** opens Settings.
- **Volume + / −** in 5% steps (she says a short sample line when she's idle; silent while she talks or the radio plays).
- **Microphone:** mutes the mic, including the wake word. Tap again to unmute.

**Bottom:** an optional text box for typing instead of talking (can be hidden in Settings › Face & motion).

![Piper replying](screens/face-talking.png)

While she talks, her words appear under the cloud (can also be hidden) and the robot nods, glances and gestures to match what she's saying.

## Radio menu

![Radio menu](screens/radio-menu.png)

The radio button opens a menu of stations, grouped into **Yours** (from the settings file), **Found by asking** (stations she looked up when you asked by name, each with a ✕ to remove it), **News & talk** and **Music**. While something plays, the top shows *Now playing* with a **Stop** button and the current station is highlighted.

You can also just ask: "play BBC", "play the news", "play a jazz station", "play KEXP", "stop", "what's playing?", "turn it up". The audio pauses while she listens and ducks under her voice while she talks.

## Sleep screen

**Wind down** (Settings › Home, or "go to sleep") plays a sleepy drift-off, closes her eyes, turns the motors off and dims the screen to a quiet "tap to wake". Reminders still show here (and are spoken, except overnight).

## Settings

Settings are split into six tabs. Changes made here are also written back to the settings file on your PC when the update server is running.

### Home
![Settings: Home](screens/settings-home.png)

- **Wind down** and **Check for updates** (top row).
- **Reminders** she has set, each with a ✕ (tap twice to remove). Ask her: "remind me at 3 to call the school", "set a timer for 10 minutes", "remind me every weekday at 8…".
- **Back up / Restore** her memory, diary, reminders, stations and usage counts to the PC.
- **Updates from the PC:** the update server address and whether to check automatically.
- **Quick buttons**, **Nap** timing, **Night mode** hours, **Calendar links** (private iCal addresses) and **Weather ZIP**.

### Brain
![Settings: Brain](screens/settings-brain.png)

Your Claude API key, which brain writes her replies (Claude, Groq, or Groq with Claude for live questions), the models, and optional live web search.

### Personality
![Settings: Personality](screens/settings-personality.png)

- **Memory between conversations** and **What she remembers** — her notes about you (what lasts, what's going on lately, threads to ask about next time). You can read and edit them, or *Forget everything*.
- **Name**, **Personality** (presets or your own description), **Additional instructions** and **Reply length**.

### Voice
![Settings: Voice](screens/settings-voice.png)

Volume, voice on/off, and the voice engine: the tablet's built-in voice (free) or Google Cloud voices (Chirp 3 HD, then WaveNet), which she keeps inside Google's free monthly allowance automatically.

### Listening
![Settings: Listening](screens/settings-listening.png)

- **Conversation:** push to talk, hands-free follow-ups, or wake word.
- **How long a pause ends your turn** and **how long she waits for a follow-up**.
- **Wake word** and sensitivity, and "sounds like" spellings that also count.
- **Speech input:** Google (60 free minutes a month) then Groq Whisper, plus the Groq key.

### Face & motion
![Settings: Face & motion](screens/settings-face.png)

- **ESP32 base URL** and **Restart robot**.
- **Cloud color**, **Range of motion**, **Motion smoothness**, **Blinking**, **Blink speed**, **Movement** (still / calm / lively), **Idle motion**.
- **Face tracking:** what she follows (faces, motion, or both), tracking speed, mirror and flip, **Camera rotation**, and **"I'm straight in front of her: set as center"**. A live *Camera:* line shows what she sees.
- **Text input box** and **Her words on screen**.
