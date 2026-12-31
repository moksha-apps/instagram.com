# Instagram flow review

This is an earlier baseline. See the [current plan](flow-fix-plan.md) and [device evidence](verification.md).

| Problem ID | Problem | Spirit animal |
| --- | --- | --- |
| instagram-story-ux | Keep playback continuous and make saves and uncertain actions easier to finish | 🦜 Parrot |

Opening a photo between two videos used to cost another press on the sound control. An account check could also discard the ready player. The viewer now remembers the reader's choice while the player stays silent through the check. The same approach works for a swipe between Reels.

This review covers all 121 entries in the [flow inventory](../TODO.md#flow-inventory) at `31acdd7`. The inventory identifies each journey and its missing steps. The [screen inventory](../TODO.md#screen-inventory) covers 340 screens separately. The table groups the existing journey classifications by outcome. Fixing a transition does not change the classification of a whole journey.

| Flow group | Done | Partial | Handoff | Blocked | Comparison and remaining gap |
| --- | ---: | ---: | ---: | ---: | --- |
| 1. Start and accounts | 5 | 0 | 1 | 1 | Both apps stayed signed in during the walk. The applet checks the account again on page changes. A site change that breaks identification still interrupts reading. |
| 2. Home | 4 | 0 | 1 | 0 | Both offer the Story tray and post actions. The applet used to put unresolved writes above the feed. Home now groups them into one temporary notice. Instagram manages Favorites membership. |
| 3. Post actions | 5 | 4 | 5 | 2 | Holding the native bookmark saved the post and exposed the picker. The applet asks before saving an unsaved post and opens a picker for saved posts. Instagram requires the final selection. Suggestion reasons and insights remain gaps. |
| 4. Outside links | 0 | 1 | 0 | 1 | Code review only. The post panel returns after closing the page. A reader cannot respond over the open page. Check Back and scroll restoration before adding an overlay. |
| 5. Stories | 1 | 0 | 4 | 2 | The native viewer exposes replies and likes beside the media. The applet keeps playback local and hands those actions to Instagram. Interactive stickers and viewer lists lack verified results. Moving to a different author requires a gesture. |
| 6. Comments | 0 | 3 | 2 | 1 | The native sheet showed Reply, likes and GIFs. The applet can target a numbered row. It keeps an uncertain submission available for review and avoids a repeat send. GIF selection remains a gap. |
| 7. Reels | 1 | 1 | 2 | 0 | Native vertical swipes keep actions beside the video. The applet now carries sound to the next settled autoplay item and shares the bookmark picker. Check timed captions on eligible media. |
| 8. Search and Explore | 1 | 3 | 1 | 0 | The native Explore tab leads to search. The applet combines suggestions and local history. Audio previews and Reel totals are missing. Location results need checks with missing coordinates. |
| 9. Profiles | 3 | 3 | 9 | 0 | The native profile showed Edit, Share and Options. The applet prepares edits locally and finishes on Instagram. Private follow requests need a verified outgoing state. |
| 10. Notifications | 1 | 1 | 0 | 2 | Code review only. Filtering works in the applet. Foreground banners cannot provide a phone notification reply. Follow requests still need a verified result. |
| 11. Messages | 3 | 2 | 12 | 1 | Native Messages exposed Requests, search, new messages and groups. Existing text threads work in the applet. First delivery to a new recipient needs a separate check. Group management uses Instagram and voice recording lacks a microphone route. |
| 12. Create | 1 | 0 | 11 | 0 | Code review only. Drafts stay local. Instagram finishes publication and audience selection. Returning to the editor cannot establish that publication succeeded. |
| 13. Saved, archive and activity | 1 | 0 | 5 | 4 | Both apps showed the same post in the new private collection. A stale empty list hid it on the first return. Opening Saved now fetches invalidated lists. Archive, bulk likes and account history still lack verified reads or actions. |
| 14. Settings | 2 | 1 | 6 | 1 | Native Settings put search, Saved, Archive and activity near the top. The applet now groups Saved, Your activity and Unconfirmed changes. Privacy changes still belong to Instagram. |
| **Total** | **28** | **19** | **59** | **15** | **121 journeys** |

## Why the changes live in the applet

[Stories](../src/main/java/applet/Stories.kt) knows the current author, the last visible slide and which views Instagram has already reported. It requests the next cover and can fetch a second on Wi-Fi. Once the foreground content is ready it prepares at most one upcoming video within two slides. Preparing media does not open the next author's page. During rapid skips the last visible slide can stay in place while the replacement loads. Story and Reel loaders wait 400 ms before appearing. That delay controls feedback and says nothing about network speed.

[Playback](../src/main/java/applet/Playback.kt) owns the two player slots. It pauses under the privacy cover and checks the active viewer and audio output before resuming. The cover can still appear during account verification. A change of owner, loss of focus or exit must end the listening session. Feed videos still start muted. A platform change to relax account checks would expose private media during a transition.

[Saved](../src/main/java/applet/Saved.kt) and the [picker](../src/main/java/applet/Choosing.kt) use the same destination list. A website edit marks collections stale. The next visible list requests fresh data. The [site reader](../site/shelves.ts) can use numbered links on the signed-in owner's Saved page if structured folders are absent. It leaves unknown counts blank. A bookmark alone proves nothing about which collection contains the post.

[Home](../src/main/java/applet/Home.kt) shows a group of pending attempts once for eight seconds. The [journal](../src/main/java/applet/Journal.kt) distinguishes showing the notice from resolving the attempt. Expiry and dismissal leave the original target protected against an accidental retry. Settings keeps the review list available.

## Highest priority checks

1. Repeat a video, photo and video sequence on one account with fixed media and network conditions. Measure time to the first visible frame, blank time and buffering separately. Check rapid skips, stale controls, calls, wired and Bluetooth disconnects and account changes. A hidden player must stay silent.
2. Exercise an existing collection with an interrupted return. Compare the exact item in both apps before offering any retry. Keep the final selection on Instagram until the site can identify the item, collection and result reliably.
3. Reopen a discussion with an uncertain submission after a restart. Check that a new draft survives review, an older reminder stays dismissed and a genuinely new failure can still surface.

See the [phone evidence](verification.md#story-playback-saved-and-recovery) for the sampled journeys. Counts describe implementation scope. They are neither device pass rates nor measurements of playback speed.
