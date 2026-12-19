<div align="center">

<img src="app/src/main/res/drawable/ic_logic_analyzer_mark.png" alt="My Logic Analyzer icon" width="88" />

# My Logic Analyzer

**Native Android USB OTG host client for the Raspberry Pi Pico 2 (RP2350) Logic Analyzer running Dr. Gusman's (`gusmanb/logicanalyzer`) V6 firmware — zero mock data, real hardware capture up to 200 MS/s.**

<p>
  <img alt="Platform" src="https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white" />
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" />
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" />
  <img alt="Hardware" src="https://img.shields.io/badge/RP2350-Pico_2_USB_OTG-C51A4A?style=for-the-badge&logo=raspberrypi&logoColor=white" />
  <img alt="Sample Rate" src="https://img.shields.io/badge/Sample_Rate-Up_to_200_MS%2Fs-FA633C?style=for-the-badge" />
  <img alt="Min SDK" src="https://img.shields.io/badge/minSdk-24-252A32?style=for-the-badge" />
</p>

<p>
  <code>CH0–CH23 (GP2–GP28)</code> &bull;
  <code>8 / 16 / 24 CH Modes</code> &bull;
  <code>I2C / UART / SPI Decoders</code> &bull;
  <code>.lac / .sr / .csv Export</code> &bull;
  <code>GitHub Actions CI</code>
</p>

</div>

---

## 📸 Screenshots

All screenshots below are real hardware captures on a **Raspberry Pi Pico 2 (RP2350)** running `LOGIC_ANALYZER_PICO_2_V6_0` over USB OTG (`0x1209:0x3020`).

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/waveform-capture.jpg" alt="Waveform Capture at 200 MS/s" width="100%" />
      <br />
      <sub><b>Waveform Viewer</b> — 200 MS/s &bull; 131.1 kPts &bull; Zoomed ΔT 0.1 µs (~10.3 MHz)</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/protocol-decoder.jpg" alt="Protocol Decoder Screen" width="100%" />
      <br />
      <sub><b>Protocol Decoder</b> — I2C, UART & SPI pin mapping + pattern trigger & buffer stats</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/trigger-config.jpg" alt="Trigger Configuration Screen" width="100%" />
      <br />
      <sub><b>Trigger Config</b> — 8/16/24 CH width mode, sample depth (2k–128k), Edge / Pattern / Fast</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/settings-probes.jpg" alt="Settings and Active Probes Screen" width="100%" />
      <br />
      <sub><b>Settings & Export</b> — Hardware telemetry, probe rename/toggle (CH0–CH23), export & logs</sub>
    </td>
  </tr>
</table>

---

## ✨ Key Features

- **Real USB OTG CDC ACM Driver (`gusmanb/logicanalyzer`)** — Thread-safe `UsbManager` bulk I/O with ARM Cortex-M33 aligned `CAPTURE_REQUEST` framing, `0xF0` byte escaping, USB 64-byte ZLP handling, `0xFF` abort/resync recovery, and post-timeout alive probing.
- **High-Speed Waveform Rendering** — Zero-boxing `IntArray` sample storage with viewport pixel-column decimation (`WaveformDecimator`) so 131k-point captures pan and pinch-zoom smoothly down to sub-microsecond resolution (`0.1 µs` / ~32 samples on screen).
- **Flexible Channel Mapping (`CH0–CH23`)** — Clean logical channel numbering mapped directly to physical RP2350 pins (`GP2–GP22`, `GP26–GP28`), with per-probe enable/disable toggles and inline custom renaming across all views and exports.
- **Hardware Triggers & Width Modes** — Supports `8 CH` (127k max), `16 CH` (63k max), and `24 CH` (31k max) buffer widths, `2k–128k` sample depth (default `32k`), `Edge` (default `CH0`), `Pattern` (up to 16 contiguous bits), and `Fast` (up to 5 contiguous bits) triggers, with live inline warnings for interior `X` gaps and pin limits.
- **Configurable Protocol Decoders** — On-device `I2C`, `UART (8N1)`, and `SPI (Mode 0 MSB)` decoders (all disabled by default) with dynamic probe pin assignment and active-low CS gating.
- **Export & Diagnostics** — Export real captures to `gusmanb (.lac)`, `sigrok (.sr)`, or `CSV (.csv)`. Built-in `PicoLA` diagnostic log viewer with level filters, copy-to-clipboard, and file export for troubleshooting hardware frames.

