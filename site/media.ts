import { commentAccess } from "./comment-tools.ts";
import { cookieOwner } from "./identity.ts";
import { https, id, list, media, number, slim, text, type Json } from "./values.ts";

/** When the answer that is being read was asked for, in milliseconds. It goes with everything the reader can change, so that what they changed since is known to be newer. */
let asked = 0;
export const askedAt = () => asked;
export function dated(at: number | undefined, read: () => void) {
  const before = asked;
  asked = Math.round(at ?? 0);
  try { read(); } finally { asked = before; }
}

/** Someone, as every row needs them. A relation is there only when Instagram said it. */
export function person(user: Json | null | undefined): Json | null {
  const pk = id(user?.pk) || id(user?.id);
  if (!user || !pk || typeof user.username !== "string") return null;
  const bond = user.friendship_status;
  return {
    ...slim({
      id: pk, handle: text(user.username, 40), name: text(user.full_name, 80), pic: media(user.hd_profile_pic_url_info?.url) || media(user.profile_pic_url),
      verified: user.is_verified === true, story: number(user.latest_reel_media),
    }),
    // Not every answer says whether the account is private, and silence is not a no.
    ...(typeof user.is_private === "boolean" ? { private: user.is_private } : {}),
    ...(bond && typeof bond === "object" || typeof user.is_private === "boolean" ? { bond: relation(bond ?? {}, user.is_private) } : {}),
  };
}

/** Instagram says only some of these in each place, so one that is missing is not a no. Whether the account is private is dated here as well. */
export const relation = (bond: Json, lock?: unknown): Json => ({ at: asked, ...Object.fromEntries(Object.entries({
  following: bond.following, requested: bond.outgoing_request, follower: bond.followed_by, asks: bond.incoming_request, favorite: bond.is_feed_favorite,
  close: bond.is_bestie, restricted: bond.is_restricted, blocking: bond.blocking, muted: bond.muting, mutedStories: bond.is_muting_reel, private: lock,
}).filter(([, value]) => typeof value === "boolean").map(([key, value]) => [key, value ? 1 : 0])) });

const picture = (item: Json): Json | null => {
  const url = media(item.url);
  return url ? { u: url, w: number(item.width), h: number(item.height) } : null;
};

/** The smallest size that still fills a phone's screen well enough, for a slow or paid connection. A square cut of a tall picture is no size of it. */
function light(sizes: Json[]): Json | undefined {
  const widest = sizes[0];
  return sizes.findLast(one => one.w >= 640 && Math.abs(one.w * widest!.h - widest!.w * one.h) <= widest!.w * one.h * 0.02);
}

/** The [most] widest sizes, and always a light one, so that a change of connection can change which is loaded. */
function pictures(source: Json, most: number): Json[] {
  const all = list(source.image_versions2?.candidates).map(picture).filter(item => item !== null).sort((a, b) => b.w - a.w);
  const small = light(all);
  return all.filter((one, at) => at < most || one === small);
}

/** The progressive file nearest 720 wide. Instagram lists the same clip a few times. */
function clip(source: Json): Json | null {
  const files = list(source.video_versions).map(picture).filter(item => item !== null).sort((a, b) => b.w - a.w);
  const chosen = files.find(file => file.w <= 720) ?? files.at(-1);
  if (!chosen || files.length < 2) return chosen ?? null;
  const other = [files[0]!, files[files.length - 1]!].filter(file => file.w > 0 && file.w !== chosen.w);
  return other.length ? { ...chosen, other } : chosen;
}

const tags = (source: Json) => list(source.usertags?.in).slice(0, 20)
  .map(tag => ({ handle: text(tag.user?.username, 40), x: number(tag.position?.[0]), y: number(tag.position?.[1]) })).filter(tag => tag.handle);

/** One picture or film, with the [most] widest sizes of the picture and a light one. */
export function item(source: Json, most: number): Json {
  return slim({
    id: id(source.pk) || text(source.id, 40).split("_")[0], w: number(source.original_width), h: number(source.original_height), alt: text(source.accessibility_caption, 400),
    images: pictures(source, most), video: clip(source), seconds: number(source.video_duration), silent: source.has_audio === false, tags: tags(source),
  });
}

