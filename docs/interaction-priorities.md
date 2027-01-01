# Instagram interaction priorities

This list ranks all 121 journeys in the December 28 design. Frequency is an estimate based on repeated actions in a session. Within each group, work that keeps a common action in the applet comes first. Keep working steps as regression checks. The [delivery checklist](../TODO.md) tracks implementation separately.

For each action, check the account and destination before acting. On return, check the result and the original reading position. Preserve unfinished work if the outcome is uncertain.

## P0. Everyday actions and safe return

| Flow | User goal |
| --- | --- |
| 3.5 | Send a post to people |
| 5.2 | Reply to a story |
| 5.3 | Like a story |
| 6.2 | Write a comment or reply |
| 7.2 | Respond to a reel |
| 3.3 | Save a post to a collection |
| 11.2 | Send a message |
| 11.5 | Reply to or react to a message |
| 3.1 | Like or unlike a post |
| 3.4 | Repost |
| 9.2 | Follow someone |
| 3.11 | Unfollow from a post |
| 2.2 | Catch up on the feed |
| 5.1 | Watch stories |
| 7.1 | Watch reels |
| 6.1 | Read and sort comments |
| 8.2 | Search |
| 9.1 | Look at someone's profile |
| 10.1 | See what happened |
| 11.1 | Start a new chat |
| 1.1 | Sign in for the first time |
| 1.6 | Sign in again after the session ends |

## P1. Frequent choices and corrections

| Flow | User goal |
| --- | --- |
| 2.1 | Change feed |
| 2.4 | See a picture full screen |
| 2.5 | Read one post on its own |
| 3.2 | See who liked a post |
| 3.6 | Copy a link |
| 3.8 | Hide a post you don't want |
| 4.1 | Read a linked page and keep the post in reach |
| 5.4 | Use a sticker |
| 5.6 | See who watched your story |
| 6.5 | Edit or delete your comment |
| 7.3 | Change how a reel plays |
| 8.1 | Browse Explore |
| 8.3 | Remove recent searches |
| 9.3 | Ask to follow a private account |
| 9.11 | Look through someone's followers |
| 9.12 | Look after who you follow and who follows you |
| 10.2 | Filter notifications |
| 10.3 | Answer follow requests |
| 11.3 | Send something other than text |
| 11.4 | Send a voice message |
| 11.6 | Edit or unsend your message |
| 11.7 | Search messages |
| 11.11 | Handle message requests |
| 11.17 | Find things shared in a chat |
| 12.1 | Share a picture post |
| 12.2 | Share several pictures in one post |
| 12.3 | Share a reel |
| 12.4 | Write a caption with a mention |
| 12.10 | Keep or drop an unfinished post |
| 12.11 | Make a story |
| 13.1 | Find something you saved |
| 13.2 | Create a collection |
| 13.4 | Move or remove several saved posts |
| 1.2 | Switch account |
| 1.3 | Add another account |
| 1.5 | Sign out of or remove one account |
| 3.12 | Report something |
| 3.15 | Delete your own post |
| 9.8 | Block or unblock someone |

## P2. Occasional tasks and preferences

| Flow | User goal |
| --- | --- |
| 2.3 | Set up Favorites |
| 3.9 | Find out why a post was suggested |
| 3.10 | Pause suggested posts |
| 3.13 | Edit your own post |
| 3.14 | Archive your own post |
| 4.2 | Like or comment without leaving the page |
| 5.5 | Mute someone's stories |
| 5.7 | Delete a picture from your story |
| 6.3 | Comment with a GIF |
| 6.4 | Translate a comment |
| 6.6 | Manage a comment |
| 7.4 | Use or save a sound |
| 8.4 | Follow or hide a tag |
| 8.5 | Explore a place |
| 9.5 | Change how you follow someone |
| 9.6 | Mute or unmute someone |
| 9.7 | Restrict or unrestrict someone |
| 9.9 | Get notifications from one person |
| 9.10 | Find similar accounts |
| 9.13 | Edit your profile |
| 9.15 | Post your first picture |
| 10.4 | Answer from a phone notification |
| 11.8 | Mute a chat |
| 11.9 | Delete a chat |
| 11.10 | Leave, change or answer a note |
| 11.12 | Create a group |
| 11.18 | Call someone |
| 12.5 | Tag people in a picture |
| 12.6 | Add a place or music |
| 12.8 | Describe the picture and choose who sees it |
| 13.3 | Rename or share a collection |
| 13.5 | Delete a collection |
| 13.6 | Make or change a highlight |
| 13.7 | Look through your archive |
| 13.8 | Look back over what you did |
| 14.1 | Find a setting |
| 14.2 | Make your account private |
| 14.3 | Choose who is in close friends |
| 14.4 | Control what is suggested to you |
| 14.5 | Hide words you don't want to see |
| 14.6 | Free up space on this phone |
| 14.7 | Log out |
| 14.10 | Limit when notifications arrive |

