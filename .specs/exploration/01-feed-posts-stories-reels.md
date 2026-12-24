# 01. Feed, posts, comments, reels, stories, notifications

Explored 2026-12-24 with a desktop user agent, signed in as the test account, at 412x915 ("phone width") and 1280x900 ("desktop").

**Marking.** Every statement is **Observed** unless it carries **[Assumed]**. Section 12 lists what was not reached. Placeholders: `<code>` shortcode, `<pk>` media id, `<h>` username, `<n>` number.

## 0. Read this first

1. **Phone width is broken in places with a desktop UA.** At 412px the post page shows no comments and no composer; its "View all N comments" link (`/p/<code>/comments/`) lands back on `/p/<code>/`, both by click and by hard load. The feed's Comment button opens a cramped dialog with no composer, and the reels comments popover is drawn off-screen (x=362). At 760 and 1280 comments and the composer are present. **Give the hidden browser a desktop-size viewport** (1280x900 tested) for anything that drives comments. The exact breakpoint between 412 and 760 is unknown, and a mobile UA was not tested.
2. **There are two comment stacks.** Feed post dialog: REST. Post page and reels popover: Relay. Field names differ (section 5).
3. **`/reels/` changes the URL, and the URL can be wrong.** At phone width a direct load of `/reels/<code>/` showed the requested reel first, but the URL changed within about 1 s to the *second* reel's code. Identify reels by the data, never by `location`.
4. **First-load data is embedded, later pages are fetched.** A reader needs both paths.
5. **Rows are virtualised.** Feed articles far from the viewport are emptied or removed. Use network records for content and the DOM only for driving controls.
6. **Closed popovers stay mounted** under `aria-hidden=true`, and the home feed stays mounted under the stories viewer. Filter by `aria-hidden` and hit-test (`elementFromPoint`) before clicking, or the wrong post gets liked. This happened once during exploration.
7. **The save-to-collection picker is hover-only.** Touch needs its own design, such as long-press on Save.
8. **Ads are common**: about 1 in 5 feed items, plus separate ad pools merged client-side into reels and stories.

### Reading data
- GraphQL goes to `/api/graphql` (sometimes `/graphql`). Identify by form field `fb_api_req_friendly_name`; variables are in `variables`. `doc_id` rotates.
- Embedded data: `<script type="application/json">`, keyed `adp_<QueryName>RelayPreloader_…`.
- REST: `/api/v1/…`. Some replies start with `for (;;);`, to be stripped before parsing.
- Ignore as noise: `/ajax/bulk-route-definitions/`, `/ajax/route-definition/`, `/ajax/bootloader-endpoint/`, `/ajax/navigation/`, `/sync/instagram/`, `/video/unified_cvc/`, `QuickPromotionSupportIGSchemaBatchFetchQuery`, `PolarisAPIGetFrCookieQuery`, `PolarisProfileNavItemBadgeQuery`.
- GraphQL can return HTTP 200 with an error. Error `1675030` ("Error performing query") hit `PolarisStoriesV3TrayContainerQuery` on two loads while the feed worked. Check `errors`, not only the status, and let the tray fail alone.
- In-app navigation keeps the page alive. A hard load loses captured calls.

## 1. App chrome

| Element | Phone width | Desktop |
|---|---|---|
| Position | Top bar 60px, bottom bar 49px | 72px icon rail on the left |
| Logo | Wordmark, `h1 role=button`, svg "Down chevron icon": opens logo menu | Icon link `/` |
| Home | bottom, `/` | rail |
| Search | bottom, `/explore/` | rail, `/explore/` |
| Reels | bottom, `/reels/` | rail |
| New post | bottom, href `#`, svg "New post" | rail "Create new", then "Post" |
| Messages | bottom, `/direct/inbox/`, numeric badge | rail with badge, and a floating "Messages" pill bottom right |
| Notifications | heart top right, link `/notifications/`, red dot | rail, href `#`, opens a side panel |
| Profile | bottom avatar, `/<h>/` | rail |
| More | absent | rail bottom, svg "Settings" |
| Right column | absent | own account + Switch, "Suggested for you" (5 rows, See all, Follow), footer links |

**Badges.** `usePolarisNotificationsNavItemQuery` (embedded) → `xdt_notification_badge.badge_count{total_count, activity_badge_counts{comments, likes, relationships, usertags}}`. The tab title also gets a "(n)" prefix.

**Logo menu** (tap wordmark): **Following** `/?variant=following`, **Favorites** `/?variant=favorites`.
- Both have a header `h1` that is a back link to `/?variant=home`, the heart, and **no story tray**.
- Following: `PolarisFeedTimelineRootV2Query` with `pagination_source:"following"`, embedded, 3 edges first. Includes the viewer's own posts.
- Favorites, empty: "Choose the accounts you can't miss out on" / "Add accounts to your favorites to see their posts here, starting with the most recent posts." 0 edges, `has_next_page:false`.

