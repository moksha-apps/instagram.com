import { discussed, identified } from "./dom.ts";
import { directAnswers } from "./direct.ts";
import { ad, person, post, relation } from "./media.ts";
import { shareResults } from "./share.ts";
import { setBadge } from "./self.ts";
import { accept, info, type Row } from "./store.ts";
import { failedStory, readStories } from "./stories.ts";
import { https, id, list, media, number, outside, replyId, slim, text, type Json } from "./values.ts";

/** What an answer was asked with, and the address it came from. An embedded answer has only its variables. */
export interface Asked {
  /** What Instagram calls the question, when one was seen. */
  name?: string;
  variables: Json;
  url: URL | null;
  /** The address the page was at. */
  path: string;
  /** What an older address was sent. */
  form?: URLSearchParams;
  /** Whether the answer says somewhere that something went wrong. */
  denied?: boolean;
}

type Handler = (value: any, asked: Asked, whole: Json) => void;

const nodes = (connection: Json) => list(connection?.edges).map(edge => edge.node).filter(Boolean) as Json[];
const row = (key: string, kind: string, data: Json): Row => ({ key, kind, data });
const further = (asked: Asked) => typeof asked.variables.after === "string" && asked.variables.after.length > 0;
const profileName = (asked: Asked) => (text(asked.variables.username, 40) || /^\/([\w.]+)/.exec(asked.path)?.[1] || "").toLowerCase();

const results = (asked: Asked) => `results:${text(asked.variables.query, 200).toLowerCase()}`;

const spot = (asked: Asked) => `place:${id(asked.variables.location_id)}:${text(asked.variables.tab, 20)}`;

/** Both numbers, or nothing: a missing one would read as 0 and put the place in the sea. */
const spotOn = (lat: unknown, lng: unknown) => {
  const coordinate = (part: unknown) => typeof part === "number" || (typeof part === "string" && /^-?\d+(?:\.\d+)?$/.test(part)) ? Number(part) : NaN;
  const x = coordinate(lat), y = coordinate(lng);
  return Math.abs(x) <= 90 && Math.abs(y) <= 180 ? `${x},${y}` : "";
};

const posts = (items: (Json | null | undefined)[]) => items.map(post).filter(item => item !== null).map(item => row(item.id, "post", item));
/** Not every answer says that what is on this list is saved. */
const kept = (items: Parameters<typeof posts>[0]) => posts(items).map(item => ({ ...item, data: { ...item.data, saved: true } }));
const people = (users: Json[]) => users.map(user => person(user.user ?? user)).filter(item => item !== null).map(item => row(item.id, "person", item));

const recent = (rows: Row[]) => accept("recent", { rows, append: false, more: false });

function homeRow(node: Json): Row | null {
  const plain = post(node.media ?? node.explore_story?.media);
  if (plain) return row(plain.id, "post", node.explore_story?.media ? { ...plain, suggested: true } : plain);
  const paid = node.ad && ad(node.ad);
  if (paid) return row(`ad ${paid.id}`, "ad", paid);
  const cards = list(node.suggested_users?.suggestion_cards).map((card): Json | null => {
    const who = person(card.user_card?.user);
    return who && { ...who, note: text(card.user_card?.social_context, 100) };
  }).filter(one => one !== null);
  return cards.length ? row(`people ${cards[0]!.id}`, "people", { people: cards.slice(0, 20) }) : null;
}

function connection(key: string, value: Json, asked: Asked, rows: Row[]) {
  accept(key, { rows, append: further(asked), more: value.page_info?.has_next_page === true });
}

