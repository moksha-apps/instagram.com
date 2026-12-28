# Instagram tasks

These sections follow the [product specification](SPEC.md). Each introduction describes the current code and identifies steps that open Instagram. Unchecked items cover missing controls, open decisions and device checks. [Verification](#remaining-verification) separates host checks from device observations.

## 1. Identity and sign-in

Instagram handles sign-in and security checks. The applet opens Accounts from the Home avatar, the profile name or a long press on Me. It keeps a separate browser profile for each added sign-in. Messages, drafts and queued actions require matching mobile and desktop accounts.

- [ ] Switch accounts from all three entries. Check the new identity, Undo, the order after a restart and isolation of drafts, preferences and counts.
- [ ] Add an account, cancel sign-in and return to the original account. Sign out on Instagram, then sign in again.
- [ ] Remove an inactive added profile. Verify cleanup on restart and after a failed browser start. Resolve removal of the original profile and cleanup of pending actions for removed owners.
- [ ] Open an incoming post, reel, profile or chat link. Choose another account and check that the destination waits for identity confirmation.

## 2. Reading Home

The applet draws a Home loading screen while the session opens. The feed has a story tray, Your story, a New posts button and a three-day catch-up marker. Following and Favorites filter the posts Instagram supplies. Each list keeps its own scroll position.

- [ ] Check chronological order, refresh, absence of suggestions and the transition to older posts in Following and Favorites. Verify that new posts wait while the reader scrolls.
- [ ] Choose favorites from Home and Following options. Check the 50-person limit when the applet knows only part of the list. Verify whether Instagram prioritizes favorites on Home.
- [ ] Open a single post, then a full-screen photo. Check Back, inline reels, carousel position, joint authors, timestamps, location, music, tags, ad labels, suggestions and disabled comments.
- [ ] Check the AI label Instagram supplies on posts, reels and stories. Confirm it stays visible alongside a paid partnership label.

## 3. Post actions and ownership

The post menu changes for authors, followed accounts and suggestions. Holding Save opens the collection picker. Sharing to Direct tracks the post and optional text separately for each person. Reporting and eligible post insights open Instagram.

- [ ] Check double-tap, unlike, the liker list with visible counts, save, repost, copy link and Android sharing. Verify Undo wherever offered.
- [ ] Share a post, reel or story. Refuse mismatched accounts before showing recipients and verify the owner before each send or manual retry.
- [ ] Check Not interested, its feedback choices and Undo. Pause suggestions for 30 days on this phone. Verify early resume, expiry and account separation. Ads and suggested people should remain visible.
- [ ] Unfollow from Following options. Check Undo for a public account and confirmation for a private one.
- [ ] Check the author's edit, count, commenting and delete controls with controlled posts. Verify the destination of deleted posts.
- [ ] Provide clear routes for embedding, recommendation explanations, ad options, account information and archiving. Check which actions Instagram actually offers under More.
- [ ] Check reporting and Insights with eligible and ineligible posts. Distinguish views, reach, reactions, saves and follower breakdowns.

## 4. Reading outside links

Links in posts, reel captions and comments use the isolated browser for outside HTTPS pages. Tapping the Source post handle closes the page and returns to a panel with the destination host, Copy link and Reopen link. The panel saves only the expanded or collapsed choice for this account. Full posts offer Like and, when enabled, Comments. A failed open leaves the panel available.

- [ ] In WebView, check the address, reload, page options, close, Reader text size and PDF cancellation. Use Back to return to the article, then the original feed position.
- [ ] Check the Source post handle, Back, retry, copy, the expanded state after switching accounts and the return from Comments. Verify failure on an unsupported browser leaves the post usable.
- [ ] Keep the article open while reacting or commenting if the browser gains support. The current isolated viewer closes on return. Reopening loads the link again.

## 5. Stories and highlights

The viewer shows progress, credits and music. It handles taps, a hold to pause and a downward swipe to close. The applet plays highlights. It opens Instagram for viewer lists, highlight management, insights, reports and interactive stickers.

- [ ] Move between photos, videos, people and highlights. Check labeled ads and paid partnerships separately. Start a story after an audible reel and verify muted playback and the sound control.
- [ ] Check likes, muting, forwarding, text replies and quick reactions. Block replies if the desktop account differs.
- [ ] Open link, mention, place and shared-post stickers by touch and through Story options. Verify whether Instagram offers questions, polls, quizzes and countdowns for the selected frame.
- [ ] Check viewers, highlighting, sharing and individual frame deletion on your own story. Your own story and highlights share a link through Android. Check whether Instagram also permits forwarding your own frames in Direct.

## 6. Discussion

Comments group replies under their parent and keep pinned comments first. A viewer limit keeps the thread readable and replaces text and reply controls with a notice. The reader recognizes English audience notices on the disabled composer or in a status message. A visible GIF button adds a shortcut to Instagram. More comment options opens the same comments page when support is unclear. Choose the reply target and GIF there. Editing options and reports also open Instagram.

- [ ] Compare For you, Most recent, Verified first and Following first on loaded comments. Expand replies, change order and check pinned groups.
- [ ] Check text comments, replies, likes, liker lists, copy, translation, deletion and owner moderation. Verify the three-pin limit with partially loaded comments.
- [ ] Verify editing on Instagram inside and outside 15 minutes. Confirm a website action before adding editing in the applet.
- [ ] Check a restricted account and a post with comments off separately. Confirm Instagram’s audience text, missing or disabled GIF controls, selecting the right reply on Instagram and Back with the local draft. Native GIF search and sending remain open.

## 7. Reels and audio

The vertical viewer offers Reels and Friends. Friends uses followed authors and visible activity from people you follow in loaded reels. The audio page offers a preview, Save audio and related reels. Its bookmark opens Saved audio directly. In Settings, Saved opens Collections, which has a separate Saved audio entry. The list keeps up to 100 shortcuts to sounds this account saved here after Instagram confirmed the change. It stores no audio files or playback addresses.

- [ ] Open a reel from Home, a grid and a link. Check the same viewer, swipe, tap to pause, friend attribution and Back. Check reactions, sharing, recommendation feedback and reporting on Instagram.
- [ ] Try all six speeds. Check that Home returns to normal speed and a quality change keeps the current position using only available sizes.
- [ ] Verify audio preview, save and related reels. Check that a refused save adds no shortcut and a confirmed removal clears it. Verify shortcut removal on this phone leaves Instagram unchanged. Check availability of a complete Instagram library and creation with a selected track.
- [ ] Check the Create shortcut to the picker. Add playback captions, permitted downloads and direct camera capture where supported.

## 8. Discovery

Discover previews a grid item on hold. Search combines recent results and live suggestions with filters for accounts, tags and places. Reels and Audio use loaded posts. Tag shortcuts, hidden tags and saved places apply on this phone.

- [ ] Preview a cover and caption, open options and check Back and TalkBack. Type two queries quickly and reject stale results. Check each filter and recent search removal.
- [ ] Follow a tag locally or hide matching posts on Home. Verify Undo, restart and account separation. Check Instagram-wide tag support separately.
- [ ] Switch a place between Top, Recent and Nearby. Open maps, share and copy its link. Reopen the saved place through Places and tags in Search and Settings.

## 9. Profiles and relationships

Profiles show a bio, links, highlights and grids. Following options include Favorites, Close friends and separate post and story mutes. The editor handles the photo, bio, gender and profile suggestions. Name, username, links, pronouns and the QR code open Instagram.

- [ ] Compare posts, reels, reposts and tagged grids for public, private, pending, blocked and empty profiles. Offer the first post only on your own empty grid.
- [ ] Check follow, request, cancel, mute, restrict, block and their reversals. Verify similar accounts and follower and following lists.
- [ ] Verify profile edits and QR sharing. Check whether the site supports scanning, follower removal, alerts for one person, business contact and shopping. Add missing routes for eligible accounts.

## 10. Activity and alerts

Activity groups events by local day. Optional banners use updates from the open account. Alerts for likes start off. The applet hides message text and offers a one-hour pause and adjustable quiet hours that default to 10 PM to 8 AM local time.

- [ ] Check All activity, Likes, Comments and replies, Mentions and tags, Followers and Other activity. Answer follow requests under All activity and Followers. Check event links, post and profile fallbacks, unknown events on Instagram and Back to the same filter.
- [ ] Opt in on Home. Test unread chats, comments, mentions, likes, follows, pause expiry and custom daytime and overnight windows. Cancel the time picker and restart after switching owners. Verify isolation after switching accounts.
- [ ] Establish delivery before adding phone notifications, previews, polling choices or replies. Label other accounts only with verified counts and confirm the recipient account before replying.

## 11. Conversations

Inbox searches loaded chats and requests, including a separate folder for requests Instagram hid. Chat details offer message and media search, pins and nicknames. New groups, group settings, calls, reports and request decisions open Instagram.

- [ ] Start a chat. Search by person and last message, combine with Unread and clear the filters. Verify mark unread, three chat pins, mute and deletion.
- [ ] Publish, replace, delete and answer a note. Check the 80-character limit and 24-hour expiry.
- [ ] Send text, voice, gallery media, GIFs, stickers, songs and shared posts. Check quoted replies, reactions, timestamps, Seen, copy, translation, nicknames, message pins, unsend and the 15-minute text edit window.
- [ ] Search loaded messages, choose Shared media and jump to the same message after a new arrival. Verify filtered requests stay hidden during search.
- [ ] Provide owner-only offline history. Define General inbox access and show presence and typing only when Instagram supplies them.
- [ ] Add message forwarding, camera capture, view-once photos and disappearing messages. The chat currently labels forwarded messages.
- [ ] Confirm support and outcomes for location, scheduled messages and group polls before adding send controls.
- [ ] Check request handling, abuse controls and calls on Instagram. Resolve group creation and details for names, pictures, roles, invite links, admission and exit.

## 12. Publishing

Create opens the media picker for posts, a video reel or a photo story. Posts accept up to 20 items. The applet checks JPG, PNG and MP4 files against a 100 MB limit per file. Back in the editor offers Save draft. Live on Instagram opens the website to check availability.

- [ ] Launch from Home and Profile. Reorder a mixed selection, cancel an addition and reject invalid files. Check the export size before upload and Back from details to the crop editor.
- [ ] Compare original, square, portrait and landscape crops after pan and zoom. Check filters, brightness, contrast, fade, saturation, warmth and vignette against the exported media.
- [ ] Publish controlled posts and reels. Check the 2,200-character caption limit, mentions, tags, place, collaborators, alt text, AI disclosure, comment and count choices. Verify initial engagement against Instagram.
- [ ] Verify trim, cover, sound and Instagram-generated captions when offered. Add music selection, audience, reel audio name, grid visibility and reuse choices where Instagram supports them.
- [ ] Check scheduling eligibility for professional and personal accounts. In Planned posts, change the time and caption, share now and remove a scheduled item.
- [ ] Save on Back and reopen Drafts after restart. Compare media, crop, trim, cover, caption, alt text, tags, place, collaborators, disclosure and scheduling. Discard edits and verify the previous saved revision survives.
- [ ] Edit a photo story with text and drawing. Check stroke Undo, previews, restored drafts, exports at different sizes and controlled sharing. The editor exports static artwork. Check Instagram for story music and interactive stickers.
- [ ] Check whether an eligible account can reach a live broadcast from the Instagram page that Create opens.

## 13. Personal library

In Saved, search matches the handle, caption, place or audio of loaded posts in the grid or the open collection. The Collections screen searches the names of loaded collections separately. The collection menu offers Add from saved, Rename and Delete. Archive and Your activity open Instagram.

Select posts in Saved or in a collection, then choose Next. Adding to a collection keeps the originals in place. The picker excludes the source and collections already known to contain a selected post. Confirmation names the destination and count. Unsave everywhere removes the selected posts from Saved and all collections. It stops at the first unconfirmed result and reports how many removals Instagram confirmed.

- [ ] Try each search field, load more and clear the query. Check that returning from a collection keeps its title filter and clearing it restores the unfiltered grid position. Create and rename a collection, add a selection, unsave one post and delete the collection while keeping the remaining posts saved.
- [ ] Check Select, Next, Cancel, destination names, counts and the original collection on a controlled account. Confirm that the site reports each added post and the right collection. Interrupt Unsave everywhere after one confirmation and check the remaining posts. Switch accounts during confirmation and check that the next removal stops.
- [ ] Open the collection on Instagram from its menu or the selection sheet. Check the desktop page, Back, refresh and sign-in changes. The selection stays in the applet until return. Verify whether Instagram offers sharing, moving or removing only from that collection before adding native actions.
- [ ] Check whether Archive supports creating and editing highlights. Verify activity filters, undoing likes in bulk and account history on Instagram. Add routes for any missing steps.

## 14. Settings and support

Search includes applet settings and Instagram destinations. A globe marks entries that open Instagram. About this applet shows the installed version and explains how the reader updates. Appearance applies to the phone across accounts.

- [ ] Find Media and text, Appearance, account settings and version through search. Confirm a fresh install starts with the Moksha theme. Restart after each choice. Check Zen Maru Gothic and IBM Plex Mono in Moksha, Android sans in Classic and fallback for other scripts.
- [ ] Open Moksha Settings at startup, during recovery and through search. Switch between WebView and GeckoView, confirm the active browser and check the separate sign-in.
- [ ] Verify the paths to passwords, supervision, account type changes, data export, account status, problem reports, support replies and sign-out on Instagram.
- [ ] Open Licenses in Moksha Settings on a phone while offline. Read both complete font notices, check scrolling and TalkBack and return to Settings.

## Interaction details

- [ ] Check that account, timestamp, media, caption and actions stay together at large text sizes. Verify TalkBack reads the carousel position and image description.
- [ ] Verify Undo across account switches, public unfollows and feed changes. Identify which archive and discussion actions Instagram can reverse before offering Undo.

## Privacy and device preferences

Reading filters and Media and text store choices for the active account on this phone. Instagram settings use separate forms. The applet sends account changes to Instagram and opens the site to edit the account-wide word list.

- [ ] Check private profiles, activity status, message requests and group invitations, tags, manual approval, mentions, archiving and Sensitive content. Verify reposts, embeds, sharing stories in messages and sharing posts and reels in stories. Reopen the forms after changing a setting elsewhere.
- [ ] Check Close friends, blocked, restricted and muted people, story visibility and replies, comment permissions and website permissions on Instagram.
- [ ] Confirm support for local copies, sender groups, read receipts, sensitive image blur, GIF permissions, reel reuse and downloads. Check hidden topics, political suggestions and recommendation reset separately.
- [ ] Test Instagram's built-in filters and personal list in Hidden words. Compare Instagram's hidden requests folder with Reading filters on this phone.
- [ ] Open a linked chat before the mailbox loads. With request filtering on, keep matching previews, messages and search results hidden. Allow reveal for a confirmed request and display accepted chats normally.
- [ ] Add and remove local words with two controlled accounts. Check comments, replies, translations, Activity, requests, pins, search and TalkBack. Reveal a match, follow its link and go Back to the same row. Check unread state, pagination and restart.
- [ ] Compare the local count switch with Like and share counts on Instagram across accounts and restarts. Check own, other and restricted posts, comment likes, Reels, Friends, profile and preview grids and spoken labels.
- [ ] Try each autoplay choice on Wi-Fi and mobile data. Check manual play, text scaling, captions, reduced motion and language.
- [ ] Verify picture cache limits during downloads and network changes. Clear cached pictures and videos without losing drafts, sign-ins or messages. Check Wi-Fi loading separately from autoplay.
- [ ] Establish where to manage saved forms and browsing data for each browser.

## Recovery and decisions

The applet keeps a journal of uncertain submissions. Acknowledging a warning must never repeat an action.

- [ ] Distinguish loading, empty, missing, offline, expired, rate-limited and changed-site states. Recover feeds, links and media independently. Check how a reader finds an update after a site change.
- [ ] Interrupt a post and a story after Share. Check one press per gesture and require matching upload and published media IDs for story success. Review the recovery copy, check Instagram before retrying and retire only the confirmed revision. Test full storage and a lost picker grant.
- [ ] Interrupt a write on each browser, reconnect, acknowledge its warning and reopen. Confirm that acknowledgement survives a lost reply and dispatches no new action.
- [ ] Confirm that sign-out hides saved drafts, matching account checks restore them and successful profile removal deletes them. Check the original profile separately.

## Remaining verification

### Signed-in cold launches on Samsung

- [x] ✅ The Samsung phone stayed signed in after in-place updates to `0c290b7` and `597f4e5`. Both Dev APKs used the same signing certificate and version code 1.
- [x] ✅ Home showed "Your story" after the three repeat launches of `0c290b7` and the first launch of `597f4e5`.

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

- [x] ✅ On `597f4e5`, the Profile menu opened Settings. Saved led to Collections, then Saved audio opened in a separate screen.
- [x] ✅ Back returned through Collections and Settings to Profile. Returning to Home showed "Your story" again.

This check covered navigation only. It involved no actions on posts and verified no website writes. Audio playback, saving audio and changes to collections still need device checks.

### Earlier device observations

- [x] ✅ A phone reached Home after the user completed sign-in. An in-place Dev upgrade retained the session.
- [x] ✅ A Samsung phone showed the signed-out welcome screen and Instagram login form. Appearance reflected Classic Dark, Classic Light and the Moksha theme in turn.
- [x] ✅ On build `805c0dc`, the Samsung showed signed-in Home navigation and the story, Inbox and Appearance labels. In Me, the theme changed from Classic Dark to Classic Light and back to Moksha.
- [x] ✅ [Earlier emulator checks](docs/verification.md) covered one signed-in account, including feeds, stories, reels, self-chat, settings and a draft across rotation. They do not establish cross-account isolation or draft recovery after process restart.

### Host and package checks

Build `597f4e5` passed 62 Kotlin tests, 16 adapter tests, strict TypeScript checking and the applet check. The default Dev build passed. These host checks do not measure the first frame or confirm live website actions.

- [x] ✅ Synthetic comment checks distinguished viewer limits from comments turned off for everyone. They covered audience notices, hidden and disabled GIF buttons and navigation away from the comments page.
- [x] ✅ Saved fixtures covered account changes, disappearing rows, destination exclusions, ambiguous pictures and stale, duplicate or partial replies. The removal loop stopped on a refusal, uncertainty, a changed request or leaving the selection. A queued removal requires both account proofs.

- [x] ✅ The welcome screen sizes and clips the gradient flower to its illustration band. The [sample screens](README.md) show Welcome and Settings in Android Layoutlib.
- [x] ✅ Moksha uses Zen Maru Gothic for body text and maps semibold to the bold file. Classic Light and Classic Dark use Android body text. Both use IBM Plex Mono for fixed-width labels. All four font files matched the Dev APK byte for byte.
- [x] ✅ The Dev APK contains the shared offline license reader `LicenseNoticesKt`. Both bundled OFL notices and `res/raw/moksha_reader.js` matched their source files byte for byte.
- [x] ✅ Synthetic link checks covered host display, account changes, repeated opens, explicit retries, cancellation, late failure and the per-account source panel preference. The Dev APK includes the panel.
- [x] ✅ Host checks covered title matching, local audio shortcut limits and ordering, quiet hours across midnight and within a day, restart, owner separation and stale callbacks.
- [x] ✅ Synthetic story replies distinguished a confirmed publication from a refusal. A press alone, processing, mismatched account or upload IDs and late replies left publication unconfirmed.
- [x] ✅ The tested Direct commands required matching mobile and desktop accounts. Partial delivery checks allowed another send only for explicitly refused parts. The delivery rules flagged ambiguous results for review in the chat.
- [x] ✅ Missing or mismatched account scopes and viewer IDs failed the owner check. Replacing either proof invalidated the pair.
- [x] ✅ Host checks covered alert opt-in, event selection, pause expiry and the 30-day suggestion boundary.
- [x] ✅ Host tests confirmed that an overlay, a disconnect or an account result triggers the decision to show Compose. Owner and image keys matched the previous format.
- [x] ✅ Synthetic chat checks covered linked thread aliases, late mailbox classification, missing sender IDs and hidden request previews. Word filters stayed separate across accounts.
- [x] ✅ Count checks covered own, other and restricted posts, comment likes and spoken labels. Hiding totals preserved descriptions such as "5 views of the canyon".
- [x] ✅ Host checks covered whole hashtag matches, hidden likes in Friends, settings search, saved post search fields and event classification.
- [x] ✅ The quality selector used only the supplied video sizes. The Wi-Fi autoplay rule rejected mobile data in host tests.
- [x] ✅ Drawing checks covered coordinates, per-stroke color, Undo and draft drawing limits.
- [x] ✅ Draft checks covered owner and profile separation, cancelled copies and byte limits. Upload checks covered file types and the 100 MB per-file limit.
- [x] ✅ The Dev APK’s `assets/moksha-runtime.txt` matched the generated browser trust file byte for byte. The APK also contained the Comments and Saved selection screens.
- [x] ✅ Host checks covered theme restoration, recovery decisions, profile handles, pending removal, supported incoming links and the three-day and 15-minute boundaries.

### Device checks on the current build

- [ ] Investigate startup jank. Collect repeat launches for `597f4e5` on the same signed-in phone with WebView and diagnostics off. Record the build, compilation state and network conditions. Compare first display and the first ten seconds of frames across matching runs.
- [ ] Time the first live story, first live post and first enabled action separately on each run. Check startup controls, response to a tap, recovery, return from the background and TalkBack.
- [ ] Open a story and exchange test messages on the current build.
- [ ] Check the gradient flower on the welcome screen after the artwork fix. Confirm petals stay inside the illustration at narrow widths and large font sizes.
- [ ] Check welcome, Accounts, Appearance and Moksha Settings after restart on the latest build. Investigate the earlier emulator WebView graphics exit separately before comparing launch times.
- [ ] Search Settings for "debug" and open Moksha Settings with TalkBack enabled. Check the spoken labels, focus order and focus after closing the dialog.
- [ ] With test data, start a diagnostic recording. Confirm the timer and Stop control stay visible across navigation, then stop and preview the report.
- [ ] Delete the test report and reopen the menu. Confirm the report actions disappear.
- [ ] Inspect the app icon in the Android launcher and confirm the artwork is centered and recognizable.

### Distribution

- [ ] When verifying Lite for distribution, repeat the menu and recording checks with the shared renderer.

### Account and media checks

- [ ] Lose either page's proof while reading Direct or restoring a draft. Check that private rows disappear and Retry and Back work. Verify that desktop actions do not interrupt a recording or replace a composer.
- [ ] With two controlled accounts, check incoming messages, reactions, media, story replies, notes, follow requests and account switching. Verify the old owner's cache, accessibility actions and pending writes stay inaccessible on proof loss.
- [ ] Verify sending a shared post to an accepted chat. Keep the reply composer unavailable for requests until Instagram confirms acceptance.
- [ ] Interrupt a multi-recipient share, change a staged file and restart with unresolved desktop receipts. Confirm no completed delivery repeats and each remaining target is clear.
- [ ] Delay a story image or advance while replying. Check the seen marker, reply, deletion and comment parent against the intended item.
- [ ] Check voice recording on backgrounding, headphone removal, large story controls, bright reels in light and dark themes, interrupted media downloads and stale searches.
- [ ] Check individual frame times and compare memory use with the desktop page closed and open. Check the cold offline error bar in each theme.
