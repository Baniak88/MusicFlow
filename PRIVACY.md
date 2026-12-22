# Privacy

MusicFlow is local-first. It has **no advertising SDKs, no analytics, no crash reporting service,
no account and no server of its own.**

## Data stored on your device

| Data | Where | Purpose | Delete |
|---|---|---|---|
| Liked songs, saved albums, favourite artists, playlists | Room database | Your library | Library / backup restore |
| Listening history (track, time, listened ms, completed/skipped) | Room | History, "most played", on-device recommendations | Settings → Delete listening history; or turn off *Save listening history* |
| Up to 100 recent radio announcements while listening history is enabled | Memory only | Tap a title to search enabled providers | Delete listening history or exit the process |
| Preferred fallback provider per online track and automatic download choices per playlist | DataStore | Order fallback searches and queue new additions | Choose Automatic or turn off automatic downloads in the corresponding menu |
| Search history | Room | Suggestions | Settings → Delete search history, or per entry |
| Playback queue & position | Room + SharedPreferences | Resume where you left off | Clearing the queue |
| Last Home page (recommended songs, mixes, albums; titles and links only) | App files dir (`home_cache.json`) | Instant start | Replaced on every refresh; Clearing app data |
| Measured loudness per radio station (one number per station id) | SharedPreferences | A station starts at its own level instead of a loud first second | Clearing app data |
| Settings | DataStore | Preferences | Uninstall / clear data |
| Audio cache, artwork cache | App cache dir | Fewer downloads | Settings → Clear audio cache |
| Downloaded tracks (audio file as the source served it, its artwork, and a list of what is saved) | App files dir (`files/downloads`), private to the app; no storage permission | Offline playback | Per track (⋯ → Remove download), Library → Downloaded → delete all, or uninstall |
| Diagnostic events (max 300) | Memory only | Troubleshooting | Lost on exit; Diagnostics → Clear |

A download makes the same requests as playing the track (its source, then the audio and artwork
hosts); nothing else is sent.

Android cloud backup and device-transfer are disabled (`allowBackup=false`, data extraction
rules exclude everything); use *Backup & restore* to save a JSON file you control.

## Network connections

All remote connections use HTTPS; plain HTTP is refused in code for every request and redirect
(`CleartextGuard`). The single exception is the audio stream of an internet radio station that has
no HTTPS, while *Radio: allow unencrypted stations* is on (see the table).

