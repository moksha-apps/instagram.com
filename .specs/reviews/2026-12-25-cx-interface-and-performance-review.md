# Instagram Android interface and performance review

> 🦚 Peacock  
> Problem ID: instagram-applet  
> Problem: Build a new Instagram applet with every feature of the web app and its own phone design.

Reviewed the applet on `main` at `95d5629a4e06d3755fb3a9c71b794fb1ac760071` with Moksha on `feat/instagram-applet` at `57758bf148f3eb93ed1c320368edfb4b403c143f`. Both checkouts were clean on receipt. Kotlin references start in `android/src/main/java/applet/`.

I traced the requested screens and their shared media and navigation code against the [plan](../implementation-plan.md) and [settled decisions](../../android/.specs/decisions.md). This was a source review. The triggers below are ways to check the findings. I did not run the app or measure frames.

## Blockers

### 1. A story reply can go to the next person

`Stories.kt:130,165,426-444,463-469`, `Routes.kt:30-35`. Type a reply, dismiss the keyboard and let the story advance to a different author. The draft stays in the box. Send now addresses the new slide. A failed reply can also put the old text back after the author changes. The whole tray shares one text field, while each Send button uses its own slide and destination.

Keep an in-memory draft per author and slide. Capture that draft when submitting and restore a failure only there. Bind the send action and the displayed text to the same target.

### 2. The account cover leaves private controls available to accessibility

`Shell.kt:37-39,51-77`, `Account.kt:71-74`, `MainActivity.kt:106-110`. Return to an open conversation while account verification is slow. The opaque box intercepts taps, but the conversation, sheets and questions still publish their accessibility nodes. A screen reader can reach private text and actions behind the spinner. The toast host sits outside the cover too. The exact announcement order needs a TalkBack check.

While covered, compose only the neutral status or remove the entire private subtree from accessibility and keyboard focus, including overlays. Suppress private toasts until the same owner returns. Keep visit state outside that subtree.

## Major findings

### 3. Leaving the app does not end a voice recording

`Chat.kt:205-214,321-323,644-647`, `Voice.kt:67-85`, `MainActivity.kt:106-123`. Start recording and press Android Home. The chat is still the front route and the website is closed. Neither input to the recording effect changes. The activity stops playback but leaves the recorder running. The minute limit depends on a coroutine in the composer, which can disappear without releasing the recorder. Actual microphone capture after backgrounding depends on Android.

End and release the recorder on lifecycle stop and composer disposal. Recheck that the same chat is visible and resumed after permission returns. Keep a finished clip for explicit review.

### 4. Reels and video stories can stay frozen after returning

`MainActivity.kt:99-110`, `Playback.kt:215-219`, `Reels.kt:51-66`, `Stories.kt:166-168,249-266`, `Media.kt:51-62`. Press Home during a clip, then return to the same account and page. Stop clears both slots. The page remains composed under the account cover. None of the playback effects observes foreground state or that cover, so the same settled page has no reason to load again. A story can wait forever for a first frame. Conversely, a late page result can request playback while covered.

Gate all playback and story clocks on a shared foreground, verified and visible state. Restart selection when that state returns. Restore the saved position and explicit pause choice. A resumed story should skip the rewind used for a new slide.

### 5. Swiping a full-screen album can leave audio on the wrong slide

`PostRow.kt:81-100,119-125`, `Media.kt:54-58`, `Feeds.kt:71`, `Timeline.kt:114-135`. Open a photo in a mixed album, swipe to a video in full screen and go Back. The post pager stayed on the photo. The full-screen pager updated the shared slide number. The dots and autoplay now follow the video while the visible pager still shows the photo. Tapping the photo can reopen the video.

Use one slide selection per visit. Apply the returning selection to the underlying pager before enabling autoplay. Derive dots and playback from the slide that pager actually settled on.

### 6. A successful story retry can mark a blank photo as seen

`Stories.kt:246-258,267-270,344-351`, `Images.kt:202-214`. Let a photo fail, restore connectivity and tap Try again. The readiness check retries and can start the clock and mark the story seen. The picture on screen has its own null bitmap and its effect keys are still the same URL and width. It never reads the successful result. A failed full-size load also fades out the smaller preview.

Draw and time the story from one image result. As a minimal patch, include the retry counter in the picture identity and keep the preview until a replacement exists. Offer retry for failed post photos too.

