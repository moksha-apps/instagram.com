# Instagram web: messages (Direct)

Explored 24 December 2026 with a personal account, a desktop user agent, at 1280 and 412 px wide. The account had two chats at first and three at the end, all with business-type accounts, and none contained a message from the other person.

Labels: **[O]** observed. **[A]** assumed. **[C]** read from the page's compiled code (query names, argument lists, component names) but never seen running. Treat [C] as a lead to check.

## 1. What matters most

1. **The inbox and messages arrive as ordinary GraphQL over XHR** (`POST /api/graphql`). A response tap sees the inbox, the first 20 messages of each chat, and every action's result. [O]
2. **New messages arrive only on a WebSocket.** An XHR tap misses them. Live updates need a WebSocket hook installed before the page opens its sockets (`document_start`). [O for echoes of our own actions, A for messages from others]
3. **Do not read messages from the DOM.** Rows carry no message or thread id, the list is virtualised, and at phone width inbox rows contain no text at all. Use the DOM only to trigger actions. [O]
4. **HTTP 200 does not mean sent.** Refused sends return 200 with `errors[]`. [O]
5. **Until the recipient accepts, only text goes through.** Photo and sticker sends were refused; text, replies, edits and reactions worked. [O]
6. **At 412 px the web layout is unusable.** The thread list becomes a 105 px avatar rail and the open chat gets the rest. Keep the hidden page at desktop width. [O]

## 2. Transport

### 2.1 Storage and requests

- No IndexedDB database, and no worker created after the hook. This is not the older local-database ("msys") design. [O]
- Entering Direct fetches its data; no message data was found embedded in the HTML. [O]
- The tap must cover `XMLHttpRequest`. Search also uses REST GETs. Uploads go to another host. [O]
- Identify calls by the `fb_api_req_friendly_name` form field, not `doc_id`, which changes between builds. [O for the field, A for the churn]

| Query | When | Variables | Returns |
|---|---|---|---|
| `PolarisDirectInboxQuery` | Enter Direct | `device_id_for_iris_subscription` plus feature flags | Inbox page, pinned threads, socket start cursor |
| `IGDThreadDetailQuery` | **Prefetched for every inbox row** | `thread_fbid`, `min_uq_seq_id`, `IGDInitialMessagePageCount`=20 | Chat and its newest messages |
| `IGDInboxTrayQuery` | Enter Direct | none | Notes tray |
| `useIGDSystemFolderUnreadThreadCountQuery` | Enter Direct | `folder`, optional `newer_than_timestamp_ms` | Unread counts |
| `IGPresenceUnifiedSetupQuery` | Enter Direct | | Presence setup |
| `useFeatureLimitsOffMsysQuery` | Every 60 s | | Feature limits |
| `IGDInboxHeaderOffMsysQuery`, `IGDSafetyNoticeOpportunityQuery` | Open a chat | thread id | Header, safety notice |
| `IGDInboxInfoOffMsysQuery` | Open details | thread id | Details panel |

Because threads are prefetched, opening a listed chat needs no message request: a client can show it instantly from the captured response. [O with 2 and 3 threads; whether all rows of a long inbox are prefetched is unknown]

### 2.2 Inbox response [O]

Path: `data.get_slide_mailbox_for_iris_subscription`

- `threads_by_folder.edges[].node.as_ig_direct_thread`, with `page_info{end_cursor,has_next_page}`
- `pinned_threads_v2[]`
- `iris_inactive_subscription_uq_seq_id`

Useful thread fields:

| Purpose | Fields |
|---|---|
| Identity | `thread_key`, `thread_fbid`, `thread_id`, `id` (see 2.4) |
| Title and people | `thread_title`, `is_group`, `nicknames`, `users[]{id,username,full_name,profile_pic_url,is_verified,interop_messaging_user_fbid,friendship_status}` |
| State | `is_muted`, `is_pin`, `marked_as_unread`, `folder`, `input_mode`, `last_activity_timestamp_ms` |
| Seen | `slide_read_receipts[]{participant_fbid,watermark_timestamp_ms}` |
| Preview | newest entry in `slide_messages`, with ready-made text in `igd_snippet` |

