# Instagram interaction checks on Samsung

Problem ID: instagram-action-verification

Problem: Find where the installed Instagram applet loses or misreports an action.

Spirit animal: 🦡 Badger

The phone ran Instagram Dev on a Samsung SM-M307F with Android 11. The source reviewed was `805aa33`, including the repost implementation at `6e25547`. The installed APK matched the local default Dev build by SHA-256, beginning with `86e31b70f7857c40`. No reinstall was needed. This report covers pending everyday interactions, including both directions of a change. It does not certify every screen, account type, network condition or accessibility setting in the [inventory](../TODO.md).

I compared what the applet showed with what Instagram showed after the action. A button changing immediately is only a prediction. A later read establishes the state at that point. It cannot prove which request caused the change.

## Findings

### Double tap and Unlike change the post but show the wrong result

Double tapping a photo raised the count by one. At seven seconds the applet still showed Unlike. Instagram also showed Unlike. The applet then returned to the original count and offered Like. Opening the action again brought up a fresh check that said Liked. Reviewed synchronized the applet without sending a second like.

Unlike did the reverse. Instagram showed Like and the count dropped in the applet. The applet later showed Unlike again. A fresh check said Not liked. Reviewed restored the correct display. The test ended with the original unliked state.

[Actions.kt](../src/main/java/applet/Actions.kt) restores the old state whenever confirmation is missing. [changes.ts](../site/changes.ts) and [evidence.ts](../site/evidence.ts) require the matching operation, media number, timing and a consistent `has_liked` result. The phone proves the rollback is wrong in these two cases. It does not identify which confirmation check failed. The persistent banner showed the older comment problem throughout because the app exposes only the first outstanding attempt. Show a pending state beside the affected heart and refresh its own post before reversing the display.

### A comment heart cannot find the right row

A tap on a heart with eight likes returned to eight and offered Open Instagram. The original row still showed Like. On that page, 15 rows had heart icons. Ten had numbered links and five had none. Every numbered link was a list of likers at `/p/<post>/c/<comment>/liked_by/`. [commentRow](../site/dom.ts) requires the path to end immediately after the comment number.

I ran the production lookup against the live document without clicking. It accepted zero of ten links. Changing just the expected suffix in a read-only comparison found ten unique hearts, including the selected row. Accept both known forms while preserving the origin, post, exact digits, parent and single-row checks. A row without a number still needs another reliable identifier. Comment Unlike could not be tested on the unchanged row.

### Comment and reply submission

I entered fresh text on a different public post and pressed Post. The applet retained the text. The mobile website field was empty at inspection and the new text was absent from the 15 rendered rows. I selected Reply, saw the inserted mention, entered separate text and pressed Post. The applet showed Posting, then warned to check Instagram and retained the draft. I could not confirm the reply under its parent. I did not replay either submission. A missing row in a limited view does not prove that Instagram rejected it.

On a fresh Reel I sampled the live form every 75 ms while pressing the native Post button. Initially there was an empty text box and no Post button. In the next changed sample a **different text box** contained the exact test text and one Post button appeared. The original element marker was absent. The applet reported uncertainty after a few seconds. The text remained in the website field and none of the 34 visible comment rows contained it. Later, Instagram's own comment activity, ordered newest first, showed none of the three test texts. This is stronger evidence of a failed send, though delayed delivery cannot be excluded.