### 7. Scrolling away from GIFs can stall every new image download

`Images.kt:44,83-96,108-111,175-189`, `Rich.kt:164,187`. On a slow connection, scroll a GIF grid quickly or close it while requests queue. The cancelled caller leaves its turn in the queue. A finishing transfer hands its slot to that abandoned turn. The cancelled caller never enters the block that returns the slot. After six lost slots even unrelated uncached photos wait indefinitely. Ordinary still images use a longer-lived job, but share this queue.

Use a cancellation-safe semaphore or remove a cancelled waiter under the queue lock and return any slot already handed to it. Cover cancellation both before and just after wake-up.

### 8. Old image requests can refill a cleared account cache

`Images.kt:49-64,76-79,93-111,120-126,170`, `App.kt:165-185`. Change accounts during a slow photo load. Clearing evicts current bitmaps and starts asynchronous file deletion. The old work can finish later, write the file and repopulate memory. The next owner can join that same pending request because the keys omit the owner. Retention follows from the code. Display to another person requires a matching media key.

Give each owner a separate cache directory and request generation. Cancel and detach pending work on change, reject late results before publication and delete only the retired directory.

### 9. The image size limit misses unknown lengths and queued bytes

`Images.kt:108-117,135-161,165-168`. A response with unknown length passes the upper-bound check and reads to the end. Several downloads can finish while two decoders are busy. Each waiting job retains its full byte array outside the bitmap budget. A long fling can cause allocation stalls or exhaust memory. Peak usage depends on the responses.

Count bytes while streaming to a temporary file and abort above the limit. Acquire a decode permit before reading the file into memory. Bound both decoded dimensions.

### 10. Direct audio and ephemeral clips use the ordinary disk cache

`Playback.kt:82,144-155`, `Rich.kt:93-104`, `Chat.kt:474-476`, `Stories.kt:259-264`. Play a received voice message or video story. Both use the same cache-backed source as ordinary reels. The player cannot tell which content to exclude, so private audio or expired story bytes can remain after the viewer closes. The settled cache decision allows caching but the plan excludes these media classes.

Pass cache eligibility with the media and use the guarded upstream directly for Direct, ephemeral and otherwise ineligible content. Default unknown eligibility to uncached.

### 11. Confirmation buttons still work after dismissal

`Sheets.kt:53-71`, `App.kt:114-116,127-128`. Cancel a confirmation and immediately tap its affirmative button while it fades. The host renders the previous question until the animation ends. The button runs that captured callback even when the current question is null. A fast second tap can invoke it twice. Downstream checks determine whether a second operation completes.

Accept an answer only if the current question is the exact displayed object. Clear it before invoking the callback and disable outgoing content for touch and accessibility.

### 12. The next reel takes sound before the swipe settles

`Reels.kt:54-63,77-78,106-112`, `Playback.kt:179-201`. Unmute, drag past halfway, hold and drag back. Selection follows the nearest page. It starts the next player with sound before release, then switches back if the swipe is cancelled. The hold handler checks the settled page but controls whichever player is current.

Use the settled page for audible ownership. Prepare the candidate silently during the drag. Apply hold and release only if the same clip still owns playback.

### 13. Video can continue behind the comments panel and after unplugging headphones

`Shell.kt:67,75-76`, `Comments.kt:60-62`, `Reels.kt:51-60`, `Timeline.kt:123-127`, `Playback.kt:58-62,125-141`. Open comments over an audible reel and expand them. The underlying reel still counts as front. A menu also leaves it playing. Only the separate sound player enables automatic pause when audio output disconnects. Video may switch to the phone speaker on unplug, depending on the device.

Hold the active clip while a modal covers it and release that hold only for the same visit. Enable noisy-output handling on video players and preserve the resulting pause until the person resumes.

### 14. Activity recreation discards the current visit and edits

`MainActivity.kt:31-38`, `App.kt:62-66,207-212`, `Chat.kt:148-156`, `Comments.kt:63-68`, `android/src/main/AndroidManifest.xml:8`. Change the system theme or font scale while composing a reply, or let Android reclaim the process. A new activity constructs fresh histories and fields. Ordinary rotation is handled in place, so rotation alone does not prove restoration.

Retain non-activity visit state and in-memory drafts across configuration changes. After process death restore only permitted navigation state after verification. Keep private drafts and rows out of persistent state under the existing storage decision.

