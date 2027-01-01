# Instagram verification

## Current evidence

### Sharing and returning to the feed

On a Samsung SM-M307F, the default Dev build at `051c246` kept the same five recipients at the same screen coordinates when the first tile was checked and unchecked. The previous build had switched to a list after the first tap. Four columns now stay in place during selection, a deliberate change to screen 02.28 to prevent a second tap from reaching someone else. Search retains the list.

Share opened on a settled Reel. Back returned to the same controls. After swiping to another Reel, Share opened again and Back restored the controls. The first visit showed Loading before the video controls appeared. In one trial the tap and the following inspection took 0.63 and 0.57 seconds. Before the changes they took 0.64 and 0.50 seconds. These are automation durations. They do not measure time to the first frame or establish a speed improvement.

On `75d32cc`, Reply focused the editor. Back dismissed the keyboard, then cancelled the target and finally returned to Home. Nobody sent a comment, message or Story response in these checks. Recipient search, inserting the link into a conversation, actual delivery, the confirmed comment row and interruption recovery still need a separate check.

### Collection edits, Story interruptions and mobile visits

The [flow plan](flow-fix-plan.md) separates the December 28 design comparison from these checks. The default Dev applet at `5eda457` used the locally rebuilt runtime. Android lint and assembly, the applet check, strict TypeScript, 12 site cases and 64 Kotlin tests passed. The existing suites do not exercise the new chooser against a live site.

| Samsung SM-M307F check | Observation |
| --- | --- |
| Story open and advance | Before isolation, the account cover appeared in two of five snapshots. With the secondary reader on `8c91bb33476b`, none of eleven samples showed it during the opening and advances. These were different samples, not a frame benchmark. On `84a7f64de342` the initial open still reached Still loading before playback controls appeared. No claim about every black frame or buffering duration. |
| Post options → Add to collection → New collection | On `bb8e8709b0ec`, Create and save returned to the same post. Saved listed a new one-post collection. Opening the grid showed one video. Rename changed the title. Adding a different saved item produced two grid entries and two on the refreshed card. |
| Repeated creation on `84a7f64de342` | The success notice appeared on the source post. Reopening Saved showed the new card with one post and its grid had a video. Add from saved offered 14 candidates instead of the earlier 15 and excluded the existing first item. No second bookmark tap was required. |
| Website fallback | Ignore left the picker open. The next attempt prompted again. Proceed opened Saved on mobile. Page options switched to desktop, where the collection grid appeared, and back to mobile. Closing in desktop returned to the post. Another visit prompted again and offered Desktop view, confirming the mobile reset. |
| Appearance | Compared the picker and confirmation with the theme and collection references. The cream card, wine primary action and compact corners match. The single-destination interaction and missing sharing switch differ from 02.23 and 02.24. No full screenshot diff was run. |

These checks left two additional collections and their memberships in place using already saved posts. No invitation, deletion, comment or message was sent. Older posts beyond the rendered chooser, multi-item edits, account switches during submission, external links, Gecko and live destructive changes still need separate checks. Story views can be visible to authors.

## Earlier evidence

### Story playback, Saved and recovery

On a Samsung SM-M307F, the signed-in Android reference and the default Dev applet used the same test account. The following builds were in-place upgrades. Identifiers are APK SHA-256 prefixes.

| Build | Observation |
| --- | --- |
| `7a97fb49554c` | After enabling sound, navigation triggered an account check and a later video showed the muted state. |
| `3a477ff53081` | Enabled sound, advanced to another author with a silent slide and swiped back. The control still offered Turn sound off without a second tap. Account checks remained visible. |
| `f995c2af9dd2` | One grouped Home notice for 12 unresolved attempts disappeared without input. Holding an unsaved bookmark offered Save and choose. Cancelling left that post alone. A saved post opened Add to collection and the name form. |
| `f99355f9aab2` | The notice stayed gone on relaunch. Settings still offered review. A Reel kept the enabled sound control after a swipe. From Saved, opened the saved post, chose Add to collection, prepared a name and continued to Instagram. Selected the same post there and finished. The native app confirmed one private collection containing that item. The applet initially showed a stale empty result. |
| `e0ca36332984` | After the refresh change, opened Saved from the profile menu. The new collection showed one post. Opening it showed the same item as in the native app. No second save or creation was needed. |