export function comment(node: Json): Row | null {
  const by = person(node.user);
  const pk = typeof node.pk === "number" && !Number.isSafeInteger(node.pk) ? "" : id(node.pk);
  return by && pk ? row(pk, "comment", slim({
    id: pk, precise: replyId(pk), by, text: text(node.text, 2300), at: number(node.created_at), likes: number(node.comment_like_count), liked: node.has_liked_comment === true,
    replies: number(node.child_comment_count), edited: node.is_edited === true, covered: node.is_covered === true, foreign: node.has_translation === true, pinned: node.is_pinned === true, gif: media(node.giphy_media_info?.images?.fixed_height?.url),
    author: node.is_liked_by_media_owner === true || node.has_liked_by_author === true,
  })) : null;
}

/** Both layouts use the same child connection. Its parent, not the current post, owns the rows. */
export function readReplies(value: Json, asked: Asked, desktop = false) {
  const raw = asked.variables.parent_comment_id;
  if (typeof raw === "number" && !Number.isSafeInteger(raw)) return;
  const parent = id(raw);
  const children = value?.child_comments_connection;
  if (!parent || !Array.isArray(children?.edges)) return;
  const entries = nodes(children);
  if (entries.some(node => node.parent_comment_id != null && String(node.parent_comment_id) !== parent)) return;
  const rows = entries.map(comment).filter((item): item is Row => item !== null && item.key !== parent);
  if (entries.length && !rows.length) return;
  connection(`${desktop ? "deskThread" : "thread"}:${parent}`, children, asked, rows);
}

/** The people in a line of activity, and where a tap on it leads. */
function event(story: Json): Row | null {
  const args = story.args ?? {};
  const said = text(args.text, 600) || text(args.rich_text, 600);
  if (!said) return null;
  return row(text(story.pk, 80) || `${args.timestamp} ${said.slice(0, 30)}`, "event", slim({
    text: said, at: number(args.timestamp), name: text(story.notif_name, 60), to: text(args.destination, 300), person: text(args.profile_name, 40),
    pic: media(args.profile_image), second: media(args.second_profile_image), icon: media(args.icon_url), post: text(args.media?.shortcode, 40), thumb: media(args.media?.image?.url),
    links: list(args.links).slice(0, 6).map(link => ({ start: number(link.start), end: number(link.end), handle: text(link.username, 40) })).filter(link => link.handle),
    follow: person(args.inline_follow?.user_info),
  }));
}

function profile(user: Json) {
  const who = person(user);
  if (!who) return;
  identified(who.handle, who.id);
  info(`profile:${who.handle.toLowerCase()}`, slim({
    who, bio: text(user.biography, 600), category: user.should_show_category === false ? "" : text(user.category, 80), pronouns: list(user.pronouns).length ? "" : (Array.isArray(user.pronouns) ? user.pronouns.join("/").slice(0, 60) : ""),
    posts: number(user.media_count), followers: number(user.follower_count), following: number(user.following_count),
    links: list(user.bio_links).slice(0, 5).map(link => slim({ title: text(link.title, 80), url: https(link.url) || outside(link.lynx_url) })).filter(link => link.url),
    mutual: number(user.mutual_followers_count), known: list(user.profile_context_links_with_user_ids).slice(0, 2).map(known => text(known.username, 40)),
    faces: list(user.profile_context_facepile_users).slice(0, 3).map(face => media(face.profile_pic_url)), clips: number(user.total_clips_count),
    street: text(user.address_street, 120), city: text(user.city_name, 80), zip: text(user.zip, 20),
    email: text(user.public_email, 120), phone: text(user.contact_phone_number, 40) || text(user.public_phone_number, 40),
  }));
}

function explore(whole: Json, asked: Asked) {
  const found = list(whole.sectional_items).flatMap(section => {
    const layout = section.layout_content ?? {};
    const tall = list(layout.one_by_two_item?.clips?.items).slice(0, 1).map(item => ({ ...post(item.media), tall: true }) as Json);
    const rest = [...list(layout.fill_items), ...list(layout.medias)].map(item => post(item.media));
    return [...tall, ...rest].filter(item => item?.id) as Json[];
  });
  // The place to go on from is a number or a long text. A first page has none, or 0.
  const append = !/^0?$/.test(asked.url?.searchParams.get("max_id") ?? "");
  accept("explore", { rows: found.map(item => row(item.id, "post", item)), append, more: whole.more_available === true });
}

