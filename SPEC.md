# Instagram on Android

Read posts, watch stories and reels, browse conversations and prepare something to share. The applet draws these screens with information from Instagram. For a supported action the applet operates Instagram’s own controls behind the screen. It can offer a separate website step if it cannot identify the target. An unconfirmed change stays in the account’s journal and never retries automatically.

The [screen and flow inventory](TODO.md) lists every proposed state, including those the applet cannot show. [Site behavior](docs/site.md) explains what the reader can establish from a page.

## Moving around

Home, Search, Reels, Messages and Profile keep separate positions. A tab with loaded rows can return without moving the website. Hidden tabs stop starting image loads. They can give up images under memory pressure while keeping their place. Selecting the current tab can close its detail pages or return to the top. Back dismisses the open choice or editor first, then returns through detail pages. Back at another tab's root returns to Home.

The selected tab shifts slightly and fades in over the previous page. Only the incoming page moves on ordinary tab changes. A detail page slides in as the previous page recedes. A menu opens near its control or rises as a sheet. Questions that could discard work wait for a separate answer. Back reverses the transition. A supported Back gesture previews the return. Cancelling settles the page back into place. Reduce motion makes page and sheet changes immediate. A short message can offer Undo for a local change such as hiding a post. The applet cannot undo an action taken inside Instagram.

Loading shapes give way to rows. A slow or failed read offers another attempt where possible. An empty list, a missing post, a private profile and a connection failure have different explanations. A page the reader no longer understands can still open on Instagram. There is no built-in updater. A failed image or player can leave the rest of the page readable.

## 1. Sign in and switch accounts

Welcome offers Instagram sign-in, accounts, appearance and Moksha Settings. Enter credentials and complete security checks on the visible website. Return to the applet for an account check and the first Home load. The optional notification sheet starts with messages, comments, mentions and followers selected. Likes start off. Not now dismisses the offer.

Hold Profile or open the account chooser to switch or add a sign-in. Manage accounts lists the saved entries. Drag a handle to reorder, release to save or cancel to restore the order. Move up and Move down offer the same choice without dragging. A switch can offer Undo. A pending operation can delay switching. Ask which account opens links can prompt for a choice. Otherwise a supported incoming link uses the current account. A damaged account list prevents adding, removing and reordering entries.

The applet hides private content immediately when it loses proof. During a check, the bars can remain visible while the content and actions are unavailable. A longer check shows neutral shapes. Retry checks again. An expired session leads back to sign-in. Offline access depends on current proof. A remembered name or a cached row cannot restore access. Messages and drafts require matching mobile and desktop identities.

Log out opens Instagram for the current account. Even Log out of all accounts proceeds one at a time. Signing out keeps local drafts. The first entry stays on the list. Open an added account before removing it. Removal asks separately about local history, drafts and unsent camera pictures. It leaves the Instagram account intact. The applet reports incomplete cleanup.

## 2. Home

Open the feed heading to choose For you, Following or Favorites. Empty Favorites offers a way to choose people. Instagram manages membership. If the applet already knows of 50 favorites, it asks you to remove one before adding another. Pull down to refresh. New posts waits above the feed for a tap. A reordered first page alone does not make an older post new. Reminders about unconfirmed actions have their own space in the Home header. Catch-up uses the three-day boundary or the end of available posts. The older-posts button continues reading.

The story row opens a story or starts one. Home also leads to creation and notifications. A ring on an avatar can lead to a story, while the author's name opens the profile. Post cards show the supplied authors, time, place, music, media, caption, tags and actions. Joint authors, suggestions, ads, AI labels, hidden totals and comments turned off change the card. Open the AI explanation or tagged people when available. Expand a caption and follow names, tags and links.

Swipe across an album to change pictures. Hold media for options. Tap a feed picture to open the post, then its picture for full screen. A single post waits for a press before loading more by that author. A private or blocked author can prevent that request. Back returns to the original list position. In full screen, tap a photo to hide or show controls, double tap or pinch to zoom, pan the enlarged photo and drag vertically to dismiss. A video tap controls playback.

## 3. Post actions