The account retained one save and one private collection. Story views can be visible. This walk sent no messages or comments. It checked playback controls without measuring speaker output, frame times or buffering. The native sound policy across consecutive videos remains unverified. The final build checked collection readback after an upgrade. A fresh create and immediate return on that build remains untested.

The applet check and build, strict TypeScript check, 12 site tests, 64 Android unit tests and default Dev assembly passed. Lint reported zero errors, 45 warnings and two hints. See the [flow review](flow-review.md) for gaps beyond these samples.

### Direct between two accounts

On the Samsung SM-M307F, both accounts kept independent sessions through an in-place upgrade from Dev `e2bd2cc9f958` to `f8c35fd657e9`. The sender found the other username in New message. The match opened an existing chat. The first text was visible in the other account's inbox and conversation. A long press and Reply sent a quoted answer. Switching back showed the answer with the original quote. The composer also sent a new plain text on the upgraded build.

The two accounts already had a thread. A synthetic replay covered an empty thread where the first socket packet arrived before the conversation details. It produced no live row until a detail read. The adapter linked a matching send receipt to its exact row ID and ignored a different destination even when the draft contained the target number. A second press failed the input guard. Separate replays checked long numeric IDs, inbox preview edits and removal. A real first contact, lost connectivity during send and delivery to groups remain unverified.

The default build passed validation, strict TypeScript, 12 site checks and 64 Android unit checks. Lint reported no errors.

### Sharing in Direct

On `f8c35fd657e9`, a photo with a note reported an unconfirmed delivery. Neither part appeared in the other account during the check. The attempt was left alone. The old command could report uncertainty after opening the dialog, even before reaching Send. The exact failed step in this attempt is unknown.

On `918acbd784e8`, the applet separated opening and searching, selecting one recipient and sending. A different photo and note arrived. The recipient opened the card and saw the photo. A reel with a note returned to the picker without confirmation. The recipient did not see it. A reel sent in the opposite direction arrived and opened in the Reel viewer. A different reel with a note then arrived in the original direction. Its card opened the viewer and Back returned to the chat.

The inbox showed "Say hello" for the reel without a note. The follow-up uses the website's preview, a media label or a neutral message label for a populated conversation. A failed search or selection leaves the draft available and marks the post for a fresh visit on the next explicit attempt. No automatic resend runs. A lost receipt after Send, partial delivery and group sharing remain unverified.

On Dev `821175fa57ce` the receiving inbox said "Shared a post" and a previous conversation showed "Shared a reel". The new photo opened from chat. A second share to the same recipient returned to the picker with Send available. No new reel appeared in the receiving chat. Neither attempt was repeated.

### Recent chats

The official Android app showed five conversations in the inbox, nine visible suggestions under New message and a three-column grid in the Reel share sheet. The grid scrolled above a separate row of sharing actions. No message was sent from the official app. Suggestions are not a count of existing conversations.

On `821175fa57ce`, opening Messages also showed five chats. Share depended on a previous inbox visit. Its grid stopped at eight people and split groups into individual members. New message focused the keyboard, and inbox search showed instructions until someone typed.

On `e9224a3239c3`, opening Share before Messages loaded all five chats in three columns. The first chat was the intended recipient. Selecting it sent a photo without typing a username. In the same visit, selecting it again sent a different reel. The receiving account showed "Shared a reel". One tap in New message opened that conversation. Both new cards appeared. Each opened its corresponding viewer and Back returned to the chat.

On the two earlier builds a second share returned to the picker. A repeated search can lack the fresh response needed to verify a recipient. The applet now requests a fresh document on a new Send gesture for the same recipient in the same document. This pair passed. The device check did not trace the website's cache or prove why the earlier attempts stopped.