/**
 * Answers are told apart by the field they carry, because the names of Instagram's questions change and one field is
 * shared by its phone and desktop pages.
 */
export const handlers: Record<string, Handler> = {
  xig_web_set_profile_picture: value => info("picture sent", { ok: !!(value.user as Json)?.id, at: Date.now() }),
  xdt_api__v1__feed__timeline__connection: (value, asked) =>
    connection(`home:${text(asked.variables.variant, 20) || new URLSearchParams(location.search).get("variant") || "home"}`, value, asked, nodes(value).map(homeRow).filter(item => item !== null)),
  xdt_api__v1__feed__reels_tray: value => {
    const rows = list(value.tray).flatMap(reel => {
      const who = person(reel.user);
      return who ? [row(who.id, "tray", slim({ who, seen: number(reel.seen), latest: number(reel.latest_reel_media), close: reel.has_besties_media === true, muted: reel.muted === true, until: number(reel.expiring_at) }))] : [];
    });
    accept("tray", { rows, append: false, more: false });
  },
  xdt_api__v1__feed__reels_media: (value, asked) => readStories(list(value.reels_media), asked.variables),
  xdt_api__v1__feed__reels_media__connection: (value, asked) => readStories(nodes(value), asked.variables),
  xdt_notification_badge: value => setBadge("activity", number(value.badge_count?.total_count)),
  xdt_api__v1__clips__home__connection_v2: (value, asked) => connection("clips", value, asked, posts(nodes(value).map(node => node.media))),
  xdt_api__v1__feed__user_timeline_graphql_connection: (value, asked) => connection(`posts:${profileName(asked)}`, value, asked, posts(nodes(value))),
  xdt_api__v1__usertags__user_id__feed_connection: (value, asked) => connection(`tagged:${profileName(asked)}`, value, asked, posts(nodes(value))),
  fetch__XDTUserDict: (value, asked) => {
    if (value.clips_connection) connection(`reels:${profileName(asked)}`, value.clips_connection, asked, posts(nodes(value.clips_connection).map(node => node.media)));
    const again = value.user_reposts_timeline;
    if (again) accept(`reposts:${profileName(asked)}`, { rows: posts(list(again.repost_grid_items).map(item => item.media)), append: !!asked.variables.max_id, more: again.repost_more_available === true });
  },
  /** The phone site keeps everything saved in one list. */
  viewer: (value: Json, asked) => { if (value.saved_media) connection("saved", value.saved_media, asked, kept(nodes(value.saved_media))); },
  user: (value: Json) => { if (typeof value.biography === "string") profile(value); },
  highlights: (value, asked) => {
    if (!value.edges) return;
    connection(`highlights:${profileName(asked)}`, value, asked, nodes(value).map(node => row(text(node.id, 60), "highlight", slim({ id: id(text(node.id, 60).replace("highlight:", "")), title: text(node.title, 60), cover: media(node.cover_media?.cropped_image_version?.url) }))));
  },
  xdt_api__v1__discover__chaining: (value, asked) => accept(`similar:${profileName(asked)}`, { rows: people(list(value.users)), append: false, more: false }),
  ayml: value => accept("suggested", {
    rows: list(value.groups).flatMap(group => list(group.items)).flatMap(item => {
      const who = person(item.user);
      return who ? [row(who.id, "person", { ...who, note: text(item.social_context, 100) })] : [];
    }), append: false, more: false,
  }),
  comments_media: (value, asked) => {
    const key = id(asked.variables.media_id) || id(value.id) || text(value.id, 60).split("_")[0];
    if (value.comments_connection && key) discussed(asked.path, key);
    if (value.comments_connection && key) connection(`comments:${key}`, value.comments_connection, asked, nodes(value.comments_connection).map(comment).filter(item => item !== null));
  },
  fetch__XIGComment: (value: Json, asked) => {
    readReplies(value, asked);
    const liked = id(asked.variables.comment_id);
    if (liked && value.likers) connection(`hearts:${liked}`, value.likers, asked, people(nodes(value.likers)));
  },
  /** Empty when Instagram has nothing better than the words themselves. */
  xdt_api__v1__comment_translate: (value: Json, asked) => {
    const key = id(asked.variables.comment_id);
    if (key) info(`translation:${key}`, { text: text(value.translation, 4000) });
  },
  xig_recent_searches: (value: Json) => recent(people(list(value.recent_searches))),
  ...directAnswers,
  xfb_combinedIGSearchQuery: (value: Json, asked: Asked) => {
    const query = text(asked.variables.search_text, 100);
    if (!query || asked.denied) return;
    if (asked.path !== "/direct/new/") {
      shareResults(query, list(value.search_messenger_contact_v2).flatMap(user => {
        const who = person(user);
        return who ? [{ id: who.id, handle: who.handle }] : [];
      }));
      return;
    }
    const rows = list(value.search_messenger_contact_v2).flatMap(user => {
      const who = user.is_meta_ai_bot ? null : person(user);
      const fbid = id(user.interop_messaging_user_fbid);
      return who && fbid ? [row(who.id, "person", { ...who, fbid })] : [];
    });
    accept(`recipients:${query}`, { rows, append: false, more: false });
  },
  fetch__XDTMediaDict: (value: Json, asked) => {
    // The share sheet asks for a post without its words and numbers.
    if (value.share_urls) return;
    const liked = id(asked.variables.media_id);
    if (liked && value.likers_connection) accept(`likers:${liked}`, { rows: people(nodes(value.likers_connection)), append: false, more: false });
    const pk = id(value.pk);
    // A search result does not say that its caption is in another language. The page of its comments does.
    if (pk && value.caption?.has_translation === true) info(`foreign:${pk}`, { captionId: id(value.caption.pk) });
  },
  /** A post opened by its own address. */
  xdt_api__v1__media__shortcode__web_info: (value: Json) => {
    const found = post(list(value.items)[0]);
    if (found) info(`whole:${found.code}`, found);
  },
  xdt_activity_inbox: (value: Json, _, whole) => {
    const pending = list(whole.xdt_api__v1__friendships__pending?.users);
    const stories = [...list(value.new_stories).map(story => ({ ...story, fresh: true })), ...list(value.old_stories)] as Json[];
    const headers: string[] = value.partition?.time_bucket?.headers ?? [];
    const indices: number[] = value.partition?.time_bucket?.indices ?? [];
    const rows: Row[] = pending.length ? [row("requests", "requests", { count: pending.length, people: pending.slice(0, 3).map(person).filter(Boolean) })] : [];
    stories.forEach((story, index) => {
      const header = indices.indexOf(index);
      if (header >= 0 && headers[header]) rows.push(row(`title ${header}`, "title", { text: text(headers[header], 60) }));
      const found = event(story);
      if (found) rows.push(story.fresh ? { ...found, data: { ...found.data, fresh: true } } : found);
    });
    accept("activity", { rows, append: false, more: false });
    accept("requests", { rows: people(pending), append: false, more: false });
  },
  xdt_api__v1__fbsearch__topsearch_connection: (value, asked) => {
    const query = text(asked.variables.data?.query, 200);
    const found = [
      ...list(value.users).map(item => {
        const who = person(item.user);
        const count = item.user?.follower_count;
        return { at: number(item.position), row: who && row(`u ${id(item.user.pk)}`, "person", {
          ...who, note: text(item.user.search_social_context, 100),
          followers: Number.isSafeInteger(count) && count >= 0 ? count : undefined,
        }) };
      }),
      ...list(value.hashtags).map(item => ({ at: number(item.position), row: row(`h ${text(item.hashtag?.name, 100)}`, "hashtag", { name: text(item.hashtag?.name, 100), posts: number(item.hashtag?.media_count) }) })),
      ...list(value.places).map(item => ({ at: number(item.position), row: row(`p ${id(item.place?.location?.pk)}`, "place", { id: id(item.place?.location?.pk), name: text(item.place?.title, 100), note: text(item.place?.subtitle, 100) }) })),
    ].filter(item => item.row).sort((a, b) => a.at - b.at).map(item => item.row as Row);
    accept(`search:${query}`, { rows: found, append: false, more: false });
  },
  /** A place on the map, the posts made there, and the places around it. */
  xdt_location_get_web_info: value => {
    const about = (value.native_location_data?.location_info ?? {}) as Json;
    const key = id(about.location_id);
    if (key) info(`place:${key}`, slim({
      name: text(about.name, 100), category: text(about.category, 60), posts: number(about.media_count), hours: text(about.hours?.status, 60), phone: text(about.phone, 40),
      address: [about.location_address, about.location_city, about.location_zip].map(part => text(part, 120)).filter(Boolean).join(", "),
      at: spotOn(about.lat, about.lng), handle: text(about.ig_business?.profile?.username, 40),
    }));
  },
  xdt_location_get_web_info_tab: (value, asked) => connection(spot(asked), value, asked, posts(nodes(value))),
  xdt_location_get_web_info_nearby_tab: (value, asked) => accept(`near:${id(asked.variables.location_id_str)}`, {
    rows: list(value.map_response?.pins).flatMap(pin => {
      const about = (pin.page_info ?? {}) as Json;
      const key = id(about.location_id);
      return key ? [row(key, "place", slim({
        id: key, name: text(about.name, 100), category: text(about.category, 60), hours: text(about.hours?.status, 60), posts: text(pin.formatted_media_count, 30),
        at: spotOn(about.lat, about.lng) || spotOn(pin.lat, pin.lng),
        shots: list(pin.preview_medias).map(shot => media(shot.thumbnail_url)).filter(Boolean).slice(0, 3),
      }))] : [];
    }), append: false, more: false,
  }),
  xdt_api__v1__create__delete: (value, asked) => info("gone", { id: id(asked.variables.mediaId), ok: !asked.denied && value.did_delete === true, at: Date.now() }),
  xdt_fbsearch__top_serp_graphql: (value, asked) => connection(results(asked), value, asked, posts(nodes(value).flatMap(node => list(node.items)).map(item => item.media ?? item))),
};