[comments.ts](../site/comments.ts#L90) saves a reference to the original box. Before clicking Post it requires the current element to be that same object. A replacement fails that check even with the right text. The sequence also gives Post no time to appear. The observed replacement is a concrete incompatibility. The samples cannot distinguish which check failed first. A new attempt on a populated box fails the initial empty-field check. The sequence treats typing as an effect, so a later failure can surface as uncertain even before a click. [Comments.kt](../src/main/java/applet/Comments.kt#L145) preserves the draft in that case.

Resolve the current field again after typing. Require one visible enabled field, the same post, account, exact draft and intended parent. Wait briefly for the matching Post button. Never overwrite unrelated text. For replies, also check the parent number survives conversion and fix the row lookup above. A mention in the editor alone does not prove the reply was attached.

Capture only the last completed step, elapsed time, whether the field was empty, whether Post was found and whether the response matched. Keep all text and identifiers out of diagnostics. Separate preparation from submission so a failure before a click does not imply a possible publication. Check for an existing result before allowing another send.

### Undo repost can report success without removing anything

The applet showed the confirmation sheet and then Undo repost. Instagram displayed a new thought bubble. After native Undo, the applet restored the original count. The original page still showed the bubble and explicitly said "You reposted this."

[postControl](../site/dom.ts) treats the label Repost as off. The toolbar still said Repost after creation and supplied no pressed state. [Actions.kt](../src/main/java/applet/Actions.kt) treats a read equal to the requested state as success without issuing the command. The applet therefore had a false reason to skip removal. Check an owner-specific repost indicator and require a fresh read after removal. If the state is ambiguous, offer the original management sheet without claiming success.

The test post was also present on the account's Reposts grid. The website clipped the Delete button under a disabled Add button. I used authorized keyboard navigation, checked that the single focused Delete belonged to "You reposted this" on the exact test post, then pressed Enter once. The bubble disappeared. A fresh visit to the Reposts grid showed the two earlier tiles and no test post.

### Follow and Unfollow share a disabled command

The bell sheet and main profile button both reported that Follow failed on the same public profile. The site still offered Follow. The profile name and the button were present in the expected header.

[Effects.kt](../src/main/java/applet/Effects.kt#L18) registers the same command for Follow and for other relationship settings. When Kotlin converts the pairs to a map, the later entry wins. Other relationship settings are disabled, so [the command check](../src/main/java/applet/Actions.kt#L279) refuses both directions. I called the compiled Dev code directly. It returned false for `allowed("followProfile")` and true for the comment, comment heart, repost and post heart commands. Remove the duplicate registration and reject duplicate keys during setup. Verify both directions afterward. I left existing follows and private requests untouched.

### Message and share suggestions

New message failed for both an invented search and a name that returned suggestions in regular search. The new-message website was open with a text field. Chat remained disabled. Share opened its native choices, but Choose people alternated between account checks and loading. No selectable recipient was confirmed. No message went out.

[Inbox.kt](../src/main/java/applet/Inbox.kt#L248) waits six seconds for suggested people when live lookup is off. [Share.kt](../src/main/java/applet/Share.kt#L135) needs the same list. [Effects.kt](../src/main/java/applet/Effects.kt#L61) deliberately excludes the lookup until the correct input can be identified. I found no reader populating the initial recipients list in the current site code. The missing list explains the search timeout. The repeated account checks in Share need a separate trace. Restore the suggestions reader first, then distinguish an empty list, an unavailable lookup and a connection failure.

## Other observations and limits

| Journey | Observed result |
| --- | --- |
| Reel discussion | Opened the panel, expanded a ten-reply thread, saw child rows and collapsed it. Most recent became selected. I did not verify the ordering of every row. |
| Search and profiles | Search showed follower counts for several results. A verified public profile opened, the bell offered Follow, and Back restored the query. The profile Reposts grid opened. |
| Messages | Inbox and Requests opened. The empty requests prompt appeared. No existing conversations were modified. |
| Video captions | Changed On to Off and reopened the options. Restored On and checked it again. No timed track was established. |
| Local storage | Changed 112 MB to 500 MB, reopened the choices and verified the selection and 48 MB video allowance. Restored 112 MB. |
| Friends | A floating utility intercepted the tap. I returned without changing the utility. The applet result is unknown. |
| Earlier reminder | Check opened the original post. I selected Keep it. No previous submission was replayed. |

No public test comment or reply was visible in the checked history. Like and repost were restored. Notifications or brief visibility cannot be undone. Search history and unresolved action reminders may remain. The phone ended on Home.

This pass did not cover a private follow request, switching accounts, interrupted uploads, gallery edits, story expiry, audio device changes, captions synchronized to a real track, offline recovery, process death, accessibility variants or every partial screen. Website-only sends, destructive operations and YouTube were outside this verification. The applet check passed. No app code or tests changed.
