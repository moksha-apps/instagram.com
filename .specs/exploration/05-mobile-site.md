# 05. The signed-in mobile site inside the applet

Observed on 24 December 2026 in the starter applet on an Android 17 emulator. The hidden page was WebView 145 with its default mobile user agent, 411x816 CSS pixels. The desktop rows used the same WebView with a desktop user agent and a 1280x900 viewport, both set through the debugger. Nothing was published during these checks.

## Result

The mobile site covers reading, comments, messages and photo stories at phone width. The faults that reports 01, 03 and 04 describe at 412 pixels came from a desktop user agent in a narrow window. They do not appear with the mobile user agent. The mobile composer takes one photo and no video, so carousels, video posts and reels need the desktop composer.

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

## Load times

Time from the start of a full page load until at least five controls were on the page. One run each, on a busy computer with software graphics, so a phone may differ.

| Page | Seconds |
| --- | --- |
| Settings | 5.2 |
| Notifications | 7.9 |
| Explore | 9.6 |
| Own profile | 10.6 |
| Edit profile | 19.7 |

Avoid full loads after the first one. Move within the loaded page, and show stored or already received content at once. Every full load except Explore also fetched the Home feed and stories in the background.

Messages use `wss://gateway.instagram.com/ws/lightspeed` on mobile as well. The socket also opens on other pages after a few seconds. `ws/streamcontroller` opens beside it.

## Creating on the mobile site

Create is a link with `href="#"`. It opens a menu with Post and Story. Choosing one opens a hidden file input.

| Choice | Input | Next page |
| --- | --- | --- |
| Post | `accept="image/jpeg"`, one file | `/create/style/`: Close, Next, 8 filter buttons in view, Expand, Rotate, and Filter and Edit tabs |
| Story | `accept="image/avif,image/jpeg,image/png"`, one file | `/create/story/`: Close, save, draw, text, "Add AI label", "Add to your story" |

A script supplied the test picture through `DataTransfer` and a `change` event, and both composers accepted it. A scripted click on Next in `/create/style/` did not move on. A trusted tap does, as described under "Writing from the mobile site".

## Creating with the desktop user agent

At 1280 pixels the navigation item is labelled "Post". It opens a "Create new post" dialog. The file input takes several files: `image/avif,image/jpeg,image/png,image/heic,image/heif,video/mp4,video/quicktime`. Report 04 covers the rest of that flow.

The desktop page has `<meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=2, viewport-fit=cover">`. A desktop user agent alone therefore still lays out at phone width.

## What Moksha lacks today

1. No way for a context to ask for a desktop user agent, or for a page width other than the device's.
2. No way for a page module to read WebSocket messages. `net.tap` covers `fetch` and `XMLHttpRequest` only.

## Sign-in

The login page is `/accounts/login/`. After the password, Instagram showed a reCAPTCHA at `/auth_platform/recaptcha/`. Once a person completed it, Home opened with a "Save your login info" dialog with Save and Not now. The applet must hand the whole sign-in to the website and wait for proof of the account. It must not assume that a correct password signs the user in.

## In-page moves

One run on the same emulator. The move was `history.pushState` followed by a `popstate` event, which is what `Session.openPath` does. No move loaded a document.

| Move to | Main content changed after (s) | Named query |
| --- | --- | --- |
| Profile | 3.4 | `PolarisProfilePageContentQuery` |
| Post | 1.6 | none of note |
| Comments | 1.4 | `PolarisPostCommentsContainerQuery`, `PolarisMobileAllCommentsPageQuery` |
| Explore | 1.4 | none, already in the page's store |
| Reels | 5.0 | `PolarisClipsHomeRootQuery`, `PolarisClipsTabRootPaginationQuery` |
| Activity | 1.9 | `PolarisActivityFeedStoriesViewQuery` |
| Home | 2.0 | none, already in the page's store |
| Inbox | not measured | `PolarisDirectInboxMobileQuery`; the page has no `<main>` |

`history.back()` returned to the post. `/reels/` rewrites its address on arrival. Both gateway sockets belong to the page, not to a worker, and every frame seen was binary.

## Writing from the mobile site

One run each, with trusted touches and trusted text insertion.

| Action | Result |
| --- | --- |
| Comment on `/p/<code>/comments/` | `PolarisPostCommentInputRevampedMutation` answered 200 with `xig_comment_create`. The row showed and the field cleared after 2.7 s |
| Photo to `/create/style/` | 1.1 s |
| Next, with a trusted tap | Uploads to `/rupload_igphoto/`, then `/create/details/` after 8.6 s. Offers caption, location, people and AI label |
| Share | `POST /api/v1/media/configure/` answered 200 with `media`, `upload_id` and `status: ok`. The page returned Home after 5.6 s |
| Photo to `/create/story/` | 1.2 s |
| Add to your story | `/rupload_igphoto/`, then `POST /api/v1/web/create/configure_to_story/`. The page left the composer after 16.8 s and asked for the tray again |

- The script's caption did not reach the page, and the post went out without it. Read typed text back before submitting.
- An in-page visit to the own profile still showed the old grid after publishing. A full load showed the new post.
- "Next" is also the name of the feed carousel's arrow. Check the route and container, not only the label.

## Not checked

- The rate at which Instagram accepts pages from two user agents in one session.
- Other people's profiles, saved posts and search on the mobile site.
- Sending a message from the mobile site.
- Any incoming message.
