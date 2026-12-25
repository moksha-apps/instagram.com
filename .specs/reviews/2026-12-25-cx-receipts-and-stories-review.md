# Receipts, stories and comment actions

Problem ID: instagram-applet  
Problem: Build a new Instagram applet with every feature of the web app and its own phone design  
Spirit animal: 🦚 Peacock

This review covers `c9dde42..6f74ae6` of this repository and the platform commits it relies on. References to `receipts.rs`, `ActionLane.kt`, `PageFiles.kt` and `WebsitePort.kt` are to Moksha.


**Eight must-fix findings and two should-fix findings.** Both checkouts matched the handoff on receipt. During the final check, Moksha reported an uncommitted change inside `mstack`. Both requested HEADs remained unchanged. I stopped further investigation at that point.

## Must fix

### 1. Recovery can silently authorize another copy of an uncertain write

`Actions.kt:196–215`, `Actions.kt:305–318`, `receipts.rs:149–167`

**Confirmed by tracing the complete receipt path.** Send a message, let Instagram accept it, then interrupt the applet before it receives the answer. Submit the same message again before recovery finishes. The new submission conflicts with the first. `cleared()` consumes the uncertain receipt without inspecting its status or informing the reader, then sends the new submission.

The same sequence is possible without a restart when cancellation leaves a journal entry behind. The runtime protects each submission ID, but the second gesture has fresh IDs.

Require explicit review of an uncertain durable write before releasing its target for a potentially identical submission. Automatically clear harmless reads and known terminal outcomes. Coordinate recovery and submission under the same account and target lock.

### 2. Desktop leftovers can exhaust the receipt store permanently

`Actions.kt:209–225`, `Actions.kt:305–321`, `receipts.rs:216–235`, `ActionLane.kt:139–149`

**Confirmed.** Interrupt desktop commands against different targets over successive runs. Startup skips receipt cleanup for every desktop command. Opening the desktop page does not drain its journal. Cleanup requires a conflict on the exact same command and target.

At 256 unresolved receipts, grants for unrelated targets and accounts fail. At 4,096 unconsumed receipts, the affected owner cannot obtain another grant. The Android lane reports these overloads as `serviceFailure`, so the conflict cleanup never runs. The journal's single document can also reach the 256 KiB storage limit first.

Drain recoverable desktop receipts whenever that page is proven. Preserve the runtime's overload distinction and provide a recovery path independent of granting another command. Bound or partition journal storage.

### 3. A partial share can still offer to resend a delivered post

`share.ts:100–112`, `Share.kt:187–206`

**Confirmed.** Instagram accepts the post and refuses the accompanying message. The adapter records a rejected command and separately publishes the two results. If the private feed closes or takes more than one second to deliver them, Kotlin sees `FAILED` with no parts and adds the entire original share to Try again. That sends the post twice.

When a combined share fails without complete, correlated evidence, classify it as uncertain. Offer a retry only for a part positively identified as refused. Include the submission ID in the published result.

### 4. Story playback can report unseen slides

`Stories.kt:125`, `Stories.kt:206–209`, `Stories.kt:272–288`, `WebPage.kt:32–37`

**Confirmed control-flow defect. Actual reporting depends on Instagram's playback behavior documented in the decisions.** Open an uncached story and let the native photo fail or load slowly. The hidden page opens the author's story immediately. Its departure timer starts only after native media becomes ready. If the image never loads, the page can continue playing indefinitely. Leaving the foreground also cancels the departure effect.

Separate loading story metadata from entering the playing viewer. Give any unavoidable viewer visit a bounded lifetime independent of native image readiness and composition cancellation. Leave immediately on failure, foreground loss or slide change.

### 5. Comment actions can still select another comment

`comments.ts:13–28`, `comments.ts:70–83`, `comments.ts:109–118`

**Confirmed selector defect.** Two comments share an author and second. The intended comment is absent from the current DOM, while the other has no exposed ID. `row()` returns the remaining candidate without comparing its words. Likes and replies can act on it. Deletion adds a text check, but identical comments, empty GIF text and comments sharing their first 40 normalized characters still pass.

The mutation ID arrives after the destructive click. Require stable identity before a destructive action. For other actions, require matching content even with one candidate and refuse unresolved ambiguity. Revalidate the reply target immediately before pressing Reply.

### 6. Unexpected account proof loss still exposes private content

