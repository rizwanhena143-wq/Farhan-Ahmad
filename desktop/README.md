# Fam Sound Tracker — Ecosystem Setup, Testing & Release Build Guide

Fam Sound Tracker consists of a native Kotlin/Compose Android app and three native desktop companion hosts sharing the **FST1** encrypted audio protocol (48 kHz, 16-bit Stereo PCM, 10ms frames, ECDH P-256 + HKDF-SHA256 + AES-256-GCM, NTP-style clock sync).

---

## 1. Network & Ports

| Port | Protocol | Purpose |
| :--- | :--- | :--- |
| `49150` | UDP Broadcast | LAN Companion Discovery Beacon (`FST1`) |
| `49151` | TCP | ECDH Pairing Handshake, Encrypted Controls, Volume & Clock Sync |
| `49152` | UDP / TCP | 48 kHz Stereo PCM Audio Stream (UDP on Wi-Fi, TCP over USB) |

---

## 2. Running the Desktop Companions

### Windows (`desktop/windows/`) — WASAPI Loopback
Requirements: [.NET 8 SDK](https://dotnet.microsoft.com/download) on Windows 10/11.
```powershell
cd desktop/windows
dotnet run
```
- Captures default Windows playback audio via `WasapiLoopbackCapture`.
- Controls Windows master speaker volume & mute via `MMDevice.AudioEndpointVolume`.
- Displays a terminal QR code and 6-digit pairing code.

### macOS (`desktop/macos/`) — ScreenCaptureKit + CoreAudio
Requirements: macOS 13 (Ventura) or newer, Xcode Command Line Tools (`swift`).
```bash
cd desktop/macos
swift run
```
- Uses `SCStream` (`capturesAudio = true`) to capture system playback without needing virtual audio drivers.
- Grant **Screen & System Audio Recording** permission when prompted by macOS.
- Controls Mac speaker volume & mute via CoreAudio.

### Linux (`desktop/linux/`) — PipeWire / PulseAudio
Requirements: Python 3.10+, `pulseaudio-utils` (`parec`, `pactl`) or PipeWire Pulse compatibility (`pipewire-pulse`).
```bash
cd desktop/linux
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
python3 famsound_linux.py
```

---

## 3. USB Connection Mode (Ultra-Low Jitter)

To stream audio over a USB cable without Wi-Fi congestion:
1. Enable **USB Debugging** on the Android device and connect it to the laptop via USB.
2. Run ADB reverse port forwarding from the laptop:
   ```bash
   adb reverse tcp:49151 tcp:49151
   adb reverse tcp:49152 tcp:49152
   ```
3. In the Android app (**Connect Devices** screen), select **USB Tunnel**, enter host `127.0.0.1`, port `49151`, and the 6-digit pairing code displayed by the desktop companion.

---

## 4. Testing & Hardware Verification Matrix

### Automated JVM & Robolectric Tests (Included)
Run locally in the Android project root:
```bash
gradle :app:testDebugUnitTest
```
Covers:
- `ProtocolCryptoTest`: P-256 ECDH key exchange, HKDF-SHA256 derivation, HMAC pairing verification, AES-256-GCM control & audio frame encode/decode, QR URI parsing.
- `ClockSynchronizerAndBufferTest`: NTP 4-timestamp clock offset estimation, drift PPM calculation, out-of-order jitter buffering, Packet Loss Concealment (PLC).
- `FamSoundRobolectricTest`: Compose UI navigation & controls (Welcome, Dashboard, Connect Devices, Volume Controls, Sync Settings).

### Hardware Verification Required on Physical Devices
Because audio hardware loopback, live Wi-Fi RF jitter, and physical camera lenses cannot be exercised in a headless container, verify on physical hardware:
- Windows `WasapiLoopbackCapture` + `MMDevice` volume integration on Windows 10/11.
- macOS `ScreenCaptureKit` system audio capture permission prompt & CoreAudio volume on macOS 13+.
- Linux `parec`/`pw-record` monitor capture and `pactl` volume control.
- End-to-end acoustic sync calibration between physical laptop speakers and Android speakers.
- CameraX QR scanning against a physical monitor/screen.

---

## 5. Building a Signed Release Android APK

`app/build.gradle.kts` is pre-configured with a `release` signingConfig reading `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD`:

```bash
export KEYSTORE_PATH=/path/to/your-release-key.jks
export STORE_PASSWORD=your_store_password
export KEY_PASSWORD=your_key_password
gradle :app:assembleRelease
```
Output APK: `app/build/outputs/apk/release/app-release.apk`.
