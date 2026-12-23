# MultiVPN - Android VPN Application

Professional Android VPN application built with modern development practices.

## 📋 Project Overview

MultiVPN is a feature-rich VPN application for Android that provides secure network connections with:
- Native Android implementation (Kotlin)
- Material You (Material 3) Jetpack Compose UI
- Core-agnostic VPN adapters for sing-box, Xray, Clash/mihomo, plus helper tools (ByeDPI, WARP, DNSCrypt, I2P)
- Basic / Standard / Pro experience tiers with a responsive sidebar/bottom-nav shell
- JSON theme marketplace (`store/themes/`) with live previews, import/export and CSS/system-bar sync
- Extension store stored in the repository `store/` folder and synced automatically
- Modern architecture patterns (MVVM, Repository pattern)
- Comprehensive dependency injection (Hilt)
- Local database support (Room)
- Firebase integration
- Production-ready security practices

## 🛠 Tech Stack

### Android & Kotlin
- **Minimum SDK**: Android 7.0 (API 24)
- **Target SDK**: API 28 (intentional, so downloaded core binaries can be executed)
- **Compile SDK**: Android 14 (API 34)
- **Language**: Kotlin 1.9.10
- **UI**: Jetpack Compose + Material 3 (dynamic Material You colors on Android 12+)

### Architecture & Patterns
- **Pattern**: MVVM (Model-View-ViewModel)
- **Architecture**: Clean Architecture
- **Dependency Injection**: Hilt
- **Coroutines**: For asynchronous operations

### Libraries
- **UI**: Jetpack Compose, Material 3, AndroidX
- **Database**: Room ORM
- **Networking**: Retrofit 2, OkHttp3
- **Logging**: Timber
- **Firebase**: Analytics, Crashlytics, Messaging
- **Testing**: JUnit, Mockito, Espresso, AndroidX Test

## 📦 Project Structure

```
MultiVPN/
├── app/
│   ├── src/
│   │   ├── main/
│   │   │   ├── kotlin/com/multivpn/app/
│   │   │   │   ├── ui/              # Jetpack Compose screens (shell, store, Pro tools)
│   │   │   │   ├── ui/theme/        # Material 3 + JSON theme token integration
│   │   │   │   ├── theme/           # Strict theme schema, parser, CSS bridge, ThemeManager
│   │   │   │   ├── core/            # Core-agnostic adapters and CoreRuntime facade
│   │   │   │   ├── network/         # Connection tracker, traffic graph data, IP/ping probe
│   │   │   │   ├── viewmodel/       # ViewModels
│   │   │   │   ├── domain/          # Domain layer (interfaces, use cases)
│   │   │   │   ├── data/            # Data layer (repositories, DAOs)
│   │   │   │   ├── vpn/             # VPN service implementation
│   │   │   │   ├── service/         # Background services
│   │   │   │   ├── receiver/        # Broadcast receivers
│   │   │   │   ├── di/              # Dependency injection modules
│   │   │   │   └── MultiVpnApplication.kt
│   │   │   ├── res/
│   │   │   │   ├── values/          # English strings and arrays
│   │   │   │   ├── values-ru/       # Russian localization
│   │   │   │   ├── values/          # String, color, style resources
│   │   │   │   └── xml/             # XML configuration files
│   │   │   └── AndroidManifest.xml
│   │   ├── test/                    # Unit tests
│   │   └── androidTest/             # Instrumentation tests
│   ├── build.gradle                 # App-level Gradle configuration
│   └── proguard-rules.pro          # ProGuard rules for code obfuscation
├── store/                           # Extension store (index.json + extensions/*.json)
│   └── themes/                      # JSON theme marketplace (index.json + presets)
├── scripts/                         # Store validator (extensions + themes)
├── build.gradle                     # Root-level Gradle configuration
├── settings.gradle                  # Gradle settings
└── gradle.properties               # Gradle properties
```

## 🚀 Getting Started