**More menu** (desktop): Settings `/accounts/edit/`; Your activity `/your_activity/interactions`; Saved `/<h>/saved/`; Switch appearance; Scheduled content `/scheduled_content/`; Report a problem; Switch accounts; Log out (never clicked).

**Dark mode.** Switch appearance shows one "Dark mode" switch and no "system" option. It toggles html class `__fb-dark-mode`; no request was captured within 1.5 s. Restored to light.

| Token | Light | Dark |
|---|---|---|
| Background `--ig-primary-background` | 255,255,255 | 12,16,20 |
| Text `--ig-primary-text` | 12,16,20 | not recorded |
| Secondary text `--ig-secondary-text` | 106,113,122 | not recorded |
| Separator `--ig-separator` | 219,223,228 | not recorded |
| Primary button `--ig-primary-button` | 74,93,249 | not recorded |
| Badge `--ig-badge` | 255,48,64 | not recorded |

## 2. Home feed

Route `/`. Order: story tray, then posts.

### 2.1 Story tray
`PolarisStoriesV3TrayContainerQuery`, embedded on `/`; on other pages fetched later with `{data:{is_following_feed:false, reason:"web_home"}}`.

→ `xdt_api__v1__feed__reels_tray{tray[], broadcasts[]}` and `xdt_viewer.user`.

| `tray[]` field | Meaning |
|---|---|
| `id` | reel id, equal to the user id; identity key |
| `reel_type`, `user` | owner |
| `latest_reel_media`, `seen` | timestamps; **[Assumed]** ring is "seen" when `seen >= latest_reel_media` |
| `ranked_position`, `seen_ranked_position` | ordering, unseen and seen |
| `has_besties_media`, `latest_besties_reel_media` | close friends **[Assumed]** green ring |
| `muted`, `expiring_at`, `unseen_wearables_media_igids` | other state |

DOM: `role=button`, aria-label `Story by <h>, not seen` / `, seen`. 74px avatar in a 90px cell, 104px pitch. Horizontal and virtualised; "Next" chevron even at phone width. The account had no story, and no "your story" cell appeared. After viewing, labels changed to "seen" on return to home. `broadcasts` was empty.

### 2.2 Loading and pagination

| | First load | Next pages |
|---|---|---|
| Query | `PolarisFeedTimelineRootV2Query`, embedded (~430 KB) | `PolarisFeedRootPaginationCachedQuery_subscribe` |
| Variables | `variant:"home"`, `data{device_id, is_async_ads_*}`; `first:3` when prefetched from another page | `after, before:null, first:12, last:null, variant:"home", data{device_id, is_async_ads_*, rti_delivery_backend, feed_view_info, pagination_source}` |
| Edges returned | 4 | 4, 10, 10 |

- Path: `xdt_api__v1__feed__timeline__connection{edges[{node}], page_info{end_cursor, has_next_page}, pagination_source}`.
- `feed_view_info` is a JSON string of `{media_id, media_pct, time_info}`. It reports what was seen; no separate feed "seen" mutation was found.
- Next page is requested about two screens before the end.
- 3 to 9 articles have content at a time.
- No pull-to-refresh and no "new posts" pill seen. Refresh means reload.
- End of feed not reached (`end_of_feed_demarcator` exists in the schema).

### 2.3 Feed node: exactly one of these is non-null

| Key | Content |
|---|---|
| `media` | post from a followed account |
| `explore_story` | suggested: `{id, inventory_source, media, view_state_item_type}`; `media.explore{title:"Suggested for you", recommendation_label}` |
| `ad` | `{ad_id, items[media], label, ad_title, tracking_token, global_position, …}`; items add `link`, `link_text`, `dominant_color` |
| `end_of_feed_demarcator`, `stories_netego`, `suggested_users`, `bloks_netego`, `abra_icebreakers_in_feed_unit`, `ad4ad_in_webfeed` | always null in samples; skip unknown kinds safely |

About half the feed was suggested.

### 2.4 Media fields (shared by feed, post, reels, audio grid)

