# How the applet reads Instagram

[The manifest](../moksha.json) admits one data origin, `https://www.instagram.com`. [The page entry](../page.ts) starts the [adapter](../site/module.ts). The mobile context `main` starts at Home. The desktop context `desk` starts at the edit profile page on demand. A feed or command name in the manifest describes an interface. It does not establish that the applet uses it to change Instagram.

## Collection edits and visits

[Collection commands](../site/collection.ts) prepare a chooser on the signed-in secondary page and submit once through the action journal. Match the rendered post ID and the full checked set. Creation also checks the request's name and exact media IDs separately. A numeric name cannot stand in for a selected post. Never select by thumbnail or grid position. A missing tile, expired document or changed owner stops the action. Inspect Saved separately if the response cannot prove completion. A collection name alone cannot identify a folder for editing. A private desktop result pairs the returned collection ID with a fresh tag for each creation. Only that tag can open the new grid. Multiple destinations each need an independent confirmation. Bulk unsave checks both owners and the current bookmark on each post. If the post is already unsaved, the applet skips the press. A missing or ambiguous result stops the remaining changes.

The secondary page also reads Story data without navigating the foreground document. The visible site uses the mobile context. A new prompt binds each opening to the current screen and owner. Approval expires on a change of either. Returning from a visit requires fresh account proof.

## Identity and navigation

[WebPage.kt](../src/main/java/applet/WebPage.kt) coordinates mobile moves, visits and recovery. Check the document as well as its address. Instagram can rewrite a Reels path or change the address before replacing the old content. Returning to a loaded tab can leave the page where it is. A fresh identity check establishes who can see a row. It does not refresh that row.

[OwnerProof.kt](../src/main/java/applet/OwnerProof.kt) compares the mobile and desktop identities and tracks both proofs. Messages, drafts and queued work require a current match. A missing proof hides private content immediately. The applet can keep the editor in memory behind the cover. If a field disappears, [Handoffs.kt](../src/main/java/applet/Handoffs.kt) can offer unsent words again under the original key and current matching proof. A comment reply whose parent disappeared needs an explicit choice before reuse as a top-level comment.

## Reads and their limits

[Effects.kt](../src/main/java/applet/Effects.kt) admits ten commands for reading.

| Purpose | Commands |
| --- | --- |
| Continue a list or chat | `loadMore`, `deskMore`, `loadOlder` |
| Expand discussion | `openReplies`, `deskReplies` |
| Find results | `search`, `findPeople` |
| Read another language | `translate`, `translateMessage` |
| Reveal chat information | `showMessage`, `openNicknames` |

Search suggestions use the response query. A new query drops the previous suggestions. A tag can supply `media_count`. The account and map readers accept `user.follower_count` and a complete latitude and longitude pair on a nearby pin or its place. Confirm those optional fields on a live result before relying on their availability.

The separate `look` revision identifies a document or checks the current toolbar, profile or discussion. New message uses `findPeople` on the single Search field named `queryBox` at `/direct/new/`. Only a matching messaging result supplies the thread address for a new contact. Share combines inbox participants, the reader and ordinary account search. Only the current query can supply selectable search results. A profile ID alone cannot open a new thread. Explore search can send text as the reader types. A website visit can itself mark content seen.

[Network responses](../site/network.ts), route changes and [embedded answers](../site/embedded.ts) can each supply rows. The first batch can replace the content of existing IDs. Later batches extend a list. A collection summary can lack details available on a permalink. A search that rewrites spaces or reuses an already scanned script node can miss a fallback. Keep a failed refresh distinct from an empty result.

[Website changes](../site/changes.ts) associate a successful response with the numeric target for Like, Save, Repost or Follow. Request time orders these confirmations. A delayed response does not acquire a newer date just by arriving later. Embedded answers use document start time. [Relationship data](../src/main/java/applet/Model.kt) tracks dates per field. Equal times favor the more restrictive value for following, requested, blocking and private. Other fields do not share that rule. A known private refusal can precede profile loading. Unknown access and a public profile without a follow are distinct.

## Local message search and copies

The inbox reader supplies the latest message ID alongside each preview. Search joins only current inbox conversations to their loaded messages. It skips requests, unavailable messages and older copies of a changed latest preview. A preview alone opens the conversation without guessing a message ID.

New chat search keeps the first row for each exact account number, username and messaging address. If different combinations share any of those fields, it excludes every conflicting row. Username conflicts ignore case. A chat opened for a specific person checks the resolved header again before showing the draft. The sender separately verifies the live recipient. A note with conflicting author IDs produces no tile. The note editor opens the matching conversation with an optional text insertion. The same insertion step handles a text copy or a permitted link. Only the normal Send action can submit the resulting draft. Share original takes a post code from a canonical Instagram card URL, reads the original and checks its sharing setting before opening the post picker.

## Story visits

