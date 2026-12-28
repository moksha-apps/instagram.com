# Instagram website behavior

The mobile and desktop observations below came from the same Android 17 WebView in December 2026. A narrow desktop layout gave different results from the mobile site. Check the user agent and viewport together. Treat these as integration observations. The [spec](../SPEC.md) owns scope.

| Need | Mobile user agent | Desktop user agent, 1280 wide |
| --- | --- | --- |
| Home, stories tray, reels | Works | Works |
| Comments | Works, on its own page `/p/<code>/comments/` | Works as a dialog |
| Inbox and chat | Works at full width, with Back | Works |
| Photo post | One photo, `/create/style/` | Works |
| Carousel, video, reel | **Not offered** | Works |
| Photo story | Works, `/create/story/` | **Not offered**, the route redirects home |
| Video story | **Not offered** | **Not offered** |

## Pages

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

## Contexts and ownership

Only `https://www.instagram.com` supplies applet data. Mobile `main` starts at Home. Desktop `desk` starts at `/accounts/edit/` when needed. Check the current route after in-page navigation, particularly when a reel rewrites the address. A cookie mismatch can invalidate a viewer. Only fresh, matching proof authorizes private content or actions in the two contexts. Offline, keep already loaded content within that boundary and refuse writes.

## Posts, stories and collections

- A collection can omit fields present in the feed. Merge by post identity without replacing a complete record with a partial one. Read the permalink to fill gaps. Search can return people, tags, places and audio. Keep each result tied to its own destination.
- The website can round a parent comment ID and publish a reply at the top level. Check the returned parent before describing it as a reply. Compare the actual comment, author and timestamp before acting on ambiguous text.
- The site can advance a photo after five seconds. Leave the website viewer once the displayed slide is marked seen. Bind replies and deletion to that exact slide. The website exposes insights without a viewer list.

## Direct and uploads

Mobile chat accepts photos. Desktop handles other attachments, including recorded audio. Offer edited files through `Session.offerFiles` on a supported browser and confirm each upload and delivery separately. An interrupted batch can have delivered only part of its contents. Match GIF and sticker tiles by image filename and songs by title as well as artwork.

Use desktop for inbox actions, pinning or deleting chats and scheduling. Muting from chat details uses mobile. Message requests and unfamiliar messages open the site. Forwarding to self did not prove delivery to an accepted chat.

The mobile photo composer accepted one JPEG. The desktop composer offered multiple files and video at 1280 pixels. A single video can have a cover. The site did not offer video tagging or changing tags and slides after publication. Read captions back before sharing. The carousel and composer both have a Next button.

## Recovery

A matching website reply confirms a change. Reconcile receipts for both navigation and writes, including pending desktop receipts when that context reopens. An uncertain upload or send needs a visible warning. Never repeat it automatically. Passwords, challenges, reports and sensitive account settings stay on the visible site.
