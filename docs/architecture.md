# Architecture

How Berylux is put together: the layers, the modules, the state on each screen, what runs outside the app's screens, and the data model. The [README](../README.md) has the short version.

## Layers

Screens talk to ViewModels, ViewModels use the rules and the repositories in `core:domain`, and `core:data` answers those repositories with Room, DataStore and the API. Hilt connects `core:data` to the interfaces. Only the `app` module sees `core:data`, and features never depend on each other.

```mermaid
flowchart LR
  UI["Screens (feature modules)"] --> VM["ViewModels"]
  VM --> DOMAIN["core:domain: rules and repository interfaces"]
  DATA["core:data"] -. "implements, wired by Hilt" .-> DOMAIN
  DATA --> ROOM[("Room")]
  DATA --> DS[("DataStore")]
  DATA --> API[("Berylux-API")]
  WIDGET["widget (Glance)"] --> DOMAIN
  WORK["WorkManager jobs"] --> DOMAIN
  SYNC["the sync job"] --> DATA
```

## Modules

```text
app/               the app shell: tabs, Navigation 3, Hilt entry point, the morning docket, sync's jobs
baselineprofile/   records the Baseline Profile and measures a cold start, on a device
build-logic/       convention plugins shared by every module
core/
  model/           plain Kotlin models
  domain/          the rules and the repository interfaces, no Android code
  data/            repositories on top of Room, DataStore and the API
  database/        Room tables, DAOs, the seed and the exported schema
  datastore/       settings
  network/         the API client, its tokens sealed with the Android Keystore
  google/          Google's account sheet and its button
  navigation/      route keys, back stacks, the navigator, the links into the app
  designsystem/    colors, type, shapes, and the drawn gems, sign, stamp and grain
  ui/              shared screen pieces
  testing/         fakes for every repository
feature/           today, tracker, catalog, editor, progress, rivals, profile, settings, account
widget/            the two home screen widgets, drawn with Glance
```

How they depend on each other. An arrow points at what a module uses. `core:testing` and `baselineprofile` never go in the app and are left out.

```mermaid
flowchart TD
  app --> features["the nine feature modules"]
  app --> widget
  app --> data["core:data"]
  features --> ui["core:ui"]
  features --> navigation["core:navigation"]
  features -- "account and settings" --> google["core:google"]
  widget --> ui
  widget --> navigation
  ui --> designsystem["core:designsystem"]
  ui --> domain["core:domain"]
  data --> domain
  data --> database["core:database"]
  data --> datastore["core:datastore"]
  data --> network["core:network"]
  domain --> model["core:model"]
  database --> model
  datastore --> model
  network --> model
```

`app` also uses `core:ui`, `core:designsystem`, `core:navigation` and `core:network` directly. Features and the widget also use `core:domain` and `core:designsystem` directly. Features, `core:ui` and `core:data` use `core:model` too.

## State on each screen

Each ViewModel shows one `UiState`, with a loading and an error state, and sends one-off messages separately. Open dialogs, filters and half-written forms sit in `SavedStateHandle`. They come back after Android stops the app in the background.

## Outside the app's screens

- **The morning docket.** A WorkManager job sends the reminder and books the next one behind itself. There's no exact alarm: Android may send it a few minutes late to save battery. Tapping it opens Today.
- **The widgets.** Glance draws them from one flow in `core:domain`, collected while a widget's session is open. They redraw when a case changes while the app runs, and a WorkManager job redraws them when the game day ends. The sign and the CLOSED stamp are drawn as pictures in Bebas Neue, since Glance can't use the app's fonts as text.
- **The links in.** The docket, the widgets and the launcher's shortcuts open the app with an action from `AppLinks`. Close on a widget opens Cases with the app's own "Close it?".
- **Sync.** A WorkManager job runs it a few seconds after each change, when the app opens and every 6 hours, each time once there's a connection. It runs only for the account the phone's ids belong to. What waits in the outbox goes up first, in batches of at most 100 changes and 64 KiB. A batch is kept with its key until the server answers it. Sent again, it can't count twice. A change made too late for one run books the next. Then the account's changes come down from where the last pull stopped, by the server's rules, without going back into the outbox. While changes wait, Lux shows the server's last count.
- **Signing in to an account with a file.** Signing in leaves the phone undecided. Nothing syncs until the file question is settled. A pull with no changes says when the account's file started and whether it holds anything. A plain table in `core:domain` (`FileRules`) decides from that and the phone's own side. The phone carries on when its ids are the account's and the file start is the one it kept. Otherwise an empty phone takes the account's file. An empty account starts over with the phone's, through a reset. When both have a file, "Two files, one detective" asks. The server is asked first. The phone's own step then runs in one transaction. The question is settled last. A sign-in the app closed before that is ended at the next start.
- **Continue with Google.** The screen shows Google's account sheet, since the sheet needs an activity. The ViewModel only sees what it came to. The API takes each of Google's tokens once. Starting an account over, or deleting it, asks Google again in place of the password. The phone remembers which kind of account it's signed in to, sealed beside the email. Without a client ID there's no button.
- **The online board.** Rivals gains a Detectives tab for the account the phone's ids belong to, in a build with a server. The board is read from the server each time the tab opens, and nothing of it is stored. The switch to go on the board lives in `sync_accounts` beside the account. Flipping it marks the profile, which carries it up in the next sync. A pull doesn't undo a switch still waiting to go.

## Data model

Nine tables: `profiles`, `categories`, `challenges`, `cases`, `achievement_unlocks`, `outbox`, `sync_accounts`, `sync_batch` and `sync_batch_rows`. A case links a profile to a challenge and records its status (open, closed, cold or dropped), when it was accepted and closed, on which game day, and the Lux it earned. Cases and your own challenges carry a UUID, the id the server knows them by, and each thing that syncs records when it last changed. Deleting one of your own challenges marks it deleted and deletes its cases. Every change also waits in the outbox, written in the same transaction, until it's sent. `sync_accounts` keeps where each account's next pull starts, and which account the ids belong to. It also keeps the server's last Lux count, when the account's file started, and whether the account is on the board. `sync_batch` holds the batch in flight, and `sync_batch_rows` the outbox rows it carries. Streaks are counted from the days with a closed case. There's no separate streak table to keep in sync.

The challenges are written to the database inside Room's own create step, before the first query can run ([`Seed.kt`](../core/database/src/main/kotlin/com/anadcurukovic/berylux/core/database/seed/Seed.kt)). The schema is exported to [`core/database/schemas`](../core/database/schemas). Version 2 changed a foreign key and added My cases. Version 3 gave the sigil a seed of its own. Version 4 made the file ready to sync. Version 5 added the batch in flight. Version 6 keeps when each account's file started. Tests run every migration ([`Migrations.kt`](../core/database/src/main/kotlin/com/anadcurukovic/berylux/core/database/Migrations.kt)).

Settings live in DataStore: the hour the day starts (and a new one waiting for the next day), the theme, the grain, motion, the morning docket's time, whether it's on and whether its offer was answered, and when Progress was last looked at, for the mark on new commendations.
