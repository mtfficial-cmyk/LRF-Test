# PTFG Laser Range Finder → Android → ATAK Integration

## Complete Development Roadmap & Technical Documentation

---

# 1. Objective

## Final Goal

Integrate the **PTFG Laser Range Finder Module** with an Android device over USB and eventually integrate it into the civilian version of ATAK so that:

* the laser measures distance to a target
* Android reads the distance in real time
* Android combines:

  * GPS position
  * heading/azimuth
  * pitch/elevation
  * laser distance
* system computes target coordinates
* ATAK displays or shares target location in real time

---

# 2. Overall System Architecture

Your final system architecture should look like this:

```text
PTFG Laser Range Finder
        ↓
UART TTL Serial
        ↓
USB-TTL Converter
        ↓
Android Phone (USB OTG)
        ↓
Android Sensor Service
        ↓
Target Coordinate Calculator
        ↓
ATAK Plugin / CoT Injection
        ↓
Live Target on ATAK Map
```

---

# 3. MOST IMPORTANT UNDERSTANDING

The PTFG module is NOT a USB device.

According to the manual: 

It communicates using:

```text
UART TTL Serial Communication
```

at:

```text
115200 baud
8 data bits
No parity
1 stop bit
```

This means Android cannot directly communicate with it using a simple USB cable unless:

* the module already contains a USB-UART chip
  OR
* you add a USB-to-TTL converter

---

# 4. Hardware Requirements

# 4.1 Required Components

## Mandatory

### 1. PTFG Laser Module

Your range finder module.

---

### 2. USB-TTL Converter

Recommended:

* CP2102
* FT232RL

Avoid very cheap unstable adapters initially.

---

### 3. USB OTG Support

Your Android device MUST support:

```text
USB OTG
```

---

### 4. OTG Adapter

Usually:

```text
USB-C OTG Adapter
```

or

```text
USB-A Female → USB-C Male
```

depending on your phone.

---

# 4.2 Wiring Diagram

According to the manual: 

## PTFG Pins

| Pin | Name    | Function      |
| --- | ------- | ------------- |
| 1   | GND     | Ground        |
| 2   | PWR_EN  | Enable Pin    |
| 3   | VIN     | 3.3V Power    |
| 4   | RST     | Reset         |
| 5   | UART TX | Serial Output |
| 6   | UART RX | Serial Input  |

---

# Correct Wiring

```text
PTFG TX → USB Converter RX
PTFG RX → USB Converter TX
PTFG GND → USB Converter GND
PTFG VIN → 3.3V
PTFG PWR_EN → 3.3V HIGH
```

---

# IMPORTANT POWER NOTE

The module operates at:

```text
3.3V
```

NOT 5V.

Manual states: 

```text
Operating Voltage:
+2.5V ~ +3.5V
Typical 3.3V
```

DO NOT power it directly with 5V.

You may damage the module.

---

# IMPORTANT ENABLE NOTE

The module requires:

```text
PWR_EN = HIGH
```

Otherwise:

* module may appear dead
* no UART response
* no laser activity

---

# 5. Communication Protocol

---

# 5.1 Serial Configuration

From the manual: 

| Setting      | Value  |
| ------------ | ------ |
| Baud Rate    | 115200 |
| Data Bits    | 8      |
| Stop Bits    | 1      |
| Parity       | None   |
| Flow Control | None   |

---

# 5.2 Packet Structure

The module uses binary packets.

---

# 5.3 Start Measurement Command

Packet format: 

| Byte | Meaning        |
| ---- | -------------- |
| 0    | MsgType        |
| 1    | MsgCode        |
| 2    | Board ID       |
| 3    | Payload Length |
| 4-5  | Measure Type   |
| 6-7  | Measure Times  |
| 8    | CRC            |

---

# Start Continuous Measurement

```hex
FA 01 FF 04 01 00 00 00 00 FF
```

Meaning:

* start measuring
* continuous mode

---

# Start Single Measurement

```hex
FA 01 FF 04 01 01 00 01 00 00
```

---

# Stop Measurement

```hex
FA 01 FF 04 00 00 00 00 00 FE
```

---

# 5.4 Measurement Response Packet

Response format: 

```text
FB 03 XX 04 AAAA BBBB ZZ
```

Where:

| Field | Meaning              |
| ----- | -------------------- |
| FB    | Response Type        |
| 03    | Measurement Response |
| XX    | Board ID             |
| 04    | Payload Length       |
| AAAA  | Data Valid           |
| BBBB  | Distance             |
| ZZ    | CRC                  |

---

# Example

```hex
FB 03 00 04 01 00 4C 00 4F
```

Distance:

```text
0x004C = 76 dm
```

which means:

```text
7.6 meters
```

---

# 5.5 CRC Calculation

Manual explains: 

CRC = lower 8 bits of sum of all bytes.

Example:

```text
0xFA + 0x01 + ...
```

Take:

```text
sum & 0xFF
```

---

# 6. Recommended Development Phases

---

# PHASE 1 — Basic Hardware Communication

## Goal

Verify Android can:

* detect USB serial
* open serial port
* send packets
* receive bytes

---

# DO NOT START WITH ATAK

This is the biggest mistake many developers make.

ATAK integration is MUCH easier than:

* serial debugging
* binary protocols
* CRC
* USB permissions
* Android USB handling

---

# Build a Small Test App First

Simple UI:

```text
[ Connect ]

[ Start Measurement ]

Distance:
12.4m

Raw Data:
FB 03 00 04 ...
```

Nothing else.

---

# PHASE 2 — Reliable Distance Extraction

