"""Write the names Spotify gives its own controls, in every language we have, for the page scripts.

Usage: python -X utf8 scripts/spotify-labels.py FOLDER
FOLDER holds Spotify's web-player label files, one per language: en.json, pt-PT.json, ...
The page names the file it uses: https://open.spotifycdn.com/cdn/generated-locales/web-player/<language>.<hash>.json
"""
import json
import re
import sys
from pathlib import Path

OUTPUT = Path(__file__).resolve().parent.parent / 'app/src/main/assets/appearance/spotify-labels.js'
X = 'web-player.your-library-x.'
SHUFFLE = 'web-player.smart-shuffle.button-'
KEYS = {
    'libraryOpen': [X + 'open-your-library'],
    'libraryClose': [X + 'collapse-your-library'],
    'create': ['web-player.global-nav-bar.create-button.label'],
    'pause': ['pause', 'playback-control.pause', 'playlist.a11y.pause', 'tracklist.a11y.pause'],
    'play': ['play', 'playback-control.play', 'playlist.a11y.play', 'tracklist.a11y.play'],
    'shuffleOff': ['playback-control.enable-shuffle', SHUFFLE + 'enable-shuffle-generic', SHUFFLE + 'enable-shuffle-specific'],
    'shuffleOn': ['playback-control.disable-shuffle', SHUFFLE + 'disable-shuffle-generic', SHUFFLE + 'disable-shuffle-specific',
                  SHUFFLE + 'enable-smart-shuffle-generic', SHUFFLE + 'enable-smart-shuffle-specific'],
    'shuffleSmart': [SHUFFLE + 'disable-smart-shuffle-generic', SHUFFLE + 'disable-smart-shuffle-specific'],
    'shuffleNotice': ['web-player.smart-shuffle.enabled-smart-shuffle', 'web-player.smart-shuffle.disabled-smart-shuffle'],
    'repeatOff': ['playback-control.enable-repeat'],
    'repeatAll': ['playback-control.enable-repeat-one'],
    'repeatOne': ['playback-control.disable-repeat'],
    'queue': ['playback-control.queue'],
    'queueSection': ['queue.now-playing', 'queue.next-in-queue', 'queue.next-from'],
    'queueEmpty': ['web-player.now-playing-view.empty-queue'],
    'clearQueueQuestion': ['queue.confirm-title-v2'],
    'clearQueue': ['queue.confirm-button-v2', 'queue.clear-queue'],
    'cancel': ['queue.cancel-button', 'desktop.settings.storage.cancel', 'explicit-content.dialog.cancel'],
    'done': ['web-player.aligned-curation.button.done', 'web-player.your-library-tags.done'],
    'alreadyAdded': ['duplicate.tracks.alreadyAdded'],
    'dontAdd': ['duplicate.tracks.dontAdd'],
    'addAnyway': ['duplicate.tracks.addAnyway'],
    'newPlaylist': ['web-player.aligned-curation.button.new-playlist', 'shared.library.entity-row.liked-songs.title'],
    'updates': ['web-player.notification-center.button-label'],
    'desktopApp': ['contextmenu.open_desktop_app'],
    'gettingStarted': ['web-player.onboarding-checklist.menu.title', 'web-player.onboarding-checklist.shelf.title'],
    'noResults': ['search.empty-results-title'],
    'playlist': [X + 'type-playlist', 'playlist', 'card.tag.playlist', 'web-player.search-modal.result.playlist'],
    'artist': [X + 'type-artist', 'artist', 'card.tag.artist', 'web-player.search-modal.result.artist'],
    'album': [X + 'type-album', 'album', 'card.tag.album', 'web-player.search-modal.result.album'],
    'playlists': ['shared.library.filter.playlist', 'playlists', 'search.title.playlists'],
    'artists': ['artists', 'search.title.artists', 'web-player.user-page.following.filter-artists'],
    'albums': ['albums', 'search.title.albums', 'artist.albums'],
    'songs': ['search.title.tracks'],
    'podcasts': ['podcasts', 'search.title.shows', 'search.title.podcast-and-shows', 'web-player.recents.content-type.podcasts'],
    'audiobooks': ['shared.library.filter.book', 'search.title.audiobooks', 'web-player.recents.content-type.audiobooks'],
    'clearFilters': [X + 'clear_filters', 'web-player.clear-filter', 'web-player.liked-songs.clear-filter'],
    'everything': ['search.title.all'],
    'likedSongs': ['shared.library.entity-row.liked-songs.title', 'sidebar.liked_songs'],
    'moreOptions': ['ad-formats.more-options', 'web-player.taste-profile.tell-us-more.more'],
}
# A name that means both of these somewhere cannot tell them apart.
OPPOSITES = [('libraryOpen', 'libraryClose'), ('pause', 'play'), ('shuffleOff', 'shuffleOn'), ('shuffleOff', 'shuffleSmart'),
             ('shuffleOn', 'shuffleSmart'), ('repeatOff', 'repeatAll'), ('repeatOff', 'repeatOne'), ('repeatAll', 'repeatOne'),
             ('cancel', 'clearQueue'), ('dontAdd', 'addAnyway'),
             ('playlist', 'artist'), ('playlist', 'album'), ('artist', 'album'), ('playlists', 'artists'),
             ('playlists', 'albums'), ('artists', 'albums'), ('songs', 'playlists'), ('songs', 'artists'), ('songs', 'albums')]