| Group | Fields |
|---|---|
| Identity | `pk`; `id` = `<pk>_<owner pk>`; `code`; `taken_at` (unix seconds) |
| Kind | `media_type` 1 photo, 2 video, 8 carousel; `product_type` `feed` / `clips` / `carousel_container` |
| Images | `image_versions2.candidates[{url, width, height}]` (video covers 2160x3840 down to 240x427, plus squares); `original_width`, `original_height`; `accessibility_caption` |
| Video | `video_versions[{type 101/102/103, url, width, height}]` (progressive, 720x1280 seen); `video_dash_manifest` (XML string); `is_dash_eligible`; `number_of_qualities`; `has_audio` |
| Carousel | `carousel_media[]` (same media shape), `carousel_media_count`, `main_feed_carousel_starting_media_id` |
| Owner | `user{pk, username, full_name, is_verified, is_private, profile_pic_url, hd_profile_pic_url_info, friendship_status{following, is_feed_favorite}, latest_reel_media, live_broadcast_id, is_embeds_disabled}` |
| Collab | `coauthor_producers[]`, `invited_coauthor_producers` |
| Tags, place | `usertags.in[{position:[x,y], user}]` (0..1); `location{pk, name, lat, lng}` |
| Audio | `clips_metadata.music_info.music_asset_info{audio_cluster_id, title, display_artist, is_explicit, cover_artwork_thumbnail_uri}` or `clips_metadata.original_sound_info{audio_asset_id, original_audio_title, ig_artist}` |
| Labels | `ai_label_info{attribution_label_text, subtitle_text, should_read_attribution_label}`, `is_paid_partnership`, `sponsor_tags` |
| Caption | `caption{pk, text, has_translation}` (`pk` is used to translate), `caption_is_edited` |
| Counts | `like_count`, `comment_count`, `media_repost_count`, `reshare_count`, `view_count` |
| Count hiding | `like_and_view_counts_disabled`, `hidden_likes_string_variant`, `share_count_disabled` |
| Comments | `comments_disabled`, `commenting_disabled_for_viewer` |
| Viewer state | `has_liked`, `has_viewer_saved`, `saved_collection_ids`, `can_viewer_reshare`, `is_seen` |
| Social | `top_likers`, `facepile_top_likers`, `social_context[{social_context_type:"liked_by", social_context_users_count, social_context_facepile_users}]`, `floating_context_items[{floating_context_item_type:"REPOSTED_BY", media_note, user}]`, `media_notes.items[]` |
| Needed by actions | `logging_info_token`, `organic_tracking_token`, `inventory_source` |
| Hide flow | `feed_demotion_control` / `feed_recs_demotion_control{title, confirmation_title, confirmation_body, followup_options[{id, text}]}` |

CDN URLs are signed **[Assumed: they expire]**. Cache by media `pk`, not by URL.

### 2.5 Post row, in order
1. Avatar (story ring if any), username ("<a> and <b>" for collabs), svg "Verified", time linking to `/p/<code>/`.
2. Rotating subtitle: audio (`/reels/audio/<id>/`), location, "Suggested for you", "AI content" or "Ad".
3. Follow (suggested only), svg "More options".
4. Media.
   - Video: link `/reels/<code>/`, `role=group` "Video player", svg "Audio is muted", slider "Adjust volume". Header overlays the media at phone width.
   - Photo: header above the media.
   - Carousel: buttons "Next" / "Go back", dots "Go to slide N". A horizontal scroller (`scrollLeft` moves by 412), 3 to 4 slides mounted, no scroll-snap.
   - Tagged posts: a tags button shows handles, client-side.
5. Actions: Like + count, Comment + count, Repost + count, Share + count, Save (right). A hidden like count drops the number.
6. Ads: call-to-action bar with `link_text`, outgoing through a facebook.com redirect.
7. Username + caption with "more" (expands; no "less"), "See translation". Hashtags link to `/explore/tags/<tag>/`.

Media is full-bleed at 412px; a 9:16 reel is cropped to 4:5 (412x515). Feed videos autoplay muted, pause off-screen, `preload=none`, MSE `blob:` source.

## 3. Post actions

All writes are optimistic: the icon flips before the reply. "Handle" is the svg `aria-label`; click its nearest `[role=button]` or `button`. Failure looks were not triggered.

| Action | Handle | Request and key input | Proof | Undo |
|---|---|---|---|---|
| Like | Like → Unlike | `usePolarisLikeMediaXIGLikeMutation` `input{media_id:<pk>, container_module:"feed_timeline", tracking_token}` | `xig_media_like.media.has_liked:true` | `usePolarisLikeMediaXIGUnlikeMutation` |
| Like by gesture | double-click media | same | same | Unlike button |
| Save | Save → **Remove** | `usePolarisSaveMediaSaveMutation` `input{media_id, inventory_source, logging_info_token, container_module, nav_chain}` | `xig_media_save.media.id` | `usePolarisSaveMediaUnsaveMutation`; also leaves all collections |
| Repost | Repost | `usePolarisCreateMediaRepostMutation` `{media_id, audience:7, note_style:13, text:""}` | `xdt_create_media_note_v2` | `usePolarisDeleteMediaRepostByMediaIDMutation` |
| Likers | tap count | `PolarisPostLikedByListDialogQuery` `{media_id, show_story_rings:true}` | `fetch__XDTMediaDict.likers_connection{fb_like_count, edges[]}`; no paging | — |
| Translate | "See translation" | `PolarisPostCommentTranslationPromptQuery` `{comment_id:<caption pk>, is_caption:true}` | `xdt_api__v1__comment_translate.translation` | "See original", local |
| Not interested | overflow | `usePolarisHidePostHideMutation` `inputData{m_pk, m_ix, inventory_source, container_module, event_source:"three_dot_menu", nav_chain, sfplt_source}` | `xdt_api__v1__discover__explore_report` | `usePolarisHidePostUnhideMutation`, same input |

