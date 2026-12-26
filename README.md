# Instagram for Android

An independent, unofficial Instagram applet built with [Moksha](https://github.com/nirvanacp/moksha). Kotlin and Jetpack Compose draw the screens. Instagram's website handles sign-in and account changes inside the applet.

Browse Home, stories and reels. Search profiles, save posts to collections, read notifications and join conversations. Create posts and stories with edited photos or videos. Chats support attachments and voice messages.

In Settings, open Appearance to follow the phone or choose Light, Dark or `moksha-light-theme`.

## Find the code

- [MainActivity.kt](src/main/java/applet/MainActivity.kt) opens the session and [Shell.kt](src/main/java/applet/Shell.kt) hosts the screens.
- [page.ts](page.ts) starts the [site adapter](site/). It reads the phone site and opens a desktop page on demand for tasks such as video uploads.
- [moksha.json](moksha.json) declares the origin, browser contexts, feeds, commands and capabilities.
- [Project notes](.specs/README.md) index the plan, site observations and reviews. [Decisions and known limits](.specs/decisions.md) cover uploads, comment replies and messaging. Message requests open on the website. Forwarding is unavailable.

## Check and build

The Kotlin feeds require a Moksha checkout that includes `Session.observeObjects` from commit `3d0645c3`.

Start at this repository's root. Use a prepared Moksha checkout with the desktop page and file grant APIs, JDK 17 and Android SDK 37. Set `ANDROID_HOME` to the SDK directory and replace the checkout path below.

```sh
export MOKSHA_HOME=/absolute/path/to/moksha
(cd "$MOKSHA_HOME" && npm run build:local)
cli="$MOKSHA_HOME/cli/moksha/bin/moksha.mjs"
node "$cli" applet check .
node "$cli" applet build .
```

The check validates the manifest and page module. With `MOKSHA_HOME` set, `npm run check` and `npm run build` also work from this directory. The Dev APK is in `build/outputs/apk/standalone/developer/`.

Read [the project instructions](AGENTS.md) and [current behavior](.specs/current.md) before changing the applet.

## Run a Dev build

Set `ANDROID_SERIAL` to the assigned emulator's serial. Run the commands for one variant in the same shell. The two variants keep separate sign-ins.

Standalone includes its renderer.

```sh
adb -s "${ANDROID_SERIAL:?}" install -r build/outputs/apk/standalone/developer/applet-standalone-developer.apk
adb -s "$ANDROID_SERIAL" shell am start -n app.moksha.a055878d4c9c9aa326800.dev/applet.MainActivity
```

Lite asks for permission to use the renderer in Moksha (Dev). Install the matching host first, then open Lite and grant access when prompted.

```sh
adb -s "${ANDROID_SERIAL:?}" install -r "$MOKSHA_HOME/apps/moksha/build/outputs/apk/developer/app-developer.apk"
adb -s "$ANDROID_SERIAL" install -r build/outputs/apk/lite/developer/applet-lite-developer.apk
adb -s "$ANDROID_SERIAL" shell am start -n app.moksha.a055878d4c9c9aa326800.lite.dev/applet.MainActivity
```

## Contributing

Start with [the contribution guide](CONTRIBUTING.md). See [project instructions](AGENTS.md) for local conventions and [open follow-ups](TODO.md) for work that still needs verification.
