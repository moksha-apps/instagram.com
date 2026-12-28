# Instagram verification

The December 2026 checks used a single emulator account. Standalone reached the signed-in feeds, reels, stories, self-chat, composer, scheduled posts, settings and offline states. Lite reached the login form only. These observations do not establish cross-account isolation, phone performance or coverage of every theme.

The follow-up checks confirmed a warning on restart after interrupting a Like, delivery to one recipient, persistence of a comment Like after reopening the list, five reversible settings changes and deletion of two selected test stories. A draft survived rotation and a theme change. A full process restart was outside that draft check. See [remaining verification](../TODO.md#remaining-verification) for the untested cases.

## Mobile WebView baseline

These earlier runs used Android 17 and WebView 145 at 411 by 816 CSS pixels. The desktop context roughly doubled memory use while open. These observations are historical and do not establish current phone timings.

## Load times

Time from the start of a full page load until at least five controls were on the page. One run each, on a busy computer with software graphics, so a phone may differ.

| Page | Seconds |
| --- | --- |
| Settings | 5.2 |
| Notifications | 7.9 |
| Explore | 9.6 |
| Own profile | 10.6 |
| Edit profile | 19.7 |

After full loads, every destination except Explore also fetched Home and stories.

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
