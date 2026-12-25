# Instagram for Android

## Goals and exclusions

Use native Kotlin screens for feeds, posts, reels, stories, comments, search, profiles, Direct, creation and settings. Choose "Share later" for a post or reel. In Settings, open "Planned posts" to change the time or caption, share now or delete. Instagram handles publication.

Keep sign-in, challenges, account changes and controls such as blocking and answering message requests on the visible website. There is no separate backend.

## Origins and navigation

The only allowed origin is `https://www.instagram.com`. The `main` page opens at `/`. The applet opens `desk` at `/accounts/edit/` on demand for desktop controls such as scheduling, collections and video attachments. It closes the page after use.

The native visit stack starts at `home`. It handles profiles, posts, hashtag searches and chats. Other HTTPS links open through `openLink`. `WebPage` serializes moves and actions on the mobile page. After an action it returns to the latest destination the screen requested.

## Ownership and effects

The page adapter reads the document, responses and live chat events. It publishes private feeds for the verified viewer. The session cookie can flag a mismatch. The desktop viewer must match the mobile viewer. Kotlin owns navigation, media playback and editing.

Website commands act on the signed-in account. The applet journals submission identifiers per account and checks receipts after interruption. Never repeat an uncertain send. While offline, keep the loaded page and refuse website actions.

## Checks and gaps

One account on one emulator covered the main feeds, posts, reels, stories, comments, self-chat, composer, scheduling, settings, offline behavior, both themes and `moksha-light-theme`. Standalone ran signed in. Lite reached the login form only.

Still unchecked are incoming messages and requests, media and forwarding to others, story replies, follow requests and account switching. No physical phone, hardware frame-rate measurement, shell or provider device suite, or run against the combined platform branch. There are no automated applet tests.

The desktop page roughly doubles memory use while open. Instagram rounds the parent comment ID, so most replies appear as ordinary comments. On an offline cold start, the platform's unreachable-site bar ignores the theme.