---

## 🗂️ Project Structure

```text
.
├── .github/
│   └── workflows/
│       └── android-ci.yml            # GitHub Actions CI: test, build & sign Debug/Release APK & AAB
├── app/
│   ├── build.gradle.kts              # Module build config, SDK versions, signing & dependencies
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml   # USB host feature & device-attached intent filter
│       │   ├── java/com/example/
│       │   │   ├── MainActivity.kt
│       │   │   ├── data/
│       │   │   │   ├── DiagnosticLogger.kt        # Structured ring-buffer logger + hex preview
│       │   │   │   ├── GusmanbUsbClient.kt        # USB OTG CDC ACM driver & gusmanb wire protocol
│       │   │   │   ├── LogicAnalyzerModels.kt     # Domain models, pin map, UI & trigger state
│       │   │   │   ├── LogicAnalyzerRepository.kt # Capture orchestration, re-decode & file export
│       │   │   │   ├── ProtocolDecoderEngine.kt   # I2C / UART / SPI software protocol decoders
│       │   │   │   └── WaveformDecimator.kt       # Min/max/exit pixel-column trace decimator
│       │   │   └── ui/
│       │   │       ├── LogicAnalyzerViewModel.kt  # StateFlow MVVM controller & coroutine jobs
│       │   │       ├── components/
│       │   │       │   ├── BottomNavBar.kt
│       │   │       │   ├── WaveformCanvas.kt      # High-perf Compose Canvas + pinch/pan/cursors
│       │   │       │   └── WaveformMiniMap.kt     # Full-buffer overview scrubber
│       │   │       ├── screens/
│       │   │       │   ├── WaveformScreen.kt
│       │   │       │   ├── ProtocolDecoderScreen.kt
│       │   │       │   ├── TriggerConfigScreen.kt
│       │   │       │   └── SettingsScreen.kt
│       │   │       └── theme/
│       │   │           ├── Color.kt
│       │   │           ├── Theme.kt
│       │   │           └── Type.kt
│       │   └── res/
│       │       ├── drawable/         # Adaptive icon layers & brand mark
│       │       ├── font/             # Bundled Inter & JetBrains Mono TTFs
│       │       └── xml/
│       │           └── device_filter.xml          # RP2040/RP2350 & CDC USB device filter
│       └── test/                     # Unit & Robolectric test setup
├── docs/                             # README screenshots
│   ├── waveform-capture.jpg
│   ├── protocol-decoder.jpg
│   ├── trigger-config.jpg
│   └── settings-probes.jpg
├── gradle/
│   └── libs.versions.toml            # Centralized dependency version catalog
├── build.gradle.kts
├── settings.gradle.kts
└── .gitignore
```

---

## 🏗️ App System Architecture

The app follows a unidirectional **MVVM + Repository** architecture separating low-level USB CDC I/O, sample memory processing, and Compose UI rendering across dedicated coroutine dispatchers.