After a repost, an "Add a thought..." bubble appears.

**Not interested** replaces the post with a tombstone: "Post hidden" / "We'll suggest fewer posts like this." / "Don't suggest posts from <h>" / "Snooze all suggested posts in feed for 30 days" / "This post made me uncomfortable" / "Undo". Undo restored the post. Follow-ups were not used.

`/p/<code>/liked_by/` loaded directly shows no heading or dialog; use the dialog query.

### 3.1 Overflow menu (popover `role=dialog`)

| Post | Items, in order |
|---|---|
| Followed | Report, Unfollow, Add to favorites, About this account, Go to post, Share to..., Copy link, Embed |
| Suggested | Report, Not interested, About this account, Go to post, Share to..., Copy link, Embed |
| Ad | Not interested, Report ad, About this ad, Why you're seeing this ad, About Instagram Ads |
| Own | Delete, Edit, Hide like count to others, Turn off commenting, About this account, Share to..., Copy link, Embed |
| Reel in `/reels/` | Report, Go to post, Share to..., Copy link, Embed, About this account |

- **Copy link**: when the page cannot write to the clipboard (unfocused tab) it opens a dialog "Link" / "Select Post Link" instead. No toast seen. Build the URL and copy natively.
- **About this account**: dialog "About this profile" from `POST /async/wbloks/fetch/` (server-driven UI, hard to parse).
- **Embed**: dialog with textarea "Embed code", "Include caption" checkbox, "Copy embed code"; `GET /api/v1/oembed/`.
- **Report**: `POST /api/v1/web/reports/get_frx_prompt/` (`container_module, entry_point, location, object_id, object_type, frx_prompt_request_type`) plus `PolarisFRXReportModalFetaSupervisionQuery`. First step: I just don't like it; Bullying or unwanted contact; Suicide, self-injury or eating disorders; Violence, hate or exploitation; Selling or promoting restricted items; Nudity or sexual activity; Scam, fraud or spam; False information. Not submitted.
- **Hide likes** (own): `PolarisPostOptionToggleViewLikeCountNextMutation` `{data{media_id, like_and_view_counts_disabled}}`.
- **Commenting** (own): `PolarisPostOptionToggleCommentingDisableMutation` / `…EnableMutation`; `media_id` here is `<pk>_<owner pk>`.

### 3.2 Collections from Save

| Step | Detail |
|---|---|
| Open | Real hover on Save → `PolarisSavedCollectionPickerQuery {first:20}`. With no collections, no popover |
| Data | `viewer.media_collections{edges[{node{collection_id, collection_name, cover_media.image_versions2}, cursor}], page_info}` |
| UI | ~264px popover: "Collections", svg "Add collection" (+), rows |
| Create | Dialog "New collection", input `name=collectionName`, max 300, counter "0/300", Save → `PolarisAPICreateCollectionMutation` `input{name, added_media_ids:[<pk>], actor_id}` → `xig_media_collection_create.collection{id, name, media_count}`; then the picker refetches and the post is saved |
| Add to existing | `usePolarisMediaSaveToCollectionAddMediaMutation` `input{collection_id, media_id}` |
| Remove from one | Not captured: a second click on the row sent nothing |
| Delete collection | On `/<h>/saved/<slug>/<collection_id>/`, "Edit options" → `PolarisAPIDeleteCollectionMutation` → `did_delete:true`. Posts stay saved |

### 3.3 Share sheet
Dialog "Share": Close, Search, people grid, then Copy link, Facebook, Messenger, WhatsApp, Email, Threads, X.

| Call | Purpose |
|---|---|
| `PolarisShareSheetV3PostShareBarQuery {media_id}` | `share_urls{copy, email, facebook, messenger, sms, threads, twitter, whatsapp}` |
| `PolarisShareSheetV3NullStateQuery` `{input{count_per_page:20, is_private_share:false, views:["RESHARE_SHARE_SHEET"]}}` | `get_paginated_share_sheet_ranked_items.ranked_items[]` |
| `PolarisShareSheetV3SearchResultsListQuery {search_text}` | `xfb_combinedIGSearchQuery{search_messenger_contact_v2[], search_thread_metadata_v2[]}` |
| `IGDirectMediaShareMutation` `{send_data{recipient_users, thread_id, offline_threading_id}, data{media_id}}` | `direct_media_share_with_slide_response{message_id, timestamp_ms}` |