### 2.3 Message response [O]

Path: `data.get_slide_thread_nullable.as_ig_direct_thread.slide_messages.edges[].node`, **newest first**, with cursors and flags for both directions.

| Purpose | Fields |
|---|---|
| Identity | `message_id` (starts `mid.`), also `id`; `offline_threading_id` is the client-made id that matches a pending send to its echo |
| Sender and time | `sender_fbid`, `sender{name,id,igid,user_dict}`, `timestamp_ms` |
| Body | `content_type`, `content.__typename`, `text_body` |
| Extras | `reactions[]`, `mentions[]`, `replied_to_message_id`, `replied_to_message`, `slide_edit_history[]`, `igd_is_forwarded`, `is_pinned`, `tombstone_reason`, expiry fields |

The thread node also has `admin_user_ids`, `ig_thread_capabilities`, `reachability_status` and `pinned_messages`.

### 2.4 Ids [O]

- The number in `/direct/t/<n>/` equals **`thread_key`**, and is also what the page passes as `thread_fbid` in `IGDThreadDetailQuery`.
- In a 1:1 chat it also equals the other user's `interop_messaging_user_fbid`. So a chat URL can be built from any user object with that field. [O for one chat; A in general, and for users with no chat yet]
- The *response* field `thread_fbid`, `thread_id`, `thread_key` and `id` are not all equal. Socket updates carry the response-style `thread_fbid`. Store a map of all of them per thread.
- URL ids seen had 15 and 17 digits. Keep them as strings.

### 2.5 WebSockets [O]

| Socket | Carries |
|---|---|
| `wss://gateway.instagram.com/ws/lightspeed` | **Message and thread updates** |
| `…/ws/streamcontroller` | Live GraphQL, typing (`IGDTypingIndicatorClientSubscription`), presence (`presenceUpdates[]`) |
| `…/ws/mqttbypass` | Outgoing typing; opened on first keystroke |
| `…/ws/rpsignaling` | Call signalling |
| `wss://edge-chat.instagram.com/chat` | MQTT |

Decoding a lightspeed frame:

1. Skip a few binary header bytes, then parse JSON `{"request_id":null,"payload":"<base64>"}`.
2. Base64-decode the payload. It is a binary wrapper around a JSON array.
3. Find `[{` and match brackets to its end. Other JSON with `seq_id` cursors follows, so do not cut at the last bracket.
4. Read `[].data.slide_delta_processor[]`: `{__typename, uq_seq_id, …}`.

Outgoing typing is `{"action":"indicate_activity","activity_status":"1"|"0","client_context","thread_id"}`. Incoming typing was not seen.

| Update type | Status |
|---|---|
| `SlideUQPPNewMessage`, `…EditMessage`, `…DeleteMessage`, `…CreateReaction`, `…DeleteReaction`, `…PinUnpinMessage`, `…AdminTextMessage`, `…ChangeMuteSettings`, `…PinnedThread`, `…IGMarkThreadUnread` | [O] |
| `…MarkRead`, `…ReadReceipt`, `…DeleteThread`, `…UpdateThreadFolder`, `…IGMoveThread`, `…ThreadName`, `…ThreadImage`, `…UpdateThreadTheme`, `…EditNickname`, `…ParticipantsAddedToGroupThread`, `…ParticipantLeftGroupThread`, `…GenericMapAdminsKeyMutation`, `…NewRavenMessage` (view-once), `…NewGenieMessage`, `…SetTakedownState`, `…ReportMessage`, block and restrict updates | [C] |

`SlideUQPPNotYetImplementedMutation` often precedes a real update; ignore it. `NewMessage` contains the full message object. After a dropped connection, refetch inbox and thread instead of trusting continuity. [A]

