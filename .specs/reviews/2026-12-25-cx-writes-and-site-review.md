# Writes, account changes and site replies

Problem ID: instagram-applet  
Problem: Build a new Instagram applet with every feature of the web app and its own phone design  
Spirit animal: 🦚 Peacock

I reviewed main at 95d5629a4e06d3755fb3a9c71b794fb1ac760071 against the [plan](../implementation-plan.md) and [settled decisions](../../android/.specs/decisions.md). This is a source review. I did not run the app. Kotlin references start in android/src/main/java/applet and site references in android/site.

## Blocker 1. A queued write can run as the next person

Share.kt:163-175 sends one recipient at a time. Switch accounts between recipients, or while a send waits for the page. App.kt:165-175 clears the screens, but Actions.kt:252-255 cancels only toggle jobs. The share loop lives in the activity scope. Actions.kt:146-151 reads the owner anew for each submission. The check in module.ts:18-20 therefore accepts the second account once both the page and the app show it. The next recipient can get the first person's words from the second account. The same issue affects files prepared before the page lock in Chat.kt:217-244. Delivery depends on the destination being available to both accounts.

Capture the owner and a session generation at the gesture. Cancel all work for that generation on forget. Check it after acquiring the page and before each submission or callback. Pass the original owner to the command.

## Blocker 2. A comment action can delete a different comment

In comments.ts:12-16 and 86-95, two comments by one author in the same second resolve to the first row. A mention link also counts as the author. Selecting the second comment can open Delete for the first. The guard repeats the same lookup. The ID check happens after the click. Replies have the same ambiguity in lines 48-61, and Comments.kt:118-122 omits the parent ID.

Use a stable comment ID within the intended post. If the site exposes only author and time, require a unique row with the actual author link and matching content. Refuse ambiguous actions before opening the menu. Confirm the post and parent IDs on creation.

## Major 3. Unexpected proof loss leaves private screens visible

Account.kt:76-99 clears the proof but keeps READY and leaves covered false on unexpected loss. A failed check can take 20 seconds and repeat twice. Shell.kt:37,77 still draws the previous conversation or profile during that interval. A pending phase in start.ts:49-53 does not sign the reader out. Call cover immediately on unexpected loss. Limit any grace period to a tracked, bounded move. Ignore proof results started before the latest cover or sign-out.

## Major 4. Desktop reads have no check against the phone account

Desk.kt:86-95 compares the phone ID before and after a Boolean desktop verification. Both comparisons can pass if the desktop proves a different viewer. Lines 72-83 leave proof nonzero as the watch ends. App.kt:165-175 leaves the desktop watch, upload state and reusable page intact. Feeds.kt:213-215 can subscribe with that old value. A collection or upload from the previous account can appear after a switch if the two pages disagree. The shared cookie check in identity.ts reduces the window. The command guard protects writes, but does not guard these reads.

Compare a private desktop viewer ID with the current phone ID before publishing proof. Clear proof and upload state on invalidation, and retire the page and watch on account change.

## Major 5. A partial share offers to resend both parts

share.ts:81-111 expects separate post and text mutations. If the post succeeds and the text is refused, evidence.ts:45-54 records a refusal for the entire attempt. Share.kt:175-180 offers Try again for both, so the recipient can receive the post twice. A mixed batch also hides uncertain recipients whenever any recipient failed. Track each part separately, report partial and uncertain results together, and offer only the part known to have failed. If that is impossible, direct the reader to check the conversation.

## Major 6. An unfamiliar upload reply can lead to a duplicate post

desk.ts:79-86 treats an unreadable success response or a changed response shape without media as a refusal unless a nested status is 202. Line 37 also accepts generic error text in any dialog. Parcel.kt:141-145 turns that result into a failed post and Shell.kt:102 offers another full upload. A post that actually succeeded can appear twice. Require a specific refusal for this upload. Keep pending responses pending and use UNSURE for an unknown result. Apply the same distinction to edit replies.

## Major 7. Restart loses the warning after Share

desk.ts:229-232 and compose.ts:34 mark the final command in its guard. Actions.kt:157 consumes the receipt and closes the journal before Parcel.kt:137-145,161-163 learns whether the site published anything. Kill the process after the press and before that answer. The next launch has no record to warn about, even if the post appears later. A desktop receipt that does survive can also be skipped because Actions.kt:238-248 ignores lookup failures while the lazy page is closed.

Keep a separate account-scoped pending publication marker before pressing Share. Clear it only on a definitive site result or reader review. Warn on startup even when the desktop page is absent. Never repeat the press during recovery.

## Major 8. A setting can look saved on an unrelated answer

settings.ts:22-27,106-134 matches a mutation name and a substring of its variables. For activity status that substring is empty, so every value passes. evidence.ts:34-53 accepts any non-null data member, including false. A changed response reporting failure inside data can therefore confirm a privacy choice that did not stick. Check the requested field and value and require the specific success result or a fresh server read. Treat an unknown shape as unconfirmed.

## Major 9. An upload from an earlier message can satisfy the next wait

Chat.kt:232-242 accepts the first upload observed after a local timestamp. tray.ts:19-28,111-120 compares that ID with the same global last upload. If a timed-out upload finishes while the next attachment shows one preview, both checks can agree on the old ID. The send button can fire before the new upload finishes. The later evidence check cannot prevent the press. The site's behavior while uploading determines whether this fails or sends an unconfirmed attachment.

Bind the upload to the current file and chat before pressing Send. If the page gives no usable correlation, discard the page after an unresolved upload before starting the next one.

## Minor 10. A reconnect does not recover missed messages

direct.ts:440-447 ignores open and close. A message arriving during a disconnect can stay missing until a later refresh if the website does not replay it. On a second open, refresh the inbox and the currently visible conversation under current proof. Do not open other chats.

## What was done

All ten findings were accepted and changed in commits `37eee7a` and `b56bce6`. "Read only" means that the code was changed and compiled, but the failing case was not reproduced.

| Finding | Seen on the emulator |
| --- | --- |
| 1 | Read only. It needs a second account |
| 2 | With two comments of the same words by the same writer, only the chosen one was liked and only the chosen one was deleted |
| 3 | Read only |
| 4 | Read only. The desktop page sent two photos and a video after the change |
| 5 | A post with words reached one person. A partial failure was not produced |
| 6 | Uploads through the desktop page were confirmed. An unfamiliar answer was not produced |
| 7 | The publish request was held, the applet was closed and started again. The warning appeared and nothing was sent again |
| 8 | Five switches were changed and restored, each confirmed by its own answer |
| 9 | Several uploads in a row were each confirmed |
| 10 | Read only. No needless reload was seen |

Checking finding 2 also showed that Instagram rounds the number of an answered comment. The applet now accepts the rounded number as proof. Instagram may still keep such a reply as an ordinary comment.