## Goal

Parse binary packets properly.

You must:

* identify packet boundaries
* validate CRC
* extract distance
* reject invalid packets

---

# PHASE 3 — Sensor Fusion

Now combine:

| Source  | Data          |
| ------- | ------------- |
| GPS     | User location |
| Compass | Heading       |
| IMU     | Pitch         |
| Laser   | Distance      |

---

# PHASE 4 — Target Coordinate Calculation

Now compute:

```text
Target Latitude
Target Longitude
Target Elevation
```

using:

* geodesic formulas
* bearing
* Earth curvature approximations

---

# Example

If:

* user location = current GPS
* heading = 72°
* pitch = 5°
* distance = 350m

then compute:

* exact target coordinate

---

# PHASE 5 — ATAK Integration

ONLY NOW.

At this point:

* serial works
* calculations work
* target positions work

Now integrate into ATAK.

---

# 7. Recommended Software Architecture

---

# DO NOT PUT EVERYTHING INSIDE ATAK

Correct architecture:

```text
Hardware Layer
    ↓
Serial Communication Layer
    ↓
Packet Parser Layer
    ↓
Measurement Service Layer
    ↓
Coordinate Computation Layer
    ↓
ATAK Integration Layer
```

This gives:

* modularity
* easy debugging
* reusable logic
* easier testing

---

# 8. Android Development Stack

---

# Recommended Language

## Kotlin

Best for:

* Android USB APIs
* ATAK plugin development
* modern Android architecture

---

# Recommended IDE

## Android Studio

---

# Recommended USB Library

Use:

[usb-serial-for-android GitHub](https://github.com/mik3y/usb-serial-for-android?utm_source=chatgpt.com)

This is widely used and stable.

---

# 9. Android USB Communication Flow

---

# USB Flow

```text
Detect USB Device
    ↓
Request Permission
    ↓
Open Serial Port
    ↓
Set Baud Rate
    ↓
Write Binary Packet
    ↓
Read Response Bytes
    ↓
Parse Packet
```

---

# 10. First Milestone

Your FIRST success milestone is ONLY this:

```text
Android sends:
FA 01 ...

PTFG replies:
FB 03 ...
```

Once this works:
you have solved the hardest part.

---

# 11. Common Problems You Will Face

---

# Problem 1 — No USB Detection

Causes:

* OTG disabled
* unsupported converter
* bad cable

---

# Problem 2 — No Serial Data

Causes:

* TX/RX reversed
* wrong baud rate
* PWR_EN not HIGH

---

# Problem 3 — Garbage Data

Causes:

* wrong baud rate
* voltage mismatch
* unstable converter

---

# Problem 4 — No Measurement

Causes:

* CRC incorrect
* invalid command
* insufficient power

---

# 12. IMPORTANT Electrical Notes

---

# Voltage Safety

The module is:

```text
3.3V TTL
```

NOT RS232.

DO NOT connect directly to:

* PC COM ports
* ±12V serial ports

---

# Laser Safety

Manual states: 

* 905nm Class 1 laser
* avoid direct eye exposure
* never aim at sun

---

# 13. ATAK Integration Strategy

---

# Best Integration Method

Eventually create:

## ATAK Plugin

Recommended because:

* native ATAK UI
* map integration
* CoT integration
* sensor overlays

---

# Alternative

Create standalone Android app first and inject CoT messages into ATAK.

This is often easier initially.

---

# 14. Recommended Real Development Timeline

---

# Stage 1 — Hardware Bring-Up

Goal:

* receive live distance

Time:

* 1–3 days

---

# Stage 2 — Stable Serial Layer

Goal:

* reliable parsing

Time:

* 2–4 days

---

# Stage 3 — Sensor Fusion

Goal:

* combine GPS + compass + distance

Time:

* 3–5 days

---

# Stage 4 — Coordinate Computation

Goal:

* accurate target coordinates

Time:

* 2–4 days

---

# Stage 5 — ATAK Plugin

Goal:

* live target plotting

Time:

* 5–10 days

---

# 15. Recommended Immediate Action Plan

# TODAY

## Step 1

Check whether:

* module has native USB
  OR
* only UART pins

---

## Step 2

Get:

* CP2102 USB-TTL converter

---

## Step 3

Wire module correctly.

---

## Step 4

Create minimal Android USB serial test app.

---

## Step 5

Send continuous measurement command.

---

## Step 6

Verify live response packets.

---

# 16. What Your Final System Will Eventually Do

Final workflow:

```text
Operator points laser
        ↓
PTFG measures distance
        ↓
Android receives distance
        ↓
Phone gets GPS + heading
        ↓
Target coordinates computed
        ↓
ATAK displays target marker
        ↓
Target shared over CoT network
```

---

# 17. Recommended Professional Expansion Later

After MVP works, you can later add:

* Bluetooth support
* external IMU
* ballistic calculations
* thermal integration
* drone integration
* multi-target tracking
* video overlays
* AI-assisted recognition
* mesh networking
* offline tactical maps

---

# 18. Final Professional Recommendation

## Correct Development Order

### ✅ 1. Hardware communication

### ✅ 2. Android serial app

### ✅ 3. Packet parsing

### ✅ 4. Distance extraction

### ✅ 5. GPS + heading fusion

### ✅ 6. Coordinate calculations

### ✅ 7. ATAK integration

---

# MOST IMPORTANT LESSON

Do NOT begin with ATAK.

The real challenge is:

```text
Reliable hardware communication
```

Once:

* serial communication works
* packets are parsed
* distance is stable

then ATAK integration becomes straightforward engineering work.