### 2.6 Paging

Neither the inbox nor any chat was long enough to page.

| List | Query | Arguments |
|---|---|---|
| Inbox | `IGDThreadListOffMsysPaginationQuery` | `count` (default 15), `cursor`, `folder`, `id`, `newer_than_timestamp_ms` [C] |
| Older messages | `IGDMessageListOffMsysQuery` | `id`, `first`, `after`, `last`, `before`, `newer_than_message_id`, `older_than_message_id` [C] |
| Around one message (search hit, quoted reply) | `IGDMessageListAnchorMessageRangeBefore/AfterOffMsysQuery` | the above plus `is_anchor_message`, `include_edge_message` [C] |

Presumably scrolling to the end of the list triggers these. [A]

### 2.7 Page modules

`window.require` works, and a Relay environment is reachable (`CometRelayEnvironment`, `PolarisRelayEnvironment`). Noted only. It is private and liable to change; do not build on it. [O]

## 3. Inbox: `/direct/inbox/`

Reached from the Messages link in the navigation, which shows an unread badge. It is a page: list on the left, chat on the right. [O]

| Element | Detail |
|---|---|
| Header | Username with chevron (account switcher), "New message" |
| Search | Input `Search` |
| Notes row | Own tile first |
| Heading | "Messages", with a "Requests" link |
| Row | Avatar, name, verified badge, preview ("You sent a sticker", "You: …"), age, unread dot |
| Empty right side | "Your messages", "Send message" button |

- **There are no Primary or General tabs** on this personal account. Professional variants exist in code. [O / C]
- Handles: list `nav[aria-label="Thread list"]`; rows `div[role=button]`; name `span[title]`; age `abbr[aria-label]`; open row `aria-pressed=true`. Rows have no id or link. Match by title, or navigate by URL, which is safer. [O]
- Presence dots were not seen, though presence data flows.

### 3.1 Row menu [O]

Hovering a row reveals "More options", which opens a dialog. "Mark as unread" is missing when the row is already unread.

| Item | Request | Variables | Undo |
|---|---|---|---|
| Pin / Unpin | `useIGDPinThreadMutation` / `useIGDUnpinThreadMutation` | `thread_fbid`, `pin` | The other one |
| Mark as unread | `IGDThreadListActionsMarkUnreadOptionOffMsysMutation` | `thread_fbid`, `marked` | Open the chat; there is no "Mark as read" item |
| Mute | See 4.5 | | Unmute |
| Delete | Confirmation opened, not confirmed | | None |

Pinning moves the row to the top. No "move to General" was offered.

### 3.2 Search [O]

- Focusing the box replaces the header and list with search, adds Back and Clear, and loads suggestions (`IGDInboxSearchNullStateQuery`). The swap can drop focus, so wait for it before typing.
- Typing calls two REST endpoints:
  - `GET /api/v1/direct_v2/ranked_recipients/` (`mode`, `query`, `show_threads`) returns `ranked_recipients[].user`.
  - `GET /api/v1/direct_v2/search_secondary/` (`query`, `result_types`, offsets) returns `message_search_results` and `reshared_content_results`, each with `has_more` and `next_offset`.

### 3.3 Requests [O]

- `/direct/requests/` uses `PolarisDirectMessageRequestQuery`, which also returns hidden requests (`spamMailbox`) and `older_requests`.
- `/direct/requests/hidden/` makes no further request. The page's Back goes hidden, requests, inbox.
- Both were empty, so accept, delete, block and "delete all" were **not reached**.

### 3.4 Notes