Tap the heart to like or unlike a post. Double tap to like and show a heart at the point of contact. A second double tap keeps the like. A bookmark tap saves to All posts or removes the post. Removing a post from known collections asks first. The heart and bookmark update immediately and revert if the action fails. Both need a single matching toolbar on the post page. If the result is uncertain, the applet reads the post again without repeating the tap. Check lets you review an unresolved result. The current state cannot tell which press changed it. Reviewed closes this one reminder and allows a new gesture. Opening a post or closing the question makes no further change. A reel that redirects elsewhere can require Instagram. Hold the bookmark to choose a collection on Instagram. Open a visible total for the list of likes. Confirm a plain repost. The confirmation offers Undo. The repost button also removes a repost when the toolbar identifies the action. To undo, the applet waits for the repost indicator and checks that the newly opened sheet identifies your repost. A plain Repost label alone cannot prove removal. Check an uncertain change before trying again. Adding a thought remains unavailable.

Share prepares the website search field before enabling Find people. Suggestions come from loaded conversations. Copy link and other Android apps remain separate choices. Choose one person and optionally add a message. Send names the selected account. A post with a message needs two confirmations. If either is missing, inspect the chat before sharing again. Check opens a unique matching one-person chat when available. Otherwise find the conversation in the inbox. For a story or several people, review the names and choose them again on Instagram. The embed option supplies code for a link where offered.

Options depend on the post. Hide one suggestion or an author locally, undo the choice or pause suggestions for 30 days. Instagram handles feedback, ad reasons, reporting, account details, favorites and muting. When the reason for a recommendation is absent, the explanation points back to the post. On your own post, review edits or open Instagram for pinning, archiving, deletion, counts, comments and insights. Instagram decides eligibility and shows results.

## 4. Links and the source post

A link to another site opens a browser page. Close it to see the host and link options. Reopen, retry a failure, copy or share the address, or open it in the phone browser. Expand or hide the source post and return to its discussion. The applet remembers the panel choice for this account. The panel cannot stay above the open website. A missing browser can leave Copy link as the fallback.

## 5. Stories and highlights

A story opens with progress, author and any available music, links and controls. Before the first slide is known there is no reply field. Media can still be loading after the cover appears. An eligible answer up to five minutes old can supply the cover under the same proof. The first video frame arrives separately. A missing, expired or refused story can stop the viewer. A slow load offers Try again.

Tap left or right to step, hold to pause, swipe sideways between groups or down to close. At the end of one person's ordinary story playback stops. Tap or swipe to visit the next person. A highlight can advance within the same person's highlights. Opening the site viewer can generate a seen request independently of how long the picture was visible. The applet cannot certify that Instagram counted a view.

When the previous picture stays visible during a change, slide actions wait. Close, pause, the avatar and navigation remain available. A refreshed answer can remove a sticker, a reply field or access to the story. Returning after a website visit, a Reels address change or leaving the applet requires a fresh slide request. A failed request offers another try.

Tap a link, place or mention to inspect it. Polls, questions and quizzes belong to Instagram. Swipe up or use the reply field when available. Only the first slide of a highlight can receive a reply here. Your own story uses link sharing. Sharing a highlight uses its whole address. Likes, replies, forwarding, mute and reports finish on Instagram. Owners can open Viewers, manage replies or delete on the site, save an eligible picture or prepare a post. No viewer total or native viewer list is inferred.

## 6. Comments

Open comments under a post or over a reel. The list distinguishes loading, an empty discussion, a failure and restricted writing. Pinned rows and reply groups appear when supplied. Expand replies, load more and choose For you, Most recent, Meta Verified or People you follow. These choices act on available rows. Translate can switch back to the original without naming its language. A GIF without a picture address appears as text.