[Stories.kt](../src/main/java/applet/Stories.kt) distinguishes a visit to read slide data from a visit that lets Instagram load a displayed slide. Reuse requires current access and rows no older than the latest applicable proof, refusal and five-minute cutoff at opening. Expiry and highlight membership also matter. A new signature for the same video need not restart the player. An old picture can remain until the first frame or the transition timeout. Its presence does not make new actions safe.

[The image gate](../site/start.ts) checks a slide path and time window. When open it allows images across the document, including possible adjacent preloads. It cannot isolate one image. The seen signal records observation of the mutation with a local receipt time. It proves neither acceptance nor playback. A read answer, a cover, a decoded frame and a recorded view are different events. Highlight addresses refer to the entire highlight. Only its first slide offers a reply.

## Changes and recovery

[Actions.kt](../src/main/java/applet/Actions.kt) binds a gesture to the owner, command, target and exact arguments for 30 seconds. The permit is spent before dispatch. The applet keeps the identity of a submission in the journal. [Evidence](../site/evidence.ts) requires a request started after the guard and a corresponding successful response. A refusal rolls back a tentative change. An ambiguous result stays unresolved.

| Command | Before pressing | Confirmation |
| --- | --- | --- |
| `setLiked`, `setPostSaved` | The post address, single article and links agree. The heart shares the bookmark toolbar. An already satisfied state needs no press. | The matching media mutation names the numeric post and returns the requested like state or saved media ID. |
| `setReposted` | The post toolbar identifies the post. Undo checks the owner bubble and a new sheet saying You reposted this before pressing Delete. | Check the matching media mutation. An absent bubble alone never proves removal. |
| `addComment` | The discussion response names the post, the field is empty and enabled, and the live form still matches after a redraw and the Post button is unique. A reply needs the numbered row, a parent ID that survives numeric conversion and the matching banner. | The request identifies the post outside the draft. If it uses an unnamed number, the created comment must also name the matching media ID. The created comment supplies an exact ID, author and text. Only a top-level comment can carry a literal empty string for the parent in the request or response. Invalid, rounded or conflicting parent IDs leave the result unresolved. If a reply response omits the parent, the request must explicitly name it. |
| `setCommentLiked` | A direct comment link or its liked_by link identifies one row and heart. | The matching like or unlike mutation names the comment and returns its result type. |
| [`sendMessage`](../site/chat.ts) | Check the address, the chat header and an empty editable field. Recheck the text and any reply banner before Send. A first message needs a successful empty-thread response and matching peer links. | Match the destination fields, message text, quoted ID when present and returned message ID. Digits inside the draft cannot identify a recipient. |
| `setReaction` | Match one message by ID, then a single quick reaction or the reader’s removal row. | The reaction response must match the message and direction and report success. |
| [`share`](../site/share.ts) | `findShareRecipient` opens the post or reel's share dialog and waits for one result matching both the numeric ID and username. It rejects conflicting names or numbers. `selectShareRecipient` checks the exact row and single selected chip. Only `share` can enter a note and press Send. | The share must name the person and media. A note needs a second receipt for that person and text. A split result stays uncertain. Send separately gives each selected person a fresh 30 seconds to prepare their share. It repeats the lookup and requires a distinct receipt. A late confirmation still counts. An interruption, a refusal or an uncertain result stops the remaining sends. |
| `followProfile` | Check reads a single enabled Follow, Follow back or Following button on the numbered profile. Conflicting controls give no answer. This read grants no access to private posts. The command checks the profile response, address, header and control again. Unfollow also needs a new sheet naming that handle. | The target ID matches. The receipt and the screen use the same relationship flags, including nested outgoing requests. Conflicting flags leave the result unconfirmed. |

`fetch__XIGComment.child_comments_connection` supplies replies. The request must carry an exact `parent_comment_id`. An error, a rounded child row's parent ID or a different parent prevents publication. Mobile reads `thread:<parent>` and desktop reads `deskThread:<parent>`. The desktop reader waits for a numbered row on the selected post before pressing View replies once. Reply links use `/p/<code>/c/<parent>/r/<id>/`, including the `liked_by/` suffix for a reply's likes.

[The JSON reader](../site/values.ts) quotes long decimal ID fields before parsing network, embedded and routed answers or request variables. Kotlin keeps the original strings. The mobile form converts a reply parent to a number. For a native reply both the exact integer and its JSON spelling must equal the original digits for the selected comment and its parent. [The row check](../site/dom.ts) also matches the origin, post, thread and comment link. Two distinct IDs that would become the same number prevent a press. A rounded outgoing ID cannot confirm a reply.

The send receipt and the incoming chat row travel separately. A first message can reach the socket before the page knows the conversation. The private feed pairs a tag for that send with the returned message ID. Two seconds after confirmation, the open chat checks for that ID. If the row is missing, it can use the visit's single automatic reload. A newer send, a draft, a selected reply or leaving the chat stops this recovery. It never presses Send.

