# Photos

| | |
|---|---|
| ![Piper](photos/piper.jpg) | **Piper.** A Mabu 2 running the Piper app: the tablet shows her face page with the quick buttons, and the head holds the eyes, eyelids and neck motors. |
| ![Body opened](photos/body-open-power-board.jpg) | **The body opened up.** The power board sits in the base; the cables run up to the head. |
| ![Power board](photos/power-board.jpg) | **Catalia power board.** VUSB (the 5 V used to power the ESP32), 12 V in, VBAT and the SWD pads. |
| ![VUSB connector](photos/power-board-vusb.jpg) | **VUSB close-up.** Where the ESP32 takes its 5 V and ground. |
| ![ESP32 bracket installed](photos/esp32-bracket-installed.jpg) | **The ESP32 installed.** The printed bracket ([hardware/esp32-bracket.stl](../hardware/esp32-bracket.stl)) holds an ESP32 DevKit V1 in the base, next to the power board, with its leads running to the power board and up to the head. |
| ![ESP32 bracket close-up](photos/esp32-bracket-closeup.jpg) | **Close-up.** The bracket's arm runs along the edge of the power board and the ESP32 sits in its tray. Which pin goes where is in the [hookup guide](hookup-guide.md). |
| ![Head internals](photos/head-internals.jpg) | **Inside the head.** The eye, eyelid and neck mechanisms. |
| ![Motor board](photos/motor-board.jpg) | **Motor board.** Holtek HT32 MCU and 4× TB6612FNG drivers, one connector per motor. |
| ![P56 UART connector](photos/motor-board-p56-uart.jpg) | **P56 — the motor UART** (GND, URX, UTX). The ESP32 connects here in place of the tablet. |
| ![Tablet debug pads](photos/tablet-debug-pads.jpg) | **Back of the tablet's mainboard.** Labeled debug pads: UART, USB-OTG, I2C, power. |
| ![UART pads](photos/tablet-debug-pads-uart.jpg) | **The tablet's UART pads** (TX, RX, GND marked). We tried them for a boot console; see [hardware-and-access.md](hardware-and-access.md). |
