# 04. Create, manage, settings, signed-out

Statements are **Observed** on the live site (desktop user agent, 24 Dec 2026) unless marked **Assumed** (read from page source or inferred). `*` marks the current value on the test account. `<pk>` is a media pk, `<uid>` a viewer pk. Labels are quoted only as handles. Longer help text is paraphrased.

## 1. What matters most for the applet

1. **The web composer does not fit a phone width.** At 412 px with a desktop UA the dialog content keeps a minimum of about 688 px and is clipped (x from -138 to 550). Back and Share are off screen. Build a native composer.
2. **Story creation is not offered to a desktop UA.** `/create/story/` redirects to `/`, even at 412 px. It must be re-tested in the applet WebView with a mobile UA. No story was published.
3. Behaviour follows the **UA** (`PolarisUA.isMobile()` stays false at 412 px). Layout follows the **width**.
4. Settings use **three technologies**: Settings2 (clean GraphQL), Relay/REST pages, and Bloks (server-driven, unreadable tree). See section 7.
5. Own-post menu has **no Archive and no Pin**. Archive exists only in Your activity, through multi-select.
6. Caption text commits on **blur**. Clicking Share from script without blurring publishes an empty caption.
7. The site reports only a spinner while sharing. Real progress must come from the applet's own upload.

## 2. Create entry points

| Where | Handle | Result |
| --- | --- | --- |
| Desktop rail | `a[href="#"]`, svg label "Post" | Opens composer directly, no submenu |
| 412 px bottom nav | `a[href="#"]`, svg label "New post" | Same composer |
| `/scheduled_content/` | "Schedule content" button | Calendar page, not submitted |
| Mobile UA (Assumed) | `PolarisMobileCreationNavItem` | Popover with story, post, long-form; `/create/...` pages, JPEG input |

At 412 px the bottom nav is: Home `/`, Search `/explore/`, Reels `/reels/`, New post, Messages, profile. The composer is a dialog, not a route. Close is an svg "Close" button outside the dialog.

On open: `fetchFBCrosspostingMetadataQuery` and `fetchThreadsCrosspostingMetadataQuery` (`{}`).

## 3. Post flow

### 3.1 Picker

- Heading "Create new post", drop zone, button "Select from computer" ("Select from device" on touch).
- `[role=dialog] input[type=file]`, `multiple`, accept `image/avif,image/jpeg,image/png,image/heic,image/heif,video/mp4,video/quicktime`.
- Unsupported file: "File couldn't be uploaded" screen naming the file, with "Select other files" (a new input).

| Limit | Value | Status |
| --- | --- | --- |
| Items | 20. Extras dropped silently | Observed (22 given, 20 kept) |
| Video minimum | Constant 1 s, copy says 3 s | Assumed |
| Carousel video | 60 s | Assumed |
| Reel | 1200 s | Assumed |
| Long-form | 3 to 90 min, 16:9, gated | Assumed |
| File size | 1e9 bytes max, 5000 min | Assumed |
| Ratios | 1, 0.8, 0.5625, 16:9, original default | Assumed |
| Caption | 2,200 (counter "0/2,200") | Observed |
| Collaborators | 5 | Assumed |
| Schedule | At least 20 min ahead | Assumed |

### 3.2 Crop

| Control | Photo | Video |
| --- | --- | --- |
| "Select crop" | Original, 1:1, 4:5, 16:9 | Original, 1:1, 9:16, 16:9 |
| "Select zoom" | Range 0 to 100 | Absent |
| "Open media gallery" | Thumbnails, "Delete", "Plus icon" to add, drag to reorder | Same |

Back and Next in the header, Left/Right chevrons between items. Deleting an item asks to confirm (Discard/Cancel). Closing at any step asks "Discard post?" (Discard/Cancel). Cancel returns to the same step. **There are no saved drafts.**

### 3.3 Edit

