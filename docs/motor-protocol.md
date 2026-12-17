# Mabu 2 — Motor Control Protocol (reverse-engineered from com.catalia.factorymode)

**Source:** decompiled factory app (`UARTCommand`, `MotorController`, `MotorData`,
`MotorNames`, `AnimationSerialConverter`, `MotorRepository`). The tablet drives the
head motor board (Holtek HT32 + 4× TB6612) over a serial UART.

## Transport
- **Port (on tablet):** `/dev/ttyS1`  — this is the P56 UART line to the head board.
- **Baud:** **57600**, 8 data bits, no parity, 1 stop (8N1).
- To drive from an **external ESP32/Pi**, wire its UART TX/RX/GND to that same P56
  link (where the tablet connected) at 57600 8N1.

## Packet framing
Every command on the wire:

```
0xFA  LEN_HI  LEN_LO  <payload bytes...>  CK_HI  CK_LO
```
- `0xFA` = header (constant, HEADER_BYTE = -6).
- `LEN` (16-bit, big-endian) = number of payload bytes (payload = command byte + fields).
- `CK` (16-bit, big-endian) = Fletcher-16 checksum computed over **every byte from the
  header up to but not including the 2 checksum bytes**.

### Checksum (Fletcher-16 mod 255)
```
sum1 = sum2 = 0
for each byte b in packet[0 .. len-3]:      # header through last payload byte
    sum1 = (sum1 + (b & 0xFF)) % 255
    sum2 = (sum2 + sum1) % 255
CK_HI = sum2
CK_LO = sum1
```

## Command set (payload[0] = command byte)
| Const | Hex | Meaning |
|---|---|---|
| CMD_RESEND | 0x00 | firmware asks for resend |
| **CMD_MOVE** | **0x01** | move / play setpoints |
| CMD_ERROR | 0x02 | error report |
| CMD_READ_CURRENT_VR | 0x40 | read current positions |
| CMD_CALIBRATION_VR | 0x42 | calibration (VR) |
| **CMD_CALIBRATE** | **0x43** | run calibration |
| CMD_PID_READ | 0x47 | read PID |
| **CMD_POWER** | **0x4F** | power motors on/off |
| CMD_PID_CHANGE | 0x50 | set PID |
| CMD_PID_RESET | 0x52 | reset PID |
| CMD_READ_CAL | 0x53 | read calibration |
| CMD_FIRMWARE | 0x56 | read firmware version |
| **CMD_STOP** | **0xFF** | stop motors |

Most non-move commands take a single **motor bitfield** byte as their field, e.g.
`sendPowerCmd(bitfield)` → `CMD_POWER, [bitfield]`; `sendStopMotorCmd(bitfield)` →
`CMD_STOP, [bitfield]`.

## The 7 motors (order + bitfield bit + angle range)
Index order is fixed. Each motor's angle maps linearly to a **single byte 0–255**,
where `minAngle → 0` and `maxAngle → 255` (note some ranges are "inverted", that's fine).

| idx | name | bitfield bit | minAngle (→0) | maxAngle (→255) | maxVel |
|---|---|---|---|---|---|
| 0 | EYELID_LEFT | 0x40 | 10.0 | -72.0 | 0.2 |
| 1 | EYELID_RIGHT | 0x20 | 10.0 | -72.0 | 0.2 |
| 2 | EYES_LEFT_RIGHT | 0x10 | 15.0 | -15.0 | 0.03 |
| 3 | EYES_UP_DOWN | 0x08 | -15.0 | 15.0 | 0.03 |
| 4 | NECK_ELEVATION | 0x04 | 14.0 | -14.0 | 0.07 |
| 5 | NECK_ROTATION | 0x02 | -45.0 | 45.0 | 0.05 |
| 6 | NECK_TILT | 0x01 | 14.0 | -14.0 | 0.07 |

Bitfield `0x7F` = all seven motors.

### Angle ↔ byte
```
byte  = round( 255 * (angle - minAngle) / (maxAngle - minAngle) )   # clamp 0..255
angle = minAngle + (maxAngle - minAngle) * (byte / 255)
```

## MOVE command payload (CMD_MOVE = 0x01)
```
payload[0] = 0x01                 # CMD_MOVE
payload[1] = motorBitField        # which motors are included (bits above)
payload[2] = sequenceHeader       # = number of keyframe steps; top bit 0x80 set in
                                  #   position-only mode (no per-step time bytes)
# then, repeated for each step s = 0..steps-1:
#   one setpoint byte per included motor, in the index order above
#   (optional) one time byte = (time[s] - time[s-1]) / 10   # in tens of ms
```
The firmware plays the whole multi-step sequence itself using the embedded timing,
so a full named animation is sent as one packet and executed by the board.

**Simplest real-time move** (1 step, all motors, position-only):
```
payload = 01 7F 81  b0 b1 b2 b3 b4 b5 b6
wire    = FA 00 0A  01 7F 81 b0 b1 b2 b3 b4 b5 b6  CK_HI CK_LO
```
(LEN = 0x000A = 10 payload bytes.)

## Typical startup sequence
1. `CMD_CALIBRATE` (0x43) — the board boots into "Need to calibrate".
2. `CMD_POWER` (0x4F) with bitfield `0x7F` — power motors on.
3. `CMD_MOVE` (0x01) frames to position/animate.
4. `CMD_STOP` (0xFF) / `CMD_POWER` with `0x00` to stop / power down.

## Named animations
Bundled keyframe tables are in `assets/animcsvs/` (included alongside this doc):
`halfclose, altwinks, eyerollfastcw, eyerollslowccw, neckroll, necknodstretch,
necktiltstretch`. Each CSV row is one keyframe; columns are per-motor setpoint
**angles** (degrees) for the motors that animation uses (e.g. the eyelid files have
2 columns = EYELID_LEFT, EYELID_RIGHT). Convert each angle to a byte with the formula
above and stream as a multi-step MOVE.

## IMPORTANT — verify once on hardware
Before trusting this blind, sniff **one** real packet: open the factory **Motor Debug**
screen, move a slider, and capture `/dev/ttyS1` TX on the P56 line with the AD2 at
**57600 8N1** (now that the baud is known, decoding is trivial). Compare the bytes to
what the formulas above predict. One capture confirms the whole protocol.