On `106d87800607` the Reels tab opened Share before Messages. The five chats occupied two rows of three and two. Copy link, More apps and Choose on Instagram sat below the grid. Selecting the first chat showed the correct account on Send. Deselecting it restored the shortcuts. Optional search narrowed the list to one match. Back returned without sending.

Inbox search and New message each showed the five conversations before typing. New message kept the keyboard closed. One tap on the intended row opened the conversation with both outgoing cards and Seen. Focusing the composer moved the field and Send above the keyboard. This last pass sent nothing. The earlier pair exercised the same delivery code. Multiple pages, group handoff and the official app's ranking of additional suggestions remain outside this check.

The Samsung kept both sessions. The default Dev APK, version code and signer matched on each upgrade. The final build passed validation, strict TypeScript, 12 site checks and 64 Android unit tests. Lint reported 45 warnings, two hints and no errors.

### Conversation background

The Moksha theme bundles a koi and lotus drawing. On `821175fa57ce`, New message opened an existing conversation with separate header, media cards and composer controls. The decorative image adds no accessibility target. This check used the accessibility tree and the packaged image. It did not measure frame times or test large text.

### Navigation and reload checks

The Samsung SM-M307F on Android 11 kept its session through three in-place Dev upgrades. WebView was 159.0.8154.107. The package, version code 1, certificate and installed APK digest matched before and after each upgrade. The default debuggable build used the rebuilt local SDK. The browser, runtime, Kotlin SDK and embedded provider archives matched the staged dependencies byte for byte. Applet validation, strict TypeScript, 12 site checks and 64 JVM tests passed. Lint reported 45 warnings, two hints and no errors.

The phone started on Profile after visiting Search and Profile. Each tab run selected Search, Profile, Search, Profile with a one-second wait after each command plus automation time. Each scroll used a 0.24-distance gesture for 450 ms. Each fraction is late frames over total frames in the interval, from Android's cumulative gfxinfo counters. Diagnostics were off.

| Dev APK prefix | Tab run 1 | Tab run 2 | Profile down | Profile up |
| --- | ---: | ---: | ---: | ---: |
| Baseline `cc7ff6427586` | 73/89 | 101/106 | 28/31 | 29/29 |
| First integration `2d6a122ba1d5` | 60/60 | 31/70 | 28/31 | 27/27 |
| Layer experiment `0c2e2b61d323` | 59/59 | 56/68 | 28/29 | 27/27 |
| Installed `e2bd2cc9f958` | 58/58 | 59/67 | 22/31 | 24/27 |

The experiment changed how resting tabs and the folding profile header draw. It did not consistently improve timing, so the installed build omits those edits. The final build missed a higher share of deadlines on tab changes and a lower share on scrolls than the baseline. The intervals include background work. These small samples do not establish a general speedup.

- During four more switches, 20 accessibility snapshots showed no account cover or refresh error. A shorter flash could fall between samples. No browser request count was measured.
- The baseline did not show Reply within 18 seconds on one discussion. On the installed build another discussion showed replies twice. The wait step after pressing Comments took 1,598 ms and 377 ms. Back returned to the same post each time. Different discussions and live responses prevent a direct speed comparison.
- Share kept all four query characters, showed five choices and returned to Home. Two presses on a different toolbar during the layer experiment did not open the field.
- Holding Save opened the collection website. Back showed an account check, then the same post. The website shares the login, so this check is intentional. No collection was selected.
- Messages opened. New message retained four typed characters with no interruption warning. Back returned to Messages. No recipient was selected, and no account action was sent.

The earlier unconfirmed comment reminder was present before this upgrade. This run left it alone. Real changes of owner, interrupted writes, first useful content, accessibility focus and slow-network recovery still need controlled checks.

## Before the runtime changes

The Samsung SM-M307F on Android 11 retained the signed-in session after the in-place Dev upgrades. The device, package, signer and version code 1 matched before each upgrade. Build identifiers are APK SHA-256 prefixes. The installed APK matched `cc7ff6427586`. The original APK matched `3f0f6c972f5f` built at `b8fc830`. These checks used the default debuggable Kotlin applet with live data. The applet's diagnostic mode was off. The navigation and input checks on these upgrades sent no messages, comments or posts.

