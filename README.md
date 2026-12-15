# Gateway Device App (GDA) — Java

Gateway side of an end-to-end IoT system built in the **Internet of Things** course of my MSc (2026), following *Programming the Internet of Things* (Andy King, O'Reilly). Group project (G4).

It works together with the edge device: **[2026-IoT-CDA-G4](https://github.com/Josefelipedev/2026-IoT-CDA-G4)** (Python).

## What it does

- **System performance** — CPU, memory and disk usage monitoring.
- **Data model** — `SensorData`, `ActuatorData`, `SystemPerformanceData`, `SystemStateData` with JSON conversion (Gson).
- **MQTT** — Eclipse Paho client (`MqttAsyncClient`) with **authentication and TLS**, waits for a free in-flight slot instead of dropping publishes; receives CDA telemetry and sends actuator commands.
- **CoAP** — Californium server with resource handlers for telemetry, system performance and observable actuator commands.
- **Edge analytics** — analyzes CDA humidity and sends humidifier on/off commands back to the device.
- **DeviceDataManager** — central orchestration that connects MQTT, CoAP and the message listeners.

## Architecture

```
CDA ──MQTT / CoAP──▶ DeviceDataManager ──▶ humidity analysis ──▶ actuator command ──▶ CDA
                          │
                          └── SystemPerformanceManager (CPU / memory / disk)
```

## Run

```bash
# edit config/PiotConfig.props (broker host, credentials file, TLS)
mvn clean package
mvn exec:java -Dexec.mainClass=programmingtheiot.gda.app.GatewayDeviceApp
```

Tests are under `src/test/java` (unit and integration).

## Branches

Each lab module has its own branch (`labmodule02` … `labmodule10`); `main` has the merged work.

## Stack

Java · Maven · Eclipse Paho MQTT · Eclipse Californium (CoAP) · Gson · JUnit
