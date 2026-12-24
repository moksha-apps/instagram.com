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
| Explore `/explore/` | Only the bottom bar had rendered after 7 seconds. Not rechecked |
| Edit profile `/accounts/edit/` | Nothing had rendered after 7 seconds. It calls GET `/api/v1/accounts/edit/web_form_data/`. Not rechecked |

Messages use `wss://gateway.instagram.com/ws/lightspeed` on mobile as well. The socket also opens on other pages after a few seconds. `ws/streamcontroller` opens beside it.

## Creating on the mobile site

Create is a link with `href="#"`. It opens a menu with Post and Story. Choosing one opens a hidden file input.

| Choice | Input | Next page |
| --- | --- | --- |
| Post | `accept="image/jpeg"`, one file | `/create/style/`: Close, Next, 8 filter buttons in view, Expand, Rotate, and Filter and Edit tabs |
| Story | `accept="image/avif,image/jpeg,image/png"`, one file | `/create/story/`: Close, save, draw, text, "Add AI label", "Add to your story" |

A script supplied the test picture through `DataTransfer` and a `change` event, and both composers accepted it. A scripted click on Next in `/create/style/` did not move on. The page may need a trusted tap. The details page and the final share were not reached.

## Creating with the desktop user agent

At 1280 pixels the navigation item is labelled "Post". It opens a "Create new post" dialog. The file input takes several files: `image/avif,image/jpeg,image/png,image/heic,image/heif,video/mp4,video/quicktime`. Report 04 covers the rest of that flow.

The desktop page has `<meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=2, viewport-fit=cover">`. A desktop user agent alone therefore still lays out at phone width.

## What Moksha lacks today

1. No way for a context to ask for a desktop user agent, or for a page width other than the device's.
2. No way for a page module to read WebSocket messages. `net.tap` covers `fetch` and `XMLHttpRequest` only.

## Sign-in

The login page is `/accounts/login/`. After the password, Instagram showed a reCAPTCHA at `/auth_platform/recaptcha/`. Once a person completed it, Home opened with a "Save your login info" dialog with Save and Not now. The applet must hand the whole sign-in to the website and wait for proof of the account. It must not assume that a correct password signs the user in.

## Not checked

- The rate at which Instagram accepts pages from two user agents in one session.
- Notifications, settings, profiles, saved posts and search on the mobile site.
- Sending a comment, a message or a story from the mobile site.
- Moving from the mobile post composer to its details page.