Hold a visible comment for options or hold its heart to see who liked it when a count is available. Start a comment or select a reply target. Stop replying removes the inserted mention and keeps the remaining words. Post stays disabled while Instagram answers. A pending preview appears above the editor after both account checks. Returning within 30 seconds can reuse the last discussion while the same account proof holds. The applet finds the field again if Instagram replaces it while you type. Confirmation clears only the submitted text and displays the returned comment or refreshes the list. On reopening the same cached discussion, the applet includes up to 40 recent confirmed additions across the account. A new reading from Instagram supersedes them. An unresolved earlier comment on this post replaces Post with Check. Inspect the discussion before choosing Reviewed. This clears the reminder without sending or discarding the draft. A definite failure leaves the draft in place and offers Retry or Copy and open. An unknown outcome offers Check. A reply needs a row with an exact ID and a matching reply banner. Long IDs are eligible when the mobile form preserves every digit. If the form would round the number, it could publish at the top level. The editor offers Continue with a copy notice for those replies. Copy comment text or share an eligible comment link. Your own text offers Edit for 15 minutes. The post owner can pin top-level comments and remove comments. A comment heart works here when its row has an exact ID. The GIF chooser, editing, deletion, pinning, reporting, blocking and restriction use Instagram. A disabled composer explains the limit. A personal word filter can hide a row until revealed.

## 7. Reels, music and sound

Swipe vertically to change reels. The selected film plays when the swipe settles if autoplay permits it. Tap to pause or resume, hold for a temporary pause and use the sound control to listen. Friends requires a visible like from someone Instagram identifies as followed. Following the author alone is insufficient. An empty Friends list offers more rows or all reels. After a reel settles or scrolling starts, a refresh tracks the selected ID. If it disappears, choose other reels or return to the source list. Open comments, the author, sharing, creation or the post menu without treating a preview as a new selection.

Speed offers half, normal, one and a half or double speed. Quality picks the default, smallest or largest supplied rendition. A playback failure offers recovery. The Captions choice in Reel options and the switch in Accessibility share one setting per account. It starts on. When a video includes a supported text track selected by the player, the applet shows up to four lines of timed text over the current video. Pausing keeps the current words in place. The applet does not generate captions or remove words drawn into the video. Instagram has not supplied a verified download permission. Open the audio page for playback and related reels. Save audio on the website or use it in Instagram's app. Saved audio is a separate list of up to 100 shortcuts on this phone for this account. It follows the saved state read on audio pages. Removing a shortcut here offers Undo.

Muted video can still play. A sound request can wait for buffering, a usable stop control and audio focus. Tap again to cancel. A normal tap pause can preserve sound for that film. Changing films, losing the active window or losing the control ends that choice. Voice clips and music can keep their position. Output changes can cancel a pending request. Calls rely on Android audio focus.

## 8. Search and Explore

Tap a tile to open it or hold for a preview and quick actions. Search stays available if Explore fails. Opening search preserves the grid underneath. Back closes the search and returns to that position. Instagram's recent people come before words kept on the phone. Remove local words here. Removing site entries continues on Instagram. An empty list differs from recent searches that failed to load.

Typing can send the query to Instagram for suggestions before submission. Local matches can refill the field. A query of at least four characters can match a recent search with one missing, extra or changed character or two adjacent letters swapped. Tap the arrow to edit the suggestion or the row to search. Submit for mixed results, accounts, audio, tags, places and reels. Results can show loading, a failed refresh, older results or no matches. An empty result can offer that similar phrase or the first word of a longer query. Accounts show a follower count when supplied. A tag opens its posts. Selecting a tag with a count saves that count with the recent search until removal or eviction from the last 20 searches. Follow and hide choices for tags stay on this phone. Open a place for top and recent posts or nearby places. Its first post supplies the picture. Save it locally, share it or open maps. Nearby shows the straight-line distance from the selected place when Instagram supplies both sets of coordinates. The applet never needs the phone’s location for this.

## 9. Profiles

A profile can show a biography, links, mutual followers, contact methods, highlights and grids for posts, reels, reposts and tagged media. Loading, missing, empty, private, pending, restricted and blocked profiles offer different actions. A private refusal can close access even before the full profile arrives. An unfollowed public profile alone does not establish a refusal.

Open followers, following, similar accounts or suggestions. In common comes first and covers loaded followers. A supplied total can exceed the rows shown. Sort loaded people by handle. Follow dates and interaction ranking are unavailable. Business contact actions depend on the fields supplied. There is no reliable shop field.