Selecting a person reveals "Write a message..." and "Send". The sheet then closes; no toast captured.

## 4. Post permalink

| Route | Result |
|---|---|
| `/p/<code>/` hard load | Page. Embedded: `PolarisPostRootQuery`, `PolarisPostCommentsContainerQuery`, `PolarisDesktopPostPageRelatedMediaGridQuery` |
| `/p/<code>/` from feed Comment | **Dialog** over the feed, URL pushed (`?img_index=1` for carousels), Close at top right. Works for ads too |
| `/reel/<code>/` hard load | Redirects to `/reels/<code>/`, the reels player |
| `/p/<code>/` of a reel | Post page, also for videos |
| `/p/<code>/comments/` at 412px | Returns to `/p/<code>/` |
| `/p/<code>/c/<comment pk>/` | Comment permalink (link seen, not opened) |

- Dialog media: `PolarisPostActionLoadPostQueryShortcodeQuery {shortcode}` → `xdt_api__v1__media__shortcode__web_info.items[0]`; an ad used `PolarisPostActionLoadPostQueryMediaIdQuery {mediaId:"<pk>_<owner pk>"}`.
- Page at phone width: Back, "Post" heading, media, actions, caption, "View all N comments", related grid.
- Page at desktop: media left; caption, comments, actions and composer right.
- "More posts from <h>" grid: `xdt_api__v1__profile_timeline`.
- Own post adds "View insights".

## 5. Comments

### 5.1 Reading

| | REST (feed dialog) | Relay (page, reels popover) |
|---|---|---|
| First | `GET /api/v1/media/<pk>/comments/?can_support_threading=true&permalink_enabled=false` | `PolarisPostCommentsContainerQuery {media_id}` |
| Next | same + `&min_id=<next_min_id>`; button "Load more comments" | `PolarisPostCommentsPaginationQuery {after, first:10, media_id, sort_order:"popular", is_mobile_web:false}` on scroll |
| List | `comments[]` | `…comments_connection.edges[].node` |
| More | `has_more_headload_comments` (`has_more_comments` also present), `next_min_id` | `page_info{has_next_page, end_cursor}`; cursor is an opaque JSON string |
| Page size | 15 | 15, then 9 per page seen |
| Replies | `GET /api/v1/media/<pk>/comments/<cpk>/child_comments/?min_id=&is_chronological=true&paging_direction=view_more` → `child_comments[]`, `has_more_tail_child_comments` | `PolarisPostChildCommentsQuery {parent_comment_id, after, before, first, last}` → `child_comments_connection` |
| Reply toggle | "View replies (N)" ↔ "Hide replies" | "View 1 reply" ↔ "Hide all replies" |
| Extras | `caption`, `comment_count`, `quick_response_emojis`, `sort_options`, `filter_options`, `is_ranked`, `insert_new_comment_to_top` | node adds `parent_comment_id`, `is_pinned`, `restricted_status`, `can_viewer_unhide`, `media_comment_info` |

Order is ranked ("popular"). A sort control was not seen in the UI, although `sort_options` exists.

Comment fields: `pk` (identity), `text`, `created_at`, `comment_like_count`, `has_liked_comment`, `child_comment_count`, `is_liked_by_media_owner` ("Liked by author"), `is_edited`, `has_translation`, `giphy_media_info{images.fixed_height{url, mp4, webp, width, height}, title, is_sticker}`, `is_covered` **[Assumed: hidden]**, `user`.

Empty state: "No comments yet." / "Start the conversation."

### 5.2 Row and composer
Row: avatar, username, Verified, text or GIF, age, "N likes", Reply, "See translation", svg "Comment Options", svg Like.

| Surface | Composer |
|---|---|
| Page and dialog (desktop) | `textarea` "Add a comment…", no `maxlength`, emoji picker, no GIF button. "Post" appears after typing |
| Reels popover (desktop) | `input` placeholder "Add a comment…", **not** a textarea, no `maxlength` |

### 5.3 Actions

