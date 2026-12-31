# Handover

For whoever works on this app next. `README.md` says what the app does. This file says how it is made, why, and what went wrong before.

## Where things stand

Version 2.1 (commit `6c35923`) was handed over on 1 January 2027. Nobody has seen it on Samsung's own software yet, so ask first how these turned out there: square corners, coloured notifications from edge to edge with the icon on the left, several coloured ones staying separate, and adding a widget from the home screen's own menu.

The branch `v2-results` only holds test results. It can be deleted at any time, and the next test run makes it again.

## Ground rules

- No internet permission, and as few other permissions as possible. There are three now.
- The widget only reads notes. It never writes to them.
- The look is Samsung's: big titles, rounded cards, a floating bar. Wallpaper colours, an orange accent and plain black are all choices in Settings.
- "About" in Settings is about the app: what it does, how to use it, and one line on privacy. No technical notes there.
- The person who uses it is on a Samsung S25 Ultra and can't help with testing. Test on GitHub, and say plainly what could not be tested.
- `main` holds the old app. Leave it alone. So are branches that other chats made: `git ls-remote --heads origin` lists them.
- This repository is public. The signing key, passwords and personal files never go in.

## Where things are

`app/src/main/java/com/littlecrabby/notifier/`, plain Android and Kotlin without libraries:

| File | What it holds |
|---|---|
| `Item.kt` | A notification (`Item`), what is on screen now (`Live`), a widget's style (`Face`, with the limits of every number), and saving them as JSON |
| `Store.kt` | Everything saved on the phone, and the backup file |
| `Poster.kt` | Shows notifications (`Poster`), their alarms (`Alarms`), their buttons (`Inbox`), restarts (`Wake`), the Quick Settings button (`NewTile`) |
| `Notes.kt` | Draws the widget (`Notes`), notices changed notes (`Watch`), opens Obsidian |
| `Md.kt`, `Plan.kt` | Markdown and schedules, free of Android code, so the tests in `app/src/test` cover them |
| `Images.kt` | Icons, pictures and sums about colours (`Tone`) |
| `Ui.kt` | Every button, slider, card and sheet, the themes (`Skin`), and what all screens share (`Page`) |
| `MainPage.kt`, `EditPage.kt`, `WidgetPage.kt` | The screens |

`probe/` is a helper app for the tests: a tiny home screen, and a writer that changes files the way Syncthing does.

## Decisions that look odd but are on purpose

- **`targetSdk` is 30.** Android squeezes a custom notification into a box inside its own card if the app targets 31 or later. With 30 the app draws the whole card (`Poster.card`). It also makes exact alarms free. The price is a Play Protect warning while installing. Because of it, Android asks for the notification permission by itself, once the app has been opened from the home screen and has a notification category (`Poster.prepare`).
- **Three ways to draw a notification.** Without own colours or a picture it is a chat (`Poster.talk`), because only chats show an icon where the app's logo would be. With them it is `Poster.card`. A pinned one uses Android's own layout with the app's logo, because Android refuses to pin the other two.
- **A group for each coloured notification.** From an app's second notification on, Android folds them all into one grey stack and the colours are gone. Only chats and groups are left alone. So each one gets a group of its own, along with a second notification that stands for the group and that Android never shows (`Poster.standIn`). The two differ in kind: one with sound has a silent stand-in, and a silent one has a chat. Otherwise Android would stack them after all from the sixth on.
- **Editing in the bar** switches to Android's own layout, which has the text boxes. Android 17's notification bar crashes when one text box is used twice, so there it gets a plain layout that is built anew each time (`renew`). Android 17 may also put "Me: …" over a quick update, so the notification is shown once more after 1.5 seconds (`repeat`).
- **Widget corners.** Home screens round the corners of every widget. The outer frame `@android:id/background` with `clipToOutline` asks them not to. For home screens that do it anyway, a card with sharper corners is drawn a little further in (`Notes.inset`).
- **`configuration_optional`** lets a widget land on the home screen before it has a note. Without it, pressing Home instead of Back threw the new widget away.
- **Obsidian on phones ignores `path=`** in its links. `vault=` with `file=` works, and so does `file=` alone, which opens the vault that was open last.
- **A note picked from "Recent"** has no folder in its address. `Notes.path` asks Android's list of files for it.
- **Refreshing:** a job waits for changes in Android's list of files. Syncthing and Obsidian both cause one, and the widget follows within about a second. A timer looks at the file's date as well, for apps that send no signal.

## Testing

Every push to `v2` builds the app and tries it on simulated phones with Android 16 and 17. A full run takes about 40 minutes.

- `[steps: first_look add_widget style]` in the commit message runs only those steps of `ci/phone.py` and `ci/more.py`. Always include `first_look`.
- `[obsidian]` in the message also tests with the real Obsidian app (`ci/obsidian.py`).
- A new push cancels the run before it. Changes to `.md` files alone start nothing.
- Results land on the branch `v2-results`. `tools/collect.sh <commit> phone-37.0 500` waits for them, `python3 -I tools/results.py <folder>` prints the checks, and `python3 tools/sheet.py` puts screenshots side by side. Look at the screenshots: a check can pass while something looks wrong.
- The tests read the screen with `uiautomator`, which waits until nothing moves. With a running timer in sight it never finishes, so look at a screenshot instead.

Nothing has been tested on Samsung's own software. That is where surprises come from: its home screen, its notification bar and its battery saving.

## Releasing

1. Raise `versionCode` and `versionName` in `app/build.gradle`, and push.
2. Ask for the signing key zip (`custom-notifier.jks` and its password). An app signed with another key can't be installed over this one.
3. `tools/release.sh <commit> <folder with the key> "Custom Notifier.apk"` signs the build that GitHub tested, and checks it.
4. Remind them that Auto Blocker has to be off while installing, and that Play Protect will warn about "an older version of Android".
5. `build.yml` also builds the last released version, to test updating from it. After a release, put that release's commit there.