Before following, the bell explains when alerts start and offers Follow. For a followed profile, notification choices continue in Instagram's app. Follow checks the profile ID and header before sending. A private account can show Requested when Instagram confirms the request. Unfollow asks first and requires a new dialog naming the same profile. Check the profile if the result is uncertain. Request cancellation, favorites, close friends, mute, restrict, block and follower removal use Instagram. The applet cannot promise that a change took effect.

Your profile offers a first post, creation, a menu, settings and a shareable QR code. Scanning uses the phone camera. Review name, bio and available pronouns with Copy. Username, links and gender open Instagram. Crop and preview a profile picture locally. Saving a gallery copy is separate from choosing it on Instagram.

## 10. Notifications

Events appear by day for the open account. Filter likes, comments and replies, mentions and tags, followers or other activity. Apply with nothing selected to see everything. Followed-only choices depend on relationships confirmed this session. Open an event's source or the request list. Accept or delete requests on Instagram.

Banners appear inside the open applet without message text. Open leads to Messages or Notifications. Choose event types and audiences, pause for an hour or until tomorrow morning, resume early or set daily quiet hours across midnight. There are no background checks, inactive-account alerts or Android notification replies.

## 11. Messages

Messages opens notes, chats and requests after both page checks agree. Browse unread indicators, search available chats and open hidden requests separately. Request previews can be filtered. A request offers actions on Instagram instead of a normal composer. An empty inbox and empty requests have their own prompts. New message and Share show people from loaded chats and search Instagram as you type. New message uses the messaging search result to open an existing or empty conversation. Creating a group still opens Instagram.

Prepare a 24-hour note of up to 80 characters for mutual followers or Close friends. A new note replaces the previous one. Add music in Instagram's app. Notes and replies lead to the inbox with guidance because a note has no separate address. Hold a chat for options such as pin, mute, move to General or delete. Confirm the intended chat on Instagram. Open a chat, scroll up for older lines and inspect available times, quotes, reactions, receipts, photos, reels and voice clips. Active status, typing, exact unread totals and view-once labels are unreliable or absent.

Tap shared content to open it. Double tap for a heart. Hold to add or remove a quick reaction, reply, copy or translate. Swipe to quote a message. Send checks the chat and any quoted message, then waits for Instagram’s receipt. A failed send keeps the draft. Check an uncertain send in the chat before trying again. Edit appears for your own text for 15 minutes. Editing, pinning, forwarding, reporting and unsending require the site. Delete for you opens the Android app and affects only your side. Locate the actual line there. The chat title leads to details, search and shared media for loaded lines. Nicknames, group names, members, pictures, invitations, approval, leaving and abuse controls use Instagram. Group roles can be unknown.

Choose pictures or videos, or open the phone camera where available. Stage files and remove individual items before handing them to Instagram's app. Choose the correct account and chat there. GIFs, stickers and songs open the chat on Instagram. Polls, location, scheduled messages, calls and disappearing messages use Instagram's app. The embedded page cannot record voice or use the camera. Reading a conversation on the website can affect its status.

## 12. Create and keep drafts

New offers Post, Reel, Story and Drafts. Highlight creation opens the profile on Instagram. Live uses Instagram's app. Android supplies the picker. The applet checks JPG, PNG or MP4, a known nonzero size and a 100 MB limit per file.

New post shows a grid of the files chosen in Android, up to 20 items. A number marks each selection. Tap a thumbnail to remove its number, then tap again to put it last. The preview fades to the last selected picture or video still. Next stays off with nothing selected. Add more asks Android for the remaining slots. Cancelling keeps the previous choices. A rejected file gets a reason and a way to choose again while valid files stay selected. The first item becomes the cover. Leaving this grid creates no draft.

A single video opens Edit reel with cover, trim and sound controls. This also applies when removing items in the order editor leaves only a video and the reader taps Next. A single picture starts at crop. Drag and zoom to frame it, change its shape, choose a filter and adjust strength, brightness, contrast, fade, saturation, temperature or vignette. Multiple items start in the order editor. Hold and drag to reorder. The first item is the cover. Add, remove or edit individual items. Trim video with the timeline handles. The editor checks a minute for post videos and 20 minutes for a reel. A reel also has cover and sound choices.

