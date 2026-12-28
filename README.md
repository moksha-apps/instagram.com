# Instagram for Android

Finish the post you're reading without losing your place. When more posts arrive, tap **New posts** to return to the top. To see posts from people you follow, tap the **Home** heading and choose **Following** or **Favorites**.

This independent, unofficial Android applet uses [Moksha](https://github.com/nirvanacp/moksha). Sign in on Instagram's website inside the applet. Instagram handles security checks and account changes.

<p>
  <a href="docs/screenshots/welcome.png"><img src="docs/screenshots/welcome.png" width="260" alt="Welcome screen with a flower above the Instagram sign-in button and shortcuts for accounts, appearance and settings"></a>
  <a href="docs/screenshots/settings.png"><img src="docs/screenshots/settings.png" width="260" alt="Searchable Settings screen with links to saved places, collections, planned posts and Instagram account tools"></a>
</p>

*Welcome and Settings in the Moksha theme. Android Layoutlib rendered the applet's screens with sample data. Neither image shows a live account.*

## Try it

- **Save a recipe.** Hold the bookmark under a post and choose a collection or start a new one. Open **Saved** in Settings to find it again.
- **Avoid spoilers in comments.** Search Settings for **Reading filters**, add a phrase such as "final score" and turn on **Filter comments**. You can reveal one comment without removing the phrase. A separate switch covers message requests.
- **Choose when videos play.** In **Media and text**, set autoplay for posts and reels to **Only on Wi-Fi** or **Tap to play**. You can also enlarge the text here.
- **Find a photo in a chat.** In **Inbox**, open the chat and tap its name. Choose **Search messages and media**, then **Shared media**. Scroll up in the chat to load older messages.
- **Finish a post later.** In **Create**, choose **Post**, pick photos and arrange them. Press Back in the editor and save a draft. Reopen **Create** and choose **Drafts** to continue.

Reading filters and playback choices apply to the current account on this phone. A globe beside a Settings entry means it opens on Instagram.

The applet starts in the **Moksha theme**. Open **Appearance** on the welcome screen or in Settings under **Me** to switch to **Classic Light** or **Classic Dark**. The applet remembers one theme for all accounts on the phone.

## Find the code

Kotlin draws the first Home screen with Android views while the session opens. Jetpack Compose draws the interactive feed and the other screens. The applet bundles [Zen Maru Gothic](src/main/assets/licenses/zenmarugothic-OFL.txt) and [IBM Plex Mono](src/main/assets/licenses/ibmplexmono-OFL.txt) under the SIL Open Font License.

- [MainActivity.kt](src/main/java/applet/MainActivity.kt) opens the session and [Shell.kt](src/main/java/applet/Shell.kt) hosts the screens.
- [page.ts](page.ts) starts the [site adapter](site/). It reads the phone site and coordinates uploads.
- [moksha.json](moksha.json) declares the origin, browser contexts, feeds, commands and capabilities.
- [Site observations](docs/site.md) describe mobile and desktop controls, account checks and upload limits. [Verification](docs/verification.md) separates emulator observations from remaining checks.

The applet opens the mobile page first. It opens a second desktop context on demand for controls such as scheduling and collections. `WebPage` serializes navigation and actions. It finishes the active action before visiting the newest requested destination. The account journal keeps uncertain submissions across interruptions.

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

Read [the project instructions](AGENTS.md) and [intended behavior](SPEC.md) before changing the applet.

## Run a Dev build

Set `ANDROID_SERIAL` to the assigned emulator's serial and use the default Standalone APK. It includes its renderer.

```sh
adb -s "${ANDROID_SERIAL:?}" install -r build/outputs/apk/standalone/developer/applet-standalone-developer.apk
adb -s "$ANDROID_SERIAL" shell am start -n app.moksha.a055878d4c9c9aa326800.dev/applet.MainActivity
```

## Contributing

Start with [the contribution guide](CONTRIBUTING.md). See [project instructions](AGENTS.md) for local conventions and [open follow-ups](TODO.md) for work that still needs verification.