### Prerequisites
- Android Studio (Arctic Fox or newer)
- JDK 11 or higher
- Android SDK (API 34)
- Gradle 8.7+ (provided via the Gradle wrapper: `./gradlew`)

### Installation

1. **Clone the repository**
   ```bash
   git clone https://github.com/yourusername/MultiVPN.git
   cd MultiVPN
   ```

2. **Open in Android Studio**
   - Open Android Studio
   - Click "Open an existing project"
   - Select the MultiVPN directory

3. **Sync Gradle files**
   - Android Studio will automatically sync Gradle files
   - Wait for the build to complete

4. **Configure local.properties** (if needed)
   ```properties
   sdk.dir=/path/to/Android/sdk
   ```

5. **Run the application**
   - Click "Run" or press `Shift + F10`
   - Select an emulator or connected device

## 🔧 Build Variants

The project supports two build variants:

### Debug Build
- Full logging enabled
- Debuggable APK
- No code obfuscation
- Optimized for development

### Release Build
- Code obfuscation with ProGuard
- Resource shrinking enabled
- Optimized for performance
- Production-ready

Build the release variant:
```bash
./gradlew assembleRelease
```

## 🧩 Extension store

The extension (core) catalogue lives in [`store/`](store/README.md):

- `store/index.json` lists all extensions and their descriptor files.
- `store/extensions/<id>.json` holds download URL, version, archive format and binary name.
- `store/themes/index.json` + `store/themes/<id>.json` hold the JSON theme marketplace (presets: `compact-pro-dark`, `minimal-light`, `cyber-glass`).
- `syncStoreAssets` in `app/build.gradle` copies `store/` (including `store/themes/`) into generated app assets on every build, and `preBuild` depends on it.
- On launch the app reads the bundled store, then syncs changes from the repository `store/` folder over HTTPS and copies changed files into its private `extension_store/` / `theme_store/` caches. Installed cores show an **Update** action when the repository version differs.
- `scripts/validate_store.py` and the **Extension Store Sync** workflow validate and package the store on every change.

## 🎨 Themes and experience tiers

- **Responsive shell:** sidebar navigation at `>= 768dp`, bottom navigation below; safe-area insets are applied with `safeDrawingPadding()` and edge-to-edge system bars. The theme marketplace shows compact cards with live palette/density preview and **Apply**, **Export JSON**, **Import theme** (clipboard/file) and **Material You** actions.
- **Theme schema:** `meta`, `density`, `colors`, `shapeAndEffects`, `layoutOverrides`; invalid values are reported and fall back to defaults, dimensions are clamped to safe UI ranges. `cardBlur: "0px"` disables backdrop blur. See [`store/README.md`](store/README.md) for every token.
- **ThemeManager:** parses and persists the selected theme, updates Compose `MaterialTheme` tokens and Android system bar colours from `colors.bgPrimary`, and generates CSS `:root` variables plus `<meta name="theme-color">` for the HTML bridge document.
- **Basic tier:** connect/disconnect, server/profile selection and status.
- **Standard tier:** adds active core selector (sing-box, Xray, Clash, ByeDPI, WARP), current IP, ping and a compact Download/Upload speed graph.
- **Pro tier:** adds live core logs, routing/split-tunneling and domain rule editor, manual JSON config editor and detailed connection statistics.

## 📱 Features

- ✅ VPN Connection Management
- ✅ Server Configuration Management
- ✅ Persistent Connection State
- ✅ Real-time Status Updates
- ✅ Core-agnostic adapter layer with hot-switch support
- ✅ JSON theme marketplace with import/export and Material You fallback
- ✅ Basic / Standard / Pro experience tiers with responsive navigation
- ✅ Extended Russian (`values-ru`) localization
- ✅ Error Handling & Recovery
- ✅ Local Database Support
- ✅ Firebase Analytics Integration
- ✅ Crash Reporting
- ✅ Push Notifications Support

## 🧪 Testing

### Run Unit Tests
```bash
./gradlew test
```

### Run Instrumentation Tests
```bash
./gradlew connectedAndroidTest
```