- **Photo, Filters:** Aden, Clarendon, Crema, Gingham, Juno, Lark, Ludwig, Moon, Original, Perpetua, Reyes, Slumber, plus a strength slider.
- **Photo, Adjustments:** Brightness, Contrast, Fade, Saturation, Temperature (-100 to 100), Vignette (0 to 100).
- All photo editing happens in the client before upload.
- **Video:** a one-time notice says videos are shared as reels (OK). Then cover (frame slider, or own JPEG/PNG), trim (two `role=slider` handles), "Sound on" switch*. Trim was tested by real drag. The cover slider was not moved: synthetic events do nothing.

### 3.4 Details

| Control | Handle | Notes |
| --- | --- | --- |
| Caption | `div[role=textbox][aria-label="Add a caption..."]` (Lexical) | Commits on blur. Mentions use `PolarisAPITopsearchQuery` |
| Tag people | Click photo; "Tags" button for reels | Same search. Users carry `is_taggable`, `is_mentionable` |
| Location | `input[name=creation-location-input]` | `PolarisAPILocationSearchQuery` `{request:{latitude,longitude,search_query}}` -> `data.ig_place_search.meta_places[]` |
| Collaborators | `input[name=creation-collaborator-input]` | |
| "Add AI label" | switch, off | |
| "Schedule content" | switch, off | Date, hours, minutes, AM/PM. Share becomes "Schedule". Desktop-only gate (Assumed) |
| Accessibility | `alt-text-<id>` per photo | Reels: "Auto-generated captions" switch, off |
| Advanced | Hide like and view counts; turn off commenting | No Facebook/Threads toggle on this account |

Search result: `data.xdt_api__v1__fbsearch__topsearch_connection.{users[],hashtags[],places[]}`; `users[].user{pk,username,full_name,is_verified,profile_pic_url,is_mentionable,is_taggable}`.

### 3.5 Share

"Sharing" spinner without percentage, then "Post shared" or "Shared reel" with "Done". Done does a full navigation to the profile. The failure screen was not triggered (Assumed: generic failure, and a temporary posting limit message).

## 4. Upload transport

`uploadId` is a millisecond timestamp. Before sharing: `usePolarisCoppaEnforcementStatusViewerQuery {}`.

### 4.1 Single photo (about 6 s)

1. `POST https://i.instagram.com/rupload_igphoto/fb_uploader_<uploadId>`, raw bytes -> `{upload_id,status}`.
   - Headers: `Offset`, `X-Entity-Length`, `X-Entity-Name`, `X-Entity-Type`, `X-Instagram-Rupload-Params`, `X-Instagram-AJAX`, `X-IG-App-ID`, `X-ASBD-ID`, `X-Web-Session-ID`, `X-IG-Max-Touch-Points`, `Accept`.
   - Params: `media_type` 1, `is_sidecar`, `upload_id`, `upload_media_height`, `upload_media_width`, `provenance_metadata`.
2. `POST /api/v1/media/configure/`, form-urlencoded: `archive_only`, `caption`, `clips_share_preview_to_feed`, `disable_comments`, `disable_oa_reuse`, `like_and_view_counts_disabled`, `media_share_flow=creation_flow`, `source_type=library`, `upload_id`, `video_subtitles_enabled`, plus page tokens -> `{media{code,pk,id},status}`.
   - Extra headers: `X-CSRFToken`, `X-IG-WWW-Claim`, `X-Requested-With`, `Content-Type`.

### 4.2 Carousel

One photo upload per item, then `POST /api/v1/media/configure_sidecar/`, **JSON**:
`caption`, `children_metadata[{upload_id, custom_accessibility_caption, usertags}]`, `client_sidecar_id`, `disable_comments`, `like_and_view_counts_disabled`, `source_type`, `media_share_flow`, `archive_only`, `geotag_enabled`, `location{meta_place_id,facebook_places_id,lat,lng}`, plus page tokens.
`usertags` is a JSON **string**: `{in:[{position:[x,y],user_id}]}`. Response: `{client_sidecar_id, media{carousel_media[]}, status}`.

