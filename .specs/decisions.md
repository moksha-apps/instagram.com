# Decisions

Each entry gives the date, the choice, what else was considered, why, and what follows from it.

## 2026-12-24

**Two pages, one shown by default.** The applet works on Instagram's phone page. A second page with a desktop browser name opens only for what the phone page lacks: albums, reels, collections, and films, voice messages, stickers, GIFs and songs in a chat. Doing everything on the desktop page was the alternative. It would cost memory all the time for a few uses. The desktop page closes 90 seconds after its last use.

**One owner for the page.** Every move of the website goes through `WebPage`. The newest wanted place wins, and a write borrows the page until it is answered. Letting each screen move the page itself ended writes halfway, because a new address ends the account proof.

**A write counts only when Instagram's own answer says so.** A button that changed its look is not enough. When no clear answer comes the applet says that it is unsure and never sends again by itself.

**Website-only pages are rows in Settings.** Password, two-step login, account deletion, professional tools and similar pages open on Instagram's own site. There is no separate website screen.

## 2026-12-25

**Files go through `Session.offerFiles`.** The plan used Android's file chooser. The applet crops, trims and shrinks files itself, so it needs to hand over its own results without asking again.

**Chat photos go through the phone page, everything else through the desktop page.** The phone page accepts photos only. Each file is attached, uploaded and sent before the next one, so one that fails never holds back or doubles another.

**Voice messages are sent as a recorded audio file.** Pressing Instagram's own record button would need the microphone inside the website.

**Stickers, GIFs and songs come from the website's own panel.** The panel has no usable ids on its tiles. A tile is matched by its picture's file name, and a song also by its title because one album shares a cover.

**The GIF wall shows a few frames of each GIF.** The wall can hold dozens, and playing them all would keep the phone decoding while the reader only browses.

**Own photo filters.** Instagram's web filters cannot be applied outside its editor, so the applet has its own set under its own names. It does not claim to match Instagram's.

**Limits taken from the website.** No tags on videos. A cover can be chosen only for a single video. Captions for a reel are offered only when the website offers them. Editing a post cannot change its tags or remove a slide. A story can be a photo only, without text or stickers.

**A post in a collection can arrive in part.** Collection answers leave out fields that Home sends. Such a post never replaces a fuller copy, and the rest is read from the post's own page while the reader is on it.

**Settings are read from the page's own controls.** A form is published only while it has no unsaved change. Some switches ask for confirmation on the website, and the applet asks the reader first.

**No saved rows from the last visit.** The plan kept a few Home and Inbox rows encrypted on the phone to show them sooner. They may be shown only after the account is proven again. Measured over nine cold starts on the emulator, proof came after 4.4 to 5.4 seconds and the first live posts 0.2 to 0.9 seconds later. Private rows on disk are not worth that gain. The phone keeps pictures and films in its cache, the identifiers of writes still on their way, and nothing else from the website outside its own page. The cache is emptied when somebody else, or nobody, is signed in, also when that changed while the applet was closed.

**No forwarding of messages yet.** The website has it, but Instagram refuses it to anyone who has not accepted the chat, and even to oneself. It waits until a second account can confirm one real delivery.

**Accepting or declining message requests opens the website.** No request was available to prove the buttons with.

**A reply can become an ordinary comment.** Instagram's website sends the number of the answered comment as a JavaScript number, which rounds its last digits. When that changes the number, Instagram does not find the comment and keeps the reply without its place. The applet cannot change the request. It shows the reply where Instagram put it once the list is read again.

**Insights in place of viewers.** Neither the phone page nor the desktop page of Instagram says who watched a story. The applet therefore offers the site's insights for the slide and promises no list of viewers.

**The website leaves a photo story as soon as it is reported as seen.** Instagram's page plays on by itself after five seconds and would report slides, and then other people's stories, that the reader never saw. It cannot be paused, so the applet takes it back to the page below. It returns for a like, a reply or a deletion.

**Every command is closed, also the ones that only open a page.** The renderer keeps a receipt for each command until the applet says it has seen the result. An open receipt blocks the same command on the same target, so an applet that was closed in the middle of an invitation could never invite that person again. It also counts towards a limit of 4,096 per account. The applet therefore writes each command down before it sends it and closes it once the result is known. A blocked command sends nothing. What happens next depends on the leftover:

- If it may have reached Instagram and the reader has not heard of it, the applet tells the reader and does not send the new command. The reader may be about to send the same thing twice.
- If its end is known, the reader was already told or it only opened a page, the applet closes it and sends the new command once more.

Commands that only open a page have a journal of their own. Leftovers of the desktop page are closed each time that page opens. When the renderer takes no more commands because too many are open, the applet closes what it can and tries once more.

**The website's address is not taken for granted.** Instagram sometimes rewrites its address just after the applet moved it, for example when a reel is still settling. The applet then believed it was on Home while the website showed a reel, and no further posts came. It now checks the address again when the account proof ended without a move of its own, and when a list got no answer.