| Action | Request | Notes |
|---|---|---|
| Create, page | `PolarisPostCommentInputRevampedMutation` `{data{comment_text, media_id, replied_to_comment_id?}, root_connections[]}` | → `xig_comment_create{comment}`; inserted at the top |
| Create, dialog | `usePolarisCommentCreateMutation`, same data | same |
| Reply | Reply prefills `@<h> `; adds `replied_to_comment_id` | |
| Like | `usePolarisCommentLikeMutation {comment_id}` | unlike name not recorded |
| Comment likers | `PolarisCommentLikeListsFetchPageQuery {comment_id, first:48, after}` | paged |
| Delete | `usePolarisPostDeleteCommentMutation {comment_id, media_id}` | **Immediate, no confirmation**; deleting a parent removes its replies. Add a native confirmation |
| Pin (own post) | `usePolarisCommentPinActionsPinMutation {comment_id, compound_media_id}` | svg options → Pin comment |
| Unpin | `usePolarisCommentPinActionsUnpinMutation` | asks "Unpin comment?" |

Options menu: own post has Delete, Pin/Unpin comment, Cancel. Other people's comments have Report, Cancel.

## 6. Reels

Route `/reels/`, replaced by `/reels/<code>/` as reels become current. The same player opens from a feed video.

### 6.1 Data

| Call | Variables | Result |
|---|---|---|
| `PolarisClipsTabDesktopContainerQuery` (embedded) | `{data{container_module:"clips_tab_desktop_page"}, first:2, useChannelsPagination:false}` | 2 edges |
| `PolarisClipsTabDesktopContainerSeedMediaQuery` (embedded on `/reels/<code>/`) | not recorded | the requested reel, shown first |
| `PolarisClipsTabDesktopPaginationQuery` | `{after, before:null, first:10, last:null, data{container_module, seen_reels}}` | 13 edges for `first:10` |
| `PolarisClipsAdsPoolQuery` | `{api_request{container_module:"reels_tab", client_view_state_media_list, organic_item_ids, paging_token, …}}` | `xdt_injected_reels_units.ad_media_items[{ad_id, items[media], tracking_token, client_gap_rules{target_insertion_position, min_container_gap_to_previous_ad}}]` |

- Path: `xdt_api__v1__clips__home__connection_v2{edges[{node{media}}], page_info}`.
- **Seen reporting** is `seen_reels:"[{\"id\":<pk>}]"` in the next pagination call. No separate mutation was captured.
- Page 2 is requested immediately; page 3 at about reel 15 of 16.

### 6.2 Layout and playback
- Scroller: a `div` with `scroll-snap-type: y mandatory` and `overscroll-behavior: contain`.
- Phone width: 523px pitch, 274x491 video, actions in a 60px side column. **Not full-bleed**; two reels show at once. Desktop: 486x868 video.
- Overlay: avatar + username (`/<h>/reels/`), Verified, subtitle (audio, "AI content", "N people", location), Follow, caption "… more", See translation. Ads add "Ad" and "Shop now".
- Side column: Like, Comment, Repost, Share (each with count), Save, More, audio thumbnail (`/reels/audio/<id>/`). Hidden like count shows "Likes".
- Only the current reel plays, and it loops. Starts muted; unmuting carries to later reels.
- Tap toggles "Pause reel" / "Play reel". No double-tap test here.
- 10 to 15 `<video>` elements exist at once; upcoming ones had 1 to 24 s buffered. Far reels keep the side column but drop the video.
- Advance: scroll, ArrowDown, or desktop buttons "Navigate to next Reel" / "Navigate to previous Reel" (a synthetic click did not move it).

### 6.3 Reel comments
Popover "Comments" (359x630, desktop) while the video keeps playing; URL unchanged. `PolarisClipsDesktopCommentsPopoverQuery {media_id}` + `PolarisPostCommentsContainerQuery`, then the pagination query from 5.1. Off-screen at 412px.

### 6.4 Audio page `/reels/audio/<id>/`
"Audio" header, cover, title, artist link, "N reels", "Save audio" ↔ "Saved", play preview, grid with view counts linking to `/reel/<code>/`.
- `POST /api/v1/clips/music/` (`audio_cluster_id`, `original_sound_audio_asset_id`, `max_id`) → `payload{items[], metadata{music_info, original_sound_info{progressive_download_url, duration_in_ms, consumption_info.is_bookmarked}}, media_count{clips_count, photos_count}, formatted_media_count, paging_info{more_available}}`. **[Assumed]** `paging_info` also carries the next `max_id`.
- Save: `POST /api/v1/music/bookmark_music/` (`audio_asset_id`, `original_audio_id`, `surface_requested_from`) → `payload.success`. Un-save works; its request was not captured.

## 7. Stories viewer

Route `/stories/<h>/`, then `/stories/<h>/<pk>/` per item. Dark full-screen overlay; the feed stays mounted behind.

### 7.1 Data

