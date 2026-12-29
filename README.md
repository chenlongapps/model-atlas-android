<p align="center">
  <img src="app/src/main/ic_launcher-playstore.png" width="104" alt="ModelAtlas">
</p>
<h1 align="center">ModelAtlas Android</h1>
<p align="center">Find AI models and compare specs, prices and benchmark scores on Android.</p>
<p align="center">
  <img src="https://img.shields.io/badge/Android-13%2B-42566A" alt="Android 13+">
  <img src="https://img.shields.io/badge/Kotlin-2.4-575073" alt="Kotlin 2.4">
  <img src="https://img.shields.io/badge/Jetpack-Compose-365E57" alt="Jetpack Compose">
</p>
<p align="center">
  <strong><a href="https://github.com/chenlongapps/model-atlas-android/releases/latest">Download latest APK</a></strong>
  &nbsp; · &nbsp; <a href="README.md">English</a> / <a href="README.zh-CN.md">简体中文</a>
</p>

> [!WARNING]
> This project is in early development. Backward compatibility is not guaranteed before the 1.0.0 release. Updates may result in local data loss or require reinstallation.

## Screenshots

<p align="center">
  <a href="docs/assets/screenshots/catalog.webp"><img src="docs/assets/screenshots/catalog.webp" width="31%" alt="Catalog"></a>
  <a href="docs/assets/screenshots/details.webp"><img src="docs/assets/screenshots/details.webp" width="31%" alt="Model details"></a>
  <a href="docs/assets/screenshots/benchmarks.webp"><img src="docs/assets/screenshots/benchmarks.webp" width="31%" alt="Leaderboards"></a>
</p>

<p align="center">
  <a href="docs/assets/screenshots/compare.webp"><img src="docs/assets/screenshots/compare.webp" width="31%" alt="Comparison"></a>
  <a href="docs/assets/screenshots/assistant.webp"><img src="docs/assets/screenshots/assistant.webp" width="31%" alt="AI assistant welcome screen"></a>
  <a href="docs/assets/screenshots/appearance.webp"><img src="docs/assets/screenshots/appearance.webp" width="31%" alt="Appearance"></a>
</p>

Version 0.1.0 · Simplified Chinese · Dark mode · Tap any screenshot for full size.

## Features

- **Discover models** by name, ID or lab. Combine filters for weight availability and input or output modalities.
- **Explore a model** across three tabs covering specifications and licensing, provider prices, and benchmark runs with their test conditions.
- **Save favorites** from the detail view. They stay at the top of the catalog across refreshes.
- **Browse leaderboards** by benchmark version, metric and unit. Open a top-three preview to see the full ranking.
- **Compare two models** side by side, isolate differences and chart shared benchmark scores on the same scale.
- **Ask the AI assistant** to look up models, prices or scores. Resume a conversation with its original data cards and your unsent draft.
- **Personalize the app** with light, dark or system mode, dynamic colors, 14 presets or a custom hue.

## Highlights

**Liquid Glass** · The floating navigation bar samples the page behind it, applying vibrancy, blur and refraction. Drag the lens across tabs and release to let it snap into place.

**Motion Design** · The system splash icon and the catalog entrance share one animation clock. Model cards expand into details through shared elements. Predictive back lets you scrub the transition and cancel without losing your place.

**Generative UI** · Ask “Which three models lead SWE-bench Pro?” The assistant can call read-only catalog tools and insert a native leaderboard into a streaming Markdown reply. Model cards, scores and price tables use records returned by that query.

**Local-first** · Browse the bundled catalog and benchmarks offline from the first launch. Prices arrive with the first successful sync. A failed refresh leaves the last snapshot available.

## Architecture

```mermaid
flowchart TD
    A["ModelAtlas Data + Models.dev"] --> B["Catalog repository"]
    B -->|Atomic refresh| C["Room 3"]
    C -->|Local queries| D["ViewModels"]
    D -->|UI state| E["Compose screens"]
    C -->|Read-only tools| F["Chat orchestrator"]
    F <-->|HTTPS / SSE| G["Configured AI service"]
    F -->|Reply blocks| D
```

The single `:app` module separates network DTOs, stored records and app models. Catalog refreshes commit both sources together. The list reads an explicit snapshot, so unrelated database writes never reshuffle it. Favorites are stored separately.