| Step | Detail |
|---|---|
| Open | Click own tile. A "New note" pane replaces the right side: Close, Share, bubble editor, emoji, audience. Same URL, no `role=dialog` [O] |
| Handle | The editor's label is a **rotating prompt** ("Your turn…", "What's new…"). Do not match on it [O] |
| Limit | **80 characters**, with a counter. Extra text is cut silently [O] |
| Audience | "Followers you follow back" (default, `0`) or "Close Friends" (`1`) [O; that these radio values equal the request's `audience` number is A] |
| Share | Disabled when empty. `usePolarisCreateInboxTrayItemSubmitMutation`, `input{audience, inbox_tray_item_type, additional_params.note_create_params{note_style,text}}`; returns `inbox_tray_item_id` and `note_dict` [O] |
| View own | Dialog with text, audience, "Leave a new note", "Delete note" [O] |
| Delete | **Immediate, no confirmation.** `usePolarisDeleteInboxTrayItemSubmitMutation(inbox_tray_item_id)`. Success is an empty `data` object, so check for missing `errors` [O] |

Tray path: `data.response.inbox_tray_items[]`. Other people's notes, and replying to or liking them, were **not reached** because the tray was empty. Notes expire after 24 hours. [A] No music option was seen in the composer.

## 4. Chat: `/direct/t/<id>/`

### 4.1 Header and details [O]

- Header: avatar, name and username (one link to the profile), and "Conversation information".
- **No audio or video call buttons** in either chat checked, both with business-type accounts. Calling code exists, so ordinary accounts may show them. [O / A] No call was attempted.
- Details is a side panel with no route change: Mute messages, Members, Nicknames, Block, Report, Delete chat. No shared-media section or theme entry appeared.

### 4.2 Message list [O]

- Row: `div[role=group]` holding `div[role=article][aria-roledescription=message]`.
- The scroller is `column-reverse`: `scrollTop` is 0 at the bottom and negative above.
- Only rows near the viewport exist in the DOM.
- Date separators sit between rows ("Nov 13, 2026, 2:53 PM"). A profile card with "View profile" tops the chat.
- Replies show "You replied to yourself" and the quoted item. Edited messages show an "Edited" link.
- System lines are messages of their own ("You unpinned a message.").
- No jump-to-latest button was seen, though a `JumpToMostRecentMessageButton` component exists. [O / C]

### 4.3 Message kinds

| Kind | `content_type` | `content.__typename` |
|---|---|---|
| Text | `TEXT` | `SlideMessageText` [O] |
| Shared post | `MESSAGE_INLINE_SHARE` | `SlideMessageXMAContent` with `SlideMessageStandardXMA` or `SlideMessagePortraitXMA` [O] |
| Shared story or story reply | `MONTAGE_SHARE_XMA` | `SlideMessageXMAContent` with `SlideMessagePortraitXMA`; label in `eyebrow_text`, reply text in `xma_text_body` [O for the shape; the use of those two fields is A] |
| System line | e.g. `UNPIN_MESSAGE_V2XMAT` | `SlideMessageAdminText`, `text_fragments[].plaintext` [O] |

Card shape: `xma{preview_image{url,fallback_url,width,height,preview_image_decoration_type}, header_icon.url, header_title_text, header_subtitle_text, eyebrow_text, verified_type, target_id, target_url, is_quoted}`.

Renderers also exist for image, video, multiple media, audio (with transcription), file, GIF, stickers (store, avatar, cutout, AI, music), view-once photo and video, note reply, profile-picture reaction, repost, horizontal card list, event, expired item and placeholder. [C] Their shapes are unknown. **Render unknown kinds with `igd_snippet` or a generic card, never as a blank row.**

Clicking a shared post opens it as a dialog at `/p/<code>/` over the chat; browser Back returns to the chat. [O] A native client should open its own post screen from `target_url`.

### 4.4 Composer

| Control | Detail |
|---|---|
| Text | `[data-lexical-editor=true]`, placeholder "Message…". Enter sends. Needs real input events. Input stopped at exactly **1,000 characters**, silently [O] |
| Send | `[role=button][aria-label="Send"]`. Replaces voice, photo and sticker once there is content [O] |
| Emoji | "Choose an emoji"; search; `IGDEmojiPickerQuery` [O] |
| Photo or video | `input[type=file]`, `accept="audio/*,.mp4,.mov,.png,.jpg,.jpeg"`, `multiple`. No HEIC or WebP, so convert first [O] |
| GIF or sticker | Tabs: stickers (`IGDComposerRichContentStickersV2Query`), GIPHY (`IGDComposerRichContentGifsV2Query`, `search_query`, empty gives trending; returns MP4s), music (`IGDComposerRichContentMusicQuery`, `…MusicSearchQuery`, paged by `playlistMusicRefetchQuery`). **Tapping a sticker sends at once** [O] |
| Voice | "Voice Clip"; see below |
| Like/heart | No button in the composer [O] |
| Mentions | Typing `@` plus letters showed no picker in a 1:1 chat [O]. Groups may differ [A] |
| Drafts | Kept when switching chats, **lost on reload**, not marked in the inbox [O]. The app should store its own |

**Uploads** start when a file is attached, before Send. [O]

- `POST https://rupload.instagram.com/messenger_image/<uuid>` or `/messenger_video/<uuid>`, raw bytes, with `X-Entity-Name`, `X-Entity-Type`, `X-Entity-Length` and `Offset` headers. The response has `media_id`.
- The tray offers "Upload another photo/video" and "Remove attachment: <filename>".
- Send then calls `IGDirectMediaSendMutation(attachment_fbid, thread_id, offline_threading_id)`.
- A 6.7 MB MP4 uploaded in under 9 seconds. Size and duration limits were not tested.

**Voice.** The button calls `getUserMedia({audio:true})`; on the test machine this never resolved, and the page showed nothing while waiting. With a synthetic stream it showed Close, Stop (then Play), a scrubber, a timer and Send. It records through Web Audio, not `MediaRecorder`. Pressing Send with the synthetic clip did nothing, so the voice request is **not reached**. Attaching a recorded audio file through the file input is a promising route, since it accepts `audio/*`. [A]

### 4.5 Actions

All ran live unless noted. `errors` absent means success; the matching socket update confirms it.

| Action | Handle | Request (main variables) | Undo |
|---|---|---|---|
| Send text | Composer | `IGDirectTextSendMutation` (`ig_thread_igid`, `offline_threading_id`, `text.sensitive_string_value`, `mentions`) → `message_id`, `timestamp_ms` | Unsend |
| Reply | "Reply to message from <h>" | Same, plus `reply_to_message_id` | Unsend |
| React | "React to message from <h>" | `IGDirectReactionSendMutation` (`emoji`, `item_id`, `message_id`, `reaction_status`, `thread_id`) | Same call, other status |
| Edit own text | More, Edit | `IGDirectEditMessageMutation` (`target_message_id`, `body`, `thread_id`) | Edit again |
| Unsend | More, Unsend, confirm | `IGDMessageUnsendDialogOffMsysMutation` (`message_id`, `send_data.thread_id`) | None |
| Pin / unpin message | More | `useIGDPinMessageOffMsysMutation` (`thread_fbid`, `message_id`, `should_replace_oldest_pin`) / `useIGDUnpinMessageOffMsysMutation` | Each other; both leave a system line |
| Mute / unmute | Details switch | `IGDInboxInfoMuteToggleOffMsysMutation` (`thread_fbid`, `mute_seconds`) | Each other |
| Mark read | Automatic on open | `useIGDMarkThreadAsReadMutation`, then `…ValidationMutation` | Mark as unread |
| Send sticker or GIF | Tray | `IGDirectAnimatedMediaSendMutation` (`data{sticker_id,is_sticker,is_random}`, `send_data`) | **Refused**, see 4.6 |
| Send photo | Composer | `IGDirectMediaSendMutation` | **Refused**, see 4.6 |
| Forward | More, Forward | Picker only (`IGDForwardingNullStateQuery`); not sent | |

- More menu, own text: time, Edit, Forward, Copy, Translate, Pin, Unsend. Own shared post: Forward, Pin, Unsend. The menu for a received message, which should include Report, was **not reached**.
- Quick reactions: ❤️ 😂 😮 😢 😡 👍 and "+". Tapping a reaction opens a list (`IGDReactionsDialogOffMsysQuery`); tapping your own row removes it.
- Muting asks for 1 hour, 8 hours, 24 hours or until changed. Unmuting is immediate.
- Block, Report and Delete chat were opened and closed, never confirmed.
- Edit has a time limit. [A] Edit still worked minutes after sending. [O]

### 4.6 Failed sends [O]

- Photo: HTTP 200 with `errors[0].code` 1545121. Media is allowed only after the invitation is accepted; `allow_user_retry` is false. The sticker failed the same way with an `errors` entry.
- The row stays with a "Failed to send" icon that has no menu, retry or remove control. It vanishes on reload.
- **The inbox preview still says "You sent a photo"** until then.
- Both early chats had `reachability_status` = `UNREACHABLE_INVITE_LIMIT_REACHED`, yet text sent in one of them. The third, newer chat was `REACHABLE`. The page also has a text-only composer check for invites. [C] Use this field to warn before offering media, but let the server decide.

## 5. New chat and groups

- "New message" opens a dialog. Suggestions come from `IGDOmniPickerNullStateListQuery`; the search input is `queryBox`; rows are checkboxes; chosen people become removable chips; "Chat" stays disabled until one is chosen. [O]
- Choosing two people and pressing Chat calls **`useCreateOpenGroupThreadOffMsysMutation`** (`recipient_eimu_fbids[]`, `offline_threading_id`) straight away, with no name step. [O]
- The one attempt was **refused** with code 1545037, "Invalid User". The dialog closed and nothing told the user. The likely cause is that these accounts cannot be added. [O / A] The app must show this error.
- Group size limit in code: 250. [C]
- Leaving uses `useIGDLeaveChatMutation(thread_fbid)`. Rename, add people, themes, group block and admin changes have dialogs or updates in code. [C]
- No group exists on this account, so group headers, sender names, naming, adding, removing, admins, invite links, themes and leaving were **not reached**.

## 6. Encrypted chats

No encrypted chat, lock icon, PIN prompt or history restore screen appeared, and no related module was found loaded. All messages were readable in the GraphQL responses. [O] How an encrypted chat would look on the web is unknown.

## 7. Phone width (412 px) [O]

- `/direct/t/<id>/`: avatar-only list rail 105 px wide, chat 307 px, site navigation at the bottom, and no Back button in the page.
- Opening details squeezes the chat to 57 px.
- Rail rows expose only "Unread" as text. A scraper relying on row names breaks.
- Mobile-specific queries (`PolarisDirectInboxMobileQuery`, `IGDInboxTrayMobileQuery`) exist but did not load with the desktop user agent. [C] A mobile user agent could therefore change the query names. [A]

## 8. Suggestions for the app

- Install the XHR and WebSocket hooks at `document_start`, and keep the page on Direct while messages are open. Test the socket with a second account early: it is the biggest unproven piece.
- Key messages by `message_id` and reconcile pending ones by `offline_threading_id`.
- Provide what the web lacks: Back, saved drafts, retry and remove for failed sends, visible counters at 80 and 1,000 characters, and error text for failed group creation.

## 9. Not reached

| Item | Why |
|---|---|
| Messages, typing, reactions or seen receipts from another person | No one replied |
| Real paging of inbox or messages | Too little content |
| A photo, video, voice, GIF or sticker message that was delivered, and its viewer | Refused, or not sent |
| Requests with content; others' notes | None existed |
| Groups; admin; invite links; themes | Creation refused |
| Calls | No controls shown; not to be rung |
| Disappearing or view-once messages; encrypted chats | None seen |

To close most of these, use a second test account that follows this one and accepts the chat.