let bonds: Json = {};

/** The page of one sound: what it is, and the reels made with it. Instagram asks for it by either of two numbers. */
function audio(whole: Json, asked: Asked) {
  const key = id(asked.form?.get("audio_cluster_id")) || id(asked.form?.get("original_sound_audio_asset_id"));
  const found = whole.payload as Json | undefined;
  if (!key || !found) return;
  const about = found.metadata ?? {};
  const song = about.music_info?.music_asset_info;
  const own = about.original_sound_info;
  const use = (about.music_info?.music_consumption_info ?? own?.consumption_info) as Json | undefined;
  const next = asked.form?.get("max_id");
  if (song || own) info(`audio:${key}`, slim({
    title: text(song?.title ?? own?.original_audio_title, 100), by: text(song?.display_artist ?? own?.ig_artist?.username, 100),
    handle: text(own?.ig_artist?.username ?? about.music_info?.music_consumption_info?.ig_artist?.username, 40),
    cover: media(song?.cover_artwork_uri ?? song?.cover_artwork_thumbnail_uri ?? own?.ig_artist?.profile_pic_url),
    u: media(song?.progressive_download_url ?? own?.progressive_download_url),
    saved: use?.is_bookmarked === true, count: text(found.formatted_media_count, 20),
  }));
  accept(`audio:${key}`, { rows: posts(list(found.items).map(item => item.media ?? item)), append: !!next, more: (found.paging_info as Json)?.more_available === true });
}

