# Instagram for Android

Finish the post you're reading without losing your place. When more posts arrive, tap **New posts** to return to the top. To see posts from people you follow, tap the **Home** heading and choose **Following** or **Favorites**.

This independent, unofficial Android applet uses [Moksha](https://github.com/nirvanacp/moksha). Sign in on Instagram's website inside the applet. Instagram handles security checks and account changes.

<p>
  <a href="docs/screenshots/welcome.png"><img src="docs/screenshots/welcome.png" width="260" alt="Welcome screen with a flower above the Instagram sign-in button and shortcuts for accounts, appearance and settings"></a>
  <a href="docs/screenshots/settings.png"><img src="docs/screenshots/settings.png" width="260" alt="Searchable Settings screen with links to saved places, collections, planned posts and Instagram account tools"></a>
</p>

*Welcome and Settings in the Moksha theme. Android Layoutlib rendered the applet's screens with sample data. Neither image shows a live account.*

## What happens when you tap

- **Read a post.** Swipe across an album. Tap a picture to open the post and tap again for full screen. Hold the bookmark or choose Add to collection after saving. Tick collections, tap Done and confirm, or use New collection and Create and save. In All posts, choose Select posts to unsave several at once. Review the selection first. Unsaving removes each post from every collection.
- **Watch Stories and Reels.** For a story that accepts replies, choose Chat message to review words or a quick reaction in the author’s chat. Choose Story reply to attach the story on Instagram. Turn on sound once while watching. The choice follows the next video in the viewer. Leaving, muting or changing audio output ends the choice.
- **Search.** Typing can send words to Instagram for suggestions. Recent people come from Instagram. Recent search words, last-known tag counts and followed or hidden tags stay on this phone. If a suggested correction looks right, tap its arrow to edit or its words to search. Opening a story can register a view.
- **Message people.** Send text in an inbox chat, swipe to reply or hold for quick reactions. Search from the inbox to jump to an older loaded message. Tap the chat title to find shared media. Hold a message to send a text copy or share an original post. Review copied text or a link in the destination chat, then tap Insert or Append before sending. Choose one or more people to send a post or reel separately. For groups or stories, review a link in each selected chat. Insert or Append adds it to that draft. Back keeps the other chats selected. Each person can get the same optional note. Check the chat before repeating an uncertain send.
- **Prepare a post.** Open New and choose Post. Pick files through Android and tap their thumbnails to change the numbered selection. Tap Next to edit. Back out to the first editor and choose Save draft to keep it. Reopen Drafts to continue. Sharing prepares files for Instagram's Android app. Check the account, caption and audience there. A gallery copy requires a separate choice.
- **Manage storage.** Open Settings, then Storage on this phone. Choose a combined budget for cached pictures and video, or clear them without touching your drafts.
- **Adjust reading and playback.** Search Settings for Hidden words, Text size or Accessibility. Filter comments and requests, choose when videos play and reduce motion. Turn captions on or off here or in Reel options. Videos need an embedded text track. Alerts are banners for the open account while the applet is in front.

Tap the heart or double tap a post to like it. Tap the bookmark to save it. You can also post a comment, reply to a numbered comment, like it or follow a verified profile here. In a list or a post menu, tap **Check** when the applet still needs to read the profile. Following takes a separate tap. Undo asks you to confirm before unfollowing. After posting a comment or reply, tap View on the confirmation to see the exact row. Back returns to your place in the discussion. Hold a reply to copy or share its link. Open that link to find the original comment and reply, then choose All comments for the whole discussion. If Instagram cannot identify the target, the applet offers a separate step on the website. Check an uncertain result before trying again.

Home shows one eight-second reminder for earlier unconfirmed changes. Swipe it away or let it expire. Review them later in Settings under Unconfirmed changes.

Before each website visit, read the reason and choose Ignore or Proceed. Visits open on mobile. Page options switches between Desktop view and Mobile view on supported builds. Switching reloads the page and can lose unsent edits. Instagram handles collection invitations, removal from a single collection, sharing original cards to groups, attachments and logout. Log out of each account separately on the website. Some actions copy words before the page opens. If the page fails, check the clipboard. Interrupted editors can offer unsent words in memory. They disappear on process exit. Save media drafts explicitly for later.

The applet hides private content during an account check. Messages and drafts require matching mobile and desktop accounts. Appearance applies across accounts. Choose the default Moksha theme, Classic Light or Classic Dark on Welcome or in Settings.

Read [how the screens work](SPEC.md) and [what remains open](TODO.md).

## Find the code

Kotlin draws the first Home screen with Android views while the session opens. Jetpack Compose draws the interactive feed and the other screens. The applet bundles [Zen Maru Gothic](src/main/assets/licenses/zenmarugothic-OFL.txt) and [IBM Plex Mono](src/main/assets/licenses/ibmplexmono-OFL.txt) under the SIL Open Font License.

- [MainActivity.kt](src/main/java/applet/MainActivity.kt) opens the session and [Shell.kt](src/main/java/applet/Shell.kt) hosts the screens.
- [page.ts](page.ts) starts the [site adapter](site/). It reads mobile and desktop pages. [Parcel.kt](src/main/java/applet/Parcel.kt) prepares files for the Android handoff.
- [moksha.json](moksha.json) declares the origin, browser contexts, feeds, commands and capabilities.
- [Site observations](docs/site.md) describe account checks, controls and browser limits. [Verification](docs/verification.md) separates phone, emulator and host observations.

[Instagram.kt](src/main/java/applet/Instagram.kt) binds the visible screen to its page for the life of the session. The feed keeps unchanged rows and publishes post changes by ID. Each independently navigable document has its own queue. An account switch stops new commands and waits for dispatched reads and active writes. A completed read can finish receipt cleanup independently.

The mobile page opens first. A separate temporary mobile page can prepare the first Explore batch on unmetered Wi-Fi after Home settles. [Discovery.kt](src/main/java/applet/Discovery.kt) checks ownership and releases the page. It leaves pagination and actions on the main page. The desktop context starts on demand for paired account checks and desktop pages. [WebPage.kt](src/main/java/applet/WebPage.kt) coordinates site visits. [Effects.kt](src/main/java/applet/Effects.kt) lists the account actions the applet can perform.

## Check and build

Build the local kit with Moksha commit `242b5f82` or a descendant that includes `PreviewReader`, `BrowserLane`, `RowWindow`, `EntityTable`, `reconcileLatest` and the client work ledger. Earlier kits lack these APIs.

Start at this repository's root. Use a prepared Moksha checkout with desktop page support, JDK 17 and Android SDK 37. Set `ANDROID_HOME` to the SDK directory and replace the checkout path below.

```sh
export MOKSHA_HOME=/absolute/path/to/moksha
(cd "$MOKSHA_HOME" && npm run build:local)
cli="$MOKSHA_HOME/cli/moksha/bin/moksha.mjs"
node "$cli" applet check .
node "$cli" applet build .
```

The check validates the manifest and page module. With `MOKSHA_HOME` set, `npm run check` and `npm run build` also work from this directory. The Dev APK is in `build/outputs/apk/standalone/developer/`.

Read [the project instructions](AGENTS.md) and [current behavior](SPEC.md) before changing the applet.

## Run a Dev build

Set `ANDROID_SERIAL` to the assigned emulator's serial and use the default Standalone APK. It includes its renderer.

```sh
adb -s "${ANDROID_SERIAL:?}" install -r build/outputs/apk/standalone/developer/applet-standalone-developer.apk
adb -s "$ANDROID_SERIAL" shell am start -n app.moksha.a055878d4c9c9aa326800.dev/applet.MainActivity
```

## Contributing

Start with [the contribution guide](CONTRIBUTING.md). See [project instructions](AGENTS.md) for local conventions and [open follow-ups](TODO.md) for work that still needs verification.
