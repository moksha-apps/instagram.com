# Instagram tasks

The applet reads Instagram and can act on an identified post, comment or profile. Some actions still require a handoff. For example, readers can create and rename collections here. Inviting people still requires Instagram. Follow the [interaction priorities](docs/interaction-priorities.md) and [flow repair plan](docs/flow-fix-plan.md). See [current behavior](SPEC.md), [site boundaries](docs/site.md) and [verification evidence](docs/verification.md).

| Inventory | Done | Handoff | Partial | Blocked | Total |
| --- | ---: | ---: | ---: | ---: | ---: |
| [Screens](#screen-inventory) | 144 | 80 | 62 | 54 | 340 |
| [Flows](#flow-inventory) | 29 | 52 | 25 | 15 | 121 |

Each row counts once. Screen IDs use two digits on both sides. Flow IDs follow the journey, so flow 4.1 concerns outside links in screen group 01. A screen can be complete while an action on it needs Instagram. For example, 02.36 includes View insights but flow 3.16 lacks a native report.

- ✅ Done means the applet supplies the named view or journey within the stated limits. It does not imply a phone check.
- Handoff means the reader deliberately finishes on Instagram. Unless noted, the website owns the action and its result. The row names the intended outcome, including failures and confirmations that only Instagram can show.
- ⚠️ Partial means part works here. The last column identifies what would complete it. Verify the missing part in both the normal and unavailable states before closing it.
- Blocked means the applet cannot supply the named state. An unverified site reader needs evidence of the signed-in response for an eligible account. An unverified action needs the checks below. A link alone cannot close either gap.

## Responsiveness checks

Feed pages now use ordered batch reads. Recent post records are pruned in groups after 512 distinct IDs, while active collectors remain connected. The limit applies to the shared post cache. Loaded rows, full details still in use, author evidence and drafts have separate lifetimes.

- [ ] Measure a long scroll and return to an old detail after pruning. Confirm sparse rows, active observers and confirmed toolbar state after an owner change.

- [ ] Measure how often idle Explore preparation helps before its one-minute expiry. Include renderer memory, battery use, metered networks and an interrupted load. Check the first page after scrolling past the prepared grid.
- [ ] Recheck rapid edits across a proof change and confirm that an expired or failed search always takes the normal lookup path.

- [ ] Split account switching time after mount into website startup, identity proof and first usable rows. Keep private rows hidden until the new owner is proven.
- [ ] Reuse the recipient check across successive shares only if the current document and recipient identity still match. Check both a post and a Reel and reject stale identity.
- [ ] Compare feed frame times on the same media sequence. Record first displayed frames for consecutive stories and Reels separately from player preparation.
- [ ] Exercise account changes during in-flight edits, uncertain sends, interrupted connectivity and process recreation. Check that old results never return and no write repeats.

## Due in priority order

File names below refer to the [Android source](src/main/java/applet/) unless a path is given. Each screen group links to its implementation.

### 1. Protect private data, retained work and sound

- [ ] In `Stories.kt`, `StoryData.kt` and `WebPage.kt`, check expiry, empty results and access changes through arrival, Retry and the wait for a seen request. End a stale visit before it can open another slide. Require a new gesture after an uncertain visit. Check adjacent image loads in `site/start.ts` and `site/network.ts` with controlled stories. A request must never be described as an accepted view.
- [ ] Verify that story slides are requested again after a website visit, a Reels address change or leaving the applet. Force failure and retry. Confirm that private slides stay hidden after refusal and no obsolete sticker or reply targets the next slide. In `Handoffs.kt`, check that losing proof at close keeps unsent words only for the original editor, even when the reader meant to discard them.
- [ ] In `Picking.kt`, exercise interrupted and partially published gallery batches. Before cleanup, identify unchanged copies made by this attempt. Leave uncertain or edited rows alone and report exactly what remains. Check full storage, lost picker access and process death.
- [ ] In `Voice.kt` and `Playback.kt`, verify wired and Bluetooth disconnects before, during and after buffering, calls, focus loss, locking, backgrounding and a second player. Sound must stop without a delayed start on the speaker. A deliberate tap pause may restore sound on the same film. Check a hold, the next film and a hidden stop button separately. Calls rely on audio focus alone.
- [ ] Later, use a second controlled account to check switching, logout, removal and recovery in `Accounts.kt`, `OwnerProof.kt` and `Drafts.kt`. Lose either proof while reading messages or restoring a draft. Check the screen, spoken labels, clipboard actions, pending receipts and Back. Restore only the matching owner's work. Verify removal deletes the intended local data and reports partial cleanup.

### 2. Verify account actions

- [x] ✅ [Story handoffs](src/test/site/story.test.mjs) and [collection handoffs](src/test/site/selection.test.mjs) now cover the current page commands and responses. They check observed views and bookmarks and guard against the old commands. The newer collection edits have device evidence only. The site suite passes all 12 cases.
- [x] Astra connected the post heart, double tap, bookmark, comment composer, comment heart and Follow to [individual page commands](docs/site.md#changes-and-recovery). A press expires after 30 seconds. It belongs to one account, action, target and set of inputs. A changed icon no longer confirms a write.
- [x] On the Samsung, the post toolbar on Instagram showed Save, Remove and Like taking effect from the applet on one public post. See [the phone check](docs/verification.md#current-evidence).
- [x] On the Samsung, Check showed Not liked and Reviewed cleared the earlier reminder without replay. The comment list opened, Reply added a mention and Stop replying removed it. No comment was posted.
- [x] On a public post, double tap and Unlike held in both views. Follow and Unfollow worked from a public profile. A numbered comment heart changed both ways. Repost added the owner bubble and Undo removed it. See [current evidence](docs/verification.md#current-evidence).
- [x] Posted a comment and an exact-parent reply. Both appeared in the applet and cleared their drafts. New message found a public account. See the later delivery checks below.
- [x] [Comment fixtures](src/test/site/comments.test.mjs) accept an empty parent only for a top-level comment. [New message fixtures](src/test/site/direct.test.mjs) keep exact duplicates once and exclude conflicting contacts. Neither case has a live example yet.
- [ ] Try an absent toolbar, an account switch and restart. Check private Follow and post-menu Unfollow separately.
- [ ] On a controlled account, verify the actual target, direction and server result for each action. Check fallback from an unfamiliar sheet, rapid double taps and a busy bookmark. Verify failed, delayed and conflicting replies, a lost connection and a restart with an outstanding receipt. No check should replay a change.
- [ ] Check a first comment, a changed draft during posting, a prefilled website form, a removed parent and an unnumbered heart. Check an exact long ID and one that rounds. Only the exact reply should be eligible for Post. Confirm the actual parent on a controlled account.
- [x] Confirmed a text, a quoted reply and a post in the official app after sending to the reader’s own conversation. Sending with a note delivered both parts. Removed a heart, added it again and removed it. Opened a public account’s empty conversation without sending.
- [x] Switched between two signed-in accounts on the Samsung and checked a text and its quoted reply in the receiving conversations. See [Direct between two accounts](docs/verification.md#direct-between-two-accounts).
- [x] Opened shared photo and reel cards in the receiving account. Verified a note with a photo and a note with a reel. See [Sharing in Direct](docs/verification.md#sharing-in-direct).
- [x] Selected the same recent chat without a search for a photo and then a reel. Opened both cards from the receiving account. See [the recipient picker checks](docs/verification.md#recent-chats).
- [ ] Check Send separately with two controlled recipients on a post and a reel. Confirm each note and card in the right conversation. Let the whole selection take more than 30 seconds. Stop after one and check the retained selection. Verify that leaving the panel or switching accounts prevents further sends. The [host checks](src/test/java/applet/ShareTest.kt) cover per-person time limits, late or lost receipts, changed order, duplicate targets, cancellations and an interrupted switch.
- [ ] Check more than one page of recent chats, a group and a long recipient name at large text sizes. Exercise failed search and selection separately. Keep the note and never repeat an uncertain send.
- [x] Reviewed outstanding entries on the same post without sending. Posted two distinct comments on two posts and checked both on Instagram. Reopened the second discussion and found the new row. See [current evidence](docs/verification.md#current-evidence).
- [ ] Measure cold inbox latency and frame times. Check for shifting tap targets under repeated navigation, slow loads and account changes.
- [ ] Check first delivery to a new contact, a group, requests, forwarding and partial delivery of a post with a note. A name in the review must never imply a selected recipient or a delivery. Check copy failure and failed opening after a copy.

### 3. Finish the partial screens

- [ ] Check repeated multiword queries, Back and refresh in `Site.kt`, `WebPage.kt` and `site/embedded.ts`. Exercise a space rewritten as a plus sign and changed text in a reused script element. Each query must show its own result or an explicit failure. Four earlier phone searches succeeded. Neither fallback failure was reproduced.
- [ ] Check the search changes with two accounts. Select a tag with a known count, reopen it from Recent and remove it. Check that neither the tag nor its count returns after clearing or appears under the other account. Search for "night train" and then "night tarin". The arrow should fill the field and the row should submit. Confirm that the empty results button uses the same suggestion.
- [ ] Check 05.09 and 05.19 on a signed-in page. Verify the follower count and the coordinates of both places against the search result and the selected pin. A missing field must leave its label out. For 05.10, show an audio preview or reel total only when tied to the result. For 11.36, check Help Center from the Help page. Settings search opened it on the Samsung. Verify the browser failure offers Copy link. Account status and support summaries need confirmed sources.
- [ ] Recheck the limits of the catch-up boundary, mutual followers, request deletion, hidden posts and account type choices in 02.07, 06.27, 08.06, 08.11, 11.22 and 11.35. A local list must state its scope. A site menu must identify the next step without promising a change.
- [ ] In New post, choose just one MP4. Next should show Edit reel with cover, trim and sound controls. Repeat with a picture and video, removing the picture in the order editor. Check Undo, then remove the picture again and tap Next.
- [ ] Try New post with two suitable pictures and one rejected file. Keep the two thumbnails behind the warning. Cancel Choose another and check the order. Deselect both, verify Next is unavailable, then select them in reverse order and check the cover. Change accounts while a file opens and confirm no thumbnail appears for the other account.
- [ ] Try a video with a supported text track in Reels and another without one. Confirm timing, pause, resume, turning captions off, then leaving and returning. Check that captions from one clip never appear over another. Search Settings for captions and confirm the switch reflects Reel options for this account.
- [ ] Open a slow profile, leave during the delayed retry and confirm the next page keeps its place. Repeat after reconnecting while editing a comment. Check that a short list can still load more when the last visible row reaches the bottom.
- [ ] Trace slow frames during [warm tab switches](docs/verification.md#current-evidence). Android still marked 58 of 58 and 59 of 67 frames late on the latest Samsung Dev build. Separate main-thread work, browser activity and GPU time. The earlier comparison also needs a repeat. The 90th percentile rose from 44 ms to 89 ms. Repeat Search, Profile, Search, Profile, Search with first and warm runs for both builds. Check for a flash of the page color and for hidden pages that take taps. Include changes of direction during a switch.
- [ ] On Storage, check the existing 64 MB picture choice appears as 112 MB including video. Try 500 MB and reopen. Verify that the video allocation stays at 48 MB and drafts stay outside this budget. Interrupt account verification and confirm that draft and camera sizes disappear until both pages match.
- [ ] For the remaining partial rows, start with the linked files in each group. Confirm each missing field on a suitable site page before displaying it. Keep unavailable values absent. Verify the corresponding flow after the screen changes.

## Waiting for the developer or SDK

- [ ] Decide what may stay visible during a sign-in re-check. Private content currently disappears at once. Keep that rule until the owner requirements explicitly allow a change. A remembered account alone cannot establish access.
- [ ] Decide whether full album browsing or scanning justifies gallery or camera access, and whether alerts should ever cover inactive accounts. The post gallery uses only files chosen through Android. Nearby distances need no device location.
- [ ] The SDK browser layer does not support the Android file chooser. Pages get no microphone or camera. Keep file sharing and calls separate from website forms. A named footer with Done or Cancel, live post controls over a page and browser data controls need SDK support.
- [ ] An updater, background notification delivery and polling need product and platform support. Keep account-specific tools such as insights, scheduling and moderation on Instagram until eligibility and the signed-in result can be verified.

## Remaining verification

- [x] The [Samsung check](docs/verification.md#story-playback-saved-and-recovery) covered sound controls after Story and Reel navigation, one expiring Home notice, access to review after relaunch and a newly created collection with one matching post.
- [ ] Repeat with consecutive video Stories and measure audible output, first frames and stalls. Check that a dismissed reminder stays gone after opening and closing Check and that a new unresolved attempt can still notify.
- [ ] Verify that a newly created collection opens the grid returned for this attempt. Choose two folders for a bookmark, cancel at review, then confirm with controlled folders. Check each membership. Unsave several test posts, stop after one and compare All posts and the original collections. Check changed titles, repeated IDs and a missing receipt against the [selection tests](src/test/java/applet/SavedSelectionTest.kt).
- [ ] Check the collection website after an interruption, verify focus with TalkBack and check recovery from a missing collection reply. On a slow connection, type immediately into Share and New message, then clear and retype. Check that only the current query can supply new recipients. Verify the exact chat and inbox fallback with controlled conversations and a lost receipt.

The [phone record](docs/verification.md) covers search correction, picker cancellation and repeated tab switches. On `10685de`, the Samsung showed the caption switch and storage choices and opened Help Center through Settings search. The video editor, timed text and changes to the storage limit still need checks.

- [ ] Repeat cold starts under matching conditions. Time first display, first live post, story cover, first video frame and first usable action separately. Measure frame times on long feeds in both directions and memory with desktop closed and open. Check pagination, return position, account covers, offline recovery and a failed image or film.
- [ ] Walk all five tabs twice, open a post, request further posts and return. Check links, recent searches, the profile bell, Reposts, the saved audio route and Friends with comments open. Confirm that quick taps, Back during transitions and disabled animations cannot activate a departing control.
- [ ] Use disposable text for comments, Share, notes, chat and first-slide highlight replies. Check interrupted editing, duplicate pages, repeated recovery, a removed reply target and a changed first slide. Check the keyboard at 200% text, scrolling to the first row, TalkBack focus, reduced motion and each theme.
- [ ] Check the camera, crop, reorder, cover, draft restoration after restart, gallery choice, absent Instagram app and return without sharing. Verify no draft disappears merely because another app opened.
- [ ] Check the launcher icon, welcome illustration, Accounts, Appearance and Moksha Settings after restart. Check diagnostics search, timer, Stop, preview and removal with synthetic data. Revisit the earlier emulator graphics exit before comparing startup results. Leave shared-renderer checks for a separate distribution task.

## Screen inventory

### Screen group 1. Start and accounts

[Accounts.kt](src/main/java/applet/Accounts.kt), [AccountPages.kt](src/main/java/applet/AccountPages.kt), [Account.kt](src/main/java/applet/Account.kt), [Shell.kt](src/main/java/applet/Shell.kt), [SourcePost.kt](src/main/java/applet/SourcePost.kt)

| ID | Screen | Status | Scope or missing part |
| --- | --- | --- | --- |
| 01.01 | Welcome | ✅ Done |  |
| 01.02 | Instagram sign-in | ⚠️ Partial | Sign-in works. The SDK window lacks the named footer and Cancel. |
| 01.03 | Security check | ⚠️ Partial | Instagram runs the challenge. The SDK window lacks the footer and Cancel. |
| 01.04 | Notifications, first time | ✅ Done | Banners inside the open applet. The applet has no background notifications. |
| 01.05 | First load | ✅ Done | Check the starting window in both phone themes. Time the first useful row separately. |
| 01.06 | Account switcher | ⚠️ Partial | Inactive entries lack verified unread totals and full names. |
| 01.07 | Switching | ✅ Done |  |
| 01.08 | Add an account | ⚠️ Partial | Instructions and Back precede the page. The SDK lacks the footer and Cancel. |
| 01.09 | Manage accounts | ⚠️ Partial | Missing one switch for notifications from every account. Only the open account can notify. |
| 01.10 | Account options | ⚠️ Partial | Missing the Notifications row, and signing out an account that is not open. |
| 01.11 | Remove account | ⚠️ Partial | The underlying page lacks the notification switch. |
| 01.12 | Offline | ✅ Done |  |
| 01.13 | Couldn't load | ✅ Done |  |
| 01.14 | Session ended | Blocked | Private rows disappear when proof lapses. Sign-in replaces the proposed overlay. |
| 01.15 | A like didn't go through | ✅ Done | A refusal restores the previous state. A missing answer offers a check. |
| 01.16 | Instagram limited an action | Blocked | No reliable site signal distinguishes a limit from other failures. |
| 01.17 | Applet needs an update | ⚠️ Partial | Missing Check for update. The applet has no updater. |
| 01.18 | Original page | ⚠️ Partial | The SDK window lacks a named footer with Done. |
| 01.19 | Page with the post | Blocked | The SDK cannot overlay a live post panel. |
| 01.20 | Comments pulled up | Blocked | The SDK cannot overlay a live post panel. |
| 01.21 | Tucked while reading | Blocked | The SDK cannot overlay a live post panel. |
| 01.22 | Page options | ⚠️ Partial | Options appear after the SDK window closes. |
| 01.23 | Page won't open | ⚠️ Partial | Retry works after failure. The SDK cannot keep the post beneath the page. |
| 01.24 | Liked from the page | Blocked | The SDK cannot overlay a live post panel. |

### Screen group 2. Home and posts

[Home.kt](src/main/java/applet/Home.kt), [PostRow.kt](src/main/java/applet/PostRow.kt), [PostScreen.kt](src/main/java/applet/PostScreen.kt), [PostMenu.kt](src/main/java/applet/PostMenu.kt), [Share.kt](src/main/java/applet/Share.kt), [Saved.kt](src/main/java/applet/Saved.kt)

| ID | Screen | Status | Scope or missing part |
| --- | --- | --- | --- |
| 02.01 | For you | ✅ Done |  |
| 02.02 | Choose a feed | ✅ Done |  |
| 02.03 | Following | ✅ Done |  |
| 02.04 | Favorites | ✅ Done |  |
| 02.05 | Favorites, empty | ✅ Done |  |
| 02.06 | New posts waiting | ✅ Done |  |
| 02.07 | You're caught up | ✅ Done | The button reveals older posts at three days or the end of the list. |
| 02.08 | Picture with place and music | ✅ Done |  |
| 02.09 | Several pictures | ✅ Done |  |
| 02.10 | Reel in the feed | ✅ Done |  |
| 02.11 | Suggested | ✅ Done |  |
| 02.12 | Made by two people | ✅ Done |  |
| 02.13 | People tagged | ✅ Done |  |
| 02.14 | Made with AI | ✅ Done |  |
| 02.15 | What the AI label means | ✅ Done |  |
| 02.16 | Like count hidden | ✅ Done |  |
| 02.17 | Ad | ✅ Done |  |
| 02.18 | Comments off | ✅ Done |  |
| 02.19 | Liked | ✅ Done | Double tap likes the photo. Unlike restores the original count. |
| 02.20 | Double tap to like | ✅ Done | Double tap requests Like only. |
| 02.21 | Who liked it | ✅ Done |  |
| 02.22 | Saved | ✅ Done | Save and Remove worked on one Samsung post. Add to collection opens the picker. |
| 02.23 | Pick a collection | ✅ Done | Tick one or more collections, tap Done and review the destinations before adding. |
| 02.24 | New collection | ⚠️ Partial | Create and save keeps the post selected. Inviting others during creation is missing. |
| 02.25 | Repost | Blocked | No way to send a thought with a repost was observed. |
| 02.26 | Reposted | ✅ Done | Repost and undo worked on a public photo with a matching owner indicator. |
| 02.27 | Share | ⚠️ Partial | Keep the four-column grid stable as faces are checked. Search uses a checklist. Copy a link while recent chats load or send a post or reel separately to selected people. Review a link in each selected chat. Forwarding an attached story or an original group card still needs Instagram. |
| 02.28 | Send to people | ✅ Done | Review the selected accounts, add a note and send separately. The applet stops at the first unresolved recipient. In a mixed selection, check that reviewing the last group leaves the other chats in review mode. |
| 02.29 | Sent | ⚠️ Partial | The notice counts confirmed sends. Undo needs an exact unsend control. |
| 02.30 | Link copied | ✅ Done |  |
| 02.31 | Picture, full screen | ✅ Done |  |
| 02.32 | Someone you follow | Handoff | Mute, Report and About this account open Instagram. |
| 02.33 | A suggested post | ✅ Done | Interested opens the post. Instagram supplies no explanation here. |
| 02.34 | An ad | ✅ Done | The reasons open on the original page. |
| 02.35 | Your own post | Handoff | Pin and Archive each open the original page. |
| 02.36 | Your post | ✅ Done |  |
| 02.37 | Edit post | Handoff |  |
| 02.38 | Delete post | Handoff |  |
| 02.39 | Archived | Handoff | Opens the original page with the steps. |
| 02.40 | Post insights | Blocked | No verified signed-in reader. |
| 02.41 | Not interested | ✅ Done | Hide a post or author locally. Undo in the hidden list. |
| 02.42 | Why you're seeing this | ⚠️ Partial | The sheet links to the post. Reasons are unavailable. |
| 02.43 | Suggestions paused | ✅ Done |  |
| 02.44 | Added to favorites | Handoff |  |
| 02.45 | Unfollow | ⚠️ Partial | The post menu and public profile share the confirmation. Check the menu separately. |
| 02.46 | About this account | Handoff | Guidance to the three dots. The facts are shown by Instagram only. |
| 02.47 | Embed | ✅ Done |  |
| 02.48 | Report, step 1 | Handoff | Guidance to Report. Instagram asks for the reason itself, so it is not asked twice. |
| 02.49 | Report, step 2 | Blocked | No verified site controls or outcome. |
| 02.50 | Report sent | Blocked | No verified site controls or outcome. |
| 02.51 | Post | ✅ Done |  |
| 02.52 | Post not available | ✅ Done |  |

### Screen group 3. Stories

[Stories.kt](src/main/java/applet/Stories.kt), [StoryParts.kt](src/main/java/applet/StoryParts.kt), [StoryData.kt](src/main/java/applet/StoryData.kt), [Handoffs.kt](src/main/java/applet/Handoffs.kt)

| ID | Screen | Status | Scope or missing part |
| --- | --- | --- | --- |
| 03.01 | A story | ✅ Done |  |
| 03.02 | Loading | ✅ Done |  |
| 03.03 | Paused | ✅ Done |  |
| 03.04 | Video story | ✅ Done |  |
| 03.05 | Ad between stories | ⚠️ Partial | The reader lacks story ad data and a label. |
| 03.06 | A highlight | ✅ Done |  |
| 03.07 | Next person | ✅ Done | Reached only by a tap or a deliberate swipe. |
| 03.08 | Story ended | ✅ Done | Playback stops before the next person. |
| 03.09 | Reply | ⚠️ Partial | Preview a message or quick reaction in the author’s chat. A reply attached to the slide opens Instagram. |
| 03.10 | Reply sent | Handoff |  |
| 03.11 | Liked | Handoff |  |
| 03.12 | Poll sticker | Blocked | Voting was never observed. The row opens the story on Instagram. |
| 03.13 | Poll, after voting | Blocked | No verified sticker interaction or result. |
| 03.14 | Question sticker | Blocked | No verified sticker interaction or result. |
| 03.15 | Quiz sticker | Blocked | No verified sticker interaction or result. |
| 03.16 | Link, place and mention stickers | ✅ Done |  |
| 03.17 | Someone else's story | ✅ Done | Open a separate chat when replies are allowed or send a permitted story link. Report opens Instagram. |
| 03.18 | Mute | Handoff |  |
| 03.19 | Your own story | ⚠️ Partial | Missing the number of viewers. The button says Viewers. |
| 03.20 | Who saw it | Blocked | No verified signed-in reader. |
| 03.21 | No viewers yet | Blocked | No verified signed-in reader. |
| 03.22 | Your story, options | ⚠️ Partial | The menu opens without a viewer count. |
| 03.23 | Delete story | Handoff |  |

### Screen group 4. Comments and Reels

[Comments.kt](src/main/java/applet/Comments.kt), [CommentRows.kt](src/main/java/applet/CommentRows.kt), [Reels.kt](src/main/java/applet/Reels.kt), [Audio.kt](src/main/java/applet/Audio.kt)

| ID | Screen | Status | Scope or missing part |
| --- | --- | --- | --- |
| 04.01 | Comments | ✅ Done |  |
| 04.02 | Loading | ✅ Done |  |
| 04.03 | No comments yet | ✅ Done |  |
| 04.04 | Replies open | ✅ Done | Open an exact reply link or expand a thread in its owning page. Check pinned threads and incoming links on a phone. |
| 04.05 | Reply | ⚠️ Partial | A reply needs an exact numbered row, safe parent ID and matching reply banner. |
| 04.06 | Posting | ✅ Done | The composer shows Posting and ignores repeat presses. Check the pending preview on a slow submission. |
| 04.07 | Posted | ✅ Done | Only a matching response clears the unchanged draft. View opens the confirmed row and Back returns to the same list and sort. Check a long parent on a reel with pinned comments. |
| 04.08 | Couldn't post | ✅ Done | Keep the draft and offer Retry on a definite failure. Check an uncertain submission without repeating it. |
| 04.09 | Translated | ⚠️ Partial | Missing the name of the original language. It says See original. |
| 04.10 | Comment with a GIF | Blocked | A missing image address leaves a GIF label. Choose a GIF on Instagram. |
| 04.11 | Sort comments | ✅ Done |  |
| 04.12 | Someone's comment | Handoff | Copy text or share the exact reply link here. Report, Block and Restrict open Instagram. |
| 04.13 | Your comment | Handoff | Copy text or a link here. Edit and Delete still open Instagram. |
| 04.14 | Comment on your own post | ⚠️ Partial | Requires an enabled, empty form on the matching discussion. |
| 04.15 | Comment deleted | Handoff |  |
| 04.16 | Comments limited | ✅ Done | The line is general and does not name the author. |
| 04.17 | Reel | ✅ Done |  |
| 04.18 | Paused | ✅ Done |  |
| 04.19 | Sound off | ✅ Done |  |
| 04.20 | Liked | ⚠️ Partial | Double tap and the heart require a settled reel. Verify a swipe followed by a quick double tap and a redirected reel on a phone. |
| 04.21 | Friends | ✅ Done | Counts only people Instagram names as followed. |
| 04.22 | Comments over a reel | ✅ Done |  |
| 04.23 | Reel options | ⚠️ Partial | Captions uses embedded text. Instagram has not supplied a verified download permission. |
| 04.24 | Speed | ✅ Done |  |
| 04.25 | Audio page | ✅ Done | Use this audio opens Instagram's app. Save audio opens the original page. |
| 04.26 | Couldn't play | ✅ Done |  |

### Screen group 5. Search and Explore

[Discover.kt](src/main/java/applet/Discover.kt), [Results.kt](src/main/java/applet/Results.kt), [Location.kt](src/main/java/applet/Location.kt)

| ID | Screen | Status | Scope or missing part |
| --- | --- | --- | --- |
| 05.01 | Explore | ✅ Done |  |
| 05.02 | Hold a picture | ✅ Done | Like checks the post toolbar. |
| 05.03 | Couldn't load | ✅ Done |  |
| 05.04 | Recent searches | ✅ Done | People precede local words. A tag selected with a post count keeps the last count with its history entry. |
| 05.05 | Clear recents | Handoff |  |
| 05.06 | No recents | ✅ Done |  |
| 05.07 | While typing | ✅ Done | Offers a recent phrase one edit away, including swapped letters. |
| 05.08 | For you | ✅ Done |  |
| 05.09 | Accounts | ⚠️ Partial | Shows the supplied follower count. Check which results include it. |
| 05.10 | Audio | ⚠️ Partial | Missing the play button and the number of reels. |
| 05.11 | Tags | ✅ Done |  |
| 05.12 | Places | ✅ Done |  |
| 05.13 | Reels | ✅ Done |  |
| 05.14 | Nothing found | ✅ Done | Searches a close recent phrase or the first word of a longer query when available. |
| 05.15 | Tag page | ✅ Done | Following a tag is kept on the phone. |
| 05.16 | Tag options | Handoff | Report opens the original page. Hiding the tag works on the phone. |
| 05.17 | Place, top posts | ✅ Done | The first post for this place supplies the picture. |
| 05.18 | Place, recent | ✅ Done |  |
| 05.19 | Nearby places | ⚠️ Partial | Calculates distance from the selected place when both coordinate pairs are available. Verify a real pin. |

### Screen group 6. Profiles

[Profile.kt](src/main/java/applet/Profile.kt), [ProfileHead.kt](src/main/java/applet/ProfileHead.kt), [ProfileMenus.kt](src/main/java/applet/ProfileMenus.kt), [Follows.kt](src/main/java/applet/Follows.kt), [EditProfile.kt](src/main/java/applet/EditProfile.kt), [QrCode.kt](src/main/java/applet/QrCode.kt)

| ID | Screen | Status | Scope or missing part |
| --- | --- | --- | --- |
| 06.01 | A profile you follow | ✅ Done | The bell opens Instagram's app. |
| 06.02 | Reels | ✅ Done | The bell opens Instagram's app. |
| 06.03 | Reposts | ✅ Done | The bell opens Instagram's app. |
| 06.04 | Tagged | ✅ Done | The bell opens Instagram's app. |
| 06.05 | Not following yet | ✅ Done | The bell says notifications start after following. |
| 06.06 | A shop or business | ⚠️ Partial | Missing the Shop button. The site gives no shop field. |
| 06.07 | Contact | ⚠️ Partial | Contact works. The profile lacks Shop. |
| 06.08 | Links | ✅ Done | The bell opens Instagram's app. |
| 06.09 | Private account | ✅ Done |  |
| 06.10 | Asked to follow | ✅ Done |  |
| 06.11 | Cancel the request | Handoff |  |
| 06.12 | No posts yet | ✅ Done | The bell opens Instagram's app. |
| 06.13 | Profile not found | ✅ Done |  |
| 06.14 | Loading | ✅ Done |  |
| 06.15 | Blocked | ✅ Done | Unblock opens Instagram's page. |
| 06.16 | Followed | ✅ Done | A confirmed relationship offers Undo with an unfollow confirmation. Private requests have a separate check. |
| 06.17 | Following | Handoff |  |
| 06.18 | Mute | Handoff |  |
| 06.19 | Restrict | Handoff |  |
| 06.20 | Restricted | ✅ Done | The bell opens Instagram's app. |
| 06.21 | Block | Handoff |  |
| 06.22 | Notifications from someone | Handoff | Opens Instagram's app with the steps. Choose notification types there. |
| 06.23 | Profile options | ✅ Done | The bell opens Instagram's app. |
| 06.24 | Similar accounts | ✅ Done | The bell opens Instagram's app. |
| 06.25 | People to follow | ✅ Done |  |
| 06.26 | Followers | ✅ Done | In common covers the loaded followers and says so. |
| 06.27 | In common | ⚠️ Partial | The first tab shows only loaded mutual followers and any count supplied. |
| 06.28 | Following | ⚠️ Partial | Sort loaded handles. No interaction ranking is available. |
| 06.29 | Sort following | ⚠️ Partial | The reader lacks follow dates for either chronological order. |
| 06.30 | Your followers | ✅ Done | Remove opens Instagram's page. |
| 06.31 | Remove a follower | Handoff | Confirm here before continuing on Instagram. |
| 06.32 | Your posts | ✅ Done |  |
| 06.33 | Your reels | ✅ Done |  |
| 06.34 | Your reposts | ✅ Done |  |
| 06.35 | Tagged pictures of you | ✅ Done |  |
| 06.36 | No posts yet | ✅ Done |  |
| 06.37 | Your menu | Handoff | Archive and Insights open the original page. |
| 06.38 | Your QR code | ✅ Done |  |
| 06.39 | Scan a code | Blocked | The applet lacks camera permission. Use the phone camera. |
| 06.40 | Edit profile | Handoff | Name, pronouns and bio are written here and reviewed with Copy. Username, links and gender open Instagram. Pronouns only when the current ones could be read. |
| 06.41 | Gender | Handoff | Opens Instagram. |
| 06.42 | Change picture | Handoff | Crop and preview here, saved to the gallery only by its own button. The picture is chosen on Instagram. |
| 06.43 | Username taken | Blocked | Only Instagram validates the new username. |

### Screen group 7. Notifications

[ActivityFeed.kt](src/main/java/applet/ActivityFeed.kt), [Alerts.kt](src/main/java/applet/Alerts.kt)

| ID | Screen | Status | Scope or missing part |
| --- | --- | --- | --- |
| 07.01 | Notifications | ✅ Done | This account only. |
| 07.02 | Filter | ✅ Done | Counts only people Instagram has said you follow in this session. |
| 07.03 | Nothing yet | ✅ Done |  |
| 07.04 | Follow requests | Handoff | Answer on Instagram. |
| 07.05 | Request accepted | Blocked | No verified site controls or outcome. |
| 07.06 | Phone notification | Blocked | The applet has no background work or notification permission. A banner shows while it is open. |

### Screen group 8. Messages

[Inbox.kt](src/main/java/applet/Inbox.kt), [Chat.kt](src/main/java/applet/Chat.kt), [ChatLines.kt](src/main/java/applet/ChatLines.kt), [ChatDetails.kt](src/main/java/applet/ChatDetails.kt), [Notes.kt](src/main/java/applet/Notes.kt), [Choosing.kt](src/main/java/applet/Choosing.kt)

| ID | Screen | Status | Scope or missing part |
| --- | --- | --- | --- |
| 08.01 | Messages | ⚠️ Partial | Missing the number of unread messages in a chat, and active status. |
| 08.02 | No messages | ✅ Done |  |
| 08.03 | Search messages | ⚠️ Partial | Search previews and loaded text across inbox chats. Exact matches jump to their message. Server history remains unavailable. |
| 08.04 | Hold a chat | Handoff |  |
| 08.05 | Mute for how long | Handoff |  |
| 08.06 | Delete chat | Handoff | Find and delete the chat on Instagram. No local deletion receipt. |
| 08.07 | Leave a note | Handoff | Opens the inbox, because a note has no address. The text is copied and the tile is named. |
| 08.08 | Note shared | Handoff | Opens the inbox, because a note has no address. The text is copied and the tile is named. |
| 08.09 | Your note | Handoff | Opens the inbox, because a note has no address. The text is copied and the tile is named. |
| 08.10 | Reply to a note | ⚠️ Partial | Write under the note and review a plain message in the matching chat. A linked reply and note Like still need Instagram. |
| 08.11 | Message requests | ✅ Done | Delete all opens the original page with the steps. |
| 08.12 | Hidden requests | ✅ Done |  |
| 08.13 | No requests | ✅ Done |  |
| 08.14 | A request | Handoff | Answer on Instagram. |
| 08.15 | Chat | ✅ Done | Read an accepted conversation and send text from its composer. |
| 08.16 | Writing | ✅ Done | Send shows progress. A receipt clears only the submitted draft. |
| 08.17 | Loading | ⚠️ Partial | The reader lacks active status in the header. |
| 08.18 | Not sent | ⚠️ Partial | Keep the draft and distinguish a refusal from an uncertain send. Check interruptions and recovery on a second account. |
| 08.19 | They're writing | Blocked | The reader receives no typing indicator. |
| 08.20 | Pictures, voice and reels | ⚠️ Partial | Missing the View once mark. |
| 08.21 | Hold a message | ⚠️ Partial | Reply, react, send a text copy or share the original post. Forward, pin and report still open Instagram. |
| 08.22 | Hold your message | ⚠️ Partial | Reply, react, send a text copy or share the original post. Edit, forward and unsend still open Instagram. |
| 08.23 | Reply to a message | ✅ Done | Swipe or choose Reply. The page must identify the quoted message and confirm its ID on send. |
| 08.24 | Edit a message | Handoff | Find the item on the page. It is not preselected. |
| 08.25 | Unsend | Handoff | Find the item on the page. It is not preselected. |
| 08.26 | Add to a message | Handoff | Files are staged in the chat with the recipient and a remove button each, then the reader sends them in Instagram's app. GIF, sticker and song open the chat on Instagram. |
| 08.27 | GIFs and stickers | Handoff |  |
| 08.28 | Record a voice message | Blocked | The shared browser gives pages no microphone. |
| 08.29 | Calls | Handoff | Explains why, then opens Instagram's app with the steps. |
| 08.30 | Chat details | ✅ Done | Mute calls and Disappearing messages open Instagram's app. |
| 08.31 | Nicknames | Handoff |  |
| 08.32 | Disappearing messages | Handoff | Opens Instagram's app with the steps. |
| 08.33 | Shared in this chat | ✅ Done | Covers the lines of the chat that are loaded. |
| 08.34 | Group chat | ✅ Done |  |
| 08.35 | Group details | Handoff | Reading works here. Name, picture and adding people open Instagram. |
| 08.36 | A member | ⚠️ Partial | Roles are unknown. Instagram handles removal and promotion. |
| 08.37 | Leave group | Handoff | Confirm here before continuing on Instagram. |
| 08.38 | New message | ⚠️ Partial | Open an existing or empty one-person chat. Ambiguous recipients stop before the draft opens. First delivery needs a live check. |
| 08.39 | New group | Handoff | Opens the original page with the steps. |

### Screen group 9. Create

[Picking.kt](src/main/java/applet/Picking.kt), [PostPicker.kt](src/main/java/applet/PostPicker.kt), [Create.kt](src/main/java/applet/Create.kt), [Details.kt](src/main/java/applet/Details.kt), [StoryEditor.kt](src/main/java/applet/StoryEditor.kt), [Drafts.kt](src/main/java/applet/Drafts.kt), [Planned.kt](src/main/java/applet/Planned.kt)

| ID | Screen | Status | Scope or missing part |
| --- | --- | --- | --- |
| 09.01 | New | ✅ Done | Live opens Instagram's app. Highlight opens the original page. |
| 09.02 | Choose a picture | ⚠️ Partial | Preview and select from files granted through Android. No in-grid camera or full album browser. |
| 09.03 | Choose several | ✅ Done | The numbered grid holds up to 20 granted pictures and videos. Tap to remove or select again in a new order. |
| 09.04 | Nothing chosen | ✅ Done | Next waits for a selection. Choose files reopens Android. |
| 09.05 | Albums | Blocked | Android owns the picker and its access prompts. |
| 09.06 | Photo access is off | Blocked | Android owns the picker and its access prompts. |
| 09.07 | A file that won't work | ✅ Done | Keep the valid choices behind the warning. Choose another reopens Android with the remaining capacity. |
| 09.08 | Crop | ✅ Done |  |
| 09.09 | Filters | ✅ Done |  |
| 09.10 | Adjust | ✅ Done |  |
| 09.11 | Several pictures | ✅ Done |  |
| 09.12 | Reel cover, trim and sound | ✅ Done |  |
| 09.13 | Reel details | Handoff | Review here. Apply the listed choices in the Android app. |
| 09.14 | New post | Handoff | Review here. Apply the listed choices in the Android app. |
| 09.15 | Filled in | Handoff | Review here. Apply the listed choices in the Android app. |
| 09.16 | Mention someone | ✅ Done | Continue keeps the preview and count visible after insertion. |
| 09.17 | Caption too long | ✅ Done |  |
| 09.18 | Tag people | Handoff | Review here and apply manually on Instagram. |
| 09.19 | Who is this? | Handoff | Review here and apply manually on Instagram. |
| 09.20 | Add a place | Handoff | Review here and apply manually on Instagram. |
| 09.21 | Add music | Handoff | The song is noted with the draft and listed to set in Instagram's app. No search or trending list. |
| 09.22 | Invite collaborators | Handoff | Review here and apply manually on Instagram. |
| 09.23 | Alt text | Handoff | Review here and apply manually on Instagram. |
| 09.24 | Audience | Handoff | Kept with the draft and listed to set in Instagram's app. |
| 09.25 | Schedule | Handoff | The time stays in the draft. Schedule it on Instagram. |
| 09.26 | Uploading | Handoff | Finish in the Android app. No publication receipt. |
| 09.27 | Shared | Handoff | Finish in the Android app. No publication receipt. |
| 09.28 | Upload failed | Handoff | Shows only that files could not be prepared here. A failure inside Instagram's app is not known. |
| 09.29 | Leave the post | ✅ Done |  |
| 09.30 | Drafts | ✅ Done |  |
| 09.31 | Scheduled | ✅ Done |  |
| 09.32 | A scheduled post | Handoff | Find the item on the page. It is not preselected. |
| 09.33 | Pick for your story | Blocked | Android owns the picker and its access prompts. |
| 09.34 | Edit the story | ⚠️ Partial | Close friends is a reminder. Set the audience, stickers and music and send in Instagram. |
| 09.35 | Text | ⚠️ Partial | Missing the sticker and music tools. |
| 09.36 | Stickers | Blocked | The site's story form takes a flat picture. |
| 09.37 | Draw | ⚠️ Partial | Missing the sticker and music tools. |
| 09.38 | More options | ✅ Done | Replies are set on Instagram's page. |
| 09.39 | Leave the story | ⚠️ Partial | The editor behind the question lacks stickers, music and audience enforcement. |
| 09.40 | Story shared | Handoff | Finish in the Android app. No publication receipt. |

### Screen group 10. Saved, archive and activity

[Saved.kt](src/main/java/applet/Saved.kt), [SavedSelection.kt](src/main/java/applet/SavedSelection.kt), [SavedAudio.kt](src/main/java/applet/SavedAudio.kt), [History.kt](src/main/java/applet/History.kt)

| ID | Screen | Status | Scope or missing part |
| --- | --- | --- | --- |
| 10.01 | Collections | ✅ Done | All posts has a count once every saved post is loaded. |
| 10.02 | Nothing saved | ✅ Done |  |
| 10.03 | A collection | ⚠️ Partial | Membership is unknown. Never assume a collection is private. |
| 10.04 | Empty collection | ✅ Done |  |
| 10.05 | Collection options | ⚠️ Partial | Rename, add and delete use applet controls. Inviting still needs Instagram. |
| 10.06 | New collection | ✅ Done | Review and submit a named collection here. The creation receipt identifies the grid to open. |
| 10.07 | Rename | ✅ Done | Verified by reopening Saved after renaming. |
| 10.08 | Add from saved | ⚠️ Partial | Verified one added post. Older chooser pages and multi-item recovery need checks. |
| 10.09 | Select posts | ⚠️ Partial | Add or unsave selected posts here. Removing membership from just one collection still requires Instagram. |
| 10.10 | Delete collection | ⚠️ Partial | Has an explicit destructive confirmation. Live deletion remains unverified. |
| 10.11 | Story archive | Blocked | No verified signed-in reader. |
| 10.12 | Post archive | Blocked | No verified signed-in reader. |
| 10.13 | Live archive, empty | Blocked | No verified signed-in reader. |
| 10.14 | Add to highlight | Handoff | Opens the original page with the steps. |
| 10.15 | New highlight, choose stories | Blocked | No verified site controls or outcome. |
| 10.16 | Name and cover | Blocked | No verified site controls or outcome. |
| 10.17 | Your highlight, options | Handoff | Opens the original page with the steps. |
| 10.18 | Delete highlight | Handoff | Confirm here before continuing on Instagram. |
| 10.19 | Your activity | Handoff | Reposts appears once the profile is known. Each list opens on Instagram. |
| 10.20 | Likes | Blocked | No verified signed-in reader. |
| 10.21 | Sort | Blocked | No verified signed-in reader. |
| 10.22 | Dates | Blocked | No verified signed-in reader. |
| 10.23 | Authors | Blocked | No verified signed-in reader. |
| 10.24 | Select | Blocked | No verified signed-in reader. |
| 10.25 | Unlike in bulk | Blocked | No verified site controls or outcome. |
| 10.26 | Comments | Blocked | No verified signed-in reader. |
| 10.27 | Story replies | Blocked | No verified signed-in reader. |
| 10.28 | Nothing here | Blocked | No verified signed-in reader. |
| 10.29 | Account history | Blocked | No verified signed-in reader. |

### Screen group 11. Settings

[Settings.kt](src/main/java/applet/Settings.kt), [SettingPages.kt](src/main/java/applet/SettingPages.kt), [OwnPages.kt](src/main/java/applet/OwnPages.kt), [MediaSettings.kt](src/main/java/applet/MediaSettings.kt), [Alerts.kt](src/main/java/applet/Alerts.kt)

| ID | Screen | Status | Scope or missing part |
| --- | --- | --- | --- |
| 11.01 | Settings | ⚠️ Partial | Language and account type values are missing. |
| 11.02 | Search settings | ✅ Done |  |
| 11.03 | Password and security | Blocked | No verified site controls or outcome. |
| 11.04 | Account privacy | Handoff | The present value is read here. Changing it opens Instagram's page. |
| 11.05 | Go private | Handoff | The present value is read here. Changing it opens Instagram's page. |
| 11.06 | Close friends | Handoff | The present value is read here. Changing it opens Instagram's page. |
| 11.07 | Favorites | Handoff | The present value is read here. Changing it opens Instagram's page. |
| 11.08 | Blocked | Blocked | No verified signed-in reader. |
| 11.09 | Unblock | Blocked | No verified site controls or outcome. |
| 11.10 | Nobody blocked | Blocked | No verified signed-in reader. |
| 11.11 | Story and live | Blocked | No verified site controls or outcome. |
| 11.12 | Hide story from | Blocked | No verified site controls or outcome. |
| 11.13 | Messages and story replies | Handoff | The present value is read here. Changing it opens Instagram's page. |
| 11.14 | Who can write | Handoff | The present value is read here. Changing it opens Instagram's page. |
| 11.15 | Tags and mentions | Handoff | The present value is read here. Changing it opens Instagram's page. |
| 11.16 | Comments | Blocked | No verified site controls or outcome. |
| 11.17 | Sharing and reuse | Handoff | The present value is read here. Changing it opens Instagram's page. |
| 11.18 | Restricted accounts | Blocked | No verified signed-in reader. |
| 11.19 | Hidden words | Handoff | Your own words on this phone work here. The switches show Instagram's value and change on its page. |
| 11.20 | Muted accounts | Blocked | No verified signed-in reader. |
| 11.21 | Content preferences | ✅ Done | Political content and starting over open the original page. |
| 11.22 | Posts you hid | ✅ Done | Posts hidden on this phone, with undo. This local scope is wider than the drawing. |
| 11.23 | Start suggestions over | Handoff | Confirm here before continuing on Instagram. |
| 11.24 | Like and share counts | Handoff | A switch for this phone works here. The account switch changes on Instagram's page. |
| 11.25 | Notifications | ⚠️ Partial | No calls, Live, message previews or polling interval. |
| 11.26 | One kind of notification | ⚠️ Partial | Three choices work. The underlying list lacks the items in 11.25. |
| 11.27 | Sleep mode | ⚠️ Partial | Quiet hours cover banners. Calls and the missing rows in 11.25 remain. |
| 11.28 | How often to check | Blocked | Nothing is checked while the applet is closed. |
| 11.29 | Archiving and downloading | Handoff | The present value is read here. Changing it opens Instagram's page. |
| 11.30 | Accessibility | ✅ Done | Captions on videos applies to supported text tracks. |
| 11.31 | Language | Blocked | No verified site controls or outcome. |
| 11.32 | Website permissions | ⚠️ Partial | Missing saved form details and clearing browsing data. Both belong to the Moksha window. |
| 11.33 | Storage on this phone | ⚠️ Partial | Combined media budget and category totals are shown. There is no separate offline message archive to measure. |
| 11.34 | Storage cleared | ⚠️ Partial | After clearing, remeasure cached files and report actual space freed. The same offline limit as 11.33 applies. |
| 11.35 | Account type | Handoff | The three types are explained here. |
| 11.36 | Help and status | ⚠️ Partial | Help Center has its own link. The account status summary and report counts remain unknown. |
| 11.37 | A report you made | Blocked | No verified site controls or outcome. |
| 11.38 | About this applet | ⚠️ Partial | No updater or reader date. |
| 11.39 | Log out | Handoff | One sheet lists all accounts up to the confirmation. Instagram logs out one account at a time. |

## Flow inventory

See the [comparison with Instagram for Android](docs/flow-review.md) for results by group and the limits of the phone checks.

### Flow group 1. Start and accounts

See screen group 1.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 1.1 | Sign in for the first time | ✅ Done |  |
| 1.2 | Switch account | ✅ Done |  |
| 1.3 | Add another account | ✅ Done |  |
| 1.4 | Reorder accounts | ✅ Done |  |
| 1.5 | Sign out of or remove one account | Handoff | Log out on Instagram. Only an open, added account can be removed locally. |
| 1.6 | Sign in again after the session ends | ✅ Done | Through the sign-in page. |
| 1.7 | Get the applet working after Instagram changes its pages | Blocked | Ends at the explanation and the original page. There is no updater. |

### Flow group 2. Home

See screen group 2.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 2.1 | Change feed | ✅ Done |  |
| 2.2 | Catch up on the feed | ✅ Done |  |
| 2.3 | Set up Favorites | Handoff |  |
| 2.4 | See a picture full screen | ✅ Done |  |
| 2.5 | Read one post on its own | ✅ Done |  |

### Flow group 3. Post actions

See screen group 2.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 3.1 | Like or unlike a post | ✅ Done | Like and Unlike held on a public photo after checking the post again. |
| 3.2 | See who liked a post | ⚠️ Partial | Check reads the numbered profile before offering Follow. Missing or ambiguous profiles still need Instagram. |
| 3.3 | Save a post to a collection | ⚠️ Partial | Pick several destinations or create one. Inviting others during creation remains open. |
| 3.4 | Repost | ✅ Done | Confirm a plain repost and remove it from the applet. Check the immediate Undo action on a controlled post. Adding a thought remains unavailable. |
| 3.5 | Send a post to people | ⚠️ Partial | Send a post and optional text separately to one or more people. Review a link and note separately in each selected chat. Check that a changed group blocks insertion and that Back preserves both drafts. Sending an original group card and undoing delivery still need Instagram. |
| 3.6 | Copy a link | ✅ Done |  |
| 3.7 | Embed a post | ✅ Done |  |
| 3.8 | Hide a post you don't want | Handoff |  |
| 3.9 | Find out why a post was suggested | Blocked | No reasons on the site. |
| 3.10 | Pause suggested posts | ✅ Done |  |
| 3.11 | Unfollow from a post | ⚠️ Partial | Post and reel menus include followed suggestions. The post-report path remains on Instagram. Verify the menu and a missing confirmation sheet. |
| 3.12 | Report something | Handoff | Opens the original page with the steps. |
| 3.13 | Edit your own post | Handoff |  |
| 3.14 | Archive your own post | Handoff | Opens the original page with the steps. |
| 3.15 | Delete your own post | Handoff |  |
| 3.16 | Check how your post did | Blocked | The signed-in outcome is unverified. |

### Flow group 4. Outside links

See screen group 1.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 4.1 | Read a linked page and keep the post in reach | ⚠️ Partial | Missing the panel over the open page. It returns when the page closes. |
| 4.2 | Like or comment without leaving the page | Blocked | The panel is reached after closing the page, not over it. |

### Flow group 5. Stories

See screen group 3.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 5.1 | Watch stories | ✅ Done | Tap or swipe to open the next person. The sound choice stays with the viewer. |
| 5.2 | Reply to a story | ⚠️ Partial | Review plain text or an emoji in the matched chat. Check an expired slide, author change and retained drafts. Instagram still handles an attached reply. |
| 5.3 | Like a story | Handoff |  |
| 5.4 | Use a sticker | Blocked | Polls, questions and quizzes open the original page. Links, places and mentions work. |
| 5.5 | Mute someone's stories | Handoff |  |
| 5.6 | See who watched your story | Blocked | The signed-in outcome is unverified. |
| 5.7 | Delete a picture from your story | Handoff |  |

### Flow group 6. Comments

See screen group 4.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 6.1 | Read and sort comments | ⚠️ Partial | Like and unlike a numbered comment here. Rows without an exact link still need Instagram. |
| 6.2 | Write a comment or reply | ⚠️ Partial | Post a comment or reply to an exact parent here. View finds a confirmed row under any sort. Continue on Instagram if the form would round the ID or the row has no number. |
| 6.3 | Comment with a GIF | Blocked | The signed-in outcome is unverified. |
| 6.4 | Translate a comment | ⚠️ Partial | The original language is unknown. |
| 6.5 | Edit or delete your comment | Handoff |  |
| 6.6 | Manage a comment | Handoff |  |

### Flow group 7. Reels

See screen group 4.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 7.1 | Watch reels | ✅ Done |  |
| 7.2 | Respond to a reel | ⚠️ Partial | Like, comment, repost, share, save and follow check the visible reel after scrolling stops. Verify a hold on Save during a swipe. A redirect without an identifiable toolbar requires a visit. |
| 7.3 | Change how a reel plays | ⚠️ Partial | Speed, quality and captions can be changed. Verify that a signed-in video supplies timed text. |
| 7.4 | Use or save a sound | Handoff |  |

### Flow group 8. Search and Explore

See screen group 5.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 8.1 | Browse Explore | ⚠️ Partial | A post heart uses its own permalink. |
| 8.2 | Search | ⚠️ Partial | Similar searches use local history. Audio preview and reel count are missing. |
| 8.3 | Remove recent searches | Handoff |  |
| 8.4 | Follow or hide a tag | ✅ Done | On the phone, not on Instagram. |
| 8.5 | Explore a place | ⚠️ Partial | Verify distance in Nearby with and without pin coordinates. |

### Flow group 9. Profiles

See screen group 6.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 9.1 | Look at someone's profile | ✅ Done |  |
| 9.2 | Follow someone | ✅ Done | Follow from a profile, list, post or reel. A confirmed change can offer Undo. Verify Undo and the post menu on a phone. |
| 9.3 | Ask to follow a private account | ⚠️ Partial | Only an outgoing request counts as Requested. Cancellation requires Instagram. |
| 9.4 | Contact a business | ✅ Done |  |
| 9.5 | Change how you follow someone | Handoff |  |
| 9.6 | Mute or unmute someone | Handoff |  |
| 9.7 | Restrict or unrestrict someone | Handoff |  |
| 9.8 | Block or unblock someone | Handoff |  |
| 9.9 | Get notifications from one person | Handoff | Opens Instagram's app with the steps. |
| 9.10 | Find similar accounts | ⚠️ Partial | Check verifies the relationship in the applet. Unidentified profiles still need Instagram. |
| 9.11 | Look through someone's followers | Handoff | Removing a follower opens Instagram. |
| 9.12 | Look after who you follow and who follows you | Handoff |  |
| 9.13 | Edit your profile | Handoff | Written and cropped here, then set on Instagram. |
| 9.14 | Share your code, or scan one | ⚠️ Partial | Share works. Scanning uses the phone camera. |
| 9.15 | Post your first picture | Handoff | Finish in the Android app. No publication receipt. |

### Flow group 10. Notifications

See screen group 7.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 10.1 | See what happened | ⚠️ Partial | Follow back and Check use the numbered profile. Unidentified profiles still need Instagram. |
| 10.2 | Filter notifications | ✅ Done |  |
| 10.3 | Answer follow requests | Blocked | The signed-in outcome is unverified. |
| 10.4 | Answer from a phone notification | Blocked | No phone notifications. |

### Flow group 11. Messages

See screen group 8.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 11.1 | Start a new chat | ⚠️ Partial | The applet checks one account and messaging address, then the resolved participant. Group creation needs Instagram. First delivery and acceptance remain to check. |
| 11.2 | Send a message | ✅ Done | Send text from an identified inbox conversation. An uncertain send keeps the text for inspection. |
| 11.3 | Send something other than text | Handoff | Share an available original post here. Files require the Android app. GIFs, stickers and songs need Instagram. |
| 11.4 | Send a voice message | Blocked | The shared browser gives pages no microphone. |
| 11.5 | Reply to or react to a message | ✅ Done | Quote a specific message, double tap for a heart or hold to add or remove a quick reaction. Requires an exact row. |
| 11.6 | Edit or unsend your message | Handoff | The chat opens on Instagram. Locate the message and confirm the change there. |
| 11.7 | Search messages | ⚠️ Partial | The newest 60 matches and previews open their chats. Search covers inbox previews and the last 12 loaded chats. It cannot search server history. |
| 11.8 | Mute a chat | Handoff |  |
| 11.9 | Delete a chat | Handoff |  |
| 11.10 | Leave, change or answer a note | ⚠️ Partial | Answer in an ordinary chat here. Publishing and contextual replies still need Instagram. |
| 11.11 | Handle message requests | Handoff | Read here, answered on the original page. |
| 11.12 | Create a group | Handoff | Opens the original page with the steps. |
| 11.13 | Manage a group | Handoff | Opens the original page with the steps. |
| 11.14 | Leave a group | Handoff | Asked here first. |
| 11.15 | Set a nickname | Handoff |  |
| 11.16 | Make messages disappear | Handoff | Opens Instagram's app with the steps. |
| 11.17 | Find things shared in a chat | ✅ Done | Search only loaded messages. A shared post must still be available before opening its picker. |
| 11.18 | Call someone | Handoff | Opens Instagram's app with the steps. |

### Flow group 12. Create

See screen group 9.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 12.1 | Share a picture post | Handoff | Finish in the Android app. No publication receipt. |
| 12.2 | Share several pictures in one post | Handoff | Finish in the Android app. No publication receipt. |
| 12.3 | Share a reel | Handoff | Finish in the Android app. No publication receipt. |
| 12.4 | Write a caption with a mention | Handoff | Finish in the Android app. No publication receipt. |
| 12.5 | Tag people in a picture | Handoff | Review here and apply manually on Instagram. |
| 12.6 | Add a place or music | Handoff | Prepare the place and a song reminder. Set the music in Instagram. |
| 12.7 | Invite collaborators | Handoff | Review here and apply manually on Instagram. |
| 12.8 | Describe the picture and choose who sees it | Handoff | The text is prepared here. Who sees it is chosen in Instagram's app. |
| 12.9 | Schedule a post and look after it | Handoff | The time is a note here. Scheduling and changes happen on Instagram, where the post has to be found. |
| 12.10 | Keep or drop an unfinished post | ✅ Done |  |
| 12.11 | Make a story | Handoff | Finish in the Android app. No publication receipt. |
| 12.12 | Go live | Handoff | Opens Instagram's app with the steps. |

### Flow group 13. Saved, archive and activity

See screen group 10.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 13.1 | Find something you saved | ✅ Done |  |
| 13.2 | Create a collection | ✅ Done | Name and select posts here. Open the new collection by its confirmed ID, or check Saved if the separate grid result is missing. |
| 13.3 | Rename or share a collection | ⚠️ Partial | Renaming works here. Sharing still needs Instagram. |
| 13.4 | Move or remove several saved posts | ⚠️ Partial | Add or unsave selected posts here. Removing membership alone and moving between folders still need Instagram. |
| 13.5 | Delete a collection | ⚠️ Partial | Custom delete requires confirmation. Verify the receipt and retained bookmarks with a disposable fixture. |
| 13.6 | Make or change a highlight | Handoff | Opens the original page with the steps. |
| 13.7 | Look through your archive | Blocked | The signed-in outcome is unverified. |
| 13.8 | Look back over what you did | Blocked | The signed-in outcome is unverified. |
| 13.9 | Take back likes in bulk | Blocked | The signed-in outcome is unverified. |
| 13.10 | See your account history | Blocked | The signed-in outcome is unverified. |

### Flow group 14. Settings

See screen group 11.

| ID | Flow | Status | Scope or missing part |
| --- | --- | --- | --- |
| 14.1 | Find a setting | ✅ Done |  |
| 14.2 | Make your account private | Handoff |  |
| 14.3 | Choose who is in close friends | Handoff |  |
| 14.4 | Control what is suggested to you | Handoff | The hidden list works here. The rest opens the original page. |
| 14.5 | Hide words you don't want to see | Handoff | Your own words work on this phone. The switches for Instagram change on its page. |
| 14.6 | Free up space on this phone | ✅ Done |  |
| 14.7 | Log out | Handoff | The last step is on Instagram's page, one account at a time. |
| 14.8 | Change your account type | Handoff | Opens the original page with the steps. |
| 14.9 | Read the answer to a report | Blocked | The signed-in outcome is unverified. |
| 14.10 | Limit when notifications arrive | ⚠️ Partial | Only foreground banners pause. Calls remain outside the applet. |