| Interaction | What the phone showed | Remaining check |
| --- | --- | --- |
| Hold Save | Originally the account cover hid the collection picker. On `49108a318211` the website was visible but the background cover still appeared in the accessibility tree. On `422532335425` and `cc7ff6427586` the collection website appeared without the background account label. On the installed build Back showed an account check before Home returned. No refresh warning appeared. | Check TalkBack focus, resume during a visit and the next collection read after a real change. |
| Type into Share | The original field retained one of four characters in one trial. On `49108a318211`, `422532335425` and `cc7ff6427586`, one input command left all four in the field. The last two showed five choices and no interruption warning. | Check rapid edits on a slow connection, a changed account and a lost receipt. |
| Reopen comments | On `422532335425` and `cc7ff6427586` the editor and reply controls appeared on both visits. On the installed build each sample had eight reply controls. Back returned to the same Home controls and comment count. | This verifies the visible return. It does not count browser requests or verify the cache lifetime. Check a delayed submission, a refusal and a lost response with controlled data. |
| New message | On `cc7ff6427586` the field retained all four characters in a single input command. Six recipient controls appeared without an interruption warning. Back dismissed the keyboard, then returned to Messages. Home retained the same post controls. | No recipient was selected. Delivery and receipt recovery need controlled conversations. |
| First display | Android reported 3,064 ms for the first launch after installing `cc7ff6427586`. A later inspection showed Home with a post. | One launch. The starting artwork, first live row time, first enabled action, dark theme and large text still need separate checks. |

The applet check, 12 site tests, 64 JVM tests and default Dev build passed. Android lint reported no errors, 45 warnings and two hints.

### Warm switching and scrolling

The Samsung started on Profile after visiting Search and Profile. Each run selected Search, Profile, Search and Profile with a one-second wait after each command plus automation time. The endpoint was Profile. Android's cumulative `gfxinfo` counters kept the same start time within each pair. Each cell counts frames Android considered janky out of all frames during the interval.

| Build | Run 1 | Run 2 |
| --- | ---: | ---: |
| Official Android app | 71 of 292 | 49 of 258 |
| Original Dev `3f0f6c972f5f` | 66 of 107 | 62 of 70 |
| Dev `422532335425` at `0c9b74d` | 49 of 70 | 62 of 72 |
| Experimental immediate switch `240d33ae53dd` | 67 of 69 | 62 of 72 |
| Installed Dev `cc7ff6427586` | 57 of 58 | 55 of 70 |

The immediate switch moved the selection indicator without blending two retained pages. It did not reliably reduce missed frames, so the installed build keeps the existing transition. The installed build had a worse first run than the original Dev build and a lower fraction on the second. Neither approached the official app in these samples.

A separate control used one downward and one upward scroll command on Profile, each over 24 percent of the viewport in 450 ms. Android counted 28 of 30 and 26 of 27 on `422532335425`, 16 of 31 and 27 of 27 on the experiment, and 29 of 31 and 27 of 27 on the installed build. The distance actually travelled was unmeasured. The high counts also occur without a tab change.

These short samples include other window activity. The apps had different rows, frame counts and compilation conditions. The official build was not debuggable. Network conditions were uncontrolled. The runs did not time the first usable destination frame or establish the cause of slow frames. A trace on controlled data should separate UI thread work, rendering, browser navigation and account checks before another motion change.

### Prior delivery checks

The earlier series below ended on `3f0f6c97`. The comparison app was the official Android Instagram app. References to the final build in this table refer to that earlier series.

