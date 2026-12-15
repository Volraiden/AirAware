// AirAware sensor: Arduino UNO + MQ-135 + HM-10 (Bluetooth LE) + 2 LEDs
//
// MQ-135  VCC->5V   GND->GND   AO->A0
// HM-10   VCC->5V   GND->GND   TXD->D10
//         RXD<-D11 through a divider: D11 --1k-- RXD --2k-- GND (RXD is a 3.3 V pin)
// Green LED: D8 -> 220 ohm -> LED -> GND
// Red LED:   D9 -> 220 ohm -> LED -> GND
// Battery: + -> switch -> VIN (never the 5V pin), - -> GND

#include <SoftwareSerial.h>

const byte SENSOR_PIN = A0;
const byte GREEN_LED = 8;
const byte RED_LED = 9;
const int LIMIT = 400;              // raw reading 0-1023, not an AQI
const int HYSTERESIS = 30;          // stops the LEDs flickering around the limit
const unsigned long WARMUP_MS = 60000UL;

SoftwareSerial ble(10, 11);         // RX, TX
bool polluted = false;

void sendLine(const __FlashStringHelper *label, int value) {
  ble.print(label);    ble.print(value);    ble.print('\n');
  Serial.print(label); Serial.print(value); Serial.print('\n');
}

int readSensor() {
  long sum = 0;
  for (byte i = 0; i < 20; i++) {
    sum += analogRead(SENSOR_PIN);
    delay(5);
  }
  return sum / 20;
}

void setup() {
  pinMode(GREEN_LED, OUTPUT);
  pinMode(RED_LED, OUTPUT);
  Serial.begin(9600);
  ble.begin(9600);                  // HM-10 factory speed
}

void loop() {
  unsigned long now = millis();
  static bool warm = false;
  if (!warm && now >= WARMUP_MS) warm = true;

  if (!warm) {
    // Both LEDs blink while the heater warms up; readings are too high until then.
    bool on = (now / 1000) % 2;
    digitalWrite(GREEN_LED, on);
    digitalWrite(RED_LED, on);
    sendLine(F("WARM:"), (WARMUP_MS - now) / 1000);
    delay(1000);
    return;
  }

  int value = readSensor();
  if (value > LIMIT) polluted = true;
  else if (value < LIMIT - HYSTERESIS) polluted = false;

  digitalWrite(RED_LED, polluted);
  digitalWrite(GREEN_LED, !polluted);
  sendLine(F("AQ:"), value);
  delay(900);
}
