# Community and accounts

## Standing decisions

- **Manager role** (user request, 2026-11-23: "there's two types of accounts, admins and users, I want a third called managers, whose only diff between a normal user is that they can add accounts"). `Role.MANAGER` (stored as text in `users.role`, no migration needed) has the USER and MANAGER authorities, never ADMIN. Managers get an "Add account" entry (header icon and the phone menu sheet) leading to `/accounts/new`, a plain form (username, email, password) that always creates a USER account: `CreateUserHandler` refuses any other role from a manager, whatever the request says. Nothing else changes for them: no user list, no editing or deleting other accounts, no configuration, no official lists (those checks use `isAdminLike`). Admins and superadmins give or take the role in the existing admin create and edit forms (labelled "Manager"); an ADMIN may switch accounts only between USER and MANAGER, and may edit or delete managers like users. Role changes apply to open sessions at once (session revalidation). `GET /api/v1/me` reports `MANAGER`.

## Activity posts link to the poster's profile (2026-12-28)

User: "Under community tab I cant click someone elses profile". In the Activity feed the poster's picture and name both
open `/profile/{id}` (your own posts too). The name is the one keyboard stop, with a visible focus ring; the picture is a
second tap target for touch and mouse (`tabindex="-1"`, hidden from screen readers, so the link isn't read twice). Both are
at least 44px tall; the name's extra height is padding into the space above the post, so the layout is unchanged. The feed
rows carry the poster's id (`FeedItem.userId`). Profiles stay signed-in only, and private ratings still reach only their
owner. No API change (`/api/v1` doesn't use the feed rows).

## Community: People and Follow buttons (2026-11-23)

Requested by the user on 2026-11-23: "Community: list every user with a follow button? --> Yes and replace current follow
button bc its not very clear, and the unfollow button or button to show alr following them isnt very clear". Roadmap item 25.

- **A People directory on Community, beside Activity.** Every account except you, A-Z (ignoring case), each row an initial
  avatar, the username, "12 ratings" (movie ratings plus rated seasons: the same rows the feed shows, so the count matches what
  you'll see after following) and a Follow / Following button; the row links to the profile. "Following 2 of 5" sits beside the
  heading. It replaces the old right column's plain list of followed names (every row now says whether you follow them); the
  "Search users" box stays, at the top of People. Desktop: Activity | People (2:1, People at least 300px). Phones (900px and
  below): **People first**, then Activity, so following someone is one tap away and the feed below can grow without moving the
  button you just tapped. One query (`CommunityPeopleDAO`: two counts and an `EXISTS` per account), no paging: a self-hosted
  instance has a handful of accounts; page it if one ever grows past a few dozen. Added through `CommunityPeopleAdvice`, so
  upstream's `CommunityController` is untouched.
- **Admins are listed like everyone else.** The user had asked "is an admin account not supposed to show in community?": nothing in
  the code or these docs ever hid admin accounts from people (user search, profiles and following all include them); the only
  related rule is that *official list cards* show no owner, so those lists read as the site's. An admin is also a real person
  on the instance (on this one, the user's own account), and hiding it would stop friends following its ratings. So the
  directory shows admins with no badge. If the admin account should become a site-only account, hiding it is one `WHERE` in
  `CommunityPeopleDAO`.
- **One labelled button, three states, one size.** Not following: **"+ Follow"**, filled accent. Following: **"✓ Following"**,
  outlined on a soft accent fill, so "on" is obvious at a glance. With a mouse it reads **"Unfollow"** (red) on hover and on
  keyboard focus, so the click's effect is visible before you click; on touch screens (no hover) a tap first asks "Unfollow
  marisol?" (`data-confirm-touch`, a touch-only variant added to `confirm.js`). Following never asks. The three labels sit in one
  grid cell with only one visible, so the button is exactly as wide in every state (no jump, in any language); 40px tall, pill
  shaped. Right after you follow someone the new button is under your pointer and would at once read "Unfollow", which looks like
  the follow failed, so it keeps reading "Following" until the pointer leaves it or focus moves (`follow-button.js`, which also
  puts keyboard focus back on the new button). Screen readers get "Follow marisol" / "Following marisol, select to unfollow".
  Used on Community and on profiles (`fragments/follow-button.html`); the old icon-only profile button (user-round-check /
  user-round-x, no text) is gone. The title page's release bell ("Notify me") is a different feature and keeps its own design.
- **The button posts the state it shows** (`POST /user/follow/set`, `following=true|false`), not upstream's toggle
  (`/user/follow`, still there): with a toggle, a stale tab or a double tap could flip the follow the wrong way. In place via
  `data-inplace`: on Community it refreshes the button, "Following 2 of 5" and the Activity feed (which now includes their
  ratings); on a profile just the button. Toast: "Following marisol." / "Unfollowed marisol."
  (short: a longer hint wrapped to four lines on a phone). `429` shows inplace.js's toast. Without JS it is a plain form post that redirects back to the page it
  came from (`back` field, same-site paths only via `BackPath`); errors are flashed and shown on Community too.
- **User search is case-insensitive** and a typed `_` matches only `_` (it was a LIKE wildcard): see bugs-and-issues.md.

## Profile pictures (2026-12-19)

Asked by the user on 2026-12-19: "I want to be able to upload profile pictures, limit photo size or we auto size it down is
better". So big photos are shrunk, never refused for their file size. Roadmap item 45.

- **Where you change it: your own profile.** Your picture (or your initial) in the profile header carries a small camera
  badge; a tap opens a menu under it: **Choose a photo** and, once you have one, **Remove photo**, with the hint "Any photo
  works: big ones are shrunk to fit." It is a `<details>` (`fragments/avatar-editor.html`), so it opens without JS too. There
  is no settings page for it: the profile is where the picture shows, and where the other account settings already are.
  Choosing a photo saves at once (no extra Save step), in place: a ring spins over the picture, then every copy of your
  picture on the page (header, your posts, the header menu) is swapped from a fresh copy of the page and a toast says
  "Profile picture updated." Remove does not ask first (nothing is lost that can't be uploaded again).
- **Where it shows:** the profile header (80 px) and its posts, Community > People and the Activity feed (40 px), the
  people search dropdown, Admin > Users (where an admin can also change or remove it, 2026-12-28, see below), and the header: on the laptop the profile link shows your picture (26 px) instead
  of the person icon; on a phone the menu sheet's Profile item does (the top bar has no room for one more icon). Not on list
  cards ("by andre"): a tile has no room. Since 2026-12-20 a secret share link shows its owner's picture beside "A list
  by andre" ([below](#the-owners-picture-on-a-share-link-2026-12-20)). Without a picture
  everything looks as before: the initial in the clay gradient circle, and the person icon in the header.
- **Shrunk twice: in the browser, then on the server.** With JS (`avatar-upload.js`) the browser decodes the photo, turns it
  upright by its EXIF orientation, shrinks it to 512 px on the long side on a canvas and uploads a JPEG of a few dozen KB, so
  a 10 MB iPhone photo never meets the 2 MB upload limit, uploads fast on a phone, and its GPS position never leaves the
  phone (a canvas copy carries no EXIF). iPhone Safari decodes HEIC, so HEIC photos arrive as JPEG; Chrome on Windows cannot,
  and gets "This photo couldn't be opened here. Try a JPEG or PNG." (a JPEG or PNG it can't decode goes up as it is if under
  2 MB). The image is read through a `data:` URL, not a `blob:` one, because the CSP allows only `data:` images. Without JS
  the form posts the original (up to the existing 2 MB multipart limit) and the server shrinks it. Known limit: without JS a
  photo over 2 MB is refused by that limit before the app sees it, with no friendly message (not checked in a browser);
  with JS, which every phone and laptop browser runs, size never matters.
- **The server trusts nothing from the browser** (`avatar/AvatarImages.kt`): the type comes from the first bytes (JPEG or
  PNG only, so SVG, GIF animations, HEIC, WebP and HTML pretending to be a JPEG are refused before any decoder runs); the pixel
  size is read from the header, and anything over 8,000 px on a side is refused before decoding; only the centred square is
  decoded, subsampled to at most about 1,000 px (ImageIO `sourceRegion` + `sourceSubsampling`), once; it is scaled to 256 px,
  turned upright by its EXIF orientation (read from the raw bytes), drawn on white (PNG transparency) and re-encoded as a JPEG
  (quality 0.85). Only that file is stored, so EXIF (GPS, camera, date) never survives. Corrupt, cut-off and CMYK files get
  "That photo couldn't be read." The pictures are cropped to a centred square with no crop tool: a profile photo is usually
  centred, and a crop UI is a lot of screen for a phone; add one if the user asks.
- **Memory** (the user is cutting the Railway memory bill): measured in `AvatarImagesTest`, a 48 MP (7999 x 6000) 6.3 MB JPEG
  is processed with about 9 MB allocated in total (a full decode alone would be 183 MB) in about 1.3 s; the browser-shrunk
  uploads are a few dozen KB (release gate: a 5.2 MB 4032 x 3024 photo left the browser as 8-36 KB and was stored as
  3-9 KB; a real photo with more detail stores at about 10-25 KB). At most 2 pictures are processed at once (a third waits up to 5 s, then "Busy"). No in-memory
  image cache: pictures are read from the database when a browser doesn't have them, and browsers keep them a year. Pages find
  who has a picture with one small query per page (`AvatarLookup`: user id, username, version; never the bytes), only when the
  page shows an avatar.
- **Stored in Postgres, not on disk** (`user_avatars`, migration V1157: `user_id` primary key, `image bytea`, `version`): Railway's
  disk is wiped on every deploy and a volume adds deploy downtime. A stored picture is about 5-25 KB, so even a hundred
  accounts add about a megabyte. Deleting an account deletes its picture (`ON DELETE CASCADE`).
- **Served at `/avatar/{userId}?v=<version>`** (`version` = the first 16 hex characters of the picture's SHA-256): the current
  version's URL is cached by the browser for a year (`Cache-Control: private, max-age=31536000, immutable`), so a new picture
  gets a new URL; a stale or missing `v` gets the current picture with `no-cache` and an ETag (`304` when unchanged). Always
  `image/jpeg` with `X-Content-Type-Options: nosniff`. CSP needs no change (`img-src 'self'`).
- **Who can see a picture: any signed-in account**, the same as profiles (every profile and the People list are open to all
  accounts on the instance). Signed out, `/avatar/...` goes to the login page like every other page. `private` caching keeps
  shared proxies from storing them. *(Share links: superseded 2026-12-20 by [the owner's picture on a share
  link](#the-owners-picture-on-a-share-link-2026-12-20), served through the link's own URL; `/avatar/...` itself is
  unchanged.)*
- **API:** `GET /api/v1/me` has `avatarUrl` (the web URL, or null); `PUT /api/v1/me/avatar` with the image as the raw body
  (JPEG or PNG by its bytes, up to the API's 1 MB body cap, so an assistant should send a reasonably sized file),
  `GET /api/v1/me/avatar` (the stored JPEG) and `DELETE /api/v1/me/avatar` (`204`). See [api.md](../api.md#profile-pictures).

## The owner's picture on a share link (2026-12-20)

Asked by the user on 2026-12-20: "I want to be able to see prof picture of person on shared list even if im not logged in".

- **Where:** a list opened through its owner's secret link (`/s/{token}`, `list-shared.html`) shows the owner's picture
  (28 px, `.avatar.xs`) before "A list by andre", for signed-out and signed-in visitors alike; the owner's initial when they
  have none (`fragments/avatar :: photo`).
- **Not on a shared official list's page.** That page names no owner at all (official lists read as the site's:
  [official-and-saved-lists](official-and-saved-lists.md#standing-decisions)), signed in or out, so a picture there would
  show a person the page otherwise hides. If the user wants official lists credited to a person, that is a decision to
  change first; the picture would then come from a URL scoped the same way (for example `/list/{id}/owner-avatar`, open only
  while the list is public and official).
- **Served through the link, not `/avatar/{id}`** (`GET /s/{token}/avatar?v=<version>`, `ShareLinkPageController`): opening
  `/avatar/{id}` to everyone would let anyone collect every account's picture by counting ids. The link's URL serves only
  that list owner's picture, from the database, and only while the link is on; it takes no user id, so nothing in it can
  ask for anyone else's. A turned-off, replaced, unknown or malformed link, or an owner without a picture, gets an empty
  `404`. The answer is the same as `/avatar`'s (`AvatarImageController.serve`): the stored JPEG, `image/jpeg`, `nosniff`,
  `private, max-age=31536000, immutable` for the current version (a new picture gets a new `?v=`), a stale `v` revalidated
  by ETag; plus `X-Robots-Tag: noindex, nofollow` like the link's page.
- **Accepted trade-off of the year-long cache:** after the owner turns a link off or makes a new one, a browser that already
  loaded the picture through the old link may keep that copy in its own cache; the server stops serving it at once, and the
  old link's page is a `404` that shows no picture. The same holds for a picture the owner later removes or changes. Nothing
  outside that one browser can fetch it, and the cache is `private` (no shared proxy keeps it).
- **No extra lookups:** the page reads the owner's picture version with one primary-key query (`AvatarRepository.version`);
  still no TMDB or MDBList call. The CSP is unchanged (`img-src 'self'`).

## Admin > Users: its own tab, a search and pages (2026-12-28)

Asked by the user on 2026-12-28: "have user settings be under its own button users, with search bar and pagination for
users", then "user settings under admin should also allow changing users photo". Roadmap item 48.

- **Its own tab.** The admin area has three tabs on all three pages: Configuration (now only the general settings: the TMDB
  and MDBList keys), **Users** (`/admin/users`, `admin/users.html`) and Usage. Everything about accounts moved to Users:
  the cards, Create user, Edit, Revoke API tokens and Delete. The header's admin link still opens Configuration.
- **Search by name or email** (contains, any capitals; a typed `_` or `%` matches only itself, as in the people search).
  A plain GET form: type and press Enter or Search; the ✕ inside the box goes back to everyone. On phones the box takes the width beside a small Search button. Not live while typing: on an iPhone
  each keystroke would reload the page under the keyboard, and an admin search is a deliberate lookup.
- **20 accounts a page, newest first**, with Previous / Next and page links (first, last and the pages next to the
  current one, "..." between). On phones Previous / Next keep only their arrows so the row fits at 375 px. The database
  does the work: one `LIMIT 20 OFFSET n` query and one `COUNT(*)` with the same filter (`UserDAO.findPageMatching` /
  `countMatching`), never every account in memory. A page past the end shows the last one. A line says "57 accounts" or
  "3 accounts match "ana"", plus "showing 21-40" when there are several pages; nothing matching says "No users match".
- **The URL keeps the place.** `?q=&page=` (left out when empty / page 1), so a reload and the Back button work; every
  form on a card appends them to its action, and Edit, Delete, Revoke API tokens and the picture actions redirect back
  to the same search and page with their usual success or error message (`AdminUsersLinks`). Create user goes back to the
  plain list, where the new account is the first card.
- **An admin can change or remove someone's picture** from the card: the card's picture (or initial) carries the same
  camera badge and menu as your own profile's (`fragments/avatar-editor :: editorAt`, `avatar-upload.js`), shrunk in the
  browser and stored by the same handlers (256 px square, EXIF stripped, same 2 MB and type limits). Endpoints
  `POST /admin/users/{id}/avatar` and `/admin/users/{id}/avatar/delete` (CSRF; in place with JS, a plain form post
  without). **Who may:** the same as editing that account: a superadmin anyone; an admin themself, users and managers, not
  another admin or a superadmin (`AdminAvatarHandler`, the card shows no menu then); managers and users never (the
  `/admin/**` rule stops them first).
- **Permissions are unchanged:** `/admin/**` stays ADMIN / SUPERADMIN, and each card's buttons follow the same handler rules
  as before.