| Host | When | Data sent |
|---|---|---|
| `music.youtube.com`, `www.youtube.com`, `youtubei.googleapis.com` | YouTube Music provider enabled: search, browse, stream resolution | Search terms, video/playlist/channel ids, locale & content country |
| `*.googlevideo.com` | Playing YouTube audio | Stream requests (byte ranges) |
| `charts.youtube.com` | Home → Trending | Content country |
| `suggestqueries-clients6.youtube.com` | Typing in Search | Partial query |
| `i.ytimg.com`, `*.googleusercontent.com`, `yt3.ggpht.com` | Artwork | Image URL |
| `lrclib.net` | Opening lyrics | Title, artist, album, duration |
| Hosts in your M3U files / direct links | Playing them | Standard HTTP request |
| `api.github.com` | Update check (at most every 6 h; Settings → *Check for app updates*, on by default, can be turned off) | Request for the public release list of the MusicFlow repository; no device or user identifiers |
| `github.com`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com` | Downloading an update: when you tap *Install*, or in the background if *Install updates automatically* is on (Settings, can be turned off) | Standard download request for the release APK and its `SHA256SUMS.txt` |
| `de1.api.radio-browser.info`, `fi1.api.radio-browser.info`, `de2.api.radio-browser.info`, `nl1.api.radio-browser.info` | Radio Browser enabled: browsing/searching stations, playing a station (its id is sent to `/json/url/…`, as the directory asks) | Search terms, country code, genre tag, station id |
| Radio station hosts | Playing a station you chose. HTTPS when the station offers it; plain HTTP only for stations that have no HTTPS and only while *Radio: allow unencrypted stations* is on (default on; turn it off to keep everything encrypted) — a network observer can then see which station you listen to | Standard streaming request (with `Icy-MetaData` for song titles) |
| `open.fm`, `www.rmfon.pl`, `player.eska.pl`, `front-api.grupazprmedia.pl` | Radio enabled: opening the Open FM / RMF ON / ESKA channel lists or searching radio (each list is fetched at most every 6 h), playing an RMF ON station (its server list); while one of their stations plays, its now-playing data every 20 s | Standard request (browser User-Agent), station id; no identifiers |
| `stream-cdn-1.open.fm` (after a playback token from `open.fm/api/user/token`), `*.rmfstream.pl`, `liveradio.timesa.pl`, logo hosts (`openfm-upload-api.wphcdn.cloud`, `www.rmfon.pl`, `static.rmf.pl`, `cdn.music.smcloud.net`); RMF ON station pages (`www.rmfon.pl/stacja/<name>`, read at most once a week to find each station's picture) | Playing / showing those channels | Standard streaming / image request |
| `musicbrainz.org`, `coverartarchive.org`, `archive.org` | MusicBrainz enabled: searching it, opening its albums/artists, artist pages (artist name lookup), album covers | Search terms, artist names, MusicBrainz ids; User-Agent with the app version |
| `api.audius.co` and the Audius content nodes it redirects to (`*.audius.co` and artist-run nodes listed by Audius) | Audius provider enabled: searching Audius, opening artists/playlists, playing Audius tracks; also the automatic fallback below | Search terms, track/user/playlist ids, the app name `MusicFlow`; no account |
| `api-v2.hearthis.at`, `hearthis.app` and the hearthis.at audio and image hosts (`*.hearthis.at`) | hearthis.at provider enabled: searching hearthis.at, opening profiles/sets, playing its tracks; also the automatic fallback below | Search terms, track/profile/set names, User-Agent with the app version; no account |
| The Invidious server you enter (Settings → *Invidious server*; off and empty by default) | Only when YouTube refuses your network with its bot check: the track's own video is fetched through that server instead | The YouTube video id of the track, the requested format; no account, cookies or identifiers. **The server's operator can see which videos you play.** Only HTTPS addresses are accepted |
| `soundcloud.com`, `api-v2.soundcloud.com`, `api-widget.soundcloud.com`, `a-v2.sndcdn.com`, `*.sndcdn.com`, `playback.media-streaming.soundcloud.cloud` | SoundCloud provider enabled: searching SoundCloud, opening and playing SoundCloud tracks | Search terms, track/set/user links, locale; no account |

Requests carry a generic browser or client User-Agent; no identifiers, cookies or tokens are
attached. One exception, off by default: with *Settings → YouTube Music mixes* turned on, YouTube
requests carry YouTube's cookie-consent answer (the `SOCS` consent cookie NewPipe generates). It
holds no identifier and is the same for every user. In the EU, YouTube serves its mixes only
after that answer. The YouTube provider can be turned off entirely in Settings; MusicFlow then makes no
YouTube connections. The same applies to SoundCloud, Audius and hearthis.at (separate switches).

**Automatic fallback.** When a track cannot play from its own source (removed, region-locked,
or YouTube's "confirm you're not a bot" check, common behind a VPN), MusicFlow searches the
other enabled sources (on-device music, then SoundCloud, then Audius, then hearthis.at) for the same artist and
title. Only those sources receive that search, and only while their switch is on. After a bot
check, a YouTube track first goes to your Invidious server, if you entered one (see the table).

## Permissions

`INTERNET`, `ACCESS_NETWORK_STATE` (streaming, connectivity monitoring), `FOREGROUND_SERVICE`,
`FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK` (background playback),
`FOREGROUND_SERVICE_DATA_SYNC` (downloads keep going in the background; granted at install, no
prompt; the service runs only while downloads are queued or running),
`READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE ≤ API 32` (only if you open *On this device*).
`REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION` (in-app updates of MusicFlow
itself: only APKs from this project's GitHub releases, after checking the SHA-256 checksum, the
package name, a higher version and the same signing certificate as the installed app; Android
asks you to allow installs once, and on Android 12+ later updates can install without a prompt;
turn off *Install updates automatically* to keep full manual control).
No location, contacts, microphone, phone or notification permission is requested.

## iPhone app (`ios/`)

The iPhone app follows the same rules: no ads, analytics, tracking, crash reporting, account or
server of its own.

- **On the device only:** likes, playlists and listening history (`library.json` in the app's
  Application Support folder, iOS file protection), settings (UserDefaults). Deleting the app
  deletes them.
- **Network:** the same hosts as the Android providers above, for the same actions:
  - YouTube Music: `music.youtube.com`, `www.youtube.com`, `youtubei.googleapis.com`,
    `*.googlevideo.com`, artwork hosts;
  - Radio Browser mirrors and station hosts;
  - `musicbrainz.org` and `coverartarchive.org`;
  - `github.com` only when you open *Source code* in Settings.
- **No cookies** are stored (the HTTP session keeps none), and no identifiers are sent.
- **Plain HTTP** is allowed by App Transport Security only for media
  (`NSAllowsArbitraryLoadsForMedia`), i.e. radio streams played by AVFoundation, and MusicFlow
  offers HTTP stations only while *Unencrypted radio streams* is on.
- **Permissions:** none. Background audio (`UIBackgroundModes: audio`) is a capability, not a
  permission prompt.

## Diagnostics

Logs are sanitised when written: signed stream URLs, `sig`/`n`/`pot`/`key`/`token` parameters,
`Authorization`/`Cookie` headers, bearer tokens, e-mail addresses and long secret-like strings
are redacted (`core/common/Sanitizer.kt`, covered by unit tests). Export happens only when you
choose a file location.
