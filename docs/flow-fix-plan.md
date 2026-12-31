# Instagram flow repair and verification plan

| Problem ID | Problem | Spirit animal |
| --- | --- | --- |
| instagram-story-ux | Keep playback continuous and make saves and uncertain actions easier to finish | 🦜 Parrot |

## What the review covers

The December 28 designs describe 121 flows in 276 numbered steps. All 340 screen IDs have a corresponding design image and [inventory entry](../TODO.md#screen-inventory). A reference match checks coverage. The [phone log](verification.md) identifies the smaller set exercised on a real device. Rows below inherit implementation status from the inventory. A completed row gives a regression check. The others give the next repair and its acceptance condition. Some blocked rows need discovery before implementation. Do not ship a guessed action.

## Order of work

1. Repeat 5.1, 3.3 and 13.1–13.5 on a slow connection. Record playback at frame resolution, check the selected IDs after a fresh read and measure time to first image. Keep the current account shield on loss of proof. Never pre-open another author’s Story for speed.
2. Check 1.1–1.7 and 4.1 before expanding other visits. Ignore and Back must preserve the draft and position. Proceed must start a new mobile visit. Switch layouts, close in desktop and repeat. Check that copying happens only with consent.
3. Work through feed, reactions, comments, Reels, discovery, profiles and notifications in table order. Compare each result on return and after a clean launch. Use a controlled account for writes.
4. Finish Direct, creation, archive and account settings separately. Keep protected steps on Instagram until the adapter has owner-bound evidence. Use explicit authorization for messages, publishing, invitations and destructive changes.

Recheck each gap against the current site before editing. If the site no longer exposes a step, document the exact limit and preserve cancellation. Compare the happy path, interruption, account change and an unavailable target before promoting a row. Track the build and observed result separately from the code status.

## Visual checks

The reference set includes Home, the two collection controls, Story loading and playback, article controls, comments, Reels, Explore, profiles, activity, messages, Saved and settings. Match the white page, cream dialog, wine primary action, dark media surface, compact corners, Zen Maru Gothic labels and IBM Plex Mono details. Compare small screens with the keyboard open and inspect long translated labels. The in-app picker uses a single destination and confirmation. Screen 02.23 shows multiple destinations. Screen 02.24 also shows a sharing switch. Keep both gaps open. Website content follows the site’s styles.

## Accounts

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 1.1 Sign in for the first time | 01.01, 01.02, 01.03, 01.05, 01.04, 02.01 | Done | Check consent before sign-in, cancel, then authenticate. Show Home only after a fresh account check. |
| 1.2 Switch account | 01.06, 01.07, 01.10 | Done | Switch with a draft open. Confirm the second account never shows the first account’s feed, draft or notices. |
| 1.3 Add another account | 01.08 | Done | Cancel adding an account and return to the first one. Finish on a second run and check both entries. |
| 1.4 Reorder accounts | 01.09 | Done | Drag an account, relaunch and confirm the order and active identity persist. |
| 1.5 Sign out of or remove one account | 01.10, 01.11 | Handoff | Separate local removal from site logout. Confirm the named account, then refresh the switcher without changing another account. |
| 1.6 Sign in again after the session ends | 01.14, 01.02 | Done | Expire a session in a controlled profile. Check that signing in restores only the matching private route. |
| 1.7 Get the applet working after Instagram changes its pages | 01.17, 01.18 | Blocked | Detect unsupported page shapes separately from sign-out. Offer retry and a consented site visit without clearing data. |

## Feed

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 2.1 Change feed | 02.02, 02.01, 02.03, 02.04 | Done | Switch feed modes twice and check the original anchor and filter. |
| 2.2 Catch up on the feed | 02.01, 02.06, 02.07 | Done | Refresh after scrolling. Verify new posts wait behind the catch-up control and existing posts stay put. |
| 2.3 Set up Favorites | 02.05, 11.07, 02.44 | Handoff | Read the Favorites roster, edit one membership and refresh both the roster and filtered feed. |
| 2.4 See a picture full screen | 02.31 | Done | Zoom, pan and dismiss a carousel image. Restore its index and list offset. |
| 2.5 Read one post on its own | 02.51, 02.52 | Done | Open a permalink and verify its post ID, then exercise Back and a removed target. |

## Post actions

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 3.1 Like or unlike a post | 02.20, 02.19, 01.15, 01.16 | Done | Rapidly tap Like twice. Reconcile the final state across detail and feed without a duplicate write. |
| 3.2 See who liked a post | 02.21 | Partial | Add cursor paging to the likes list. Compare visible identities after refresh and handle hidden totals. |
| 3.3 Save a post to a collection | 02.22, 02.23, 02.24 | Partial | Let people review several destinations and press Done. Confirm each independently, retain failed choices and separate invitations from private creation. |
| 3.4 Repost | 02.25, 02.26 | Done | Check repost, confirmation and undo on a controlled post. Require evidence of the original repost before removing it. |
| 3.5 Send a post to people | 02.27, 02.28, 02.29 | Partial | Keep a per-recipient result when sharing. Retry only recipients with a definitive refusal. |
| 3.6 Copy a link | 02.30 | Done | Copy a carousel link and verify it opens the intended post with no account parameters. |
| 3.7 Embed a post | 02.47 | Done | Check embed availability for public and private posts and preview only permitted markup. |
| 3.8 Hide a post you don't want | 02.41, 11.22 | Handoff | Capture feedback reasons for the exact recommendation. Remove the row after acknowledgement and support the offered undo. |
| 3.9 Find out why a post was suggested | 02.42 | Blocked | Identify a recommendation explanation bound to this post. Hide the affordance if the site supplies no reason. |
| 3.10 Pause suggested posts | 02.43 | Done | Check the pause duration after refresh and show when recommendations resume. |
| 3.11 Unfollow from a post | 02.45 | Partial | Confirm the account from the current post, refresh relationship state and update profile and feed together. |
| 3.12 Report something | 02.48, 02.49, 02.50 | Handoff | Keep sensitive reports on Instagram. Show the destination, test cancellation and require an independent report status before success. |
| 3.13 Edit your own post | 02.37 | Handoff | Seed caption editing from the owned post and compare the refreshed revision after save. |
| 3.14 Archive your own post | 02.39 | Handoff | Distinguish Archive from Delete. Verify the post moves into the signed-in archive and can return. |
| 3.15 Delete your own post | 02.38 | Handoff | Use an owned disposable post with separate approval. Require explicit confirmation and verify removal from the grid. |
| 3.16 Check how your post did | 02.40 | Blocked | Find an authorized insights source for eligible posts. Check time windows, hidden metrics and ineligible accounts. |

## Web pages

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 4.1 Read a linked page and keep the post in reach | 01.19, 01.21, 01.23 | Partial | Preserve article position while returning to post controls. Check Reader, desktop, mobile and Back independently. |
| 4.2 Like or comment without leaving the page | 01.24, 01.20 | Blocked | Prototype a runtime overlay with isolated origin and focus. Verify the post ID before allowing input and keep article content out of the editor. |

## Stories

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 5.1 Watch stories | 03.02, 03.03, 03.07, 03.08 | Done | Repeat cold and warm opens, rapid skips, hold, cross-author advances and dismiss. Measure blank frames separately from account checks and video startup. |
| 5.2 Reply to a story | 03.09, 03.10 | Handoff | Bind replies to an unexpired slide and recipient. Keep a draft on cancel and reconcile one receipt. |
| 5.3 Like a story | 03.11 | Handoff | Read the active slide’s heart state and confirm the exact slide before advancing. |
| 5.4 Use a sticker | 03.12, 03.13, 03.14, 03.15, 03.16 | Blocked | Identify sticker type and supported actions. Test a poll once on an authorized fixture and show expired state. |
| 5.5 Mute someone's stories | 03.18 | Handoff | Verify mute scope, then refresh the tray and profile together after the account confirms. |
| 5.6 See who watched your story | 03.20, 03.21 | Blocked | Restrict viewer lists to the author and the exact slide. Test expiry, privacy and pagination. |
| 5.7 Delete a picture from your story | 03.23 | Handoff | Require the author, current slide and explicit confirmation. Verify only that slide disappears. |

## Comments

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 6.1 Read and sort comments | 04.02, 04.04, 04.11, 04.03 | Partial | Read sort options from Instagram and keep the parent comment anchored when expanding paginated replies. |
| 6.2 Write a comment or reply | 04.05, 04.06, 04.07, 04.08, 02.18, 04.16 | Partial | Reconcile a pending reply against its parent, text and owner. Verify one expiring reminder and no automatic resubmission. |
| 6.3 Comment with a GIF | 04.10 | Blocked | Check whether the composer exposes GIF search and accepts the chosen asset. Verify playback under the intended thread. |
| 6.4 Translate a comment | 04.09 | Partial | Tie translations to language and comment revision. Toggle the original and test missing translations. |
| 6.5 Edit or delete your comment | 04.13, 04.15 | Handoff | Show edit and removal only where permitted. Verify the refreshed thread and counts after a controlled change. |
| 6.6 Manage a comment | 04.12, 04.14 | Handoff | Separate owner moderation actions from reporting. Confirm the selected comment and check restrictions after return. |

## Reels

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 7.1 Watch reels | 04.17, 04.18, 04.19, 04.21, 04.26 | Done | Swipe through three videos and back. Check one active player, remembered sound and no audio after backgrounding. |
| 7.2 Respond to a reel | 04.20, 04.22 | Handoff | Reuse post controls only for a matching Reel ID. Compare like, reply and share results with the reopened Reel. |
| 7.3 Change how a reel plays | 04.23, 04.24 | Partial | Preserve playback position across speed, quality and caption changes. Disable unavailable tracks explicitly. |
| 7.4 Use or save a sound | 04.25 | Handoff | Resolve the audio ID and distinguish device bookmarks from Instagram saves. Verify ownership on reopen. |

## Discovery

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 8.1 Browse Explore | 05.01, 05.02, 05.03 | Partial | Implement missing category and paging states. Preserve the selected tile after opening and returning. |
| 8.2 Search | 05.04, 05.07, 05.08, 05.09, 05.10, 05.11, 05.12, 05.13, 05.14 | Partial | Cancel obsolete queries, separate result types and check that a late answer cannot replace the latest term. |
| 8.3 Remove recent searches | 05.04, 05.05, 05.06 | Handoff | Distinguish clearing local history from server history. Verify one removal after a fresh search. |
| 8.4 Follow or hide a tag | 05.15, 05.16 | Done | Check tag preferences after a restart and across two accounts. |
| 8.5 Explore a place | 05.17, 05.18, 05.19 | Partial | Resolve a place ID before navigating. Verify the location feed, map fallback and a missing location. |

## Profiles

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 9.1 Look at someone's profile | 06.14, 06.01, 06.08, 06.13 | Done | Open a profile from a post, switch tabs and return. Confirm private content stays hidden. |
| 9.2 Follow someone | 06.05, 06.16 | Done | Verify the relationship after following and returning to the original row. |
| 9.3 Ask to follow a private account | 06.09, 06.10, 06.11 | Partial | Model requested, cancelled and accepted separately. Never show a pending request as following. |
| 9.4 Contact a business | 06.07 | Done | Validate the contact destination and cancel before sending or calling. |
| 9.5 Change how you follow someone | 06.17 | Handoff | Map the relationship sheet to independent states. Verify each changed option on a refreshed profile. |
| 9.6 Mute or unmute someone | 06.18, 11.20 | Handoff | Keep post and Story mute controls independent and compare the tray with the feed. |
| 9.7 Restrict or unrestrict someone | 06.19, 06.20 | Handoff | Explain restriction consequences, then verify the current profile state on return. |
| 9.8 Block or unblock someone | 06.21, 06.15, 11.08, 11.09, 11.10 | Handoff | Keep blocking behind explicit confirmation. Verify the correct profile and a separate unblock path with a test identity. |
| 9.9 Get notifications from one person | 06.22 | Handoff | Expose supported alert categories and distinguish OS notification access from account choices. |
| 9.10 Find similar accounts | 06.24, 06.25 | Partial | Paginate recommendations and suppress the current profile and duplicate results. |
| 9.11 Look through someone's followers | 06.26, 06.27 | Handoff | Load followers and following separately with search and cursor restoration. |
| 9.12 Look after who you follow and who follows you | 06.28, 06.29, 06.30, 06.31 | Handoff | Confirm the selected relationship action and refresh counts on both sides. |
| 9.13 Edit your profile | 06.40, 06.42, 06.41, 06.43 | Handoff | Validate profile fields and recover rejected edits. Compare changed values after reloading the profile. |
| 9.14 Share your code, or scan one | 06.38, 06.39 | Partial | Verify the shared code resolves to the exact profile. Add scan permission denial and invalid-code handling. |
| 9.15 Post your first picture | 06.36 | Handoff | Walk empty profile to a draft and back. Verify the first grid item only after confirmed publication. |

## Activity

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 10.1 See what happened | 07.01, 07.03 | Partial | Resolve each event to its target and show a clear unavailable state for missing items. |
| 10.2 Filter notifications | 07.02 | Done | Change filters with pagination pending and check that old pages cannot populate the new filter. |
| 10.3 Answer follow requests | 07.04, 07.05 | Blocked | Bind accept and decline to a specific pending request and recheck after either outcome. |
| 10.4 Answer from a phone notification | 07.06 | Blocked | Resolve account and event before opening a notification action. Test a stale notification and a locked applet. |

## Messages

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 11.1 Start a new chat | 08.02, 08.38 | Partial | Separate a new recipient from an existing thread. Confirm the recipient before any visit that may send a read receipt. |
| 11.2 Send a message | 08.17, 08.16, 08.18 | Done | Verify a single delivery after interruption on an approved test chat. Reopen with the same owner. |
| 11.3 Send something other than text | 08.26, 08.27 | Handoff | Preview attachments and validate type, size and recipient. Check cancellation before upload. |
| 11.4 Send a voice message | 08.28 | Blocked | Check recording support and permission denial. Preview and discard locally before an authorized send. |
| 11.5 Reply to or react to a message | 08.21, 08.23 | Done | Verify reaction and reply target IDs after paging earlier messages. |
| 11.6 Edit or unsend your message | 08.24, 08.25 | Handoff | Check sender and edit window. Distinguish unsending for everyone from deleting locally. |
| 11.7 Search messages | 08.03 | Partial | Scope each query to the conversation, page earlier hits and scroll to the selected message. |
| 11.8 Mute a chat | 08.05 | Handoff | Separate message and call muting. Show the duration returned after refresh. |
| 11.9 Delete a chat | 08.06 | Handoff | Explain local inbox deletion and verify the correct thread disappears on a disposable account. |
| 11.10 Leave, change or answer a note | 08.07, 08.08, 08.09, 08.10 | Handoff | Bind the note to an owner, expiry and audience. Confirm visibility after a controlled update. |
| 11.11 Handle message requests | 08.11, 08.14, 08.12, 08.13 | Handoff | Keep request preview separate from acceptance. Check pending state after returning without acting. |
| 11.12 Create a group | 08.39, 08.34 | Handoff | Review recipients and group name before creation. Resolve the new conversation once. |
| 11.13 Manage a group | 08.35, 08.36 | Handoff | Check admin capabilities for each member change, then reload the roster and title. |
| 11.14 Leave a group | 08.37 | Handoff | Confirm the group identity and verify that leaving removes send controls. |
| 11.15 Set a nickname | 08.31 | Handoff | Resolve nickname edits by participant ID and compare the updated label in chat and details. |
| 11.16 Make messages disappear | 08.32 | Handoff | Explain the effect on participants and check the current mode after reopening the conversation. |
| 11.17 Find things shared in a chat | 08.33 | Done | Open shared media, links and files, then return to the same message. |
| 11.18 Call someone | 08.29 | Handoff | Check calling support, permissions and participant identity. Keep actual call initiation behind explicit consent. |

## Creation

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 12.1 Share a picture post | 09.02, 09.05, 09.08, 09.09, 09.10, 09.14, 09.15, 09.26, 09.27, 09.04, 09.06, 09.07, 09.17, 09.28 | Handoff | Preview the final crop and caption. Preserve the draft if the site loses the upload and check the returned post ID. |
| 12.2 Share several pictures in one post | 09.03, 09.11 | Handoff | Carry ordered media through review. Compare album order and count after a controlled publication. |
| 12.3 Share a reel | 09.12, 09.13 | Handoff | Check trim, cover, audio and preview duration against the final Reel. |
| 12.4 Write a caption with a mention | 09.16 | Handoff | Resolve mentions to the selected identity and retain text and spans on return. |
| 12.5 Tag people in a picture | 09.18, 09.19 | Handoff | Store normalized tag positions per image and recheck after cropping. |
| 12.6 Add a place or music | 09.20, 09.21 | Handoff | Resolve place and track IDs separately. Keep unavailable music from discarding the rest of the draft. |
| 12.7 Invite collaborators | 09.22 | Handoff | Show collaborator invitations separately from ordinary tags. Confirm only when the site reports pending invitations. |
| 12.8 Describe the picture and choose who sees it | 09.23, 09.24 | Handoff | Review alt text per image and audience before leaving. Compare supported fields after publication. |
| 12.9 Schedule a post and look after it | 09.25, 09.31, 09.32 | Handoff | Validate timezone and scheduling limits. Refresh the scheduled list after edit and cancellation. |
| 12.10 Keep or drop an unfinished post | 09.29, 09.30 | Done | Restore a draft on restart, cancel discard and then verify deliberate discard on a temporary draft. |
| 12.11 Make a story | 09.33, 09.35, 09.36, 09.37, 09.38, 09.34, 09.40, 09.39 | Handoff | Check media, stickers and audience before handoff. Verify the published slide only with approval. |
| 12.12 Go live | 01.18 | Handoff | Keep broadcast initiation on Instagram. Test the preflight and cancel without starting a stream. |

## Saved and history

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 13.1 Find something you saved | 10.01, 10.03, 10.02, 10.04 | Done | Search by caption and author, open a result and restore the prior query and offset. |
| 13.2 Create a collection | 10.06, 10.08 | Partial | Resolve the newly returned collection ID and open its grid directly from Saved. Exercise empty, multi-item and cancelled creation. |
| 13.3 Rename or share a collection | 10.07, 10.05 | Partial | Keep rename separate from sharing. Read the participant list before an explicit invitation and verify a pending invite. |
| 13.4 Move or remove several saved posts | 10.09 | Partial | Record add results per item before removing any source membership. Keep removal and global unsave visibly distinct. |
| 13.5 Delete a collection | 10.10 | Partial | Verify deletion only with a separately authorized disposable collection. Check its absence and continued presence of its bookmarks. |
| 13.6 Make or change a highlight | 10.14, 10.15, 10.16, 10.17, 10.18 | Handoff | Resolve owned archived slides, title and cover. Validate displayed order after editing. |
| 13.7 Look through your archive | 10.11, 10.12, 10.13 | Blocked | Find an authorized archive source and separate post, Story and live filters. Test an empty archive. |
| 13.8 Look back over what you did | 10.20, 10.26, 10.27, 10.21, 10.22, 10.23, 10.28 | Blocked | Identify supported activity ranges and paginate by stable event ID and date. |
| 13.9 Take back likes in bulk | 10.24, 10.25 | Blocked | Review the selected likes, stop on an uncertain result and refresh remaining entries individually. |
| 13.10 See your account history | 10.29 | Blocked | Locate owner-only history, preserve date filters and keep sensitive entries out of local history. |

## Settings

| Flow | Design screens | State | Change or check |
| --- | --- | --- | --- |
| 14.1 Find a setting | 11.02 | Done | Search synonyms, enter a nested setting and return with query and scroll intact. |
| 14.2 Make your account private | 11.04, 11.05 | Handoff | Explain the effect of a private profile. Check eligibility and verify the new setting after a controlled change. |
| 14.3 Choose who is in close friends | 11.06 | Handoff | Read current members before edits. Show additions and removals together and verify membership after save. |
| 14.4 Control what is suggested to you | 11.21, 11.22, 11.23 | Handoff | Distinguish per-post feedback from account recommendation settings. Reload the chosen preference. |
| 14.5 Hide words you don't want to see | 11.19 | Handoff | Keep private word lists out of diagnostics and compare enabled filters after refresh. |
| 14.6 Free up space on this phone | 11.33, 11.34 | Done | Check storage estimates, cancel, then clear only disposable cached media. Confirm drafts and sign-in survive. |
| 14.7 Log out | 11.39 | Handoff | Explain which account will sign out and confirm its session ended before removing local access. |
| 14.8 Change your account type | 11.35 | Handoff | Check eligibility, warn about lost capabilities and leave account conversion on the site. |
| 14.9 Read the answer to a report | 11.36, 11.37 | Blocked | Find the report inbox and verify a report-specific status without revealing its contents in notices. |
| 14.10 Limit when notifications arrive | 11.25, 11.27 | Partial | Separate phone quiet hours from Instagram pause settings. Verify local time boundaries and restoration after restart. |
