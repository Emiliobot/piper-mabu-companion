# Mabu 2: hardware and getting in (no root, no wipe)

## Hardware
- **Tablet:** Rockchip `rk30board`, model H7R, **Android 8.1** (API 27). Its WebView is Chrome 61.
- **Cellular:** Quectel EC21 LTE modem (shows up as `/dev/ttyUSB0–3`).
- **Motor board (in the head):** Holtek HT32F12345 MCU and 4× TB6612FNG drivers. The tablet commanded it over a 3-wire **UART** (red/black/white, connector P56).
- **Mainboard debug pads (back of board):** UART (TX/RX/GND), USB-OTG (VCCUSB, OTG_ID, OTG_DM, OTG_DP, GND), PWRON, ADKEY, I2C (SDA/SCL), DCIN, speaker.

## The lock
- The tablet is managed by **Esper MDM** as device owner, enrolled to Catalia's (now dead) endpoint. Because the backend is gone, a factory reset would probably not re-enroll it, but there's no firmware backup, so a reset isn't recommended.
- Developer options, ADB and USB debugging are blocked by device-owner policy.
- The Esper admin menu (Esper Settings → Admin Mode; on our unit the PIN was the default **1234**) offers Wi-Fi, Kiosk App, Storage, Clear App Data, Reboot, Factory Reset and About.

## The way in
1. The kiosk app is **"Mabu Factory Mode"** (`com.catalia.factorymode`). Its **"GO TO SETTINGS" (系统设置)** tile opens the **full Android Settings**, bypassing the kiosk.
2. Under *Install unknown apps*, Explorer is already **Allowed**, so sideloading works.
3. There's no browser or file manager. Send files over **Bluetooth**, then open an APK via **Settings → Storage → Internal → Files** and tap it.
4. F-Droid and Termux install fine, but the shell is an unprivileged app user.

## Why the motors need an ESP32
The SoC UARTs (`/dev/ttyS0–4`) and the modem ports are **permission denied** to normal apps (SELinux), so a sideloaded app can't talk to the motor board without root. Instead, an ESP32 takes over the P56 UART and the app sends it commands over Wi-Fi. See [hookup-guide.md](hookup-guide.md) and [motor-protocol.md](motor-protocol.md).

## Things that didn't work
- **Sniffing the boot console** on the UART pads with an Analog Discovery 2: too much ringing on hand wiring to get a clean log.
- **USB-OTG as a device:** "Device Descriptor Request Failed" in every mode. The SoC is probably already a USB host for the LTE modem on that controller, so it won't come up as a device under Android.
- **Rooting / firmware dump:** the remaining route is Rockchip MASKROM by shorting an eMMC pin at power-on. On an undocumented board that's guesswork with real brick risk, so we didn't try it. Without root there's no true software power-off; Piper's *Wind down* (sleep pose, motors off, dim screen) is the substitute.

## Factory diagnostics
The factory app's **Trouble Shooting → Motor Debug** screen is the live reference for the seven motors (LDL, LDR, ELR, EUD, NE, NR, NT), PID tuning and CSV recording. It's how the protocol was worked out.