```mermaid
flowchart TB
    subgraph HW["Hardware Layer"]
        PICO["Raspberry Pi Pico 2 (RP2350)<br/>gusmanb/logicanalyzer V6 Firmware<br/>PIO + DMA → Internal SRAM"]
    end

    subgraph DATA["Data & Driver Layer (Dispatchers.IO / Default)"]
        USB["GusmanbUsbClient<br/>USB Host CDC ACM • Mutex-serialized I/O<br/>0x55AA framing • 0xF0 escape • 0xFF abort"]
        REPO["LogicAnalyzerRepository<br/>Capture orchestration • Export (.lac/.sr/.csv)"]
        DEC["ProtocolDecoderEngine<br/>I2C • UART (8N1) • SPI (Mode 0)"]
        DECIM["WaveformDecimator<br/>O(columns) min/max/exit bucketing"]
        LOG["DiagnosticLogger<br/>Structured ring buffer + TX/RX hex"]
    end

    subgraph STATE["State Layer"]
        VM["LogicAnalyzerViewModel<br/>StateFlow&lt;LogicAnalyzerUiState&gt;"]
    end

    subgraph UI["UI Layer (Jetpack Compose • Material 3)"]
        WF["WaveformScreen<br/>Canvas + MiniMap + Cursors"]
        PD["ProtocolDecoderScreen<br/>Pin Mapper + Packet View"]
        TR["TriggerConfigScreen<br/>Width / Depth / Edge / Pattern"]
        ST["SettingsScreen<br/>Probes • Export • Logs"]
    end

    PICO <-->|"USB OTG Bulk IN/OUT<br/>12 Mbps Full-Speed CDC"| USB
    USB --> REPO
    REPO --> DEC
    REPO -->|"CaptureBuffer (IntArray)"| VM
    VM --> DECIM
    DECIM -->|"DecimatedChannelTrace"| VM
    USB -.-> LOG
    REPO -.-> LOG
    VM --> WF & PD & TR & ST
```

### Data Flow
1. **Handshake** — `GusmanbUsbClient` claims CDC `COMM` + `DATA` interfaces, sets `115200 8N1` + `DTR/RTS`, sends `CMD_DEVICE_INFO (0x00)`, and parses the firmware banner (e.g. `LOGIC_ANALYZER_PICO_2_V6_0`).
2. **Arm & Capture** — Builds an ARM-aligned 49-byte `CAPTURE_REQUEST` (`cmd = 0x01`) with `0xF0` escaping, validates trigger bounds, waits for `CAPTURE_STARTED`, then streams raw packed binary samples straight into a primitive `IntArray` with JVM heap headroom checks.
3. **Decode & Render** — On `Dispatchers.Default`, `ProtocolDecoderEngine` decodes enabled buses and `WaveformDecimator` buckets only the visible time window to ≤680 pixel columns so Compose `Canvas` renders at high frame rates even for 131k-sample captures.
4. **Recovery** — Any trigger timeout or cancel issues `0xFF` abort + RX FIFO drain; an ack timeout triggers a `DEVICE_INFO` liveness probe to distinguish a stuck trigger loop from a hung overclock clock.

---

## 🛠️ Tech Stack

| Layer | Technology | Version |
| :--- | :--- | :--- |
| **Language** | Kotlin | `2.4.21` |
| **UI Framework** | Jetpack Compose + Material 3 | BOM `2026.06.01` |
| **Build System** | Android Gradle Plugin (Kotlin DSL) | `9.1.1` |
| **Async / Concurrency** | Kotlin Coroutines & `StateFlow` | `1.10.2` |
| **Architecture** | MVVM + Repository (`Lifecycle ViewModel`) | `2.8.7` |
| **Hardware Comms** | Native Android USB Host API (`android.hardware.usb`) | SDK 24–37 |
| **Typography** | Inter & JetBrains Mono (bundled `.ttf`) | Local assets |
| **Testing** | JUnit 4 / Robolectric / Coroutines Test | `4.13.2` / `4.16.1` |
| **CI/CD** | GitHub Actions (JDK 21, `setup-gradle`, `apksigner`) | `.github/workflows/android-ci.yml` |

**Android SDK Targets:** `minSdk = 24` (Android 7.0) &bull; `compileSdk = 37` &bull; `targetSdk = 37` &bull; `applicationId = com.aistudio.logicanalyzer.pico2x`

---

## 🔨 How to Build

