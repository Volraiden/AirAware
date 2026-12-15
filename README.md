# AirAware

iPhone app (SwiftUI, iOS 17+) and Arduino sketch for the AirAware air sensor.

## Run on an iPhone
1. Open `AirAware.xcodeproj` in Xcode 16 or newer.
2. Click the blue AirAware project, then Signing & Capabilities, and choose your Apple ID as Team. If Xcode says the bundle ID is taken, change `com.dlb.airaware`.
3. Connect the iPhone, select it at the top and press Run. Turn on Developer Mode on the phone if asked.

With a free Apple ID the app stops opening after 7 days; press Run again.
The simulator has no Bluetooth. Use Settings > Demo sensor there.

## Hardware: changes to the original diagram
- **Use an HM-10 (or AT-09) instead of the HC-05.** iPhone apps can't connect to the HC-05.
- **D11 to RXD needs a voltage divider:** D11 - 1 kΩ - RXD - 2 kΩ - GND.
- **Battery plus goes to VIN, not 5V.**
- The MQ-135 heater draws a lot, so a 9 V battery runs down quickly. Use a USB power bank for longer sessions.

Upload `Arduino/AirAwareSensor/AirAwareSensor.ino`, then in the app: Settings > Find my sensor.
Don't pair the HM-10 in iPhone Settings.

## What the numbers mean
- **Sensor, 0-1023:** raw MQ-135 signal. It reacts to smoke and several gases together, so it can't tell them apart, can't measure PM2.5 and is not an AQI. Run a new sensor for a day or so, note its value in clean air, and set the limit well above that.
- **AQI, PM2.5, PM10, CO2, NO2:** Open-Meteo's forecast model for your area, not a measurement at your position.

The Arduino sends one line per second: `AQ:412`, or `WARM:60` while warming up.

## Limits
- Sensor alerts work in the background while the sensor stays connected, but not if you swipe the app closed.
- City alerts are checked when the app refreshes.
- Open-Meteo is free for non-commercial use only.

## Android

Kotlin + Jetpack Compose app in `Android/` with the same four tabs as iOS: Home, Advice, Map, Settings. It alerts when the sensor reads above 400 (default, adjustable) and when city AQI is above 150.

- **Build:** open `Android/` in Android Studio, or `cd Android && ./gradlew assembleDebug` (JDK 17+). Tests: `./gradlew :app:testDebugUnitTest`. minSdk 26.
- **Sensor:** unlike iOS, Android works with the **HC-05** as is. Pair it in system Bluetooth settings first (PIN 1234 or 0000). An **HM-10** (BLE) also works. The app reads lines like `AQ:412` / `WARM:60`.
- **Background:** while a sensor is connected a foreground service keeps alerts running.
- **Data:** Open-Meteo (free, no key). The map is drawn in-app, so no Maps key is needed.
- **Calibration:** Settings → *Calibrate in clean air* (sensor connected, outdoors, a few minutes after power-on). The app remembers the baseline and shifts readings so clean air reads about 150; the Arduino sketch is unchanged.
- **History:** the sensor card is joined by a 24 h graph of your own readings (one per minute, stored on the phone), with the alert limit dashed.
- **"Air is clean again"** notification after an alert, once the reading drops 30 below the limit.
- **No hardware?** Settings → Demo sensor.