### 4.3 Reel (under 20 s for 6.7 MB)

1. `GET https://i.instagram.com/rupload_igvideo/fb_uploader_<uploadId>` -> `{dc,offset}`, the resume point.
2. `POST` the same path with the bytes -> `{media_id,status}`. Same headers without `X-Entity-Type`. Params: `client-passthrough`, `is_clips_video`, `for_album`, `is_sidecar`, `media_type` 2, `upload_id`, `upload_media_duration_ms`, height, width, `video_format`, `video_transform`, `provenance_metadata`, and `video_edit_params{crop_height,crop_width,crop_x1,crop_y1,mute,trim_start,trim_end}`. **The server applies trim, crop and mute.**
3. Cover: `POST .../rupload_igphoto/fb_uploader_<same uploadId>` with `media_type` 2.
4. `POST /api/v1/media/configure_to_clips/`, form body with a `signed_body` field. The reply is HTTP 200, prefixed `for (;;);`, with `payload.statusCode` **202 while processing**. The same call repeats until `payload.media` (`product_type:"clips"`) arrives.

**Assumed from source:** progress comes from XHR upload events; 202 is retried up to 20 times (3 s doubling, capped at 64 s); 5xx up to 10 times. Optional configure fields: `share_to_facebook`, `share_to_threads`, `invite_coauthor_user_ids_string`, `content_scheduling_metadata`, `publish_mode`, `is_gen_ai_self_disclosure`, `share_count_disabled`.

### 4.4 Story (all Assumed)

Mobile UA, portrait: `/create/story/` with text, draw, stickers, colour, AI label. `rupload_igphoto`, then `POST /api/v1/media/configure_to_story/` `{caption, configure_mode:"1", upload_id}`. Proof is a toast.

## 5. Managing own posts (`/p/<code>/`)

Menu (svg "More options"): Delete, Edit, Hide like count to others, Turn off commenting, About this account, Share to..., Copy link, Embed. "View insights" sits under the image, even on a non-professional account.

| Action | Request | Proof | Undo |
| --- | --- | --- | --- |
| Hide likes | `PolarisPostOptionToggleViewLikeCountNextMutation` `{data:{like_and_view_counts_disabled,media_id:<pk>}}` | Menu label flips | Same item |
| Comments off/on | `PolarisPostOptionToggleCommentingDisableMutation` / `...EnableMutation` `{input:{media_id:"<pk>_<uid>",...}}` | `xig_media_disable_comments.media.comments_disabled`; Comment icon goes | Same item |
| Edit | Load `PolarisCreationEditRootQuery` `{shortcode,...}`; save `POST /api/v1/media/<pk>/edit_media/` JSON, changed fields only | `{media,status}`; page shows old caption until reload | Edit again |
| Delete | `POST /api/v1/web/create/<pk>_<uid>/delete/` | `payload.did_delete`, toast, goes to profile | None seen |

- Edit covers caption, location, collaborators, tags, AI label and alt text. No image, crop or filter change. Fields: `caption_text`, `location`, `custom_accessibility_caption` or `children_custom_accessibility_caption`, `usertags` or `children_usertags`, `coauthor_invites` (JSON string `{added,in,removed}`), `gen_ai_detection_method`. `carousel_children_media_ids_to_delete` is Assumed.
- Edit failure shows a toast with Retry (Assumed).
- Insights `/insights/media/<pk>/`: `PolarisMediaInsightsRootQuery`, `...ImmersiveViewerQuery`, `...BaseSurfaceQuery`. Shows views, viewers, interactions (likes, comments, saves, shares), accounts engaged, profile activity.
- New highlight starts from "New" on the profile: dialog with `input[name=highlightName]`, Next disabled until filled.

## 6. More menu, Your activity, archive, QR