| Call | Variables |
|---|---|
| `PolarisStoriesV3ReelPageGalleryQuery` | `{initial_reel_id, reel_ids:[tray order], first:3, last:2}` |
| `PolarisStoriesV3ReelPageGalleryPaginationQuery` | `{after:<reel id>, first:2, initial_reel_id, reel_ids, is_highlight:false}` |
| `PolarisStoriesV3AdsPoolQuery` | `{data{tray_user_ids, tray_session_id, viewer_session_id, ad_request_index, entry_point_index, num_items_in_pool:8, is_dark_mode}, is_highlight}` |

→ `xdt_api__v1__feed__reels_media__connection{edges[{node}], page_info}`.

- **Reel:** `id, reel_type, items[], latest_reel_media, seen, muted, title, cover_media, can_reshare, user`.
- **Item:** `pk, id, code, media_type, taken_at, expiring_at, video_duration, video_versions[{type,url}], video_dash_manifest, image_versions2, original_width, original_height, has_audio, has_liked, can_reply, can_reshare, audience, accessibility_caption, ai_label_info, caption, viewers[], viewer_count, is_paid_partnership, sponsor_tags`.
- A photo with music arrives as a ~10 s video.

### 7.2 Stickers
The artwork is already in the media. The page only overlays **invisible hit areas**. Geometry is fractional: `x`, `y` are the **centre**, with `width`, `height`, `rotation` (page CSS: `left:x; top:y; translate(-50%,-50%) rotate(<r>rad)`).

| Field | Payload | On tap |
|---|---|---|
| `story_feed_media[]` | `media_code, product_type` | pauses, popover "See Post"; Escape closes it |
| `story_bloks_stickers[]` | `bloks_sticker.sticker_data.ig_mention{username, full_name}` | **[Assumed]** popover to profile |
| `story_link_stickers[]` | `story_link.url` | not opened |
| `story_locations[]` | `location.pk` | not opened |
| `story_cta[]` | `links[].webUri` | ad call to action |
| `story_music_stickers[]` | `music_asset_info{title, display_artist, should_mute_audio}`; no geometry | header music line |
| `story_hashtags`, `story_countdowns`, `story_questions`, `story_sliders`, `reshared_story_media_author`, `story_app_attribution` | null in all samples | unknown |

Some sticker entries carried placeholder geometry (0.5, 0.5, 0.5, 0.5), giving a large centre hit area. Do not draw visible boxes.

### 7.3 Layout and controls

| Part | Phone width | Desktop |
|---|---|---|
| Card | 412x732 at y=57 | 444x790 centred |
| Neighbours | hidden | preview cards at right, ads interleaved |
| Header | segmented progress, avatar, username, Verified, age, music line, mute, Menu, Close | same plus Pause ↔ Play |
| Next / previous | **left 20% (82px) goes back, right 80% goes forward** (`role=presentation` zones) | chevrons "Previous" / "Next" |
| Between users | 3D cube transition | cards slide **[Assumed]** |
| Footer | "Reply to <h>...", Like, svg "Direct" (share) | same |

- Tap zones were measured from the DOM; one attempt by real click landed during an ad and did not change the URL.
- Keys: ArrowRight next, ArrowLeft previous item, Escape closes the top layer first (popover, share sheet), then the viewer. Close returns to `/`.
- Items and users advance automatically. Media starts muted. Opening a sticker popover or focusing the reply pauses.
- **Ads** sit between users under their own URL `/stories/<advertiser>/<pk>/`: name, "Ad", caption with "more", a call-to-action link, Menu, Close, share. No reply box.
- A reshared reel shows a "Watch full reel" link.
- Hold to pause, swipe between users and swipe down to close were not found or tested; build natively.

### 7.4 Actions

| Action | Request | Proof |
|---|---|---|
| Seen | `PolarisStoriesV3SeenMutation {reelId, reelMediaId, reelMediaOwnerId, reelMediaTakenAt, viewSeenAt}`, **once per item as shown** | tray label becomes "seen" |
| Like | `usePolarisStoriesV4LikeMutationLikeMutation {input{media_id}}` | `xig_send_story_like.status:true` |
| Unlike | `usePolarisStoriesV4LikeMutationUnlikeMutation` | `xig_unsend_story_like` |
| Quick reaction | `IGDirectStoryShareReplyMutation` `{send_data{recipient_users, offline_threading_id, thread_id:null}, data{media_id, reel_id, reaction_emoji, text:null, share_client_context}}` | `direct_story_share_reply_with_slide_message_response{message_id, timestamp_ms}` |
| Text reply | **[Assumed]** same mutation with `text` set and `reaction_emoji` null | — |
| Share | share dialog with `IGDShareSheetV3DialogNullStateQuery` (same input as 3.3) | send not tested |
| Menu | "Report inappropriate", "About this account" | not submitted |

