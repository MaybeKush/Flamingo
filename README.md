<p align="center"><img src="fastlane/metadata/android/en-US/images/icon.png" width="150"></p>
<h1 align="center"><b>Flamingo</b></h1>
<h4 align="center">A fast, local music player for Android. Black, hot pink and white.</h4>
<p align="center">
    <a href="https://github.com/MaybeKush/Flamingo/releases">
        <img alt="Releases" src="https://img.shields.io/github/v/release/MaybeKush/Flamingo?color=FF1493&style=flat">
    </a>
    <a href="https://www.gnu.org/licenses/gpl-3.0">
        <img src="https://img.shields.io/badge/license-GPL%20v3-FF1493.svg?style=flat">
    </a>
    <img alt="Minimum SDK Version" src="https://img.shields.io/badge/API-24%2B-FF1493?style=flat">
</p>
<h4 align="center"><a href="/CHANGELOG.md">Changelog</a></h4>

## About

Flamingo is a local music player built for people with big libraries who want a power-user player that stays quick. It is a fork of [Auxio](https://github.com/OxygenCobalt/Auxio) (playback on Media3 ExoPlayer, tags read with TagLib), with a Poweramp-style interface on top: a big cover player, a waveform seekbar, a fully editable queue, ratings, lyrics, and a lot of ways to sort, filter and select your songs.

Everything runs offline on your device. The only things that touch the internet are the ones you start yourself: cover search and lyrics lookup.

## Features

**Player**
- Big cover player that slides up from the mini player. Tap the cover to play or pause
- Waveform seekbar that fills in as the song plays
- Four-way swipes on the cover (next, previous, lyrics, close), each one configurable. The animation follows your finger
- Rate songs by pressing the star under the cover and sliding to a rating
- Sleep timer, equalizer and a normalizer for loudness
- Optional skip ahead / go back buttons (Settings > Audio), with a skip length of 5, 10, 15 or 30 seconds. Off by default
- Resume playback when a headset or Bluetooth device connects

**Lyrics**
- Synced (`.lrc`) and plain lyrics, from a file next to the song, the song's tags, or looked up automatically on [lrclib.net](https://lrclib.net)
- Full-screen lyrics with the current line highlighted, tap a line to jump to it, swipe down to leave
- Find lyrics by title and artist, edit lyrics in a text editor (timed or plain is detected for you), romanize lyrics, or search them in your browser
- Search your library by lyrics

**Queue**
- Every upcoming song is listed, in the real shuffle order if shuffle is on
- Reorder, remove, select and act on songs in the queue like in any other list
- Songs you add by hand (play next, add to queue) are tinted pink
- Stop marker: drag the pink line anywhere in the queue and playback stops right after the song above it
- Several queues you can switch between, or send songs to a new or existing queue

**Library**
- Home with Songs, Albums, Artists, Genres and Playlists pages. Swipe sideways to change page
- Pinch to zoom any list between compact rows and big covers
- Sort by name, artist, date added, date modified, length, rating, play count and more, ascending or descending
- Filters for rating, date added and text. Recently added, most played and recently played lists
- Play counts and ratings are tracked per song
- Fuzzy search, plus search by lyrics
- Playlists with their own covers, duplicate finder, import and export
- Pick how your library is ordered when you first import it

**Selecting songs**
- Long-press a song to start selecting. Long-press another one to select everything in between
- A bottom panel shows up with All and Close on top and your actions below: add to playlist, queue, play next, delete, album art, edit tags, rate, share and more. Long-press any button to see its name
- The same song menu opens from the player, the queue and every list

**Files and metadata**
- Tag editor that writes into the file itself
- Album art search for songs and playlists
- Songs are always updated in place, never replaced by a copy

**Feel**
- Black background with hot pink accents and white text
- Edge dead space so back gestures stop hitting buttons and scrollbars
- Smooth fades and slides, hide-on-scroll navigation bar
- Opens straight into the player if something was playing last time

## Scrobbling

Flamingo publishes a standard Android media session with the title, artist, album and length of the current song, so scrobbling apps such as [Pano Scrobbler](https://github.com/kawaiiDango/pano-scrobbler) can pick it up. Allow Flamingo in the scrobbler's app list and give the scrobbler notification access.

## Permissions

- Storage (`READ_MEDIA_AUDIO`, `READ_EXTERNAL_STORAGE`) to read and play your music files
- All files access to read `.lrc` files next to your songs and to write tags and covers into your files
- Services (`FOREGROUND_SERVICE`, `WAKE_LOCK`) to keep the music playing in the background
- Notifications (`POST_NOTIFICATION`) to show what is playing
- Bluetooth (`BLUETOOTH_CONNECT`, optional) to resume playback when a headset connects
- Internet, only for cover search and lyrics lookup

## Download

Grab the latest APK from the [releases page](https://github.com/MaybeKush/Flamingo/releases). Updates install over the previous version.

## Building

Flamingo relies on a patched version of Media3 that enables some extra playback features, alongside TagLib for metadata parsing. This adds some caveats to the build process:
1. `cmake` and `ninja-build` must be installed before building the project.
2. The project uses submodules, so clone with `git clone --recurse-submodules`.
3. You cannot build this project on Windows, as the custom Media3 build runs shell scripts that only work on unix-based systems. WSL works.
4. Use JDK 21 and NDK `28.2.13676358`.

```bash
git clone --recurse-submodules https://github.com/MaybeKush/Flamingo.git
cd Flamingo
./gradlew assembleDebug
```

A release build needs your own keystore. Copy `keystore.properties` from your own setup (it is gitignored) and run `./gradlew assembleRelease`.

To run it on a phone, turn on Developer options (tap **Build number** 7 times in **Settings > About phone**), enable **USB debugging**, plug the phone in, accept the prompt and check it shows up with `adb devices`.

## Credits and license

Flamingo is built on [Auxio](https://github.com/OxygenCobalt/Auxio) by Alexander Capehart (OxygenCobalt) and its contributors, and keeps its license: [GPL v3](LICENSE).
