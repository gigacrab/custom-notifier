# Custom Notifier

An Android app with two jobs:

- **Notes on the home screen.** Shows any Markdown file, such as an Obsidian to-do list, as a widget. Each widget has its own note, colours (text, headings, links, done tasks and background), transparency, font, size and spacing. It only reads the file and never changes it.
- **Notifications to yourself.** Write, save, send, schedule, copy and reuse your own notifications. Edit, snooze or finish them inside the notification bar.

Version 1 is on the `main` branch. This branch (`v2`) is a full rewrite. It needs Android 12 or later.

## Permissions

The app has no internet permission, so Android stops it from going online. It asks for four things:

| Permission | Why | Who allows it |
|---|---|---|
| Notifications | To show anything at all | You, the first time the app opens |
| Alarms & reminders | So that schedules and snoozes arrive on the minute | You, in Settings. The app also works without it, but they can be late |
| Run at startup | To bring notifications and schedules back after a restart | Automatic |
| Live notifications | To pin one to the Now Bar or the lock screen (Android 16 and later) | Automatic, and you can turn it off |

There is no storage permission. You pick each note in Android's own file picker, and the app can only read the notes you picked.

## How a widget notices a change

1. Android keeps a list of the files on the phone, and tells the app when that list changes. Files that Syncthing receives and notes that you edit in Obsidian on the phone both do that, so they show within about a second, even when the app is closed.
2. Some other apps write straight into a file without any signal. So while the screen is on, the widget also checks the file's date about every half minute.
3. Tapping the widget checks straight away.

## Building

`./gradlew assembleRelease` makes an unsigned APK. The app uses nothing but Android and Kotlin.

Every push to this branch runs the tests in `app/src/test`, builds the app, and then tries it on simulated phones with Android 16 and 17 (see `ci/`). `probe/` is a small helper app for those tests. It is not part of the app.
