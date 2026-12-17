# Wiring the ESP32 into Mabu 2 (power + motor UART)

Do the first flash and test with the ESP32 on **USB from your PC**, then move it to the robot's 5 V rail once it works.

## Parts
ESP32 dev board · 470 µF electrolytic capacitor (optional, smooths Wi-Fi bursts) · thin wire · multimeter

## A. Power (robot → ESP32)
1. Check that **VUSB reads about 5 V** at the power board.
2. **VUSB (5 V) → ESP32 VIN/5V** (not 3V3).
3. **Power-board GND → any ESP32 GND.**
4. Optional: 470 µF across the ESP32's 5 V and GND, close to the board (long leg to 5 V).
5. Never feed the 3V3 pin as well while using VIN.

## B. Motor UART (the ESP32 replaces the tablet as motor master)
The motor board talks on the red/black/white P56 cable that used to go to the tablet: **GND plus two signals**.
1. **Disconnect the tablet** from that cable (at least its two signal wires). The motor board has its own power, so this only stops the tablet fighting the ESP32.
2. Wire it (the firmware uses Serial2):
   - **ESP32 GPIO17 (TX) → motor board RX**
   - **ESP32 GPIO16 (RX) → motor board TX**
   - **ESP32 GND → motor board GND** (black)
3. Both sides are 3.3 V logic: connect directly, no level shifter.
4. Not sure which signal is which? Guessing is harmless. If nothing moves, swap the two signal wires.
5. If the run is long, twist each signal wire with a ground wire to cut noise.

## C. First test
1. Flash `firmware/test-sketches/mabu_motor_esp32_v2` over USB and open Serial Monitor at 115200.
2. The neck should sweep. If not: swap TX/RX, check the grounds are common, check the motor board is powered.
3. Last resort: sniff the UART at **57600 8N1** while the factory Motor Debug screen moves a slider, and compare with [motor-protocol.md](motor-protocol.md).

## D. Before powering from the robot
- [ ] VUSB really is 5 V at the pad you used
- [ ] No short between 5 V and GND (meter shouldn't beep)
- [ ] Capacitor polarity correct
- [ ] ESP32 powered from one source only
- [ ] Tablet disconnected from the motor UART

## E. Companion firmware
Copy `secrets.example.h` to `secrets.h`, add your Wi-Fi, and upload `firmware/mabu_companion_fw`. It prints its IP on Serial; after that it uploads over Wi-Fi as **piper** (Tools › Port). Give it a DHCP reservation and put `http://<its-ip>` into the app's *ESP32 base URL*.

### HTTP API (all GET)
| Endpoint | Params | Effect |
|---|---|---|
| `/` | — | Control page: gesture buttons, servo sliders, centre trims (saved on the ESP32), restart |
| `/play` | `anim=` | Emotions `happy excited curious think yes no greet sad confused neutral`; raw `blink winkL winkR nod shake tilt lookL lookR lookC eyeroll center sleep wake` |
| `/talk` | `on=1\|0` | Talking motion while she speaks |
| `/live` | `set=0\|1\|2` | Movement level: still, calm, lively |
| `/idle` | `on=` `timeout=` `wake=1` `up=1` | Idle behaviour and session timer (`up=1` = she's awake) |
| `/look` | `x=-100..100` `y=-100..100` | Aim the gaze (eyes lead, neck follows) |
| `/pose` | `lidL lidR eyeLR eyeUD nod pan tilt` = 0..255 | Raw per-motor positions |
| `/trim` | per motor, ±80 | Centre trims, stored in flash |
| `/power` | `on=1\|0` | Motor power |
| `/state` | — | JSON status |
| `/reboot` | — | Restart the ESP32 |

### Motor map
`0x40 lidL · 0x20 lidR · 0x10 eyeLR · 0x08 eyeUD · 0x04 nod · 0x02 pan · 0x01 tilt`. Eyelids: `0x20` open to `0xE0` shut; everything else centres at `0x80`.

### Tips
- Motors frozen after waking, even after an ESP32 reset? Check for a bad solder joint on the UART or power wires first; that was the cause on our unit.
- The firmware leaves a 2 ms gap between packets to different motors and repeats the final position of each move, because the motor board occasionally drops back-to-back frames (which showed up as one-eyed blinks).
