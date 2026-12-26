# Instagram for Android

## Goals and exclusions

Use native Kotlin screens for feeds, posts, reels, stories, comments, search, profiles, Direct, creation and settings. Choose "Share later" for a post or reel. In Settings, open "Planned posts" to change the time or caption, share now or delete. Instagram handles publication.

There is no separate backend. Pages with pull to refresh accept the gesture even when empty.

- On Home, choose favorites or hide a suggestion with "Not interested". Undo restores the post. You can snooze suggestions for 30 days.
- Translate captions and comments. See who liked a comment. Pin or unpin top-level comments on your own posts.
- Open an audio page to browse reels that use the sound and save or unsave it. Place pages show top posts, recent posts and nearby places.
- Mute posts and stories separately, restrict or block a person, or add them to favorites or close friends.
- In Direct, translate text, pin or unpin messages and change nicknames. Edit appears only for your own text messages less than 15 minutes old.
- Long press an inbox row to mark the chat unread, pin or unpin it, mute or unmute it, or delete it. Chat details also offer pinning, muting and deletion.

## What needs a second account

**Awaiting implementation.** The applet cannot forward messages or create and manage group chats. The inbox links to Instagram to start a group.

**Built but unverified.** Check incoming messages and reactions, sending media to someone else, story replies, the follow request list and other people's notes. Answering message requests and switching accounts both open Instagram and still need verification.

## Website by design

Instagram handles sign-in, challenges, reports, Accounts Centre, story insights and some Settings rows. Tap an unknown message type to open the chat on Instagram.

## Origins and navigation

The only allowed origin is `https://www.instagram.com`. The `main` page opens at `/`. The applet opens `desk` at `/accounts/edit/` on demand for desktop controls such as scheduling, collections and video attachments. The inbox menu uses this desktop page, as do pinning and deleting a chat in chat details. Muting in chat details uses the mobile page. The applet can keep the desktop page open between actions.

The native visit stack starts at `home`. It handles profiles, posts, hashtag searches and chats. Other HTTPS links open through `openLink`. `WebPage` serializes moves and actions on the mobile page. After an action it returns to the latest destination the screen requested.

## Ownership and effects

The page adapter reads the document, responses and live chat events. It publishes private feeds for the verified viewer. The session cookie can flag a mismatch. The desktop viewer must match the mobile viewer. Kotlin owns navigation, media playback and editing.

Website commands act on the signed-in account. The applet journals submission identifiers per account and checks receipts after interruption. Never repeat an uncertain send. While offline, keep the loaded page and refuse website actions.

## Checks and gaps

One account on one emulator covered the main feeds, posts, reels, stories, comments, self-chat, composer, scheduling, settings, offline behavior, both themes and `moksha-light-theme`. Standalone ran signed in. Lite reached the login form only.

The recorded checks do not cover a physical phone, hardware frame rates, the shell and provider device suites or a run against the combined platform branch. There are no automated applet tests.

The desktop page roughly doubles memory use while open. Instagram rounds the parent comment ID, so most replies appear as ordinary comments. On an offline cold start, the platform's unreachable-site bar ignores the theme.