Quick reactions show when the reply box is focused: 😂 😮 😍 😢 👏 🔥 🎉 💯. Each one sends a direct message at once and cannot be undone from the viewer. The composer has no `maxlength`.

## 8. Highlights viewer
- Entry: profile links `a[href^="/stories/highlights/"]`, aria-label "View <title> highlight". Route `/stories/highlights/<id>/`, unchanged on the first item.
- `PolarisStoriesV3HighlightsPageQuery {initial_reel_id:"highlight:<id>", reel_ids:["highlight:<id>", …], first:1}`; then called again for the next highlight.
- Same viewer; header shows the highlight title and age in weeks. Like, share, mute, Menu and Close present; no reply box was found.
- `PolarisStoriesV3SeenMutation` is also sent, with `reelId:"highlight:<id>"`.
- Escape returns to the profile.

## 9. Live
Not reachable: `broadcasts[]` was empty. `user.live_broadcast_id` and `live_broadcast_visibility` exist on media owners.

## 10. Notifications

Phone width: page `/notifications/` with Back. Desktop: panel, URL unchanged. Always fetched, even on a hard load.

| Call | Purpose |
|---|---|
| `POST /api/v1/news/inbox_seen/` | mark as read on open; clears dot and title count (seen with the desktop panel) |
| `PolarisActivityFeedStoriesViewQuery {inbox_request_data:{}, pending_request_data:{}}` | list and follow requests |
| `PolarisSuggestedUserListQuery {data{max_number_to_display:30, module:"discover_people"}}` | suggestions below the list |

**List:** `xdt_activity_inbox{new_stories[], old_stories[], next_max_id, is_last_page, partition.time_bucket{headers[], indices[]}}`. `indices` is where each header ("This month", "Earlier") starts. 19 stories in one page, `is_last_page:true`; paging not seen.

**Follow requests:** `xdt_api__v1__friendships__pending.users[]`, empty, so their UI was not seen.

**Story:** `{pk, type, story_type, notif_name, args{text, rich_text, links[{start, end, type:"user", id, username}], users[], media{id, shortcode, image.url}, destination, timestamp, profile_image, second_profile_image, icon_url, inline_follow.user_info, latest_reel_media, latest_reel_seen_time}}`.

| type / story_type | `notif_name` | `destination` |
|---|---|---|
| 3 / 101 | `user_followed` | `user?id&username` |
| 1 / 13 | `comment_like` | `clips_home?id&target_comment_id` |
| 1 / 109 | `reply_to_comment_with_threading` | `clips_home?id&target_comment_id&permalink_enabled` |
| 13 / 2001 | `ig_approve_from_another_device` | `polaris_dialog?dialog_name&approval_id&login_account_type` |
| 13 / 95008 | `qp_ig_nf_generic` | `webview?url` |

`rich_text` markup: `{<name>|000000|1|user?id=<pk>} started following you.` Prefer `text` + `links` ranges.

Row: 44px avatar(s), bold names, text, date; right side is "Follow Back" (blue), "Following" (grey) or a 44px thumbnail to `/p/<code>/c/<cpk>/`. "Suggested for you" follows. No filter control seen. Fall back to text only for unknown types. The list held many login-attempt alerts (type 13); none were opened.

## 11. Web versus phone app

| Topic | Web | For native |
|---|---|---|
| Collections | hover popover | long-press sheet |
| Comments at phone width | missing | desktop viewport for the hidden browser |
| Comment delete | no confirmation | confirm or undo |
| Reels | letterboxed, two visible | full-screen pager |
| Stories | tap zones, keys | add hold, swipe, swipe down |
| Feed refresh | reload | pull to refresh, reload the page or root query |
| Sending a GIF comment | none | cannot offer; can render received ones |
| Story polls, questions, sliders | no data seen | do not promise |
| Theme | light/dark only | native themes are independent |
| Video | `blob:` MSE in the DOM | play `video_versions[].url` or the DASH manifest from data. **[Assumed]** URLs play without site cookies |

## 12. Not reached or not verified
- Mobile user agent; exact breakpoint for comments.
- Live; own-story tray cell; story viewers list; polls, questions, sliders, countdowns, hashtags; opening link, location and mention stickers.
- Story text reply, story share send, hold to pause, swipes.
- Stories at close-friends audience.
- Hidden comments, restricted comments, sort control, "comments disabled" screen for a viewer.
- `/p/<code>/c/<cpk>/`; Add to favorites and Unfollow requests; Follow requests UI.
- End of feed; second page of notifications; filters.
- Remove from one collection; audio un-save request; comment-unlike name.
- Editing and deleting posts (belongs to the creation report).
- Report submission, ad menus beyond opening, login-approval alerts (deliberately not opened).
- Failure appearance of every action: none failed.