/** Answers of the older addresses, told apart by the address. */
export const rest: { path: RegExp; read: (whole: Json, asked: Asked, match: RegExpExecArray) => void }[] = [
  { path: /\/discover\/topical_explore/, read: explore },
  { path: /\/friendships\/(\d+)\/(followers|following|mutual_followers)\//, read: (whole, asked, match) =>
    accept(`${match[2]}:${match[1]}`, { rows: people(list(whole.users)), append: !!asked.url?.searchParams.get("max_id"), more: !!whole.next_max_id || whole.has_more === true }) },
  { path: /\/friendships\/show_many\//, read: whole => {
    const next = Object.entries(whole.friendship_statuses ?? {}).map(([key, value]) => [key, relation(value as Json)] as const);
    bonds = Object.fromEntries([...Object.entries(bonds), ...next].slice(-200));
    info("bonds", { people: bonds });
  } },
  { path: /\/web\/create\/(\d+)_\d+\/delete\//, read: (whole, asked, match) => info("gone", { id: match[1], ok: !asked.denied && ((whole.payload as Json)?.did_delete === true || whole.did_delete === true), at: Date.now() }) },
  { path: /\/clips\/music\//, read: audio },
  { path: /\/feed\/saved\/posts\//, read: (whole, asked) =>
    accept("saved", { rows: kept(list(whole.items).map(item => item.media)), append: !!asked.url?.searchParams.get("max_id"), more: whole.more_available === true }) },
  { path: /\/media\/(\d+)\/comments\/(\d+)\/child_comments\//, read: (whole, asked, match) =>
    accept(`thread:${match[2]}`, { rows: list(whole.child_comments).map(comment).filter((item): item is Row => item !== null && item.key !== match[2]), append: !!asked.url?.searchParams.get("max_id"), more: whole.has_more_tail_child_comments === true || whole.has_more_head_child_comments === true }) },
];

/** Which list was asked for, when the answer itself does not say because it failed. */
export function failedList(name: string, asked: Asked): string {
  if (/^PolarisFeed(Root|Timeline)/.test(name)) return `home:${text(asked.variables.variant, 20) || "home"}`;
  if (/^PolarisStories/.test(name)) return failedStory(asked.variables);
  if (/^PolarisClips(Home|Tab)/.test(name)) return "clips";
  if (/^PolarisProfilePosts/.test(name)) return `posts:${profileName(asked)}`;
  if (/^PolarisProfileReposts/.test(name)) return `reposts:${profileName(asked)}`;
  if (/^PolarisProfileSaved/.test(name)) return "saved";
  if (/CommentLikeList/.test(name)) return `hearts:${id(asked.variables.comment_id)}`;
  if (/ChildComments/.test(name)) return `thread:${id(asked.variables.parent_comment_id)}`;
  if (/Comments/.test(name) && id(asked.variables.media_id)) return `comments:${id(asked.variables.media_id)}`;
  if (/LikedBy/.test(name)) return `likers:${id(asked.variables.media_id)}`;
  if (/^PolarisDirectInbox/.test(name)) return "inbox";
  if (/^PolarisDirect\w*Request/.test(name)) return "asks";
  if (/^IGDThreadDetail/.test(name)) return `chat:${id(asked.variables.thread_fbid)}`;
  if (/ActivityFeed/.test(name)) return "activity";
  if (/^PolarisLocationPageTab/.test(name)) return spot(asked);
  if (/LocationsNearby/.test(name)) return `near:${id(asked.variables.location_id_str)}`;
  if (/KeywordSearch/.test(name)) return results(asked);
  if (asked.url && /\/clips\/music\//.test(asked.url.pathname)) return `audio:${id(asked.form?.get("audio_cluster_id")) || id(asked.form?.get("original_sound_audio_asset_id"))}`;
  return asked.url && /topical_explore/.test(asked.url.pathname) ? "explore" : "";
}