| Journey | What was checked | Limit |
| --- | --- | --- |
| Post a comment | On `6965f686`, reviewed outstanding entries on one discussion. A new comment appeared in the applet and the website, and the editor cleared. On `3f0f6c97`, another post gained one comment. Its text stayed visible after closing and reopening the sheet. | An earlier attempt on the first post remained unconfirmed and was never repeated. Older reminders on other posts remain. |
| Cancel a reply | The official app removed the inserted mention. On `603c6863`, Stop replying restored the empty focused field in the applet. | A reply whose parent ID rounds still requires Instagram. |
| Text and quotes | On `1817852e`, sent text and a quoted reply. On the final build, sent a quoted reply to a shared post’s note. The official chat showed the intended quotes and messages. | All sends went to the signed-in account’s own chat. |
| Quick reactions | Removed a heart added in the official app, added and removed it from the hold menu on `0a88a59f`. Double tap added a heart and the menu removed it on `825399f3`. | Other emoji and groups need checks. |
| Share a post | The official app opened a recipient picker directly. The applet sent a post and later a post with a note. On the final build the official chat showed both the correct card and its note. | Multiple recipients, story shares and a lost second receipt remain unchecked. |
| Start a conversation | Opened an existing chat. A messaging search on `603c6863` opened the selected public account’s empty conversation with its name and editor. | No message went to that account. First delivery is unverified. |

The original Home to Messages check showed Requests and New message at sample three, then Checking your account at sample four. A later run showed the controls only after the check. On the final run, all five samples over roughly three seconds showed the check, followed by the inbox at the next inspection. This removes the observed premature targets but still leaves a wait. The original share sheet showed Choose people in five samples. With the inbox loaded the new sheet showed Find people and Copy link in five samples. With a cold account check, search waited. Comments kept the editor in all five samples without the earlier reminder covering it. These are accessibility snapshots, not frame measurements. Rapid taps, slow networks and account changes need more checks.

The applet check, strict TypeScript, 12 site tests, 64 Kotlin tests and default Dev build passed. No live test changed credentials, made a purchase or deleted content.

## Previous action checks

The Samsung SM-M307F ran five in-place Dev upgrades with matching package, signer and version code 1. These results revisit the [earlier action failures](instagram-action-verification.md). Build identifiers below are APK SHA-256 prefixes. Checks used public posts and a public profile. No private messages were sent.

| Build | Result |
| --- | --- |
| `c9eaaf39` | Double tap and Unlike held in both views. A numbered comment heart went from 41 to 42 and back. Follow worked. A comment and a reply reached Instagram, but the reply draft remained. Repost added the bubble. New message found accounts and enabled Chat. Share reached review with a selected person. |
| `c746c6c7` | Unfollow restored Follow in both views. The repost prompt could say Tag a friend. Looking only for Add a thought missed it. |
| `336f827f` | The removal sheet hid the underlying toolbar from accessibility. A fresh check could report no repost too early. |
| `70079c94` | Native Undo removed the owner bubble and restored the count. An exact-parent reply appeared under its parent. A comment appeared in the website discussion and above the visible area in the applet. Both drafts cleared. |
| `cd5b8bf5` | After reopening the profile, the original count and Repost control remained. A new comment on another post appeared without scrolling. The editor cleared and the website showed the text. An older unresolved reminder remained separate. |

Three comments and two replies were left in place. Like, comment like, follow and repost were reversed. Visibility and notifications may persist. Older unresolved submissions were not repeated. The applet check, strict TypeScript, 12 site tests, 64 Kotlin tests and default Dev build passed. The phone checks span builds. They do not cover private requests, unavailable controls, every reply ID, account changes or interrupted submissions. No frame times were measured.

## Earlier checks

On Samsung Dev build `80169dba`, the applet changed Save, Remove and Like on one public profile post. The original page showed the corresponding control states. Unlike did not produce the same result. Check appeared after about six seconds and the page still offered Unlike after ten seconds. Manually removing the like restored Like in both views. The old reminder remained. The check did not isolate a cause or confirm the exact mutation response.

On Samsung Dev build `330a8e0f`, Check read Not liked. Reviewed cleared the reminder without repeating the action. The revised Unlike action reloads the permalink and uses a centered tap. Its retest was blocked.

The same build opened the native comments list. Reply inserted the mention and Stop replying removed it. The mobile page had a matching comment field and 15 comment links across 15 rows. No public comment or reply was posted. This observation establishes neither the destination of a submitted reply nor whether every row has a link on other posts.