### 15. A tab change interrupted by navigation can leave the page faded

`App.kt:222-229,235-244,258-266`, `Shell.kt:51-53`. Switch tabs and open a detail or press Back during the first 100 ms. Both transitions cancel the same job. Only tab selection animates the container opacity back to one. A push or pop can leave the whole stack dim or invisible until another tab change. The visible severity depends on timing.

Finish the tab fade immediately when starting a stack transition, or give opacity a separate animation job.

## Minor findings

### 16. Search can show the previous query indefinitely

`Discover.kt:89-104,117-124`. Request a second query after the first succeeds. If the command succeeds but no rows arrive, the two-second wait expires and its result is ignored. The old names remain actionable under the new query, or placeholders remain forever.

Track publication separately from command success. After a bounded wait, replace stale results with Retry for the current query. Clear the error if matching rows arrive late.

### 17. Bright reels can hide the title and controls in all three themes

`Reels.kt:79-82,120-145`, `Media.kt:76-80`. A white frame behind the top bar gives white text at most about 3.4 to 1 contrast under 45% black. The reel gradient gets lighter farther down. The upper action buttons can sit outside the bottom shade entirely. These overlays bypass the light, dark and Moksha page colors.

Give the labels and controls an opaque dark backing. Check a white frame with expanded captions and double text size.

### 18. Story controls run out of room and zoom requires gestures

`Stories.kt:216-219,400-404,432-433`, `Kit.kt:122-123`, `Media.kt:125-129,150-183`. Eight 44 dp reactions need 352 dp before padding. On a 320 dp phone the last choices cannot all fit. The header also forces adjacent buttons to 42 dp inside a portrait frame that narrows in landscape. Full-screen photos expose a bar toggle but no accessible zoom action.

Allow horizontal scrolling for reactions and place the header across the available screen width with 48 dp targets. Expose zoom in, zoom out and reset as accessible actions.

### 19. Cache cleanup and feed scans compete with rendering

`MainActivity.kt:27`, `App.kt:179-185`, `Playback.kt:151-155,229-234`, `Timeline.kt:31,55-58,109-119`, `Grid.kt:54-57`. First proof or an owner change can open the film cache, enumerate keys and remove resources on the UI thread. During a deep fling, every layout update also searches the feed from the beginning for each visible key. Prefetch copies the remaining list before taking a few entries. These are sources of work, not measured frame misses.

Keep player calls on their application thread and move cache cleanup to a serialized worker before reuse. Build a key index when rows change and iterate only the requested prefetch range.

## Verification limits

The reported software-rendered emulator timings cannot establish hardware scrolling or video latency. I did not verify TalkBack traversal, microphone or audio routing, memory peaks, frame timing, keyboard insets or rendered text on a device. The highest-value follow-up is to check the two blockers with synthetic content, then repeat background return, cancelled GIF loads and the mixed album journey. For performance, separate cold, warm and cached runs and record first displayed frames, buffering and restored offsets against the plan's measurement gates.

## What was done

All 19 findings were accepted and changed in commits `2b25798` and `b56bce6`. Each row says what was then seen on the emulator. "Read only" means that the code was changed and compiled, but the failing case was not reproduced.

| Finding | Seen on the emulator |
| --- | --- |
| 1 | Read only. Replies need a second account |
| 2 | Read only |
| 3 | A recording stopped at Home after five seconds and stayed as a draft |
| 4 | A reel and a story both went on after Home and return, on the same item |
| 5 | An album of two videos and a photo was swiped to its end. Sound was not checked |
| 6 | Read only |
| 7 | Stickers were scrolled fast, then the newly visible ones loaded and Discover's pictures loaded after leaving the GIFs |
| 8, 9, 10 | Read only |
| 11 | Read only |
| 12 | Read only |
| 13 | Films now pause under every panel and menu. Unplugging headphones was not tried |
| 14 | A draft survived a dark theme change and turning the phone. A restart of the whole process still restores nothing, by decision |
| 15 | Read only |
| 16 | A new search showed its own rows. The failure row was not produced |
| 17 | Reels were readable over bright films in the Moksha theme. Light and dark were not compared again |
| 18 | The controls fit at the normal size. Large text was not tried |
| 19 | Read only. Frame times are measured separately |