def flat(tree, prefix=''):
    for key, value in tree.items():
        if isinstance(value, dict):
            yield from flat(value, prefix + key + '.')
        else:
            yield prefix + key, value


def main():
    files = sorted(Path(sys.argv[1]).glob('*.json'))
    languages = {file.stem: dict(flat(json.loads(file.read_text(encoding='utf-8')))) for file in files}
    assert 'en' in languages, 'No label files found'
    names = {}
    for name, keys in KEYS.items():
        for key in keys:
            assert key in languages['en'], f'Spotify no longer has {key}'
        found = {re.sub(r'\s+', ' ', re.sub(r'%\w+%', '{0}', labels[key])).strip()
                 for labels in languages.values() for key in keys if isinstance(labels.get(key), str)}
        # "{0}" alone, or nearly so, would match any text at all.
        names[name] = sorted(text for text in found if re.sub(r'\{\d\}|\W', '', text))
    for one, other in OPPOSITES:
        both = {text.lower() for text in names[one]} & {text.lower() for text in names[other]}
        if both:
            print(f'{one} and {other} share {sorted(both)}: left out of both')
            for name in (one, other):
                names[name] = [text for text in names[name] if text.lower() not in both]
    body = ',\n'.join(f'    {name}: {json.dumps(texts, ensure_ascii=False)}' for name, texts in names.items())
    OUTPUT.write_text(f'''// Written by scripts/spotify-labels.py. The names Spotify gives its own controls in
// {len(files)} languages, so that finding one does not depend on the language it is shown in.
(() => {{
  "use strict";
  const LABELS = {{
{body}
  }};
  const plain = text => String(text || "").normalize("NFKC").toLowerCase().replace(/\\s+/g," ").trim().replace(/[.!:。]+$/,"").trim();
  const ready = new Map();
  function prepared(name) {{
    if (!ready.has(name)) {{
      const texts = new Set(), patterns = [];
      for (const label of LABELS[name]) {{
        const text = plain(label);
        if (!/\\{{\\d\\}}/.test(text)) texts.add(text);
        else patterns.push(new RegExp("^" + text.split(/\\{{\\d\\}}/).map(part=>part.replace(/[.*+?^${{}}()|[\\]\\\\]/g,"\\\\$&")).join(".+") + "$","u"));
      }}
      ready.set(name,{{texts,patterns,seen:new Map()}});
    }}
    return ready.get(name);
  }}
  globalThis.onlyfySpotify = {{
    /** Whether Spotify uses this text for that control, in any language. */
    says(name, text) {{
      const value = plain(text);
      if (!value) return false;
      const {{texts,patterns,seen}} = prepared(name);
      // The same few names come back on every look at the page.
      if (!seen.has(value)) {{
        if (seen.size > 500) seen.clear();
        seen.set(value,texts.has(value) || patterns.some(pattern=>pattern.test(value)));
      }}
      return seen.get(value);
    }},
    /** Whether one of these names is somewhere in a longer text. */
    mentions(name, text) {{
      const value = plain(text);
      return !!value && [...prepared(name).texts].some(label=>value.includes(label));
    }}
  }};
}})();
''', encoding='utf-8', newline='\r\n')
    print(f'{OUTPUT.name}: {sum(map(len, names.values()))} names, {OUTPUT.stat().st_size} bytes')


main()
