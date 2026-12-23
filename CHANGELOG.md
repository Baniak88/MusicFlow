# Changelog

All notable changes are documented here. Format: [Keep a Changelog](https://keepachangelog.com),
versioning: [SemVer](https://semver.org).

## Unreleased

## [2.0.8] - 2026-12-23

### Android
- New source hearthis.at (DJ mixes, sets, podcasts), through its public API without an account: search
  tracks, profiles and sets, open pasted links, play, and use it as a fallback. It has its own switch
  in Settings → Music providers. Downloads are not offered.
- Songs from sources that state no loudness (Audius, SoundCloud, hearthis.at) are measured while they
  play and levelled like YouTube Music's, instead of playing louder. They start at a typical level and
  settle within seconds; a song played again starts at its measured level (until the app restarts).
- MusicBrainz, *All*: songs appear after the first request; artists and albums follow below them.

## [2.0.7] - 2026-12-22

### Android
- After several YouTube bot checks in a row, a new network (Wi-Fi, airplane mode toggled) works at
  once: the one-minute pause from the old address no longer carries over to it.
- Switching to another network of the same type (another VPN server, new mobile address) now also
  ends the bot-check pause and retries the refused track.
- The play button shows Play instead of Pause when playback stopped on an error.
- NewPipe Extractor 0.27.2, with Hilt 2.61: the older Hilt could not read its Kotlin 2.5 classes, which
  had blocked the automatic extractor updates. This release does not change YouTube streams.

## [2.0.6] - 2026-12-18

### Android
- Optional Invidious server (Settings → Music providers, off by default): when YouTube refuses your
  network with its bot check, the same video plays through that server, which YouTube sees instead
  of your address. The server's operator sees which videos are played (PRIVACY.md).
- Fewer YouTube requests, since bursts from one address trigger its bot check: Home is rebuilt at
  most every 30 minutes on start and when the network returns (pull to refresh still reloads),
  at most three catalogue requests run at once (stream requests are not held back), artist
  suggestions fetch eight artist pages instead of sixteen, and after a bot check YouTube streams
  pause for ten minutes (or until the network changes).
- After five bot checks in a row YouTube pauses for a minute; tracks refused meanwhile are now
  skipped like other bot-checked tracks, instead of being retried as a network error.

## [2.0.5] - 2026-12-18

### Android
- A YouTube track refused by the bot check with no replacement is skipped like an unavailable track,
  instead of being retried every two seconds without end.
- The bot-check message also explains shared mobile-data addresses (switch to Wi-Fi or toggle airplane mode).

## [2.0.4] - 2026-12-18

### Android
- YouTube's "confirm you're not a bot" check (it refuses every stream from an IP, often on mobile
  data) is no longer retried: the track goes straight to its replacement, and for three minutes
  (or until the network changes) further YouTube tracks do too, instead of waiting about 15 s each.
  The player no longer retries such a track up to seven times.
- A replacement served as HLS (SoundCloud) for a track queued as a file is re-queued after the first
  failed read instead of after seven retries (about 70 s).
- Look for a replacement in YouTube Music, SoundCloud and Audius at once, and try matching uploads
  side by side, preferring the artist's audio release: a replacement plays after the slowest
  source (at most 12 s) instead of after every source in turn (up to 36 s).

## [2.0.3] - 2026-12-18

### Android
- Age-restricted music videos ("Artist - Song (Official Video)") now find the song's audio release:
  the search uses the song's own artist and title, and a length difference of up to a minute
  (video intro or outro) is accepted for the same title, artist and version.

## [2.0.2] - 2026-12-18

### Android
- Remember the matching upload that replaced an age-restricted, region-locked or paid track, so it
  plays at once next time and downloads use it too. Never replace an explicit song with its clean edit.
- Home: the first digit of a mix's track count is no longer cut off by the card's rounded corner.
  Polish labels say "Mix" like YouTube Music.
- Build with the upcoming NewPipe Extractor release, which turns its item collectors into Kotlin classes.
- The extractor check names the first compiler error or YouTube error in its GitHub issue, and treats
  YouTube's "This content isn't available" on CI runners as an IP block (the same build plays on phones).

## [2.0.1] - 2026-12-17

### Android
- Start playback after 500 ms of buffered audio in Balanced mode and 350 ms in Low mode.
  Keep the larger startup threshold on unstable connections with the Large profile.
- Prepare the next song after playback starts, following queue edits and shuffle changes.
  Media3 may preload five seconds on validated unmetered connections outside Low and Data saver modes.
- Default to the best available mobile quality unless the listener saved a preference. Keep cached
  formats distinct when playing matches from another provider and prefer stereo at equal bitrates.
- Avoid decoding the whole queue on every player event and protect a new selection during cold start.

## [2.0.0] - 2026-12-17

### Android
- Use the same rounded search field on playlists, in the library, in the queue and on the Search tab.
- Group playlist actions into compact buttons, mark the current sort mode and keep the artwork
  stable while filtering. Show the total playing time when all track durations are known.
- Search local tracks, favourites, downloads, recent plays and most-played songs by artist, title
  or album. Play just the results. Hide bulk deletion while filtering downloads.
- Find a song in the queue without replacing the queue. Clearing the search restores the original
  scroll position. Reordering and clearing the queue are disabled while filtering.

## [1.7.1] - 2026-12-17

### Android
- Dismiss obsolete playback errors when audio starts. Show only the latest skip notice and
  let listeners close it manually.
- Keep the selected radio station on playback errors and offer a retry. For Meloradio and
  Radio Kiss FM on Open FM, look for a matching Polish HTTPS stream via Radio Browser.
- Search saved playlists, liked songs, albums and artists together. Local filters accept Polish
  names with or without diacritics. Playlist search also matches album names.
- Tap a drag handle to move a song without dragging. Keep playlist selections on rotation,
  add them to the queue together and confirm before clearing playback.
- Retry a failed search page without losing results. New searches cancel old pages and suggestions.
- Browse lyrics manually, return to the active line and retry failed requests. Network changes
  refresh the quality picker, and the sleep timer updates while its dialog is open.
- View remaining audio storage and download progress. Clear pending downloads while keeping
  saved songs. Detect truncated files on startup and safely retry cancelled downloads.
- Restore playlists and favourites in one database transaction. Handle large exports, malformed
  M3U entries and repeated pages during import. Report failures when a file cannot be opened.

## [1.7.0] - 2026-12-16

### Android
- Search a playlist by title or artist and sort by title, artist, play count or date added. Switch back to
  playlist order for drag-and-drop. Long-press to select songs, or select all visible results.
  Duplicate selection keeps the first entry for each track ID. The playlist menu can undo the last ten removals during a visit.
- Choose automatic downloads for a playlist from its menu. This queues eligible existing songs
  and later additions from the track menu. Turning it off keeps saved files.
  Downloaded now offers a limit for new audio files and a single retry for all failures.
- Listening history offers weekly and calendar-year rankings, recent discoveries and tracks
  last heard at least 30 days ago. Rankings exclude skipped plays. Tap recent radio titles
  from this session to search for them.
- See the active source on the player, search for another version from a song menu or choose
  which enabled online source to try first on failure. Automatic matching checks recording versions.

## [1.2.6] - 2026-12-08

### Changed
- **Removing a song from a playlist is in its ⋯ menu** ("Remove from playlist", at the end), no
  longer a button in every row that was easy to tap by mistake. A message with **Undo** puts the
  song back at the same place. Reordering by the drag handle stays.

## [1.2.5] - 2026-12-02

### Changed
- **Faster MusicBrainz:**
  - the one-request-per-second pause now counts from when each request starts, as MusicBrainz
    asks; before, it counted from the end of the previous answer, adding its whole duration to
    every request;
  - answers are kept for 10 minutes, so switching filters (Songs / Albums / Artists) or
    reopening a page needs no request.
- **Artist photos for MusicBrainz artists:**
  - MusicBrainz keeps no images, so search results and artist pages take the photo of the
    artist with exactly the same name on YouTube Music, when YouTube Music is on;
  - no other service is contacted.
- **Quick picks:** every page has three songs, with no shorter last page.

## [1.2.4] - 2026-12-01

### Changed
- **New app icon:** a sound wave (equalizer bars) inside an open ring, green to teal on near
  black, matching the app's accent. The themed (monochrome) icon and the status-bar icon match.
- **Continue listening** is an even grid of compact tiles (two columns, up to three rows). It
  replaces the swipeable list, which looked unbalanced with a single song.
- **Switches:** off is clearly a switch too, with a light knob and a visible outline, in
  Settings and the equalizer.
- **Mixes never show a blank tile:** without the seed song's artwork, the first song's is used.
- **The empty Downloaded page** uses the same title-and-hint layout as the other empty pages.

## [1.2.3] - 2026-12-01

### Changed
- **Recommendations stay closer to your taste:**
  - fan re-uploads are left out of suggestions and autoplay: video file names such as
    "….mpg", lyric/"tekst" videos, full albums;
  - VEVO channel names show as the artist ("KombiiVEVO" → "Kombii");
  - *Artists for you* lists only real artist channels: verified, "Topic", or with a releases
    tab.
- **When YouTube refuses its song mixes for lack of cookie consent (EU)**, Home says so in a
  card that opens Settings. Without the mixes, suggestions come from plain related videos.
- **"Discover new music" is renamed *Discover*** ("Similar artists you have not listened to
  yet"), so it is not mistaken for new releases, which are in *New this week*.

## [1.2.2] - 2026-12-01

### Fixed
- **Add to queue and Play next now play when nothing is playing.** Before, playback started only
  if the queue was completely empty. After the previous queue had finished, or had stopped on an
  error, the songs were added but stayed silent, and Play started the old queue from its first
  song. Now playback starts at the added song. A paused player stays paused.

## [1.2.1] - 2026-12-01

### Changed
- **"New releases" are new releases:**
  - Home lists albums, EPs and singles by the artists you like and play most, released this
    week (*New this week*), or this month when the week has fewer than four;
  - each card shows the release date;
  - dates come from MusicBrainz;
  - with MusicBrainz switched off, the section shows this year's albums of those artists from
    YouTube Music (*New this year*);
  - before, it was a search for "new music 2026" playlists.
- **Shorter title:** *Artists for you*, PL: *Polecani wykonawcy*.
- **It lists only real artist pages,** those with albums or singles. Personal and fan channels
  (e.g. "batpl") and VEVO video channels are left out.

## [1.2.0] - 2026-12-01

### Added
- **Settings → Sources → YouTube Music mixes (accept YouTube cookies)**, off by default:
  - in the EU, YouTube refuses its mixes ("radio" of a song) until its cookie consent is
    accepted, so recommendations and autoplay fell back to plain "related videos", with music
    videos and random uploaders;
  - with this on, MusicFlow sends YouTube's consent answer, which holds no identifier, and gets
    the real YouTube Music mixes;
  - NewPipe offers the same switch.
- **Home opens instantly:**
  - the last Home is remembered and shown at once, then replaced by a fresh one when it is ready;
  - offline, or when a refresh fails, the last Home stays instead of an error.
- **Skipped songs are explained.** When a song cannot be played from any source and the player
  moves on, a message says which song and why, e.g. *Skipped "…": age-restricted*. This also
  applies when you are offline and the player jumps to the next downloaded song.
- **Downloads continue in the background.** They no longer stop when you leave the app: a
  background service with a progress notification runs while songs are downloading, then stops
  by itself. It needs the install-time permission `FOREGROUND_SERVICE_DATA_SYNC`; you are not
  asked anything. The notification shows only if notifications are allowed for MusicFlow;
  Library → Downloaded always shows progress.
- **Settings → Storage → Download over Wi-Fi only:** downloads wait for Wi-Fi instead of using
  mobile data, marked *Waiting for Wi-Fi*.

### Fixed
- **Readable diagnostics:** the exported log names errors by their real class, e.g.
  `ProviderError$Restricted`, instead of shortened codes such as "ns3" or "hp4".
- **Age-restricted and other refused songs can be downloaded.** The download is taken from
  another upload of the same song (YouTube Music "Topic" audio, or Audius), with the same
  matching rule as playback.

## [1.1.4] - 2026-12-01

### Fixed
- **Finding another source now works during playback.** The player asked for streams by id
  only, so the search for the same song elsewhere never ran while a song was playing (only when
  the next song was being prepared). This covers the YouTube Music "Topic" upload, SoundCloud,
  Audius and on-device copies. The resolver now gets the song's title, artist and duration from
  the queue or the library, including songs added by autoplay.

## [1.1.3] - 2026-12-01

### Fixed
- **RMF ON station pictures:**
  - most RMF ON stations showed a blank tile, because their old picture address only works for
    the four main stations;
  - each station's picture now comes from its page on rmfon.pl, read once and remembered for a
    week;
  - names like "RMF R&amp;B" now read "RMF R&B".
- **"Artists you may like" on Home has photos:**
  - each artist's page is opened for its picture;
  - uploader accounts without an artist page or photo (e.g. fan channels) are left out.

## [1.1.2] - 2026-12-01

### Fixed
- **Songs YouTube marks as age-restricted ("Sign in to confirm your age") now play when the song
  exists elsewhere:**
  - MusicFlow first looks for another upload of the same song on YouTube Music, usually the
    artist's audio-only "Topic" version, which is rarely restricted when the music video is;
  - then it tries SoundCloud and Audius;
  - the same title/artist/duration match rule applies.
- **Clearer errors:**
  - these failures are now reported as age-restricted rather than "unavailable";
  - a "not a bot" sign-in request is reported as the VPN / bot check.

## [1.1.1] - 2026-12-01

### Changed
- **No "beta" in release files:**
  - the APK is now named `MusicFlow-<version>.apk`;
  - the built-in updater follows these names, and still the older `-beta.apk` ones.
  - It is the same build, signed with the same key, so it installs over 1.1.0.
  - 1.1.0 looks only for the old names, so install 1.1.1 from GitHub once; later versions
    update from inside the app again.
- **Download all is always shown** on albums, playlists, artist pages and Liked songs that have
  songs. When none of them can be saved (radio, SoundCloud), tapping it says so instead of the
  button being hidden.

## [1.1.0] - 2026-12-01

### Added
- **Downloads for offline listening:**
  - *Download* in a song's ⋯ menu;
  - *Download all* on albums, playlists, artist pages and Liked songs;
  - *Library → Downloaded* lists saved songs with progress, retry, cancel and the space used;
  - downloaded songs carry a small mark in every list.
- **How it works offline:**
  - a downloaded song plays from the saved file wherever it is started: lists, the queue,
    Android Auto (*Library → Downloaded*);
  - volume levelling keeps working offline;
  - without a network, playback skips ahead to the next downloaded song instead of waiting.
- **Storage:**
  - files are kept in the app's private storage as the source served them (no re-encoding);
  - they are removed when the app is uninstalled.
- **What can be downloaded:** YouTube Music, MusicBrainz matches and Audius. Not live radio, not
  SoundCloud (it only streams in segments), and not on-device music, which is already local.
- Downloads run while the app is open or playing.

## [1.0.1] - 2026-12-01

### Changed
- **Long titles scroll:** in the player and mini player, a title or artist line that does not fit
  slowly scrolls left (after a short pause, repeating), so the whole text can be read. This covers
  radio "now playing" and YouTube titles alike; short texts stay still.
- **Radio "now playing":** a station's single "Artist - Title" text is split. The song shows as
  the title; the artist and the station show below it.

## [1.0.0] - 2026-12-01

First stable release; same code as 1.0.0-beta.28. The beta pre-releases are no longer published.

### Changed
- The app's version reads `1.0.0` (no "-beta" suffix).
- The APK is still signed with the project's test key and keeps its `.beta` application id, so
  installed copies update in place; the file name keeps `-beta.apk` for the built-in updater.

## [1.0.0-beta.28] - 2026-12-01

### Fixed
- **Shuffle:**
  - every track of a shuffled list now plays once, starting with the chosen (or random) track;
    before, a list could stop after about half of it;
  - tracks added later (Add to queue, autoplay) land among the tracks still to come;
  - *Play next* plays next while shuffling too;
  - the queue shows the order tracks will actually play.
- **Tabs:**
  - tapping a tab always opens its main page, not a sub-screen left open earlier;
  - tapping the current tab again returns to its main page, and there scrolls to the top.
- **Radio volume (e.g. RMF ON, mastered at about −7 LUFS):**
  - a station no longer starts too loud for the first seconds;
  - the level measured for each station is remembered, so it starts at its own level next time;
  - a new station starts at a typical radio level;
  - switching stations measures the new one from scratch.

### Not added
- **DI.FM:** its free public streams no longer exist (the servers in its playlists don't
  resolve), and only account streams remain. Not included.

## [1.0.0-beta.27] - 2026-11-28

### Added
- **Audius** as a new source:
  - open music platform; artists publish their own tracks;
  - search for songs, artists and playlists, with artist and playlist pages;
  - large artwork;
  - switch in Settings → Sources.
- **Smart fallback.** When a track won't play from its source, MusicFlow looks for the same
  recording elsewhere:
  - covers removed or region-locked tracks, and YouTube's "not a bot" check behind a VPN;
  - order: on-device copy, then SoundCloud, then Audius;
  - only a reliable title/artist/duration match is used;
  - diagnostics show which source played.

## [1.0.0-beta.26] - 2026-11-27

### Changed
- **YouTube with a VPN.** YouTube refuses anonymous playback from many VPN and data-centre
  addresses ("confirm you're not a bot"). MusicFlow cannot avoid that. It now says so
  explicitly, and suggests turning the VPN off for YouTube Music, excluding MusicFlow in the
  VPN app (split tunnelling), or another VPN server. Before, this showed a generic "rate
  limited" message.

## [1.0.0-beta.25] - 2026-11-27

### Added
- **sunshine live tile again, clearly labelled**:
  - named *sunshine live (German address only)* in Explore and Android Auto;
  - the channels are geo-restricted to Germany by the broadcaster, so they play only when the
    phone has a German address, e.g. through the user's own VPN;
  - MusicFlow itself does not route around the restriction (no proxy).

## [1.0.0-beta.24] - 2026-11-27

### Fixed (layout polish, from tester screenshots)
- **Filter chips:**
  - Home, Library and Search now fit in one line, equal width, with nothing cut off at the
    screen edges (`ChipRow`);
  - Explore's six groups scroll from the screen edge, keeping the margin.
- **Home, *Continue listening*:** whole pages with page dots, instead of half-visible artwork
  peeking from the next page.
- Screenshot test (opt-in, `MF_SCREENSHOTS=<dir>`) renders the main screens to PNG for review
  without a device.

## [1.0.0-beta.23] - 2026-11-27

### Changed
- **New look** (from the approved mockups):
  - near-black, flat dark cards instead of glass and colour glows;
  - bold accents;
  - an accent-tinted mini player above a flat navigation bar, with the selected tab in the
    accent colour.
- **Accent colour of your choice** (Settings → Appearance → Accent colour): green (default),
  violet, blue, orange, pink or red. Buttons, selection, progress and the like heart follow it;
  text on the accent switches between black and white for contrast.
- Library: compact shortcut cards (Liked songs on the accent) and bolder playlist rows.
- Explore: solid colour category cards with a tilted tile.
- Player: the artwork sits on a "vinyl record" with an accent ring.

### Improved
- **Sharper covers:**
  - YouTube Music covers are requested at 1080 px (was 720);
  - YouTube video frames use the 1280×720 image, without the black bars of the 4:3 one, and
    fall back automatically when it does not exist;
  - MusicBrainz covers come at 500 px (was 250).

## [1.0.0-beta.22] - 2026-11-27

### Removed
- **sunshine live tile.** Its streams are geo-restricted to Germany. Outside it the server
  still answers normally (HTTP 200) but plays an announcement that the service is unavailable
  in this country. The beta.21 live test only checked the HTTP status and wrongly reported the
  channels as working. MusicFlow does not circumvent geo-restrictions, so the tile is gone.
  Search still finds the stations in the directory.

## [1.0.0-beta.21] - 2026-11-27

### Added
- **sunshine live channels** (Germany): about 58 channels, e.g. House, Trance, Techno, Die 90er,
  Classics, EDM, Hardstyle, Eurodance and Lounge.
  - Shown as a tile in Explore and in Android Auto (Radio).
  - The list comes from the Radio Browser directory, and only entries whose stream really is
    sunshine live's own server are kept.
  - Not geo-restricted: 40 of the channels answered from a server outside Germany (live test).
  - Plain-HTTP directory entries for their servers are played over HTTPS.

## [1.0.0-beta.20] - 2026-11-27

### Fixed
- **Open FM is back and plays.** A tester's decoder plugin pointed to the missing step:
  - Open FM's web player first asks its public token endpoint (`open.fm/api/user/token`, no
    account) for a signed stream address, and MusicFlow now does the same;
  - with the token the CDN serves the stream (AAC 192 kbps HLS);
  - an expired token is renewed automatically.

  The beta.19 note was wrong: the 403 came from the missing token, not only from the player's
  anti-ad-block layer.

## [1.0.0-beta.19] - 2026-11-27

### Fixed
- **Radio "RDS" in the app.** The song playing now (title, artist and cover from RMF ON and
  ESKA, or the title sent in the stream) now also shows in the player and the mini player.
  Before, it appeared only in the notification and Android Auto.
- After a station announced a new song, the next station change could be ignored: it was not
  added to history and got no now-playing updates. A test covers the metadata update.

### Removed
- **Open FM.** Its streams play only through Wirtualna Polska's own player: it encrypts the
  stream address to defeat ad blockers, and the server refuses any other request (HTTP 403).
  MusicFlow does not circumvent that protection, so the Open FM channels are gone instead of
  failing. RMF ON and ESKA stay, because their streams are public.

## [1.0.0-beta.18] - 2026-11-27

### Added
- **Android Auto: the whole app**, in four tabs:
  - Home: continue listening, recently played, most played, trending;
  - Library: liked songs, playlists, saved albums, favourite artists, on this device;
  - Radio: Open FM, RMF ON, ESKA, popular here, worldwide, genres (stations as a grid);
  - Explore: genres, moods, decades and charts.
- Choosing a song or a station in Android Auto plays the rest of its list after it.
- Voice/text search in Android Auto also finds radio stations ("RMF FM").
- **Loudness normalisation for radio.** Stations carry no loudness data, so MusicFlow now
  measures each stream while it plays and steers it to the same target as songs:
  - measurement follows EBU R128 / BS.1770 (K-weighting, gated 400 ms blocks);
  - the gain changes slowly (−15…+9 dB), and boosts go through a soft limiter;
  - it follows the *Volume normalisation* setting (Off / Quiet / Normal / Loud).

- **"RDS" for radio: the song playing now.**
  - Open FM, RMF ON and ESKA publish what they play. MusicFlow reads it every 20 s while a
    station plays and shows title, artist and, for RMF ON and ESKA, the album cover.
  - Shown in the player, the notification, the lock screen and Android Auto.
  - Other stations keep using the title sent in the stream (ICY).

### Fixed
- Open FM: every stream request (also HLS chunk lists and segments) now carries the headers of
  Open FM's own web player (browser User-Agent, Origin and Referer). Not verifiable from here:
  the CDN refuses servers outside Poland.

### Changed
- *Add to playlist* is a glass sheet with playlist covers instead of a plain dialog.
- Home, *Continue listening*:
  - the rows use the full width, so titles are no longer cut;
  - the per-row play button is gone (tap the row);
  - only the playing track shows bars.
- Home, *For you* mixes: a dark scrim at the bottom instead of a violet overlay, so the cover
  stays visible and the title is readable.
- Mini player: the output-device icon (e.g. Bluetooth) moved into the subtitle line.

## [1.0.0-beta.17] - 2026-11-27

### Added
- **Open FM, RMF ON and ESKA** channels, read from the broadcasters' own websites
  (unofficial):
  - about 200 Open FM channels, 154 RMF ON stations and 15 ESKA channels;
  - shown first in Radio search;
  - Android: Explore tiles *Open FM channels*, *RMF ON stations* and *Radio ESKA channels*;
  - iPhone code (not released): Open FM / RMF ON / ESKA tiles on Home;
  - RMF ON plays MP3 128 kbps, with AAC as a fallback.

### Known limitation
- Open FM refused its streams (HTTP 403) from servers outside Poland, so playback could not be
  verified here.

## [iOS 0.1.0-beta.1] - 2026-11-26

### Added
- **MusicFlow for iPhone** (stage 1), a native SwiftUI app in `ios/`, iOS 17+:
  - YouTube Music search and playback (AAC 128 kbps, or 48 kbps in data-saver mode);
  - Radio Browser stations: search by name, city and genre, popular stations and live titles;
  - MusicBrainz catalogue, played only through a reliable YouTube Music match;
  - background playback with lock screen, Control Center, headphone and car controls;
  - a queue (play next, add, shuffle, repeat, reorder), likes, playlists and history, all
    stored on the device;
  - the glass look of the Android app, in Polish and English.
- iOS workflow on a macOS runner:
  - runs unit tests with recorded responses, live provider tests and a UI test with
    screenshots;
  - builds an unsigned IPA for sideloading (see `docs/IPHONE.md`).

## [1.0.0-beta.16] - 2026-11-26

### Changed
- Player: the *Lyrics* tab at the bottom is gone (lyrics are in the ⋯ menu); the bottom row keeps
  shuffle and repeat.
- Explore and Library in the glass style: frosted category tiles with a coloured glow and icon;
  Library shortcuts as glass tiles with gradient icons; glass header buttons.
- Consistent accent everywhere: chips are a violet→magenta gradient when selected and glass
  otherwise; the dark theme always uses the violet glass palette (wallpaper colours now apply to the
  light theme only); glass search field; violet tonal buttons; a more opaque bottom dock.

## [1.0.0-beta.15] - 2026-11-26

### Changed
- **New "glass" look** (tester's reference design): dark backdrop with soft ember / magenta / violet /
  ocean glows; round glass buttons; Home with menu and search buttons and rows with gradient play
  buttons; mini player with round artwork, like and gradient play button; full player with round
  artwork in a glass ring, audio-style (decorative) progress bar, gradient play button, previous/next
  glass buttons, add-to-playlist and like next to the artist, and a curved **Lyrics** tab that opens
  a full-screen lyrics panel over the blurred artwork (current line highlighted, tap a line to seek).
- **New app icon** matching the design (glass ring with a violet→magenta play button over the glows);
  themed (monochrome) icon included.
- **Faster start of playback**: the first songs of search results, opened albums/playlists and Home
  quick picks are resolved in the background (max. 3, never radio or local files), so tapping them
  starts almost instantly; playback now starts after 1 s of buffer (was 1.5 s).

### Fixed
- **"Adding to a playlist / to the queue doesn't work"**: it worked, but the confirmation was hidden
  under the open player, and *Play next* / *Add to queue* showed none. Confirmations now appear above
  everything, also for the queue. Covered by UI tests.

## [1.0.0-beta.14] - 2026-11-26

### Fixed
- **"Unexpected error (… was cancelled)" while typing a new search**: a replaced search reported its
  cancellation as an error (and a late result could overwrite newer ones). Cancellations are no
  longer errors anywhere in the UI, and only the current search may update the screen.
- **HLS radio stations stopping with "Source error"**: follow-up requests (playlist refreshes,
  segments) went through the disk cache, so live playlists went stale; for HTTP stations the HTTPS
  guard also blocked them. Such requests now bypass the cache, and may use HTTP only while
  *Radio: allow unencrypted stations* is on. SoundCloud segments are still cached.
- **DRM-only SoundCloud tracks**: a clear message ("DRM-protected … skipping") instead of
  "content unavailable"; the queue continues with the next track.

### Changed
- Settings is now one tap away from Library and Explore too (gear icon), not only from Home.

## [1.0.0-beta.13] - 2026-11-25

### Fixed
- **Radio search**: words typed together are split ("danceradio" → "dance radio", "openfm" →
  "open fm"), an exact station name wins, and a country code in the query ("danceradio cz") prefers
  that country. Verified live: Sunshine Live, Dance rádio CZ and Radio FAMA Kielce are found first
  and play.
- **Radio sound quality**: the directory lists many stations several times (e.g. AAC+ 32 kbps next
  to MP3 192/320 kbps); only the best-sounding version of each station is shown, and the list shows
  its format and bitrate as reported by the directory.

### Known limitation
- Open FM: the directory only contains third-party relays (reconv.pl) that refuse playback
  (HTTP 403); Open FM's own streams are not published in Radio Browser.

## [1.0.0-beta.12] - 2026-11-25

### Fixed
- **Radio search missed many stations** (e.g. "Radio Fama Kielce"): it matched only the whole phrase
  in station names, and only HTTPS stations were offered. Now every distinctive word is searched
  in names and regions (plus genre tags) and stations matching the most words come first; local
  stations without HTTPS play when *Radio: allow unencrypted stations* is on (default, Settings →
  Providers). HTTPS stays enforced in code (`CleartextGuard`) for everything else.
- Release workflow compared the signature with an older beta; it now uses the newest release.

## [1.0.0-beta.11] - 2026-11-25

### Added
- **Internet radio (Radio Browser)**: ~50 000 stations — search by name or genre, Explore → Radio
  (popular in your country, worldwide, pop/rock/dance/jazz/classical/news), live playback (HTTPS
  only, never cached), the current song from the station shown as now playing.
- **MusicBrainz**: search recordings, albums and artists; albums with tracklists and Cover Art
  Archive covers; artist discographies and facts; *About · MusicBrainz* on YouTube/SoundCloud artist
  pages (exact matches only). MusicBrainz tracks play through YouTube Music only when title, artist
  and duration agree — otherwise they are reported as unavailable, never guessed.
- Search source chips now: YouTube Music · SoundCloud · Radio Browser · MusicBrainz; switches for
  each in Settings → Providers.

### Fixed
- **SoundCloud tracks that "are unavailable"**: monetised label tracks are served by SoundCloud
  only as DRM-encrypted HLS (`cbc/ctr-encrypted-hls`), which MusicFlow does not decrypt. They now
  play the identical recording from YouTube Music when title, artist and duration agree; otherwise
  the message says the track is DRM-protected. Queue items are re-typed (HLS ↔ file) to match the
  stream actually returned.
- History: tapping a song plays it and then the following songs of the list.

## [1.0.0-beta.10] - 2026-11-25

### Fixed
- **SoundCloud search failing with "unexpected error"**: when SoundCloud found nothing in one
  category, NewPipe's *NothingFoundException* surfaced as an error and, for the tracks category,
  failed the whole *All* search. No results are now an empty list (also for YouTube), and *All*
  shows whatever categories succeeded.
- Unexpected errors now show their technical reason under the message, so a screenshot is
  enough to diagnose them.

## [1.0.0-beta.9] - 2026-11-25

### Added
- **SoundCloud** (experimental, NewPipe Extractor): search tracks / artists / sets, open sets,
  albums and artist pages, related tracks, pasted links, playback (HLS: AAC 160 / MP3 128 /
  Opus 64 kbps by quality setting). Source chips in Search; switch in Settings → Providers.
  SoundCloud Go+ previews are reported as restricted, not played as full tracks.
- **Background updates**: every ~6 h MusicFlow checks for a newer release and (setting
  *Install updates automatically*, on by default) downloads, verifies (SHA-256, package,
  version, same signing key) and installs it — silently on Android 12+ after allowing installs
  once. New NewPipe Extractor versions (bumped automatically in CI) reach the phone this way.
  The Home banner now installs in the app; Settings shows the NewPipe Extractor version.

## [1.0.0-beta.8] - 2026-11-25

### Changed
- No code changes: first beta signed with the same key as its predecessor, to confirm
  in-place updates (beta.7 → beta.8) on devices.

## [1.0.0-beta.7] - 2026-11-25

### Fixed
- **Updates install over the previous version again.** The CI test signing key was never
  persisted, so every beta up to beta.6 was signed with a different key and Android refused to
  update. Betas now use a dedicated, cached test key; the release workflow verifies the
  certificate against the previous beta and refuses to publish on a mismatch. One last
  uninstall is needed when moving from beta.6 or older to beta.7.
- **Dynamic range compression (and the equaliser / quiet-track boost) silently stopping** until
  toggled off and on: the phone's own sound effects (invited to the session for system EQ apps)
  could take control of MusicFlow's effects or disable them. Effects now request above-normal
  priority, listen for loss of control, and are re-checked and restored on every play start and
  track change (rate-limited, so two apps never fight in a loop).

## [1.0.0-beta.6] - 2026-11-25

### Fixed
- **Crossfade now behaves like Spotify's**: fade curves follow the media positions instead of a
  timer that started only once the next track played. Previously a next track that needed 1–2 s
  to buffer (typical for YouTube) made the outgoing track stop abruptly mid-fade; now it always
  fades smoothly to silence at its own end while the next one fades in from its start.
- A short buffering stall of the incoming track no longer aborts the crossfade (only a user pause
  does), and the hand-over between the two copies of the outgoing track is aligned to within
  ~40 ms (start-up latency compensated), so there is no audible stutter at the start of the fade.

## [1.0.0-beta.5] - 2026-11-25

### Fixed
- **Crossfade gaps**: the outgoing track's tail is now pre-buffered by the fader ~6 s ahead and
  the switch happens only once the fader is audibly playing; if it is not ready in time the
  transition plays gaplessly instead of with a hole. Verified by simulations that check there is
  sound at every 50 ms step.
- **Sound quality**: defaults are now Best (Wi-Fi) / High (mobile) — Opus ≈160 kbps instead of
  AAC 128 kbps on mobile; normalisation on Quiet/Normal only attenuates loud tracks (no limiter in
  the signal path); boosting quiet tracks is limited to the *Loud* level.
- Text colours on the new transparent, gradient-backed screens.

### Added
- **Automatic NewPipe Extractor updates** (`.github/workflows/extractor-update.yml`): every 6 h CI
  checks the current extractor against live YouTube, picks up new NewPipe releases (or, if YouTube
  is broken, the latest `dev` commit), runs lint + unit + live tests, commits the bump and publishes
  a new beta. Failures open/update a GitHub issue instead of shipping a broken build.
- **In-app update notice**: MusicFlow checks the GitHub release list (at most every 6 h, can be
  turned off; *Check now* in Settings) and shows a Home banner with a download link. Nothing is
  downloaded or installed automatically; the library code is never replaced at runtime.

### Changed
- New look: plum gradient theme, pill chips, "Continue listening" rows with now-playing bars,
  one bottom dock with mini player + navigation, redesigned player ("Playing on <device>",
  share, thin progress, "Playing from <source>"), new app icon.
- Real audio output detection (phone, wired, USB, Bluetooth device name, car head units).

## [1.0.0-beta.4] - 2026-11-25

### Added
- **Loudness normalisation** (Settings → Playback, default *Normal*): per-track gain to a
  Spotify-like target (Quiet −19 / Normal −14 / Loud −11 LUFS) using YouTube's measured track
  loudness (no extra requests) or ReplayGain tags in local files. Cuts via volume, boosts (max
  +6 dB) via LoudnessEnhancer with limiter. Shown in the player's quality dialog.
- Optimised test build type `beta` (R8, ~9.5 MB instead of ~84 MB).
- Test builds are signed with a stable key, so new betas install over old ones.

### Fixed
- Navigation: double taps no longer open a screen twice; double "back" no longer pops two
  screens; fast transitions (were a slow 0.7 s cross-fade); tapping a liked song in Library plays
  it; Search no longer pops up the keyboard every time.
- Artist pages: albums/singles via album search when the channel exposes no releases tab;
  better matching of artist credits.
- "Volume levelling" renamed "Dynamic compression" to distinguish it from normalisation.

## [1.0.0-beta.3] - 2026-11-25

### Fixed (navigation, reported by a tester)
- Tapping the tab you are already in now returns to that tab's main screen (it did nothing
  when a sub-screen such as an artist or Settings was open).
- The current tab stays highlighted on sub-screens (artist, album, category, settings…).
- The search icon on Home switches to the Search tab instead of stacking Search on Home.
- Status-bar icons no longer overlap scrolling content (background behind the status bar).

## [1.0.0-beta.2] - 2026-11-25

### Added
- **Crossfade** (Settings → Playback → Crossfade, 0–12 s): Spotify-style overlap of consecutive
  songs with an equal-power curve; notification/lock screen/Android Auto follow the new song.
- **Audio quality in the player** (tap the format line or ⋮ → Audio quality). Applies immediately
  to the current song, keeping the position; shows what is actually playing.
- Pasting a YouTube / YouTube Music link into search opens that track or playlist.

### Fixed
- Many songs were missing from search: only YouTube Music's official catalogue was searched.
  Songs now also include YouTube uploads (merged, de-duplicated, exact matches first).
- Changing audio quality in Settings only affected the next song.

## [1.0.0-beta.1] - 2026-11-25
First test build.

## [1.0.0] - 2026-11-24 (internal)

### Added
- Multi-module Kotlin/Compose/Material 3 app (15 modules) with Hilt, Room, DataStore, Coil, OkHttp.
- Media3 playback service: background/screen-off playback, notification & lock-screen controls,
  headset/Bluetooth buttons, Android Auto browse/search, resumption, queue editing, shuffle,
  repeat, autoplay, sleep timer, speed, equaliser, volume levelling, skip silence.
- Streaming reliability layer: lazy resolution, expiry-aware cache, URL renewal on 403/410,
  exponential backoff, connectivity-driven recovery, chunked YouTube transport, request
  de-duplication, next-track pre-resolution, disk cache, circuit breaker.
- Providers: on-device music, direct HTTPS audio, YouTube Music (experimental, NewPipe Extractor
  v0.27.1), LRCLIB lyrics.
- Home, Explore (18 categories), Search (suggestions, history, filters, pagination), Library
  (likes, albums, artists, playlists with drag-and-drop, history, most played, local music),
  album/playlist/artist pages, full-screen player with gestures, synced lyrics, queue.
- Playlist import (public links, M3U), M3U export, JSON backup/restore, duplicate detection.
- Local recommendation engine and Discovery mode.
- English and Polish translations; per-app language selection.
- Settings, provider status, diagnostics screen with sanitised export, licences screen.
- GitHub Actions: CI, tagged releases, emulator device tests.

### Fixed during device verification
- MediaController accessed off the main thread (crash on start).
- Local provider was chosen as the primary catalogue over the online provider.
- MediaStore rows with `is_music = NULL` were hidden.
- Home showed nothing (instead of an error) when every online section failed.
