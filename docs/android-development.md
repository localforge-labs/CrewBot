# Android development

Loom's Android app uses a native Kotlin and Jetpack Compose interface in `gen/android`. It does not show the desktop React interface inside a WebView. The phone is a client of the Loom service running on the user's computer: it reads the same configured agents, providers, conversations, and chats instead of starting a second backend. The Linux launcher is the branding reference: Android uses the `Loom` label and the same `icons/icon.png` mark. Keep the generated Android project in source control; local SDK settings, signing keys, and build output remain ignored.

## Requirements

- Android SDK with platform API 37 and Android build tools.
- Android NDK 28.2.13676358.
- A full JDK supported by the generated Android Gradle Plugin. Android Studio's bundled JDK is suitable; a JRE-only install will fail because Gradle needs the Java compiler.
- Rustup with the Android target for the device or emulator architecture.
- Node.js and npm to run the pinned Tauri Android build command.

Set `ANDROID_HOME` and `ANDROID_SDK_ROOT` to the Android SDK directory, `NDK_HOME` to the selected NDK directory, and `JAVA_HOME` to a compatible JDK.

## Build and run

From the repository root, initialize the Android project once if `gen/android` is missing:

```bash
npx --yes @tauri-apps/cli@2.13.0 android init --ci
```

Run the Android emulator or connect a device, then launch Loom for that architecture:

```bash
npx --yes @tauri-apps/cli@2.13.0 android dev --target x86_64
```

Build a native debug APK for a phone:

```bash
CARGO_PROFILE_DEV_DEBUG=0 npx --yes @tauri-apps/cli@2.13.0 android build --debug --target aarch64 --apk
```

The debug profile override omits Rust debug symbols from the APK so the development build stays practical to transfer and install. APKs are written under `gen/android/app/build/outputs/apk/`.

Use `aarch64` for a typical modern Android phone. The Android build skips the desktop web UI build because Compose owns the phone interface. Desktop build settings remain separate.

## Android interface and server connection

`MainActivity` renders the native Compose app. Android does not start its own Loom backend: `MobileApi` connects to the official desktop app and reads the same live Agents, providers, conversations, and chats. Enter the server origin and token in **Settings → Desktop server address**. The address is stored in the app's private preferences; the server token is encrypted with the Android Keystore. On Android 17 (API 37), the app asks for Nearby devices permission before connecting over the local network.

The desktop app keeps its normal WebView listener private on loopback. To let Android connect to that same running app, open desktop **Settings → Connections**, enable **Allow local network access**, and save. Loom then starts an authenticated listener on port `8788`, sharing the desktop app's existing state and database. The setting is off by default. Desktop Settings displays the emulator address (`http://10.0.2.2:8788`) and the computer's current LAN address (for example, `http://12.0.0.5:8788`), plus a button to copy its access token. Enter the matching address and copied token in the Android app's desktop server settings. For a physical phone, the phone and computer must be on the same reachable Wi-Fi or VPN; a firewall may also need to allow incoming connections to port `8788` on that trusted network.

The CLI server mode remains available as an alternative when the desktop app is not running. Run the official server from the same Loom installation and operating-system account so it opens the same Loom config and chat database:

```bash
mkdir -p -m 700 "$HOME/.config/crewbot"
openssl rand -hex 32 > "$HOME/.config/crewbot/mobile-server-token"
chmod 600 "$HOME/.config/crewbot/mobile-server-token"
CREWBOT_SERVER_TOKEN_FILE="$HOME/.config/crewbot/mobile-server-token" crewbot serve --host 0.0.0.0 --port 8788
```

Enter the token from that file in the Android app. The app supports HTTP for private-network server addresses and HTTPS for reverse-proxy deployments. HTTP does not encrypt the server token in transit, so use it only on a trusted network.

The Android screens cover chat, conversation selection, agent selection, and server status. Desktop-only tools such as screen capture and browser-window controls still need mobile-specific screens or platform implementations.

The `aarch64` APK confirms Android packaging. Verify the Compose interface and the connection to a Loom server on an Android emulator or phone before distributing a release.