/** The sound of a clip, whether it is a song or someone's own recording. */
function sound(source: Json): Json | null {
  const song = source.clips_metadata?.music_info?.music_asset_info ?? source.music_metadata?.music_info?.music_asset_info;
  if (song) return slim({ id: text(song.audio_cluster_id, 40), title: text(song.title, 100), by: text(song.display_artist, 100), cover: media(song.cover_artwork_thumbnail_uri) });
  const own = source.clips_metadata?.original_sound_info;
  return own ? slim({ id: text(own.audio_asset_id, 40), title: text(own.original_audio_title, 100) || "Original audio", by: text(own.ig_artist?.username, 40) }) : null;
}

/** What a row about a post, a reel or an ad holds. Null when it names no post. */
export function post(source: Json | null | undefined): Json | null {
  const pk = id(source?.pk) || text(source?.id, 60).split("_")[0];
  const user = person(source?.user);
  if (!source || !pk || typeof source.code !== "string" || !user) return null;
  const album = list(source.carousel_media);
  // There is no field of its own for the reader's repost, only the bubble with their face.
  const reposters = list(source.floating_context_items).filter(item => item.floating_context_item_type === "REPOSTED_BY").map(item => id(item.user?.id) || id(item.media_note?.user_id));
  const value = {
    ...slim({
      id: pk, code: text(source.code, 40), kind: source.product_type === "clips" ? "reel" : album.length ? "album" : source.media_type === 2 ? "video" : "photo",
      asked, at: number(source.taken_at), caption: text(source.caption?.text, 2300), captionId: id(source.caption?.pk), foreign: source.caption?.has_translation === true, edited: source.caption_is_edited === true,
      liked: source.has_liked === true, saved: source.has_viewer_saved === true, reposted: reposters.includes(cookieOwner(document)),
      likes: number(source.like_count), comments: number(source.comment_count), reposts: number(source.media_repost_count), shares: number(source.reshare_count),
      plays: number(source.play_count) || number(source.view_count), hidden: source.like_and_view_counts_disabled === true,
      ...commentAccess(source), noShare: source.can_viewer_reshare === false, reusable: source.can_viewer_reshare === true,
      paid: source.is_paid_partnership === true, ai: text(source.ai_label_info?.attribution_label_text, 80), pinned: list(source.timeline_pinned_user_ids).length > 0 || source.timeline_pinned_user_ids?.length > 0,
      place: source.location?.pk ? { id: id(source.location.pk), name: text(source.location.name, 100) } : null, sound: sound(source),
      with: list(source.coauthor_producers).slice(0, 5).map(person).filter(Boolean),
      invited: list(source.invited_coauthor_producers).slice(0, 5).map(person).filter(Boolean),
      followedLikers: list(source.top_likers).filter(liker => liker.friendship_status?.following === true)
        .map(liker => text(liker.username, 30)).filter(Boolean).slice(0, 3),
      known: list(source.social_context).slice(0, 3).map(context => text(context.context ?? context.text ?? context.username, 80)).filter(Boolean),
      likers: list(source.top_likers).slice(0, 2).map(liker => text(liker.username ?? liker, 40)).filter(Boolean),
      start: text(source.main_feed_carousel_starting_media_id, 60).split("_")[0],
      // Collections leave out the date and what the reader did with the post.
      scant: !("has_liked" in source) && !source.taken_at,
    }),
    user,
    items: (album.length ? album : [source]).map(part => item(part, album.length > 6 ? 1 : 2)),
  };
  return fitted(value);
}

const ROW_MAX = 28_000;
const encoder = new TextEncoder();

/** The host takes 32 KB at once, and a row must fit that whole. The pages of a long album that do not fit go to `rest`. */
function fitted(value: Json): Json {
  const large = () => encoder.encode(JSON.stringify(value)).length > ROW_MAX;
  if (!large()) return value;
  for (const part of value.items) {
    if (part.video) delete part.video.other;
    const small = part.images && light(part.images);
    part.images = part.images?.filter((one: Json, at: number) => at === 0 || one === small);
  }
  const rest: Json[] = [];
  while (large() && value.items.length > 1) rest.unshift(value.items.pop());
  return rest.length ? { ...value, rest } : value;
}

export function ad(source: Json): Json | null {
  const first = list(source.items)[0];
  const value = post(first);
  return value && { ...value, ad: slim({ id: text(source.ad_id, 40), title: text(source.ad_title, 100), label: text(source.label, 40) || "Sponsored", link: https(first?.link, 1500), action: text(first?.link_text, 60) }) };
}