Desktop "More" (svg "Settings"): Settings `/accounts/edit/`, Your activity `/your_activity/interactions`, Saved `/<user>/saved/`, Switch appearance, Scheduled content `/scheduled_content/`, Report a problem, Switch accounts, Log out (**never pressed**), and links to other Meta products.

| Item | Behaviour |
| --- | --- |
| Switch appearance | Submenu with one "Dark mode" checkbox. No request on opening. Theme is a class on `<html>` (`__fb-light-mode`). Not toggled |
| Report a problem | Dialog pointing to the Help Center, then "Continue to report" or Cancel. Form not opened |
| Switch accounts | Current account checked, "Log into an Existing Account". `PolarisSwitchAccountsModalLegacyBody_IGSharedAccountsQuery`. At 412 px also from the profile username |
| `/qr/` | Page with QR, eight unlabelled buttons (probably colours, Assumed), "Download QR code" |
| `/archive/stories/` | Stories archive only, empty. Single archived item: `/stories/archive/{archive_reel_id}/` (Assumed) |
| `/scheduled_content/` | Week calendar: previous (unavailable for the past), Today, next, "Weekly" selector |

### Your activity (Bloks, `POST /async/wbloks/fetch/`)

| Section | Tabs under `/your_activity/...` |
| --- | --- |
| Interactions | `interactions/likes`, `/comments`, `/reposts`, `/story_replies`, `/reviews` (last two empty here) |
| Photos and videos | `photos_and_videos/posts`, `/reels`, `/highlights` |
| Account history | `account_history`, grouped by period; includes contact and password changes, so treat as private |

- "Sort & filter": newest or oldest first, start and end date (three native selects each), "Apply" disabled until changed.
- Likes, reposts and posts are grids; each tile is a button whose label holds type, position, author and date. Comments are rows of post plus own comment.
- "Select" shows checkboxes, "Cancel", an "N selected" bar and actions disabled at zero. On posts the actions are **Archive** and **Delete**. Archive asks to confirm (cancelled, so its request is unknown).
- **No Time spent or Search history tab.** Search history is listed in Accounts Centre. Direct routes returned a shell but were not opened, so their absence is only shown by the menu.

## 7. Settings

`/accounts/settings/` redirects to `/accounts/edit/`. Desktop shows menu plus pane. At 412 px with a desktop UA the pane is squeezed and unusable, so build a list screen with pushed detail screens.

### 7.1 The write contracts

| Kind | Read | Write | Proof |
| --- | --- | --- | --- |
| **Settings2** switch | `Settings2PageQuery` `{boolean_setting_ids,string_setting_ids,boolean_server_values_ids,string_server_values_ids}` -> `data.xdt__settings__get_screen_dependencies.{boolean_settings[],string_settings[]}{setting_id,value}` | `useSettings2UpdateBooleanStorageMutation` `{storage_id,value,callsite}` | `xdt_api__v1__settings__set_bool.value`, toast "Settings saved." |
| **Settings2** radio | Same | `useSettings2UpdateStringStorageMutation` `{storage_id,value,callsite}` | `xdt_api__v1__settings__set_string.value` |
| **Bloks** | `POST /async/wbloks/fetch/?appid=...` | Same endpoint, `params.server_params` | Toast "Setting saved." |
| **Relay/REST** | Per page | Per page | Toast "Settings saved." |

Saves are immediate, with no Save button except where noted. `callsite` was `igs2.<page>`, for example `igs2.hidden_feedback`. Most saves also refetch `PolarisSettingsTierOneDependenciesRefetchQuery`. `Settings2Setters` has pending and error states per setting; no failure was seen.

### 7.2 Settings2 pages (`/accounts/settings/v2/...`)