## P3. Specialized or provider-managed tasks

| Flow | User goal |
| --- | --- |
| 1.4 | Reorder accounts |
| 1.7 | Get the applet working after Instagram changes its pages |
| 3.7 | Embed a post |
| 3.16 | Check how your post did |
| 9.4 | Contact a business |
| 9.14 | Share your code, or scan one |
| 11.13 | Manage a group |
| 11.14 | Leave a group |
| 11.15 | Set a nickname |
| 11.16 | Make messages disappear |
| 12.7 | Invite collaborators |
| 12.9 | Schedule a post and look after it |
| 12.12 | Go live |
| 13.9 | Take back likes in bulk |
| 13.10 | See your account history |
| 14.8 | Change your account type |
| 14.9 | Read the answer to a report |

## What the Android comparison showed

On a Samsung SM-M307F, the signed-in Instagram app and the installed Dev applet both opened Share over the same Home post. Both showed recipient search, recent contacts, Copy link and sharing through other apps. Instagram showed three columns of people. The applet showed four, as in design 02.27. Its search button used about half the sheet width. It also offered "Choose on Instagram" before anyone was selected. Choosing one recent contact opened a checklist, an optional message and a direct send button in the applet. Deselecting the contact and pressing Back returned to the post.

In both apps, tapping Reply in Comments opened the keyboard. Back hid the keyboard and kept the reply target. Cancelling the reply and closing Comments returned to Home. In the applet, opening Share over a reel and pressing Back restored the same eight button labels. A swipe advanced to another reel. Post options marked About this account and Report as website visits.

On the warm Dev feed, both attempts to open Share showed the sheet in the first accessibility snapshot after the tap. The tap and snapshot commands took 1.00 s on the first attempt and 0.97 s on the second. Opening Comments took 1.18 s by the same measure. Reels initially showed Loading, then the controls appeared. These samples include automation overhead. They cannot measure frame times, buffering or brief flashes. The comparison stopped before sending, posting, liking or saving. Story behavior below comes from the code.

## Work order and acceptance checks

1. **Keep sharing in the applet.** [ShareScreen](../src/main/java/applet/Share.kt) sends posts and reels to individuals. A group or story currently asks the reader to select recipients again on Instagram. Keep the four-column grid and checklist from designs 02.27 and 02.28. Give search the full available width. Keep Copy link and More apps in reach while contacts load. Offer to review a permitted link and optional note in the exact selected chat. Preserve its existing draft. Reserve a website visit for an explicit request or an unsupported selection. Check a cold inbox, a changed search, a group, a mixed selection and cancellation.
2. **Separate a message from a story reply.** [StoriesScreen](../src/main/java/applet/Stories.kt) opens Instagram to finish reactions and typed replies. Use the [chat preview](../src/main/java/applet/MessageOffer.kt) to let the reader review a plain message to the author. Label it as a message. Keep the linked reply option explicit until Instagram can confirm a reply to the exact slide. Only change the heart when that slide's like state can be verified. Try expired slides, disabled replies and a switch of author while editing.
3. **Show the confirmed comment.** [CommentsScreen](../src/main/java/applet/Comments.kt) jumps to the top for a new comment and expands the parent for a reply. A [previous check](verification.md) found a posted comment outside the visible area. Offer View for the confirmed comment or reply. Check its ID and parent with pinned rows and each sort. Keep the original list reachable through All comments. Retain unsent text on failure and check uncertain results before another attempt.
4. **Keep reel actions on the visible video.** [Reels](../src/main/java/applet/Reels.kt) checks that the page has stopped moving before play or pause. Apply that check to double taps, the side buttons and long presses. During a swipe, verify that a departing reel cannot receive an action. Repeat Share and Back on a settled reel. Check the first frame, pause state and sound on return.

For every step, require the same verified mobile and desktop accounts before showing private drafts or acting. Recheck the destination after interruptions. A preview, an inserted draft and an open website each leave delivery unconfirmed. Repeat the Home and Reels checks on the new build and record any website visits, lost positions or blank frames separately.
