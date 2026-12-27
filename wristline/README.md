# Wristline

Use a Samsung Galaxy Watch (Wear OS) with an iPhone. Built for the Galaxy Watch6 Classic.

Wristline is two apps that work together: one on the iPhone, one on the watch. It is an
independent project with its own design and code. It is not made or endorsed by Samsung,
Google or Apple.

> **Status:** both apps build and their tests pass, but this has not yet been tried on a
> real watch and iPhone. Expect to fix something the first time you pair.

## What it does

| Feature | How |
| --- | --- |
| Pair and reconnect automatically | Bluetooth LE, encrypted |
| iPhone notifications on the watch, clear in both places | Apple's ANCS service |
| Choose which apps reach the watch | iPhone app |
| Incoming calls: answer or decline | ANCS; the watch's hands-free link when it has one, for audio on the wrist |
| Music: play, pause, skip, volume with the bezel | Apple's AMS service |
| Ring the watch / ring the iPhone | iPhone and watch apps |
| Battery, storage, clock check | iPhone app |
| Steps, distance and heart rate, optionally into Apple Health | Google Health Services on the watch |

## What it can't do

- **Reply to messages.** iOS gives other companies' watches only the notification's own buttons.
- **WhatsApp or FaceTime call audio** on the watch.
- **Samsung Health data:** sleep stages, ECG, blood pressure, body composition.
- **Change watch faces, install watch apps or update the watch.** Do those on the watch itself, over Wi-Fi.
- **Samsung Pay setup** and other features that need Samsung's own phone app.

## Install

### Before you start

The watch must be set up and past its first-run screen. If it is currently paired to a
Samsung phone, turn off Bluetooth on that phone while you test. **Don't reset the watch
yet:** resetting erases it, and its first setup is designed around an Android phone.

### 1. The watch app

1. On GitHub, open **Actions > Wristline**, pick the newest run and download **Wristline-watch-apk**. Unzip it.
2. On the watch: Settings > About watch > Software information, tap **Software version** until developer mode turns on.
   Then Settings > Developer options: turn on **ADB debugging** and **Wireless debugging**.
3. On a computer on the same Wi-Fi, install [Android platform-tools](https://developer.android.com/tools/releases/platform-tools), then run:

   ```
   adb pair WATCH_IP:PAIRING_PORT      # both, and the code, are under "Pair new device" on the watch
   adb connect WATCH_IP:PORT           # shown on the Wireless debugging screen
   adb install -r app-debug.apk
   ```

4. Turn Wireless debugging off again. Open **Wristline** on the watch and allow Bluetooth. It should say **Ready to pair**.

If a later version won't install over this one, remove Wristline from the watch first. Each
GitHub build is signed with a new test key.

### 2. The iPhone app

**With a Mac:** open `ios/Wristline.xcodeproj` in Xcode 16 or later. Under Signing &
Capabilities choose your team and change the bundle identifier to something of your own.
Pick your iPhone and press Run.

**Without a Mac:** download **Wristline-iphone-unsigned-ipa** from the same Actions page and
install it with a sideloading tool such as Sideloadly or AltStore, using your Apple ID. These are
third-party tools; a separate Apple ID is a sensible precaution. Copying to Apple Health
may not work this way if the tool drops the HealthKit entitlement.

With a free Apple ID the app stops opening after 7 days and must be installed again. A paid
Apple Developer account extends that to a year.

### 3. Pair

1. Keep both devices close. Open Wristline on both.
2. On the iPhone tap **Find my watch**, then **Connect**.
3. Accept the pairing request on both, and allow the watch to receive notifications.
4. On the watch, work through the permission buttons on the home screen.

Don't swipe the iPhone app away in the app switcher: iOS then stops reconnecting to the watch
until you open the app again.

## If something goes wrong

| Problem | Try |
| --- | --- |
| The iPhone doesn't find the watch | Wristline must be open on the watch and say "Ready to pair" |
| Pairing keeps failing | Forget the watch in iPhone Settings > Bluetooth, and the iPhone in the watch's Bluetooth settings, then pair again |
| Connected, but no notifications | iPhone Settings > Bluetooth > ⓘ next to the watch > **Share System Notifications** |
| It stops after a while | On the watch, exclude Wristline from battery optimisation |

For the watch's log: `adb logcat -s LinkService WatchServer AppleClient PassiveService`

## For developers

- `protocol/`: the Bluetooth message format, and examples both test suites check
- `watch/`: Kotlin, Compose for Wear OS. `./gradlew :app:testDebugUnitTest :app:assembleDebug` (JDK 21, Android SDK)
- `ios/WristlineKit/`: Swift with no iPhone dependencies. `swift test` runs on any computer
- `ios/Wristline/`: the SwiftUI app. Run it with `-demo` for sample data in the simulator

Related project: [galaxy-watch-ios](https://github.com/asp616848/galaxy-watch-ios), whose notes
confirm this Bluetooth approach on a real Watch6 Classic. No code from it is used here.