| Page | Controls and storage ids |
| --- | --- |
| `account_privacy/` | "Private profile" off* (`account_privacy_setting`). Turning on opens a confirm dialog: Switch to private / Cancel. **No request before confirming.** Not confirmed. Related ids: `seo_indexing_opt_out`, `hide_followers_following_list`, `hide_self_from_others_lists` |
| `tags_and_mentions/` | `tags_mentions_who_can_tag`, `tags_mentions_who_can_mention`: `everyone`*, `people_you_follow`, `off`. Link to manual tag approval |
| `sharing_and_reuse/` | `allow_story_sharing_in_messages` on*, `allow_post_and_reel_sharing_to_stories` on*, `allow_reposts_on_posts_and_reels` on*, website embeds 1 on / 2 off*, `allow_requests_to_feature_your_posts_in_shops` on*, `featured_content_approval_mode` off* |
| `hidden_words/` | `hidden_words_hide_comments` on*, `hidden_words_advanced_comment_filtering` off*, `hidden_words_hide_message_requests` off* (page says it has no effect on web), `custom_words_hide_comments` off*, `custom_words_hide_message_requests` off* |
| `content_preferences/` | Sensitive content `sensitive_content_control_v2`: 2 less, 1 standard*, 0 more |
| `hidden_feedback/` | "Hide like and share counts" `hidden_feedback_counts_enabled` off* |
| `archiving_and_downloading/` | `archiving_save_story_to_archive` off*. No download item; export is in Accounts Centre |
| `message_controls/` | `message_reachability_one_on_one_message`: `everyone`*, `people_i_may_know` (shown as followers), `nobody`. `message_reachability_group_message`: `everyone`*, `people_i_follow` |

### 7.3 Relay and REST pages (`/accounts/...`)

| Page | Controls | Write |
| --- | --- | --- |
| `edit/` | Photo (JPEG/PNG), Website (**disabled on web**), Bio, AI-generated profile off*, Gender, account suggestions on*, **Submit** | `POST /api/v1/web/accounts/edit/` form `biography, chaining_enabled, external_url, first_name, username` -> `{status}`, plus `usePolarisSetGenderMutation` `{input:{gender,custom_gender}}` every time. Toast "Profile saved." |
| `activity_status/` | On* | `PolarisActivityStatusSectionPresenceDisabledMutation` `{disabled:0|1}` (inverted) |
| `manually_approve_tags/` | Off* | `POST /api/v1/usertags/review_preference/` `enabled=0|1` |
| `accessibility/` | "Reduce motion" off* | `PolarisSettingsAccessibilitySectionMutation` `{input:{is_enabled,user_id}}` |
| `hide_custom_words/` | Comma-separated textarea, Submit, switch | Reads `/api/v1/accounts/get_comment_filter_keywords/`, `/api/v1/media/comment/filtering/get_filter_setting/`. Write not tested |
| `/language/preferences/` | Search, one checked row (English) | Not tested |
| `subscriptions/` | Empty | - |
| `manage_access/` | Website permissions: Active, Expired, Removed; empty | - |
| `account_type_and_tools/` | Leads to `convert_to_professional_account/`: Creator or Business, Next disabled until chosen. Stopped there | - |
| `/settings/help/account_status/` | Removed content, reach limits, feature limits | `PolarisAccountStatusRootQuery` (read) |

**Caution:** the profile write sends every field, including the username. Always echo the current values, or a name could be changed by accident.

### 7.4 Bloks pages

| Page | Content |
| --- | --- |
| `close_friends/` | Search and rows with "Toggle checkbox"; edits are silent to others |
| `blocked_accounts/`, `restricted_accounts/`, `muted_accounts/` | Lists, all empty here |
| `hide_story_and_live/` -> `hide_story_and_live_from/` | Search and checkbox list of followers |
| `comments/` | Allow from: Everyone, People you follow, Your followers, both, Off. "Allow GIF comments" on*, written as `server_params.are_gif_comments_disabled` (**inverted**) |
| `story_replies/` | Everyone*, People you follow, Off |
| `messages_and_story_replies/` | Index to message controls, story replies, activity status |
| `notifications/` -> `/push/web/settings/` | Pause, Messages only, From profiles you follow only (all off*). Then per-topic switches for your content, interactions, updates, orders and fundraisers (all on*) |
| `notifications/` -> `/emails/settings/` | Reminders, Product, News, Emails about shops, Cart, Feedback, Support (all on*) |
| `/settings/help/` | Help Center, scam protection, account status, privacy help, support requests, feedback |

