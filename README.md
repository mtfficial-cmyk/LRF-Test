# PTFG_LRF

`PTFG_LRF` is a test and integration project for the PTFG Laser Range Finder module.

In simple words, this project helps an Android phone and a desktop tester read distance from the laser device, combine that distance with GPS and phone sensors, and estimate the target location on the map.

## What This Project Does

This project is built to:

- connect a PTFG laser range finder to an Android phone through USB OTG
- read live distance data from the laser module over serial communication
- show the measured range in real time
- read the phone's GPS position
- read device orientation values such as heading and pitch using available sensors
- calculate the horizontal distance to the target
- estimate the target latitude and longitude from:
  - user latitude and longitude
  - measured laser distance
  - heading / azimuth
  - pitch / elevation
- provide a browser-based desktop test page for protocol and math validation

## Main Parts

### 1. Android App

The Android app:

- detects supported USB serial adapters over OTG
- requests USB permission automatically
- opens the serial port to the range finder
- starts continuous measurement
- displays:
  - device connection status
  - user GPS position
  - altitude and GPS accuracy
  - heading and pitch
  - slant distance
  - horizontal distance
  - target latitude and longitude
  - raw serial packets for debugging

Main Android files:

- `app/src/main/java/com/example/ptfg_lrf/MainActivity.java`
- `app/src/main/java/com/example/ptfg_lrf/PtfgProtocol.java`
- `app/src/main/java/com/example/ptfg_lrf/CoordinateCalculator.java`

### 2. Desktop Web Tester

The desktop tester is in:

- `LRF_App/index.html`

This page is useful for:

- connecting to the device using Web Serial in Chrome or Edge
- viewing live range data
- checking packet parsing and CRC handling
- testing GPS / heading / pitch based target calculations in a fast way

## Hardware Requirements

You need:

- PTFG Laser Range Finder module
- USB to TTL serial converter such as:
  - CP2102
  - FT232RL
  - CH340
- Android phone with USB OTG support
- proper 3.3V power and wiring for the module

Important:

- the PTFG module is a UART TTL device, not a native USB device
- it should not be powered directly from 5V if the module expects 3.3V
- `PWR_EN` must be driven high for normal operation

## Communication Details

The project uses serial communication with:

- baud rate: `115200`
- data bits: `8`
- parity: `none`
- stop bits: `1`

Example commands:

- start continuous measurement: `FA 01 FF 04 01 00 00 00 00 FF`
- stop measurement: `FA 01 FF 04 00 00 00 00 00 FE`

Example response:

- `FB 03 00 04 01 00 4C 00 4F`

In this example:

- distance = `0x004C` decimeters
- final distance = `7.6 m`

## How Target Coordinates Are Estimated

The target location is computed from:

1. current user GPS position
2. phone heading / azimuth
3. phone pitch
4. measured laser distance

The flow is:

1. read slant distance from the laser
2. convert slant distance to horizontal distance using pitch
3. project a destination point from the user's coordinates using bearing and distance
4. show target latitude and longitude

## Current Use Case

This project is mainly useful for:

- field testing of the PTFG laser range finder
- verifying range accuracy
- validating serial packets and CRC
- testing sensor-fused target coordinate estimation
- preparing for later ATAK integration

## Build and Run

### Android App

Open the project in Android Studio and build the `app` module.

Typical command:

```powershell
.\gradlew.bat assembleDebug
```

### Desktop Tester

Open `LRF_App/index.html` in Chrome or Edge and allow:

- camera
- location
- serial access
- orientation access if supported by the device

## Notes

- target accuracy depends heavily on GPS quality, compass quality, device orientation alignment, and correct wiring
- the distance parser and coordinate math are only as good as the incoming sensor values
- for professional field accuracy, heading correction and physical alignment of the phone and laser are important

## Future Direction

Possible future improvements:

- better heading correction using magnetic declination
- improved camera-to-sensor alignment
- support for more USB serial adapters
- richer logging and packet diagnostics
- ATAK plugin integration
- target elevation support