Continue to details. The caption limit is 2,200 characters. Insert a mention, place tags, choose a location or collaborators and describe individual pictures. Choose a saved sound or note a song name for a post. The review lists choices to repeat in Instagram, including music, audience, AI disclosure, comments, like counts and planned time. Reel reminders include audio name, captions, profile grid and reuse. A time in a draft does not schedule publication. Scheduled posts have a separate list. Find the item on Instagram to change it.

Start a story with a photo, an available camera, an unused camera picture or text alone. Move and resize text, choose colors, draw, undo strokes and rotate the picture. More options includes saving a draft, a picture where supported, reply preferences, the AI label and site settings. Your story and Close friends prepare a flat image. Close friends adds an audience reminder. Set the audience in Instagram. The image carries no interactive stickers or music.

Back steps out of nested edits. Leaving a changed draft at its first screen offers Save draft or Discard. A save failure leaves the editor open. Reopen saved work through Drafts. Preparing a share stores and reads back the draft before exporting files. Progress describes preparation. Choose to open Instagram's Android app and check the account, files, caption and remaining settings there. If the app cannot take them, retain the private copy or explicitly save to the gallery. The draft stays until the reader marks it shared or discards it. Returning does not establish publication.

## 13. Saved, archive and activity

Saved opens collections, All posts and Saved audio. Search loaded posts by author, caption, place or sound. Empty collections have an explanation. All posts can show a total once loading finishes. Review a name and selected items before continuing. Choose items again on Instagram for collection creation, addition, moves or removal. Rename, share and delete there. When you return after holding a bookmark, the applet checks the affected collections the next time you open them. The applet cannot infer who shares a collection.

Your activity opens Instagram's lists for likes, comments, story replies, reviews, posts, reels, highlights, story archive, account history and data download. Reposts appears once the reader's profile is known. Instagram owns archive views, highlight management, bulk actions and history filters.

## 14. Settings and recovery

Search Settings by name or related words. Results include nested controls and profile destinations. Site settings can show a read value, a wait, an unknown value or a retry. Changing them opens Instagram. Passwords, security checks, account privacy, supervision, subscriptions, account type, language and support remain there. Account type explains Personal, Creator and Business without guessing the current type.

Review message routing and story replies, activity status, tags, approval, mentions, sharing, reuse, hidden words, sensitivity, counts and archiving where the page supplies them. Website links cover blocked, restricted and muted lists, story visibility, comments, account status, reports, privacy and terms. Open Help Center from Settings search or Help and account status. It opens help.instagram.com with a copy link option if the browser cannot open it. Reporting an applet problem opens Moksha Settings. Website permissions includes linked apps and the source-post preference. About includes app information, licenses and Moksha Settings.

Personal words filter comments and requests independently on this phone. Local count hiding, hidden posts, tags, places and suggestion pauses stay separate from Instagram's settings. Accessibility offers video captions, text size, reduced motion, playback quality and autoplay on all networks, Wi-Fi only or by tap. Appearance remembers one choice across accounts, starting with the Moksha theme and offering Classic Light or Classic Dark.

The Settings row reports cached media. Storage adds the sizes of prepared copies and, after both accounts match, drafts and unsent camera pictures. There is no separate message archive for offline reading. Keep at most sets a budget for pictures and video together. Video gets 48 MB and pictures get the rest. A previous 64 MB picture setting therefore appears as 112 MB. Downloads and cleanup can temporarily take the cache above the chosen amount. Drafts, unsent pictures and prepared copies stay outside this budget.

Restrict full-size pictures to Wi-Fi or clear cached media without deleting drafts or sign-in. The applet measures how much space it freed. Review removal prompts before clearing prepared copies or unsent pictures.

A handoff can copy words before a page opens. If opening fails, the clipboard may already contain them. Some interrupted comment, share and story editors keep unsent words in memory under the original target. After matching checks, review the preview, use it in an empty field or throw it away. This recovery cannot survive process death. Explicitly saved media drafts have separate persistent storage. A warning about an older uncertain change is a reason to inspect Instagram. Acknowledging it never repeats the change.