For a post heart or bookmark, Check reads the toolbar in a new document. Only an exact state allows the reader to acknowledge that attempt. Review releases the host receipt without confirming or replaying the original action. A missing toolbar leaves review unavailable. Comments and messages use a separate review. An unreviewed receipt can prevent a new action on the same target even after a restart. Check lets the reader inspect the destination. Reviewed releases only that receipt and requires another gesture for any new send. Hiding a reminder cannot release a receipt.

A handoff can copy text before opening a page. Confirm the recipient, comment parent, visible account and actual result there. A comment ID can lose precision. A reply can appear at the top level. [The journal](../src/main/java/applet/Journal.kt) and [receipt handling](../src/main/java/applet/ReceiptStep.kt) cover new and earlier submissions. Reconcile outstanding work under the right owner, including the desktop context when available. Acknowledgement is never a retry. Neither a clipboard copy nor a return from Instagram certifies a send.

The SDK browser has no Android file chooser and gives pages no microphone or camera. [Parcel.kt](../src/main/java/applet/Parcel.kt) offers prepared files to Instagram's Android app. The reader must choose the destination and apply the remaining settings. Camera capture uses a separate Android activity. Saving gallery copies requires its own action. No automatic upload or publication confirmation follows.

## Historical website observations

The mobile and desktop observations below came from the same Android 17 WebView in December 2026. A narrow desktop layout gave different results from the mobile site. Check the user agent and viewport together. These observations describe forms offered by the website. They do not establish file support in the current embedded browser. See [the current product behavior](../SPEC.md).

| Need | Mobile user agent | Desktop user agent, 1280 wide |
| --- | --- | --- |
| Home, stories tray, reels | Works | Works |
| Comments | Works, on its own page `/p/<code>/comments/` | Works as a dialog |
| Inbox and chat | Works at full width, with Back | Works |
| Photo post | One photo, `/create/style/` | Works |
| Carousel, video, reel | **Not offered** | Works |
| Photo story | Works, `/create/story/` | **Not offered**, the route redirects home |
| Video story | **Not offered** | **Not offered** |

### Observed pages

| Page | Observed |
| --- | --- |
| Home `/` | Embeds `PolarisFeedTimelineRootV2Query` and `PolarisStoriesV3TrayContainerQuery`, the same names as desktop. The header has Create and Notifications. The bottom bar has Home, Explore, Reels, Messages and the profile. Later pages: `PolarisFeedRootPaginationCachedQuery_subscribe` |
| Reels `/reels/` | Changes to `/reels/<code>/`. Embeds `PolarisClipsHomeRootQuery`. Next page: `PolarisClipsTabRootPaginationQuery`, about 49 KB compressed |
| Comments | Tapping Comment on a feed post opens `/p/<code>/comments/`, not a dialog. Later comments: `PolarisPostCommentsPaginationQuery`. The input is a `textarea` labelled "Add a comment…". It appeared on the account's own post. It was not looked for on other posts |
| Inbox `/direct/inbox/` | `PolarisDirectInboxMobileQuery` and `IGDInboxTrayMobileQuery` replace the desktop inbox and notes queries. `IGDThreadDetailQuery` ran three times, which matches the three chats |
| Chat `/direct/t/<id>/` | Full width. Back, Conversation information, Voice Clip, Add Photo or Video, Choose a GIF or sticker, and React, Reply and More on each message |
| Story `/stories/<user>/` | Menu, Close, "Send message" `textarea`, Like, Direct. `PolarisStoriesV3ReelPageGalleryQuery` and its pagination query. `PolarisStoriesV3SeenMutation` was sent on opening. Unlabelled boxes over the picture are the sticker hit areas |
| Explore `/explore/` | Search box and a 3-column grid of square cells, with tall cells two rows high. Desktop used uniform cells |
| Notifications `/notifications/` | A full page, not a side panel. `PolarisActivityFeedStoriesViewQuery`, then `PolarisSuggestedUserListQuery`. Rows carry Follow Back and Following buttons |
| Own profile `/<own>/` | The desktop profile queries, plus `PolarisProfilePageViewInsightsQuery`. Links to Edit profile, View archive and View insights. Tabs: Posts, Reels, Saved, one unlabelled tab, Tagged |
| Settings `/accounts/settings/` | A single full-width list with a search box. `PolarisAccountSettingsRootQuery`, `PolarisSettingsMobileContainerQuery` |
| Edit profile `/accounts/edit/` | Photo, Website, Bio, AI-generated profile, Gender, account suggestions, Submit. GET `/api/v1/accounts/edit/web_form_data/` supplies the values |


The older mobile form accepted one JPEG. Desktop offered multiple files, video and a cover for a single video. No video tagging or post-publication slide changes were observed. The carousel and composer both used Next. Verify the container and read back the caption before submitting. Earlier Direct trials distinguished mobile photos from desktop attachments. A self-chat trial established nothing about delivery to another chat. See [earlier emulator evidence](verification.md#earlier-emulator-checks).