`Account.kt:80–108`, `Shell.kt:49–82`

**Confirmed.** Lose account proof while viewing a conversation. `lost()` clears the proof but deliberately waits 1.5 seconds before covering. During that time the conversation, accessibility nodes and controls remain available. If a move starts before the delayed check, the cover can be skipped entirely.

Cover immediately on unexpected loss and invalidate outstanding proof attempts. Keep any navigation exception narrowly scoped to a tracked move with a mandatory end condition.

### 7. Settings can still be confirmed by the wrong answer

`settings.ts:17–28`, `settings.ts:38`, `settings.ts:130–139`

**Confirmed predicate defect.** A Boolean setting requests one value, but the mutation sends the opposite Boolean. The matcher accepts either Boolean, and the proof checks only whether the server echoed the submitted value. Website embeds accepts every storage identifier because its matcher is empty. Activity status accepts an unfamiliar object without an explicit success result.

Define each setting's exact storage identifier and conversion between displayed and stored values. Require positive evidence of the requested state or perform a fresh server read before claiming success.

### 8. An earlier account's complete posts survive account changes

`Feeds.kt:54–86`, `Feeds.kt:142–158`, `PostScreen.kt:26`

**Confirmed.** Account A opens a partial collection post and loads its complete version. Change accounts. `Feeds.clear()` leaves `wholes` intact. If account B receives a partial row for the same post, `now()` supplies A's complete version and the screen skips fetching B's copy.

Clear `wholes` on account change and reject late `fill()` results from an earlier account generation.

## Should fix

### 9. A stale story confirmation could delete the wrong slide

`stories.ts:94–108`

**Likely, unproven on the website.** Interrupt deletion after opening a dialog. If Instagram retains that dialog while changing the story address, the next deletion can reuse it. The guard checks the current pathname, while the final selector accepts any dialog button named Delete. The media ID is checked only after pressing it.

Reject pre-existing confirmation dialogs and require a newly opened dialog belonging to the selected slide. Reset the viewer after an interrupted deletion when that association cannot be established.

### 10. Offered files can change without detection

`PageFiles.kt:35–54`, `WebsitePort.kt:488–501`

**Confirmed.** Overwrite an offered file in place with equally sized contents within the same modification-time second. The device, inode, second-resolution timestamp and size still match. An overwrite after opening also escapes the single metadata check. The page can receive different bytes from those offered.

Use an immutable snapshot for the grant or verify content integrity before completing the transfer. Align the SDK guarantee with what the runtime enforces.

## Checked and found correct

- A fresh submission's grant conflict occurs before its input runs. Settlement failures do not surface as grant conflicts. Consumed identities cannot execute again. The duplicate risk concerns a **different submission** following an unresolved one.
- The runtime enforces the 64 active limit separately from the unresolved and unconsumed limits. Ordinary phone and desktop work is serialized within each page.
- The three-second default preserves explicit step timeouts. The SDK clips waits to the remaining sequence deadline, and the host independently enforces its 15-second deadline.
- Story drafts are keyed by slide and author. The account cover suppresses drawing, semantics and toasts once active. Confirmation callbacks verify that their question is still current.
- The revised image loader bounds streamed bytes. The microphone stops on activity stop. The socket change excludes retired subscriptions from delayed delivery.

This was a source-only review. I made no edits, ran no builds and used no device or browser. The applet remained clean at `6f74ae6`. Moksha remained at `040d80cd` with the concurrent `mstack` working-tree change noted above.

## What was done

All ten findings were fixed.

| Finding | Seen on the emulator |
| --- | --- |
| 1 | A like was held before it reached Instagram and the applet was closed. After the restart the reader was told once, and the next like went through. Repeating it before the applet had caught up was not produced |
| 2 | Read only |
| 3 | A post with words reached one person. A partial failure was not produced |
| 4 | Stories opened, played and were left again. A photo that never loads was not produced |
| 5 | A comment among many was liked, and it was still the liked one after opening the list again. Comments that are not liked show no number on the site, so their exact words, writer and second are compared |
| 6 | A like right after a page load no longer covered the screen. The cover on a real loss was not produced |
| 7 | Five switches were changed and restored, each confirmed by its own answer |
| 8 | Read only. It needs a second account |
| 9 | Two new stories were deleted, each the chosen one. A leftover dialog was not produced |
| 10 | Uploads worked after the change. A file that changes while it is sent was not produced |
