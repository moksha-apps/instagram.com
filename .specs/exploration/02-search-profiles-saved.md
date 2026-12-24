# 02. Explore, search, profiles, follow lists, edit profile, saved

Everything here is **Observed** on the web app unless it is marked **Assumed**. Items not reached are in [section 12](#12-not-reached-or-unresolved). Desktop means 1280x900 and phone means 412x915. The user agent stayed desktop at both widths. The browser tab was hidden during the work, so timings are upper bounds, not performance figures.

Conventions: GraphQL calls are POST `/api/graphql` and are listed by friendly name. `<own>` is the signed-in username, `<user>` any other. Shapes are types only.

## 0. Shared facts

| Topic | Fact |
| --- | --- |
| Identity | User: `pk`. Media: `id`/`pk` for writes, `code` for routes. Collection: `collection_id`. Highlight: `id`. |
| First load | Explore and location data are embedded in `<script type="application/json">` (`adp_<Query>RelayPreloader`). Profile data is **not** in the initial HTML; it is fetched straight after load. |
| Paging | Three styles exist: Relay `page_info{end_cursor,has_next_page}`, REST `next_max_id`, and Explore's own `next_max_id`/`max_id` pair. |
| Page sizes | 12 for profile grids, follow lists and saved; 24 for keyword results. |
| Phone layout | Bottom bar, left to right: Home `/`, Search `/explore/`, Reels `/reels/`, New post (`#`), Messages `/direct/inbox/`, own profile. A floating 56 px Messages button also sits bottom right on profile pages. |
| Checks and limits | No CAPTCHA, checkpoint or rate limit appeared. |

## 1. Explore `/explore/`

Reached from the Search icon in the navigation. It is a page.

**Layout**

| | Desktop | Phone |
| --- | --- | --- |
| Search box | Top of page | 380x36 at the top, 16 px margins |
| Grid | 3 columns, 3:4 cells, about 315x420 | 3 columns, 137x182, 1 px gaps, starts 68 px down |

- Badges, top right: "Reel" or "Carousel". A single photo has none.
- Loading: grey cell placeholders and a progress bar at the bottom.
- No topic chips are shown, although the response carries `clusters` (one entry) and `interests`.
- The grid is virtualised: 38 to 41 links stayed in the DOM while more pages loaded.

**Data**

| | First page | Next pages |
| --- | --- | --- |
| Source | Embedded. The payload under `...__bbox.result.response` is a **JSON string** and must be parsed again | GET `/api/v1/discover/topical_explore/?is_nonpersonalized_explore=false&is_prefetch=false&max_id=<cursor>` |
| Sections seen | 4 x `one_by_two_left/right` | 6 x `dynamic_grid` |
| Media path | `layout_content.one_by_two_item.clips.items[].media` and `fill_items[].media` | `layout_content.medias[].media` (3 each) |

- Top level: `sectional_items, rank_token, more_available, auto_load_more_enabled, next_max_id, max_id, session_paging_token, clusters, interests`. `next_max_id` and `max_id` differ.
- A page is about **1.2 MB**. Reduce it to the needed fields before it crosses the bridge.
- Web draws uniform cells whatever the section type. `explore_item_info` (columns, `aspect_ratio` 2.25, `autoplay:true`) supports a mosaic with autoplaying tall cells, which the phone app can offer.

**Media fields to keep**: `pk, id, code, media_type` (1 photo, 2 video, 8 carousel), `product_type` (`feed`, `clips`, `carousel_container`), `image_versions2.candidates[]` (portrait 640, 480, 320 and 240 wide; squares 640 to 150), `video_versions[]` (types 101/102/103), `video_dash_manifest, has_audio, video_duration, original_width, original_height, carousel_media, carousel_media_count, like_count, has_liked, comment_count, play_count, caption.text, taken_at, like_and_view_counts_disabled, can_viewer_save, can_viewer_reshare`, and `user{pk, username, full_name, is_verified, is_private, profile_pic_url, friendship_status}`.

**Opening an item.** Grid links are always `/p/<code>/`, but the result depends on type:

| Type | Result |
| --- | --- |
| Reel | Full viewer at `/reels/<code>/`, not a dialog. More reels: `PolarisImmersiveFeedPostModalChainedClipsQuery` `{data:{chaining_media_id,container_module,should_refetch_chaining_media},first}` |
| Photo, carousel | Dialog at `/p/<code>/` with Previous post, Next post, Follow, More options, Like, Comment, Repost, Share Post, Save. Post: `PolarisPostActionLoadPostQueryShortcodeQuery` `{shortcode}`. Comments: GET `/api/v1/media/<id>/comments/` |

Back returns to `/explore/` with the scroll position kept.

## 2. Search

| | Desktop | Phone |
| --- | --- | --- |
| Where | Opens inside `/explore/`, URL unchanged | Focusing the box moves to **`/explore/search/`** |
| Leaving | Back button beside the box | Browser Back (**Assumed**); no "Cancel" text is shown |

**Recents.** Heading "Recent", "Clear all", then rows: avatar, username, Verified, full name, "Close" icon.

- Data: `PolarisSearchNullStateQuery` (no variables) -> `xig_recent_searches.recent_searches[].user{pk, username, full_name, is_verified, profile_pic_url, unseen_count}`.

| Action | Request | Behaviour |
| --- | --- | --- |
| Open a result or recent | `usePolarisRegisterInRecentSearchesMutation` `{entity_id, entity_type}` | Adds to recents, then opens the profile |
| Remove one | `PolarisSearchNullStateSectionDismissItemMutation` `{input:{user:[id], hashtag:[], place:[], section, actor_id, client_mutation_id}}` | Row goes at once, no confirmation, no navigation |
| Clear all | Not captured | Dialog "Clear search history?" with Clear all / Not now. Warns that it cannot be undone |

**Typeahead.** Input `aria-label="Search input"`, clear control "Clear the search box".

- `PolarisSearchBoxRefetchableQuery` `{data:{context:"blended", include_reel:"true", query, rank_token, search_session_id, search_surface:"web_top_search"}, hasQuery}` -> `xdt_api__v1__fbsearch__topsearch_connection{users[], hashtags[], places[], rank_token}`.
- Users carry `search_social_context`. Hashtags carry `id, name, media_count, search_result_subtitle`.
- Debounce: eight keystrokes 90 ms apart gave one request, about 700 to 800 ms after the last. Enter does nothing.

| Query | Result |
| --- | --- |
| Plain word | 5 accounts only |
| Starts with `#` | 5 hashtags |
| City name | 5 accounts, 0 places |
| Nonsense | "No results found." |

Place rows never appeared. A network-error state was not produced.

## 3. Keyword, hashtag, location, audio

**Keyword `/explore/search/keyword/?q=`**
- Heading and a 3-column 3:4 grid, 24 links at first. The first page is not embedded.
- Next: `PolarisKeywordSearchExplorePageRelayPaginationQuery` `{after, first:24, query, search_session_id, serp_session_id}` -> `xdt_fbsearch__top_serp_graphql.edges[].node.items[]` (each edge is a **row** of items) and `page_info`.

**Hashtag `/explore/tags/<tag>/`** redirects to `/explore/search/keyword/?q=%23<tag>`. "More" opens a dialog with only "Report". There is no follow-hashtag control.

**Location `/explore/locations/<id>/<slug>/`**
- Header: map marker, "View Map Info" (did nothing visible), name, category, post count, price level.
- Tabs: Top, Recent (`/recent/`), In the area (`/nearby/`).
- `PolarisExploreLocationsContainerQuery` (embedded) -> `xdt_location_get_web_info.native_location_data.location_info{name, phone, category, media_count, price_range, lat, lng, slug, location_id, location_address, location_city, location_zip, hours}`.
- `PolarisLocationPageTabContentQuery` (embedded for Top, fetched for Recent) -> `xdt_location_get_web_info_tab.edges[].node`, `page_info`.
- Next: `PolarisLocationPageTabContentQuery_connection` `{after, first:12, location_id, page_size_override:6, tab:"ranked"}`; 15 edges came back.
- Grid links are `/<user>/p/<code>/`. The phone app can open the coordinates in a maps app.

**Audio `/reels/audio/<id>/`** is linked from the reels viewer. For the one audio tried, the title was right but the body stayed blank, both by click and by direct load, and no query was captured. Do not rely on this page.

## 4. Profile `/<user>/`

### 4.1 Header

Order for another user: avatar, username, Options, counts, bio (expandable), link button, Threads link, mutual followers, Follow, Message, Similar accounts, highlights, tabs.

| Phone detail | Value |
| --- | --- |
| Top bar | Back at the left. On the own profile: settings link at the left, username in the centre, Threads at the right |
| Avatar | 77 px, left; name, Options and counts to its right |
| Actions | Follow and Message share a row, 32 px high, with a 32 px Similar accounts button |
| Highlights | 65 px columns, 56 px circles, horizontal scroll |
| Tabs | Icons, 44 px high; grid cells 136x182 |

The counts shown at phone width included followers and following only among the controls; the posts count is not a control.

**Queries on open**

| Query | Variables | Gives |
| --- | --- | --- |
| `PolarisProfilePageContentQuery` | `id, enable_integrity_filters` | `user` (below) and `viewer.user`. The id comes from the route definition (**Assumed**) |
| `PolarisProfilePostsQuery` | see 4.3 | First posts |
| `PolarisProfileStoryHighlightsTrayContentQuery` | `user_id, first` | `highlights.edges[].node{id, title, cover_media.cropped_image_version.url}` |
| `PolarisProfileNoteBubbleQuery` | `user_id` | Note |
| `PolarisProfileSuggestedUsersWithPreloadableQuery` | `module, target_id` | `xdt_api__v1__discover__chaining.users[]` |
| `PolarisProfileDirectOrPartnershipInboxMessageEligibilityQuery` | | Whether Message is offered (**Assumed** from its name) |
| `PolarisSchoolPartnerProfileBadgeQuery` | `igid` | Badge |
| `PolarisProfilePicEditRemindersQuery`, `PolarisProfileOwnOptionsContextMenuQuery` | own only | Own-profile extras |

**`user` fields**: `pk, username, full_name, pronouns, biography, biography_with_entities.entities, bio_links[]{title, url, lynx_url, link_type, is_pinned, image_url}, external_url, external_lynx_url, category, should_show_category, follower_count, following_count, media_count, total_clips_count, is_verified, is_private, is_business, is_professional_account, account_type, mutual_followers_count, profile_context_links_with_user_ids, profile_context_facepile_users, show_text_post_app_badge, text_post_app_badge_label, profile_pic_url, hd_profile_pic_url_info.url, latest_reel_media, has_chaining, remove_message_entrypoint, address_street, city_name, zip`, and `friendship_status{following, followed_by, blocking, outgoing_request, incoming_request, is_restricted, is_bestie, is_feed_favorite, muting, is_muting_reel}`.

**Header behaviour**
- Avatar opens `/stories/<user>/` when a story is live. Otherwise it links to the same profile. **Web has no profile-photo viewer**; the phone app can build one from `hd_profile_pic_url_info`.
- Several links: a button reading "<site> and N more" opens a "Links" dialog. Links go through `l.instagram.com`.
- Highlights: `aria-label="View <title> highlight"`, route `/stories/highlights/<id>/`. Desktop adds arrow buttons.
- Message is missing on some small accounts. On desktop it opens a docked chat over the profile with no URL change: POST `/api/v1/direct_v2/create_group_thread/` (`recipient_users`), then the `IGDChatTabs...` queries.
- Similar accounts expands a "Suggested for you" carousel from data already loaded. "See all" opens a dialog of 30 rows with Follow.

### 4.2 Account variants

| Variant | Differences |
| --- | --- |
| Public | As above |
| Verified brand | Badge, several links, and a fifth **"Feature"** tab at `/<user>/video/` for long videos |
| Private, not followed | Same header and counts, Follow, no Message, **no tabs**. "This profile is private / Follow to see their photos and videos." and suggestions. `is_private:true`; the posts connection is empty although `media_count` is set. Tapping followers does nothing and sends nothing |
| Missing | Title "Page not found • Instagram" and an unavailable message linking home |
| Own | Note bubble, "Change profile photo", Options, counts, Edit profile `/accounts/edit/`, View archive `/archive/stories/`, "New" highlight. Tabs Posts, Reels, Saved, Reposts, Tagged. Reels appeared only once a reel existed |

### 4.3 Tabs

Phone tab order on the brand account: Posts, Reels, Feature, Reposts (icon has no label; position inferred), Tagged.

| Tab | Route | Query | Path |
| --- | --- | --- | --- |
| Posts | `/<user>/` | `PolarisProfilePostsQuery`, then `PolarisProfilePostsTabContentQuery_connection` `{after, first:12, data:{count:12, ...}, username}` | `xdt_api__v1__feed__user_timeline_graphql_connection` |
| Reels | `/<user>/reels/` | `PolarisProfileReelsTabContentQuery` `{data:{include_feed_video, page_size, target_user_id}, user_id}` | `fetch__XDTUserDict.clips_connection.edges[].node.media` (12, `play_count`, `clips_tab_pinned_user_ids`) |
| Feature | `/<user>/video/` | `PolarisProfileLongformTabContentQuery` `{enable_longform_list, user_id}` | Rows: title, duration, views, age; open `/<user>/reel/<code>/` |
| Reposts | `/<user>/reposts/` | `PolarisProfileRepostsTabContentWWWQuery` `{user_id}` | `fetch__XDTUserDict.user_reposts_timeline{repost_grid_items[].media, repost_more_available, repost_next_max_id}` |
| Tagged | `/<user>/tagged/` | `PolarisProfileTaggedTabContentQuery` `{count, user_id}` | `xdt_api__v1__usertags__user_id__feed_connection` (12) |

- Grid badges: "Pinned post icon", "Carousel", "Clip". Pinned posts carry the profile's id in `timeline_pinned_user_ids`.
- A grid link can carry a **collaborator's** username, so key on `code`.
- Oddity: on the brand account the Reels tab stayed empty and sent no reels query, twice, with no error text.

### 4.4 Options menus

| Menu item (other user) | What happens |
| --- | --- |
| Block | Dialog "Block <user>?" with an explanation, Block / Cancel. Not confirmed, request unknown |
| Restrict | See section 5. Confirmation was not checked from this menu |
| Report | Dialog "Why are you reporting this profile?": "Report Post, Message or Comment" or "Report profile" (`PolarisFRXReportModalFetaSupervisionQuery`). Went no further |
| Share this profile | Share dialog with "Copy link". About ten GETs to `/api/v1/third_party_sharing/<user>/get_profile_to_share_url/`, one per target. The phone app can use the Android share sheet |
| About this account | Dialog with shared-follower count and verified badge. No GraphQL seen |

Own menu on desktop: Apps and websites, QR code, Notifications, Settings and privacy, Meta Verified, Supervision, Login activity, Log Out. On the phone, Options is a link to `/accounts/settings/?entrypoint=profile` instead.

**QR code `/qr/`**: Close, about eight unlabelled buttons (style choices, **Assumed**), "Download QR code".

### 4.5 New highlight

"New" -> dialog "New Highlight" with "Highlight Name" -> Next -> "Stories" picker (Back, Close, Next). Source: GET `/api/v1/archive/reel/day_shells/`. The archive was empty, so creating and editing were not reached.

## 5. Follow and the "Following" dialog

| Action | Request | Result and confirmation |
| --- | --- | --- |
| Follow | `usePolarisFollowMutation` `{target_user_id, container_module:"profile", nav_chain}` | `xdt_create_friendship.friendship_status`. Not optimistic: no change at 300 ms |
| Follow a private account | Same | `outgoing_request`; button "Requested" |
| Cancel request | `usePolarisUnfollowMutation` | Dialog warns you would have to request again; Unfollow / Cancel |
| Unfollow a public account | `usePolarisUnfollowMutation` -> `xdt_destroy_friendship` | **No confirmation** |
| Close friends | `usePolarisSetBestiesMutation` `{add, remove, source:"profile"}` | `xdt_set_besties[].friendship_status.is_bestie` |
| Favourites | `usePolarisUpdateFeedFavoritesMutation` `{input:{add, remove, source}}` | A second click sent `add` again rather than `remove` |
| Mute posts | `usePolarisMutePostsMutation` / `usePolarisUnmutePostsMutation` `{target_posts_author_id}` | Sent only on Save; the panel stays open |
| Restrict | `usePolarisRestrictMutation` / `usePolarisUnrestrictMutation` `{target_user_ids:[]}` | Fires at once despite the chevron. The main button becomes "Unrestrict" after a lag |

- "Following" dialog order: Close, Add to close friends list, Add to favorites, Mute (chevron), Restrict (chevron), Unfollow.
- Mute panel: Back, Close, Posts checkbox, Stories checkbox, Save. The story-mute request was not captured.
- Recommendation: update optimistically, roll back on failure, and take `friendship_status` in the response as proof.

## 6. Followers and following

- Dialog on desktop; on the phone it covers the whole viewport. The URL stays `/<user>/` for both lists, so the applet needs its own history entry.
- Elements: Close, title, Search, rows (avatar, username, full name, verified, button). There is no hashtags tab.

| Need | Request |
| --- | --- |
| List | GET `/api/v1/friendships/<id>/followers/?count=12&search_surface=follow_list_page` or `/following/?count=12`, then `&max_id=<next_max_id>` |
| Search | Same path with `?query=`. Empty: "No results found." |
| Button states | POST `/api/v1/friendships/show_many/` `user_ids` -> `friendship_statuses{<id>}` |
| Mutuals | Route `/<user>/followers/mutualOnly` (URL does change). GET `/api/v1/friendships/<id>/mutual_followers/`. "See all followers" goes to `/<user>/followers/mutualFirst` |

- Response: `users[]{pk, username, full_name, is_verified, is_private, profile_pic_url, latest_reel_media, is_favorite}, has_more, next_max_id, page_size, big_list, should_limit_list_of_followers, hidden_following_account_count`.
- Large verified account: `should_limit_list_of_followers:true`, 50 users, `has_more:false`, and a notice under the title that starts "Only <account>" (the rest was not captured; **Assumed** to say that only the owner sees the full list). Show a notice instead of an endless spinner.
- Own followers have "Remove" per row and suggestions (`PolarisUserActionLoadSULV2Query`). Remove opens "Remove follower?", says the person is not told, and offers Remove / Cancel. Nothing is sent before confirming. Not confirmed.

## 7. Suggested people `/explore/people/`

Heading "Suggested", 10 rows with avatar, username, full name, a reason and Follow. Also reached from Home's "See all".

- `PolarisSuggestedUserListQuery` `{data:{max_id, max_number_to_display, module, paginate}, showMutualFollowersContext}` -> `ayml.groups[].items[]{user{pk, username, full_name, profile_pic_url, is_verified, friendship_status}, uuid, social_context, social_context_facepile_users}`.
- Scrolling loaded no more. There is no dismiss control and no `is_private` in the data.

## 8. Edit profile `/accounts/edit/`

On the phone the settings menu text is also in the document beside the form; whether it is visible was not checked.

| Field | Behaviour |
| --- | --- |
| Photo | "Change photo" -> Upload photo, Remove Current Photo, Cancel. File inputs accept JPEG and PNG |
| Website | **Disabled.** The page says links can only be edited in the mobile app |
| Bio | Limit **150**. The field accepts more text; the counter reads "160 / 150" and Submit stays disabled |
| Gender | Dialog: Female, Male, Custom, Prefer not to say |
| Switches | "AI-generated profile", "Show account suggestions on profiles" |
| Submit | Disabled until something changes |

- Name, username and pronouns are not on this form.
- Leaving after an edit triggers the browser's unsaved-changes prompt, even when the text was put back. The applet should compare values before warning.
- Nothing was submitted, so the save, photo upload and photo removal requests are unknown.

## 9. Saved

### 9.1 Saving

| Action | Request | Proof |
| --- | --- | --- |
| Save | `PolarisAPISavePostMutation` `{input:{media_id, actor_id}}` | `xig_media_save.media.id` |
| Unsave | `PolarisAPIUnsavePostMutation`, same input | Icon label returns from "Remove" to "Save" |

The icon has two nested buttons; only the inner one acts.

**Save to a collection is hover-only on web.** Hovering a saved icon loads `PolarisSavedCollectionPickerQuery` `{first}` -> `viewer.media_collections.edges[].node{collection_id, collection_name}` and shows a "Collections" popover with "Add collection" and one row per collection. No popover appears when there are no collections. A row sends `usePolarisMediaSaveToCollectionAddMediaMutation` `{input:{collection_id, media_id, actor_id}}` and closes the popover. A phone needs a long press or a sheet.

### 9.2 Collections list `/<own>/saved/`

- "Only you can see what you've saved" and "+ New Collection". Square cards (300 px on desktop). "All posts" uses a 2x2 cover; an empty collection is a plain gradient.
- It can take over 10 s to render. At phone width no cards had appeared after 16 s, so phone card sizes were not measured.
- `PolarisProfileSavedTabContentQuery_connection` `{after, first:12, collection_types:["ALL_MEDIA_AUTO_COLLECTION","PLAYLIST_AUTO_COLLECTION","MEDIA","AUDIO_AUTO_COLLECTION"]}` -> `viewer.collections_unified_with_auto_collections.edges[].node{collection_id, collection_name, cover_media_list, cover_audio_list, collection_media_count}`.

### 9.3 Inside a collection

| Page | Route | Data |
| --- | --- | --- |
| All posts | `/<own>/saved/all-posts/` | GET `/api/v1/feed/saved/posts/` -> `items[].media, num_results, more_available, auto_load_more_enabled` |
| Collection | `/<own>/saved/<slug>/<id>/` | `PolarisSavedCollectionPageWWWQuery` `{collection_id, after, first:12}` -> `fetch__MediaCollection{name, media.edges, media.page_info}`; paging uses the `_connection` form |

Both show a Back link and a 3-column 3:4 grid with type badges. There is no bulk select. An empty collection shows "Start Saving" and "Add to collection".

### 9.4 Managing collections

| Action | Flow | Request |
| --- | --- | --- |
| Create | Name (0/300, Next disabled when empty) -> picker of saved posts -> Done. Choosing nothing makes an empty collection | `PolarisAPICreateCollectionMutation` `{input:{name, added_media_ids}}` -> `xig_media_collection_create.collection{id, name, media_count}` |
| Rename | Edit options -> Edit collection. The slug changes, the id does not | `PolarisAPIEditCollectionMutation` `{input:{collection_id, name}}` |
| Add posts | Edit options -> Add from saved -> pick -> Done | `PolarisAPIEditCollectionAddMediaMutation` `{input:{collection_id, media_id, actor_id}}`, then a refetch |
| Delete | Dialog "Delete collection?" Delete / Cancel. Posts stay saved | `PolarisAPIDeleteCollectionMutation` `{input:{collection_id, actor_id}}` -> `xig_media_collection_delete.did_delete` |

After deletion the web list still showed the deleted collection under its old name until a reload. The applet must update its own cache after rename and delete.

## 10. Interaction summary

- No swipe gestures were tested. Tabs, highlights and lists were driven by clicks.
- Grids load more on scroll. Explore is confirmed virtualised; the others were not measured.
- Only save-to-collection was found to depend on hover.

## 11. Where the phone app can do better

1. Optimistic follow, with rollback.
2. Profile-photo viewer.
3. Save-to-collection by long press.
4. Real screens for followers and following, so Back works.
5. Swipe between profile tabs, each keeping its scroll position.
6. Android share sheet and maps.
7. Trimmed Explore payloads and image candidates chosen by cell width (a 240 or 320 px image suits a 3-column cell, depending on density).

## 12. Not reached or unresolved

| Item | Reason |
| --- | --- |
| Follow requests received | Not opened; none were seen on this account |
| Highlight create and edit requests | Story archive was empty |
| Block, report, remove follower, clear history requests | Stopped before confirming |
| Edit profile and photo requests | Not submitted |
| Removing a post from one collection; unsaving a post that is in a collection | No control found for the first; the second was not tested |
| Story mute request | Not sent |
| Audio page | Blank for the one id tried |
| Place results in typeahead | Never returned |
| Hidden following list | `hidden_following_account_count` exists, but no case was found |
| Phone width: private profile, keyword, location, collection pages | Not checked |
| Network-error states | Not produced |

## 13. State left on the account

- Undone: test follows, the private follow request, restrict, mute, close friends, favourites, saves, both test collections, and one recent-search entry.
- After the follow tests, every `friendship_status` flag read false on a fresh load. The cancelled private request was seen back at "Follow" but not rechecked after a reload.
- An empty chat with the official brand account may exist from pressing Message. Nothing was sent.
- Another collection and six saved posts were not made in this work and were left alone.
