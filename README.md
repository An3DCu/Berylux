# Berylux

An Android app that hands you a few challenges every day and keeps score of the ones you close.

[![CI](https://github.com/An3DCu/Berylux/actions/workflows/ci.yml/badge.svg)](https://github.com/An3DCu/Berylux/actions/workflows/ci.yml)
[![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)
![Android 8+](https://img.shields.io/badge/Android-8%2B-3ddc84.svg)

<img src="docs/screenshots/v1.0/one-case.gif" width="280" alt="One case from start to finish: taken on Today, closed and stamped in Cases, and one more letter lit on the BERYLUX sign">

## Overview

Habit apps tend to be either a plain checklist or a pile of streak pressure. Berylux sits in between: every day it offers one daily case, one bonus case and four picks from categories like Body, Mind and People. You take on up to five, close the ones you finish, and earn Lux. Lux moves you up six gem ranks, from goshenite to red beryl.

The whole game works offline, as a guest. It has its own look: a case file on a dark desk, with red beryl as the only accent.

Optional accounts, sync and a weekly board of other players run on my own server, [Berylux-API](https://github.com/An3DCu/Berylux-API). Those three are in debug builds only, until the server is hosted.

## Download

Berylux needs Android 8 or newer.

1. On your phone, download the APK from the [latest release](https://github.com/An3DCu/Berylux/releases/latest).
2. Open it and tap Install. Android may ask you first to allow installs from the app you opened it with.

From v1.0 on, each release has a signed APK and its SHA-256.

Once Google's [developer verification](https://developer.android.com/developer-verification) covers direct downloads, Android may ask for a one-time setup with a one-day wait.

## Privacy

- Your name, your cases and your settings are stored on your phone.
- The app you download sends nothing. It doesn't ask for internet access.
- If your phone's backup is on, Android copies the app's data to a private folder in your Google Drive.
- Only a debug build can sign in. Signing in sends your email and password, or a token from Google, to the server you set up.
- Signed in, that build also sends your profile, time zone, cases, own challenges and commendations.

## Features in v1.0

- **Start:** pick a name and a generated sigil. No account needed.
- **Today:** the daily case, a bonus case and four picks, your rank and Lux, and how many of the day's 5 slots are used. The BERYLUX sign lights a letter for each day of your streak.
- **Cases:** close a case for its Lux, or drop it for 5 Lux. Both ask first. A closed case gets the CLOSED stamp and a line from the narrator. A case still open when the day ends goes cold. Earlier days are listed below today's.
- **Catalog:** 56 challenges in 7 categories, filtered by difficulty ([`challenges.json`](core/database/src/main/assets/seed/challenges.json)). Write your own in My cases, and change or delete them. Your own give no Lux, but they count for the streak.
- **Progress:** six gem ranks from goshenite to red beryl, each with its own gem, the streak with earned freezes, and 17 commendations that unlock as you play.
- **The file room:** from Progress, Lux by week for 12 weeks, a five-week streak calendar with a small CLOSED stamp on each day that counts, and closed cases by category. Drawn with Canvas.
- **Morning docket:** a reminder at 9 AM, or any time you pick, naming the day's daily case. It's off until you turn it on, in Cases after a close or in Settings.
- **Widgets:** the BERYLUX sign with your streak day, and today's daily case. Close on the daily case opens the app's own question.
- **Tablets and shortcuts:** a side rail and a 720dp reading width on wide screens. Long-press the icon for Case files, Today's docket and Write a case.
- **Rivals:** a weekly board against five bots, each with its own habit. They're marked as bots. Their Lux comes from a seed, and the board is the same on every launch.
- **Accounts (debug builds):** sign in or register with an email or with Google, from Settings. A new account takes the phone's file. When the phone and the account each have one, "Two files, one detective" asks which to keep.
- **Sync (debug builds):** a change goes up a few seconds after you make it. Without a connection it waits on the phone. Your other phones get it when the app opens, or within about six hours.
- **Detectives (debug builds):** a weekly board of other players, beside the bots. You're on it only if you switch it on.
- **Profile and Settings:** change your name and sigil. Pick the hour the day starts, the theme (dark desk or case paper), the grain and scanlines, and full or reduced motion.
- **Accessibility:** text up to 200%, TalkBack labels on every drawn piece, contrast of at least 4.5:1 in both themes, touch targets of at least 48dp.
- **Tests:** 498 tests on the JVM, screenshot tests of the drawn pieces, 7 tests on a device, one of them the main flow, and CI on every pull request with the coverage of the rules.

## Screenshots

<p>
  <img src="docs/screenshots/v1.0/today.png" width="160" alt="Today: the BERYLUX sign, the day's slots and the daily case on paper">
  <img src="docs/screenshots/v1.0/cases.png" width="160" alt="Cases: a closed case with the CLOSED stamp and a narrator line">
  <img src="docs/screenshots/v1.0/file-room.png" width="160" alt="The file room: Lux by week and the streak calendar with its stamps">
  <img src="docs/screenshots/v1.0/progress.png" width="160" alt="Progress: the rank's gem, the ruler and the streak sign">
  <img src="docs/screenshots/v1.0/widgets.png" width="160" alt="The two widgets on a home screen: the sign and today's case">
</p>

A debug build, with Berylux-API running:

<p>
  <img src="docs/screenshots/v0.5/credentials.png" width="160" alt="Credentials: the sign-in form on case paper, with Continue with Google under it">
  <img src="docs/screenshots/v0.5/two-files.png" width="160" alt="Two files, one detective: the question about which file to keep">
  <img src="docs/screenshots/v0.5/detectives.png" width="160" alt="Detectives: this week's board of other players, with your row on paper">
</p>

## Tech stack

| Layer | Tools |
|---|---|
| Language | Kotlin 2.4, Java 17 bytecode |
| UI | Jetpack Compose, Material 3 under my own design system |
| Graphics | Compose Canvas, AGSL shaders on Android 13 and newer |
| Device | WorkManager, Jetpack Glance widgets, launcher shortcuts |
| Architecture | MVVM, one-way data flow, 23 Gradle modules with convention plugins |
| Dependency injection | Hilt |
| Data | Room, DataStore |
| Network | Retrofit and OkHttp, kotlinx.serialization, my own [Berylux-API](https://github.com/An3DCu/Berylux-API) |
| Sign-in | Email and password, Google through Credential Manager |
| Navigation | Navigation 3 |
| Testing | JUnit 4, Truth, Turbine, Robolectric, Compose UI tests, MockWebServer, Glance and WorkManager test helpers, Roborazzi screenshots |
| Quality and CI | detekt, Android Lint, Kover, R8, a Baseline Profile, GitHub Actions |

## Architecture

Screens talk to ViewModels, ViewModels use the rules and the repositories in `core:domain`, and `core:data` answers those repositories with Room, DataStore and the API. The game reads Room, online or not. Only the weekly board of other players comes straight from the server. Hilt connects `core:data` to the interfaces. Only the `app` module sees `core:data`, and features never depend on each other.

```mermaid
flowchart LR
  UI["Screens (feature modules)"] --> VM["ViewModels"]
  VM --> DOMAIN["core:domain: rules and repository interfaces"]
  DATA["core:data"] -. "implements, wired by Hilt" .-> DOMAIN
  DATA --> ROOM[("Room")]
  DATA --> DS[("DataStore")]
  DATA --> API[("Berylux-API")]
```

The modules, the state on each screen, the reminder, the widgets, sync, and the data model: [docs/architecture.md](docs/architecture.md).

## Getting started

### Prerequisites

- Android Studio 2026.2 or newer, with the Android SDK it installs (platform 37).
- Nothing else. Builds run on JDK 21, which Gradle downloads the first time.

### Setup

```powershell
git clone https://github.com/An3DCu/Berylux.git
cd Berylux
```

Open the folder in Android Studio and run it from there. Studio brings its own JDK and writes `local.properties` with the path to your Android SDK.

To use the commands below from a terminal instead, first tell Gradle where Studio's JDK and the SDK are:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
```

On macOS these are usually `/Applications/Android Studio.app/Contents/jbr/Contents/Home` and `~/Library/Android/sdk`.

### Configuration

Accounts, sync and the online board need [Berylux-API](https://github.com/An3DCu/Berylux-API) running on your computer, at api-v0.4 or newer. Only debug builds use it. Two optional lines in `local.properties`:

| Key | What it is | Default |
|---|---|---|
| `berylux.apiUrl` | Where debug builds reach the API | `http://10.0.2.2:8080/`, the computer the emulator runs on |
| `berylux.googleClientId` | A Web client's ID from the Google Cloud Console, the same one the API has | None, and no "Continue with Google" |

"Continue with Google" needs three things in one Google Cloud project:

- a Web client, whose ID goes in the line above
- an Android client for `com.anadcurukovic.berylux`, with your debug key's SHA-1 from `.\gradlew.bat :app:signingReport`
- your Google account as a test user on the consent screen

It also needs a phone or an emulator with a recent Google Play services.

Plain HTTP is allowed to `10.0.2.2` alone. Any other address needs HTTPS.

### Run

Start an emulator or connect a phone with Android 8 or newer, then:

```powershell
.\gradlew.bat installDebug
```

### Tests

```powershell
.\gradlew.bat test
```

The same checks as CI, then the coverage of the rules:

```powershell
.\gradlew.bat assembleDebug detekt :app:lintDebug test assembleRelease "-Proborazzi.test.verify=true"
.\gradlew.bat :core:domain:koverLog
```

The device tests on a running emulator or phone: the main flow, and the key that seals the tokens. They're not in CI. The run clears the app's data first, and uninstalls the app when it's done:

```powershell
.\gradlew.bat connectedDebugAndroidTest
```

The Baseline Profile lists the code the app runs first. It's kept in git. A build doesn't need a phone to use it. Record it again after a big change to a screen, on an emulator with Android 13 or newer:

```powershell
.\gradlew.bat :app:generateBaselineProfile
```

On macOS and Linux, use `./gradlew` instead of `.\gradlew.bat`.

## Key engineering decisions

| Decision | Why | Trade-off |
|---|---|---|
| The rules live in a plain Kotlin module | They're tested on the JVM in milliseconds, down to the night the clocks change | Models are mapped at the edges |
| Repository interfaces sit in `core:domain`, not `core:data` | Features and rules never see how data is stored | One more mapping layer |
| My own seeded random generator (SplitMix64) for the daily pick | Kotlin's seeded `Random` doesn't promise the same numbers across versions. The pick has to match on every device | A few lines to own and test |
| The seed goes in during Room's create step | The first screen can never find an empty database | The seed file is read on first launch |
| Navigation 3 with one back stack per tab | Each tab keeps its place, and Back always leaves the app through Today | More state to hold than one stack |
| The clock is an interface that tests replace | The app tests move the clock past 4 AM and check that open cases go cold and the streak moves on | Code asks the clock for the time instead of calling `Instant.now()` |
| Rival bots play from a seed, not from a server | The board looks alive offline and never changes between launches | Bots don't react to you. The board of other players sits beside them |
| An achievement, once unlocked, stays | Dropping a case or deleting a challenge never takes a badge back | The badge list can show more than the current record would earn |
| The gems, the sign, the stamp, the grain and the icon are drawn in code | They need no image files to license or scale, and the gem's light can move | Below Android 13 the gem is still. Its light needs AGSL |
| Screenshot tests run on the JVM with Roborazzi | CI checks the look on every pull request without an emulator | The images are recorded on Windows and compared on Linux, with 1% of pixels allowed to differ |
| The reminder and the widgets' day change go through WorkManager, with no exact alarm | No alarm permission, and Android can batch the work to save battery | A notice can come a few minutes late |
| The server counts Lux from the cases, and the phone shows its count | A phone never sends a total. Every phone on an account shows the same one | The Lux rules live in the app and in the API, and change together |
| Tokens sealed with a Keystore key, in DataStore | No extra library. A copied file can't be opened on another phone | If the key is lost, the phone signs out |
| The widgets draw the sign and the stamp as pictures, and use the phone's fonts for the rest | Glance can't use the app's fonts. Phone fonts grow with the text size, and TalkBack reads them | The sign doesn't grow with the text size |

## Limitations

- A whole day hasn't been played with TalkBack by hand yet. The labels are checked along a day, and a test covers the narrator line.
- One profile per phone.
- Accounts and sync are in debug builds only. Release builds hide them until the API is hosted.
- "Continue with Google" needs a recent Google Play services. Without one, the button shows but doesn't work. Email sign-in does.
- It has only run on emulators, with Android 8 and Android 17.
- The app can't tell you about a new version. New ones come out on the [releases page](https://github.com/An3DCu/Berylux/releases).

## Roadmap

- [x] v0.1 Foundation: rules, database, navigation, CI
- [x] v0.2 Core loop: the whole game offline as a guest
- [x] v0.3 Character: the case-file look, generated gems, the streak sign, motion and accessibility
- [x] v0.4 Device: a morning reminder, two home screen widgets, the file room, tablets and shortcuts
- [x] v0.5 Cloud: optional accounts, sync and an online leaderboard, with my own API
- [x] v1.0 Publish: a signed APK, hardened and documented

## Credits and license

- Started as a university project at IBU (International Burch University), rebuilt from scratch afterwards.
- The challenges were written for this app. The gems, the sign, the stamp, the grain and the icon are drawn in code for it.
- Fonts: Bebas Neue and IBM Plex Mono (SIL Open Font License 1.1), Special Elite (Apache 2.0). Their licenses are in [licenses/fonts](licenses/fonts).
- The "Continue with Google" button uses Google's own G, and Google Sans (SIL Open Font License 1.1) cut down to the letters it needs. Both names and the G are trademarks of Google LLC.
- Libraries are used under their own licenses, mostly Apache 2.0. Their notices are in the release APK, in `assets/THIRD-PARTY-NOTICES.txt`.
- License: Apache 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).

## Contact

Anad Čuruković · [an3dcu.github.io](https://an3dcu.github.io) · [LinkedIn](https://linkedin.com/in/anadcurukovic) · ancur26@proton.me