### Run All Tests
```bash
./gradlew testDebugUnitTest connectedDebugAndroidTest
```

## 🔐 Security Features

- **Cleartext Traffic**: Intentionally allowed (`android:usesCleartextTraffic="true"`) for local HTTP proxy cores and HTTP subscription URLs; remote traffic still runs through the configured VPN tunnel.
- **Data Encryption**: Encrypted SharedPreferences for sensitive data
- **Code Obfuscation**: ProGuard rules configured
- **Dependency Updates**: Regular security updates
- **Permission Management**: Principle of least privilege
- **Network Security**: HTTPS only, certificate pinning ready

## 📋 Android Permissions

The app requires the following permissions:

### Network & VPN
- `INTERNET` - Internet access
- `BIND_VPN_SERVICE` - VPN service binding
- `CHANGE_NETWORK_STATE` - Network state management
- `CHANGE_WIFI_STATE` - WiFi state management
- `ACCESS_NETWORK_STATE` - Network access detection

### System
- `WAKE_LOCK` - Prevent sleep
- `FOREGROUND_SERVICE` - Background service
- `POST_NOTIFICATIONS` - Notifications (Android 13+)

See `AndroidManifest.xml` for full permission list.

## 🏗 Architecture

### Clean Architecture Layers

```
┌─────────────────────────┐
│   Presentation Layer    │  (UI, ViewModels)
├─────────────────────────┤
│    Domain Layer         │  (Use Cases, Interfaces)
├─────────────────────────┤
│    Data Layer           │  (Repositories, DAOs, Network)
└─────────────────────────┘
```

### MVVM Pattern
```
View (Activity/Fragment)
    ↕️
ViewModel
    ↕️
Repository
    ↕️
Data Sources (Database, Network, etc.)
```

## 📦 Dependencies

Key dependencies included:

- **AndroidX**: Latest AndroidX libraries
- **Kotlin**: Coroutines, Serialization
- **Networking**: Retrofit, OkHttp
- **Database**: Room ORM
- **DI**: Hilt Android
- **Reactive**: LiveData, Flow
- **Firebase**: BOM 32.7.0
- **Testing**: JUnit, Mockito, Espresso

## 🔄 Development Workflow

1. **Create feature branch**
   ```bash
   git checkout -b feature/your-feature
   ```

2. **Make changes**
   - Write code following Kotlin style guide
   - Add tests for new features
   - Update documentation

3. **Run tests**
   ```bash
   ./gradlew test
   ```

4. **Build the app**
   ```bash
   ./gradlew build
   ```

5. **Submit pull request**

## 📚 Documentation

- [Android Documentation](https://developer.android.com/)
- [Kotlin Guide](https://kotlinlang.org/docs/)
- [Architecture Components](https://developer.android.com/topic/libraries/architecture)
- [Room Database](https://developer.android.com/training/data-storage/room)
- [Hilt Dependency Injection](https://developer.android.com/training/dependency-injection/hilt-android)

## 🐛 Troubleshooting

### Gradle Build Issues
```bash
./gradlew clean
./gradlew build
```

### Sync Issues
- File → Invalidate Caches
- Rebuild Project

### Emulator Issues
- Use Android Studio's AVD Manager
- Ensure virtualization is enabled

## 📄 License

This project is licensed under the MIT License - see the LICENSE file for details.

## 🤝 Contributing

Contributions are welcome! Please feel free to submit a Pull Request.

1. Fork the repository
2. Create your feature branch
3. Commit your changes
4. Push to the branch
5. Create a Pull Request

## 📞 Support

For support, email support@multivpn.com or open an issue in the repository.

## 🎯 Roadmap

- [ ] Multi-protocol support (OpenVPN, WireGuard)
- [ ] Advanced encryption options
- [ ] Custom DNS settings
- [ ] Server location optimization
- [ ] Traffic statistics dashboard
- [ ] Secure credential storage
- [ ] Split tunneling
- [ ] Automated kill switch

---

**Last Updated**: 2026-06-30  
**Maintainer**: MultiVPN Development Team