### Prerequisites
- **JDK 21** (Temurin / OpenJDK)
- **Android Studio** (or Android SDK command-line tools with API 37 installed)
- Optional: a Raspberry Pi Pico 2 (RP2350) flashed with [`gusmanb/logicanalyzer`](https://github.com/gusmanb/logicanalyzer) V6 firmware and a USB OTG adapter/cable

### Local Build (CLI)

```bash
# 1. Clone the repository
git clone https://github.com/<your-username>/<your-repo>.git
cd <your-repo>

# 2. Ensure Gradle wrapper is executable and empty .env exists (Secrets plugin)
chmod +x gradlew
touch .env

# 3. Run unit tests
./gradlew :app:testDebugUnitTest

# 4. Build Debug APK
./gradlew :app:assembleDebug
```

Debug APK output:
```text
app/build/outputs/apk/debug/app-debug.apk
```

### Signed Release Build (CLI)

```bash
export KEYSTORE_PATH=/path/to/my-upload-key.jks
export STORE_PASSWORD=<store-password>
export KEY_PASSWORD=<key-password>

./gradlew :app:assembleRelease :app:bundleRelease
```

Outputs:
- APK: `app/build/outputs/apk/release/app-release.apk`
- AAB: `app/build/outputs/bundle/release/app-release.aab`

---

## 🚀 How to Deploy

### 1. Install on an Android Device
```bash
# Via ADB (USB debugging enabled)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
Or copy `app-debug.apk` / `app-release.apk` directly onto your Android device and install via the file manager (allow unknown sources for that app).

### 2. Automated CI/CD via GitHub Actions
The included workflow (`.github/workflows/android-ci.yml`) runs on pushes to `main`/`master`, pull requests, manual dispatch, and `v*` tags:

1. **Pull Requests / Pushes** — Runs unit tests, builds, signs (`v1/v2/v3`), verifies with `apksigner` & `zipalign`, and uploads `my-logic-analyzer-debug-apk`.
2. **Release Secrets (Optional)** — Configure these repository secrets under **Settings → Secrets and variables → Actions** for consistent release signing:
   - `RELEASE_KEYSTORE_BASE64` — base64-encoded `.jks` upload keystore
   - `STORE_PASSWORD` — keystore password
   - `KEY_PASSWORD` — key password
   *(If unset, CI generates a temporary keystore automatically.)*
3. **Publishing a Release** — Push a semantic version tag:
   ```bash
   git tag v1.0.0
   git push origin v1.0.0
   ```
   GitHub Actions automatically uploads both `app-release.apk` and `app-release.aab` and creates a GitHub Release with generated notes.

### 3. Connect the Hardware
1. Flash `gusmanb/logicanalyzer` V6 firmware (`.uf2`) onto your **Raspberry Pi Pico 2 (RP2350)**.
2. Plug the Pico 2 into your Android phone using a **USB OTG data cable**.
3. Approve the USB permission prompt — the top badge turns **● Connected**.
4. Select your sample rate (e.g., `120 MS/s` or `200 MS/s` if supported by your firmware build), pick `Sample Depth` (defaults to `32k`), configure your trigger (`Edge` on `CH0` by default), and tap **RUN CAPTURE**.

### 4. Removing `public/assets/aistudio` from Git Remote
`public/assets/aistudio/` is now listed in `.gitignore`. If the folder was already pushed to your remote repository, untrack it without deleting local files:

```bash
git rm -r --cached public/assets/aistudio
git add .gitignore docs/ README.md
git commit -m "docs: add modern README with 2x2 screenshots and ignore public/assets/aistudio"
git push
```

---

## 📄 Notes & Acknowledgements

- Built for the open-source **[gusmanb/logicanalyzer](https://github.com/gusmanb/logicanalyzer)** firmware by Dr. Gusman.
- Default `CAPTURE_REQUEST` compatibility targets `LOGIC_ANALYZER_PICO_2_V6_0` (RP2350). Standard vs. overclocked sample rates (`120 MS/s` / `200 MS/s` / `400 MS/s`) depend on the flashed `.uf2` build.
- Exported `.sr` / `.lac` / `.csv` files can be opened directly in **PulseView / sigrok** or the desktop Logic Analyzer client.