Astra checked the post toolbar, comment composer, numbered comment hearts and profile Follow on the host. The applet check, strict TypeScript check, default Dev build, 64 Kotlin tests and 12 site cases passed. Lint reported 0 errors, 45 warnings and 2 hints. The existing suites cover parts of the readers and recovery. They do not establish that the new buttons reach Instagram, that a reply lands under the intended parent or that a lost response prevents every duplicate. See [device checks still due](../TODO.md#2-verify-account-actions).

The search changes passed the default Dev build, lint, applet check and strict TypeScript check. All 64 Kotlin tests and 12 site cases passed after replacing the tests for removed story and collection commands with [handoff checks](../TODO.md#2-verify-account-actions). These checks verify command registration, destinations and feed updates from synthetic website replies. They do not exercise a pending submission or establish delivery.

On the Dev build at `464356c`, a phone search for "night train" followed by "night tarin" showed a correction. The arrow restored "night train" and left the field focused without submitting. This walk did not establish which results include follower counts or nearby coordinates.

On the Samsung Dev build at `8f4c229`, opening New then Post launched the Android picker. Back returned to an empty selection with Next disabled. Choose files reopened the picker. No files were selected.

On Samsung Dev build `10685de`, Settings search showed Captions on videos enabled. Storage offered 64, 112, 176, 256 and 500 MB with 112 MB selected. The check left the selection unchanged. Searching Settings for Help Center opened Instagram's Help Center. Back returned to the applet. These checks did not exercise a timed caption track or a change of storage limit.

### Tab switches on Samsung

The baseline came from the applet already installed on the Samsung before the first upgrade in this task. Its exact revision was not verified. The run switched between Search and Profile four times, starting and ending on Search. Android's frame counts include work outside the transition itself.

After changing the tab transition to one fade, the Samsung repeated the same four switches on Dev build `f54a55a`.

| Run | Janky frames | 90th percentile |
| --- | ---: | ---: |
| Before any upgrade, revision unknown | 79 of 113 | 44 ms |
| First run after the change | 68 of 99 | 89 ms |
| First warm repeat after the change | 40 of 71 | 29 ms |
| Second warm repeat after the change | 42 of 71 | 25 ms |

The first run after the change missed the 44 ms target. Both warm repeats came in below it. There is no warm run before the change for comparison. These samples do not establish an improvement. The first run and the high share of janky frames still need investigation.

## Earlier phone walk

The Dev build at `5363af6` was installed in place over `9c30c97` on 30 December 2026. The phone stayed signed in. Home, Search, Reels, Messages and Profile opened without a crash. The Reels track was muted and the walk was silent. Android reported first display at 2,170 ms. That single observation does not time live content, input readiness or a decoded video frame.

The walk skipped stories, recent searches, notes and camera. It established neither delivery nor account isolation. Four two-word searches in one session on the preceding build each returned the expected results in about six to seven seconds. That run did not reproduce the conditional search failures in [the task list](../TODO.md).

The Dev build at that revision passed the applet check, strict TypeScript check and 62 Kotlin tests. Four site checks still expected removed commands.

Host samples exercised access refusals, late confirmations, stale slides and sticker controls, recovered text and changes of audio output. Synthetic taps opened post media, avatars, chat rows, shared content and notes, then returned with Back. Host rendering cannot verify actual sound, hardware interruptions, website responses or device frame times. See [remaining verification](../TODO.md#remaining-verification).

## Historical evidence

The following results apply to earlier builds. Some included automated actions that the current applet disables. Earlier successes do not establish current support.

### Signed-in cold launches on Samsung

- The Samsung phone stayed signed in after in-place updates to `0c290b7` and `597f4e5`. Both Dev APKs used the same signing certificate and version code 1.
- Home showed "Your story" after the three repeat launches of `0c290b7` and the first launch of `597f4e5`.

| Dev build | Cold launch | First display | Janky frames / total frames |
| --- | --- | ---: | ---: |
| `0c290b7` | First after update | 1,816 ms | 53 / 66 |
| `0c290b7` | Repeat 1 | 1,748 ms | 99 / 133 |
| `0c290b7` | Repeat 2 | 1,657 ms | 89 / 129 |
| `0c290b7` | Repeat 3 | 1,706 ms | 112 / 150 |
| `597f4e5` | First after update | 1,972 ms | 52 / 75 |

For each update, the frame counts cover the first ten seconds of the first cold launch. The three repeats paired `am start -W` with `gfxinfo`. Network conditions varied. One run on the newer build cannot establish a change in startup speed. Both builds were debuggable, so these results cannot predict release performance.

First display can show the Home loading screen. The "Your story" label can appear even with an empty story tray. The runs did not time the first live story, first live post or first usable action.

### Saved audio navigation on Samsung

- On `597f4e5`, the Profile menu opened Settings. Saved led to Collections, then Saved audio opened in a separate screen.
- Back returned through Collections and Settings to Profile. Returning to Home showed "Your story" again.

This check covered navigation only. It involved no actions on posts and verified no website writes. Audio playback, saving audio and changes to collections still need device checks.

### Earlier device observations

- A phone reached Home after the user completed sign-in. An in-place Dev upgrade retained the session.
- A Samsung phone showed the signed-out welcome screen and Instagram login form. Appearance reflected Classic Dark, Classic Light and the Moksha theme in turn.
- On build `805c0dc`, the Samsung showed signed-in Home navigation and the story, Inbox and Appearance labels. In Me, the theme changed from Classic Dark to Classic Light and back to Moksha.
- [Earlier emulator checks](#earlier-emulator-checks) covered one signed-in account, including feeds, stories, reels, self-chat, settings and a draft across rotation. They do not establish cross-account isolation or draft recovery after process restart.

### Host and package checks

Build `597f4e5` passed 62 Kotlin tests, 16 adapter tests, strict TypeScript checking and the applet check. The default Dev build passed. These host checks do not measure the first frame or confirm live website actions.

- Synthetic comment checks distinguished viewer limits from comments turned off for everyone. They covered audience notices, hidden and disabled GIF buttons and navigation away from the comments page.
- Saved fixtures covered account changes, disappearing rows, destination exclusions, ambiguous pictures and stale, duplicate or partial replies. The removal loop stopped on a refusal, uncertainty, a changed request or leaving the selection. The old queued removal required both account proofs.

- The welcome screen sizes and clips the gradient flower to its illustration band. The [sample screens](../README.md) show Welcome and Settings in Android Layoutlib.
- Moksha uses Zen Maru Gothic for body text and maps semibold to the bold file. Classic Light and Classic Dark use Android body text. Both use IBM Plex Mono for fixed-width labels. All four font files matched the Dev APK byte for byte.
- That Dev APK contained the shared offline license reader `LicenseNoticesKt`. Both bundled OFL notices and `res/raw/moksha_reader.js` matched their source files byte for byte.
- Synthetic link checks covered host display, account changes, repeated opens, explicit retries, cancellation, late failure and the per-account source panel preference. That Dev APK included the panel.
- Host checks covered title matching, local audio shortcut limits and ordering, quiet hours across midnight and within a day, restart, owner separation and stale callbacks.
- Synthetic story replies distinguished a confirmed publication from a refusal. A press alone, processing, mismatched account or upload IDs and late replies left publication unconfirmed.
- The tested Direct commands required matching mobile and desktop accounts. Partial delivery checks allowed another send only for explicitly refused parts. The delivery rules flagged ambiguous results for review in the chat.
- Missing or mismatched account scopes and viewer IDs failed the owner check. Replacing either proof invalidated the pair.
- Host checks covered alert opt-in, event selection, pause expiry and the 30-day suggestion boundary.
- Host tests confirmed that an overlay, a disconnect or an account result triggers the decision to show Compose. Owner and image keys matched the previous format.
- Synthetic chat checks covered linked thread aliases, late mailbox classification, missing sender IDs and hidden request previews. Word filters stayed separate across accounts.
- Count checks covered own, other and restricted posts, comment likes and spoken labels. Hiding totals preserved descriptions such as "5 views of the canyon".
- Host checks covered whole hashtag matches, hidden likes in Friends, settings search, saved post search fields and event classification.
- The quality selector used only the supplied video sizes. The Wi-Fi autoplay rule rejected mobile data in host tests.
- Drawing checks covered coordinates, per-stroke color, Undo and draft drawing limits.
- Draft checks covered owner and profile separation, cancelled copies and byte limits. Upload checks covered file types and the 100 MB per-file limit.
- The earlier Dev APK's `assets/moksha-runtime.txt` matched the generated browser trust file byte for byte. The APK also contained the Comments and Saved selection screens.
- Host checks covered theme restoration, recovery decisions, profile handles, pending removal, supported incoming links and the three-day and 15-minute boundaries.

### Earlier emulator checks

Earlier December 2026 emulator checks used a single emulator account. Standalone reached the signed-in feeds, reels, stories, self-chat, composer, scheduled posts, settings and offline states. Lite reached the login form only. These observations do not establish cross-account isolation, phone performance or coverage of every theme.

The follow-up checks confirmed a warning on restart after interrupting a Like, delivery to one recipient, persistence of a comment Like after reopening the list, five reversible settings changes and deletion of two selected test stories. A draft survived rotation and a theme change. A full process restart was outside that draft check. See [remaining verification](../TODO.md#remaining-verification) for the untested cases.

## Mobile WebView baseline

These earlier runs used Android 17 and WebView 145 at 411 by 816 CSS pixels. The desktop context roughly doubled memory use while open. These observations are historical and do not establish current phone timings.

## Load times

Time from the start of a full page load until at least five controls were on the page. One run each, on a busy computer with software graphics, so a phone may differ.

| Page | Seconds |
| --- | --- |
| Settings | 5.2 |
| Notifications | 7.9 |
| Explore | 9.6 |
| Own profile | 10.6 |
| Edit profile | 19.7 |

After full loads, every destination except Explore also fetched Home and stories.

## In-page moves

One run on the same emulator. The move was `history.pushState` followed by a `popstate` event, as used in that build. No move loaded a document.

| Move to | Main content changed after (s) | Named query |
| --- | --- | --- |
| Profile | 3.4 | `PolarisProfilePageContentQuery` |
| Post | 1.6 | none of note |
| Comments | 1.4 | `PolarisPostCommentsContainerQuery`, `PolarisMobileAllCommentsPageQuery` |
| Explore | 1.4 | none, already in the page's store |
| Reels | 5.0 | `PolarisClipsHomeRootQuery`, `PolarisClipsTabRootPaginationQuery` |
| Activity | 1.9 | `PolarisActivityFeedStoriesViewQuery` |
| Home | 2.0 | none, already in the page's store |
| Inbox | not measured | `PolarisDirectInboxMobileQuery`; the page has no `<main>` |

`history.back()` returned to the post. `/reels/` rewrites its address on arrival. Both gateway sockets belong to the page, not to a worker, and every frame seen was binary.

## Writing from the mobile site

One run each, with trusted touches and trusted text insertion.

| Action | Result |
| --- | --- |
| Comment on `/p/<code>/comments/` | `PolarisPostCommentInputRevampedMutation` answered 200 with `xig_comment_create`. The row showed and the field cleared after 2.7 s |
| Photo to `/create/style/` | 1.1 s |
| Next, with a trusted tap | Uploads to `/rupload_igphoto/`, then `/create/details/` after 8.6 s. Offers caption, location, people and AI label |
| Share | `POST /api/v1/media/configure/` answered 200 with `media`, `upload_id` and `status: ok`. The page returned Home after 5.6 s |
| Photo to `/create/story/` | 1.2 s |
| Add to your story | `/rupload_igphoto/`, then `POST /api/v1/web/create/configure_to_story/`. The page left the composer after 16.8 s and asked for the tray again |

- The script's caption did not reach the page, and the post went out without it. Read typed text back before submitting.
- An in-page visit to the own profile still showed the old grid after publishing. A full load showed the new post.
- "Next" is also the name of the feed carousel's arrow. Check the route and container, not only the label.