Navigation 3 hosts the main pager and the assistant as separate routes. Routes collect state with the lifecycle and pass it to Compose screens alongside event callbacks.

## Tech Stack

| Area | Technologies |
| --- | --- |
| UI | Jetpack Compose, Material 3, Backdrop, MaterialKolor |
| Architecture | Kotlin, ViewModel, Coroutines, Flow, Hilt, Navigation 3, Navigation Event |
| Networking | Retrofit, OkHttp, kotlinx.serialization |
| Storage | Room 3, DataStore, Android Keystore |
| AI | OpenAI Chat Completions & Responses, Anthropic Messages, Gemini GenerateContent, SSE, tool calling |
| Testing | JUnit, kotlinx-coroutines-test, MockWebServer, Compose UI Test, Espresso |

The assistant uses your API endpoint, model ID and key. It streams replies over Server-Sent Events (SSE) and sends conversation context and tool results to the configured service. History and drafts are stored locally. DataStore holds the API key encrypted with AES-256-GCM using a key held in Android Keystore.

## Installation

**Android 13 (API 33) or later.** [v0.1.0](https://github.com/chenlongapps/model-atlas-android/releases/tag/v0.1.0) is the first public release.

1. Download the APK and `SHA256SUMS.txt` from the [same GitHub release](https://github.com/chenlongapps/model-atlas-android/releases/latest). For v0.1.0 the APK is `ModelAtlas-v0.1.0.apk`.
2. In the download directory, run `sha256sum -c SHA256SUMS.txt` on Linux or `shasum -a 256 -c SHA256SUMS.txt` on macOS.
3. Once the APK reports `OK`, open it on Android and follow the installation prompts.

**Known issues in v0.1.0** · Tap **Stop** before leaving an active reply. Leaving alone may keep generation running and incur charges. Some return-animation tests after removing a favorite still fail on the API 37 emulator.

All four protocols passed smoke tests through one gateway. [Device and provider validation](docs/llm-audit.md) remains incomplete.

## Build from Source

Use JDK 25 for the Gradle daemon and install Android SDK Command-line Tools (latest). Set `JAVA_HOME` and `ANDROID_HOME` to the JDK and SDK directories. Java source and target compatibility are set to 17.

```sh
git clone https://github.com/chenlongapps/model-atlas-android.git
cd model-atlas-android
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platforms;android-37.2" "build-tools;36.0.0"
./gradlew :app:assembleDebug
```

The Debug APK at `app/build/outputs/apk/debug/app-debug.apk` can be installed alongside the release build. No signing setup or AI credentials are required for Debug. Keep [builds with local test credentials](docs/debug-release-coexistence.md) private.

## Data Sources

- [ModelAtlas Data](https://github.com/chenlongapps/model-atlas-data) supplies canonical models, benchmark definitions, results and Chinese descriptions.
- [Models.dev](https://models.dev/) supplies services and prices in USD per million tokens. Only an explicit `canonical_model_id` links a service to a model. Missing prices remain distinct from zero.

## Documentation

[Documentation index](docs/README.md) · [Repository guide](AGENTS.md) · [Report an issue](https://github.com/chenlongapps/model-atlas-android/issues)

| Topic | Guides in Chinese |
| --- | --- |
| App | [Architecture](docs/architecture.md) · [Design](docs/Design.md) · [Page fields](docs/page-information.md) |
| Data | [Atlas contract](docs/atlas-data.md) · [Pricing](docs/data-source.md) · [Local storage](docs/local-data.md) |
| Assistant | [Chat and credentials](docs/chat.md) · [API protocols](docs/llm-api.md) · [Compatibility audit](docs/llm-audit.md) |
| Delivery | [Testing](docs/testing.md) · [Debug and Release](docs/debug-release-coexistence.md) · [Publishing](docs/release.md) |

## Roadmap

The current [priority](TODO.md) is to resolve app update issues. Further plans include better large-screen layouts, broader language support and exploring a glass top bar for model details.

## License & Acknowledgements

[chenlongapps](https://github.com/chenlongapps) has not selected a project license yet.

Thanks to ModelAtlas Data, Models.dev, the benchmark maintainers and [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass). ModelAtlas is independent of Models.dev and the model providers. See **Settings → About → Data sources and licenses** and the [logo notices](https://chenlongapps.github.io/model-atlas-data/third-party-notices.txt).