The Bloks tree has obfuscated keys. **Recommendation:** drive these through the page DOM, or open the web page, instead of parsing the payload.

### 7.5 Outside the site

- **Accounts Centre** `accountscenter.instagram.com` (a different origin): Login and security (contact info, password, 2FA, passkey, sessions, Meta emails), Cross-profile experiences, Your information and permissions (birthday, export, search history, activity from other businesses, contacts, app connections), Ad preferences, Meta Pay, Subscriptions, Manage account. Index pages only; no sub-item was opened. Open it in a browser surface.
- **Supervision** goes to `familycenter.instagram.com`. Privacy Center and Meta Verified are also external.
- **No Favourites settings page:** `/accounts/favorites/` is "not available". So is `/accounts/calling/`.

## 8. Signed-out surfaces (incognito, no credentials typed)

| Surface | What it shows |
| --- | --- |
| `/` | Login form in place. `form#login_form`: `input[name=email]` (autocomplete `username webauthn`), `input[name=pass]` (`current-password`), "Log In" (`role=button`, **aria-disabled while empty**), "Forgot password?", "Log in with Facebook", "Create new account" |
| Empty submit | Not possible through the button, so no error is shown. Wrong-credential errors not tested |
| `/accounts/password/reset/` | "Find your account", one input, Continue, "Can't reset your password?" |
| `/accounts/emailsignup/` | Contact, password, birthday (month, day, year), name, username, Submit, "I already have an account". The order of the unlabelled inputs is Assumed |
| Protected routes (`/reels/`, `/accounts/edit/`, `/direct/inbox/`) | Redirect to `/accounts/login/?next=<url>` |
| `/explore/` | Did not redirect in a fetch; not viewed |
| Public profile | Header, highlights, 12 tiles, no more on scroll. A closable sign-up dialog appears. Tapping a tile gives a second dialog |
| Public post | Post, caption, some comments, author's other posts. Closable sign-up dialog. Like opens an action-specific prompt |

No cookie banner and no app-install nag appeared (both may depend on region or mobile UA). 2FA and challenge screens were not seen: **Assumed** to be separate pages after submit. Leave them visible to the person in the WebView and never automate them.

### Signed-in signal

| Signal | Signed in | Signed out |
| --- | --- | --- |
| `require('PolarisViewer').id` and `.data` | Viewer pk and object | `null` |
| `ds_user_id` cookie (readable by script) | Present | Absent |
| `CurrentUserInitialData.NON_FACEBOOK_USER_ID` | Set | `"0"` |
| `CurrentUserInitialData.USER_ID` | **`"0"`, do not use** | `"0"` |

The viewer id is embedded in a `script[type="application/json"]` under `require[0][3][0].__bbox.define[n][2].id` and `.data.id`. The index `n` varies, so match the entry holding both `data` and `id`. Recommended: `PolarisViewer.id`, with `ds_user_id` as the cheap check.

## 9. Not reached

- Story publishing, anything needing a mobile UA, long-form video, a scheduled post, Facebook/Threads sharing.
- Upload failure screens, cover selection, moving to or from private, professional conversion past the first step.
- Requests for archive, bulk delete, close friends, block, mute, custom words, language and notification switches.
- Report form, Accounts Centre sub-items, wrong-password, 2FA and challenge screens.

## 10. State left behind

- Live: one two-photo carousel and one short reel. The single photo post was deleted after testing.
- Settings toggled and restored, checked after reload: Reduce motion, Hide like and share counts, GIF comments, manual tag approval, who can mention, activity status, bio (empty again). The bio edits remain in Account history.
- No CAPTCHA, checkpoint or rate limit appeared.
