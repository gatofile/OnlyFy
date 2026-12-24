import json
import re
from pathlib import Path
from xml.etree import ElementTree as ET
ns = '{http://schemas.android.com/apk/res/android}'
manifest = ET.parse('app/src/main/AndroidManifest.xml').getroot()
app = manifest.find('application')
assert any(x.get(ns+'name') == 'com.google.android.gms.car.application' for x in app.findall('meta-data'))
car = next(x for x in app.findall('service') if x.get(ns+'name') == '.CarMediaService')
assert car.get(ns+'exported') == 'true'
assert any(x.get(ns+'name') == 'android.media.browse.MediaBrowserService' for x in car.findall('.//action'))
assert not any(x.get(ns+'name') == 'android.intent.category.CAR_LAUNCHER' for x in manifest.findall('.//category'))
assert [x.get('name') for x in ET.parse('app/src/main/res/xml/automotive_app_desc.xml').findall('uses')] == ['media', 'template']
assert 'androidx.car.app.CarAppService' in ET.tostring(manifest, encoding='unicode')
assert 'androidx.car.app.category.MEDIA' in ET.tostring(manifest, encoding='unicode')
for action, expected in {
    'android.media.browse.MediaBrowserService': '.CarMediaService',
    'androidx.car.app.CarAppService': '.CarPlaybackTemplateService',
}.items():
    services = [item for item in app.findall('service')
                if any(node.get(ns+'name') == action for node in item.findall('.//action'))]
    assert [item.get(ns+'name') for item in services] == [expected]
    assert services[0].get(ns+'label') == 'OnlyFy'
    assert services[0].get(ns+'icon') == '@mipmap/ic_launcher'
template = Path('app/src/main/java/app/onlyfy/CarPlaybackTemplateService.java').read_text()
assert 'registerMediaPlaybackToken' in template and 'SectionedItemTemplate' in template and 'TabTemplate' in template
assert 'HostValidator.ALLOW_ALL_HOSTS_VALIDATOR' not in template
tabs = ['home', 'library', 'search', 'queue']
# The same four tabs in the same order on both kinds of car screen. A fifth one becomes "More".
assert re.findall(r'\.addTab\(tab\("(\w+)"', template) == tabs
root = Path('app/src/main/java/app/onlyfy/CarMediaService.java').read_text().split('if (ROOT.equals(parentId)) {')[1].split('result.sendResult(')[0]
assert re.findall(r'items\.add\(tab\("(\w+)"', root) == tabs and root.count('items.add(') == 4
assert template.index('section.addItem(button("Shuffle"') < template.index('section.addItem(button("Jump to letter"') < template.index('section.addItem(button("Previous songs"')
assert 'androidx.car.app:app:1.8.0' in Path('app/build.gradle').read_text()
assert 'androidx.car.app:app-projected:1.8.0' in Path('app/build.gradle').read_text()
# Fail in the fast catalog checks rather than after the emulator completes.
gradle_version = re.search(r"versionName '([^']+)'", Path('app/build.gradle').read_text()).group(1)
layout_version = re.search(r'const APP_VERSION = "([^"]+)";', Path('app/src/main/assets/appearance/mobile-layout.js').read_text()).group(1)
assert gradle_version == layout_version, f'App version {gradle_version} does not match layout version {layout_version}'
extension_version = '.'.join(str(int(part)) for part in re.sub(r'b\d*$', '', gradle_version).split('.'))
# Stable 1.5.49.05 replaces the bundled extension from beta 1.5.49.05b.
if gradle_version == '1.5.49.05':
    extension_version = '1.5.49.6'
elif gradle_version == '1.5.49.06b':
    extension_version = '1.5.49.6.1'
elif gradle_version == '1.5.49.08':
    extension_version = '1.5.49.8.1'
elif gradle_version == '1.5.49.14b2':
    extension_version = '1.5.49.14.2'
# 1.5.49.32b2 also replaces the bundled extension from beta 1.5.49.33b.
elif gradle_version == '1.5.49.32b2':
    extension_version = '1.5.49.33.1'
elif gradle_version == '1.5.49.15':
    extension_version = '1.5.49.15.1'
# Stable 1.5.49.45 replaces the bundled extension from beta 1.5.49.45b.
elif gradle_version == '1.5.49.45':
    extension_version = '1.5.49.45.1'
for kind in ['main','debug']:
    ext = json.loads(Path(f'app/src/{kind}/assets/appearance/manifest.json').read_text())
    assert ext['version'] == extension_version
    js = [p for script in ext['content_scripts'] for p in script['js']]
    assert 'car-player.js' in js and 'car-catalog.js' in js and 'car-browser.js' not in js
print('PASS: native media discovery, native catalog and Car API 8 templates')

service = Path('app/src/main/java/app/onlyfy/CarMediaService.java').read_text()
assert 'FLAG_BROWSABLE' in service and 'onSearch' in service and 'onlyfy:player' not in service
player = Path('app/src/main/java/app/onlyfy/PlaybackService.java').read_text()
assert player.index('state.addCustomAction(CAR_SHUFFLE') < player.index('state.addCustomAction(CAR_REPEAT')
print('PASS: no Player folder; custom actions ordered shuffle then loop')

assert 'requestLatestBrowse' in template
assert 'MediaConstants.ACTION_SHOW_MEDIA_PLAYBACK' in template
assert 'playbackAction(session::player,cover' in template
assert 'manager.push(new PlayerScreen(this))' in template
assert 'final boolean artistPending=isArtistPage()&&!artistReady;' in template
assert '!tabs && !artistPending && playableList!=null' in template
assert 'Catalog template rejected' in template
assert 'CarArtworkProvider.thumbnail' in template
assert 'CarBrowseBridge.LIBRARY_FILTERS' not in template
assert 'CarBrowseBridge.items(session.app.carBrowse.cached' not in template
assert 'if(session.controller!=null&&(tabs||!loaded||failed))load();' in template
assert 'registerMediaPlaybackToken(browser.getSessionToken())' in template
print('PASS: fresh browse loads and native playback screen')

assert 'queueSnapshot' in template and 'refreshQueueSnapshot' in template
assert 'button("Shuffle Play"' not in template and 'button("Play"' in template
assert '"Next songs"' in template and 'button(label,R.drawable.ic_car_next_page,advance)' in template
assert template.index('section.addItem(button("Shuffle"') < template.index('section.addItem(button("Previous songs"') < template.index('section.addItem(row(display.get(i)))')
assert 'listStart=earlierPages.removeLast();' in template and 'if(preparingList)showList(false);\n                else previousPage();' in template
assert 'setOnItemVisibilityChangedListener' in template and 'requestNextPage' in template
assert 'Browse all tracks' not in template and 'CatalogPagination.shouldPrefetch' in template
visible_callback = template.split('section.setOnItemVisibilityChangedListener', 1)[1].split('b.addSection', 1)[0]
assert 'loadMoreSongs()' in visible_callback and 'nextPage(' not in visible_callback
# An open playlist or album gets no scroll reports and no refreshes: nothing may touch it while it glides.
assert template.count('section.setOnItemVisibilityChangedListener') == 1 and 'if(tabs)section.setOnItemVisibilityChangedListener' in template
refresh = template.split('void refreshCatalog() {', 1)[1].split('private boolean isArtistPage()', 1)[0]
assert refresh.count('invalidate();') == 1 and 'if (tabs && visible && !destroyed && !session.closed) invalidate();' in refresh
assert 'Bitmap cover=tabs?session.currentArtwork():null;' in template
# A playlist shows pages of the chosen size, 20 songs by default. A page is shown only once its songs and
# covers are ready, and the next one is read only when it is asked for.
assert 'DEFAULT_PAGE = 20, MIN_PAGE = 10, MAX_PAGE = 100, PAGE_STEP = 5;' in Path('app/src/main/java/app/onlyfy/CatalogPagination.java').read_text()
assert 'home?24:Integer.MAX_VALUE' in template and 'pageSize=session.app.carListSize();' in template
assert '||playPending||preparingList){' in template and 'CarArtworkProvider.prefetch(' in template
prepare = template.split('private void prepareList(', 1)[1].split('private void showList(', 1)[0]
assert prepare.index('if(nextCursor!=null&&catalogRows().size()<preparedPage+pageSize)') < prepare.index('loadMoreSongs();') < prepare.index('showList(true);')
assert 'if(!tabs&&!playPending)b.setScrollStatePersistenceStrategy' in template
assert template.count('showList(true);') == 1 and template.count('showList(false);') == 1 and template.count('preparingList=false;') == 4
# The finished page must not ask the host to reset its scroll position.
show = template.split('private void showList(', 1)[1].split('private void preparePage(', 1)[0]
assert show.index('goToPage(preparedPage);') < show.index('resetScroll=false;') < show.index('invalidate();')
# The cover cache is never rescanned for each download.
artwork = Path('app/src/main/java/app/onlyfy/CarArtworkProvider.java').read_text()
assert artwork.count('pruneOccasionally(') == 2 and artwork.count(' prune(') == 2
assert 'catalog.refreshCatalog();' in template
# A song change only touches the tabs' header, never a playlist.
metadata_callback = template.split('public void onMetadataChanged', 1)[1].split('CatalogScreen root;', 1)[0]
assert 'catalog.refreshHeader();' in metadata_callback and 'refreshCatalog' not in metadata_callback
assert 'controller.getMetadata()' not in template and 'b.addSection(builtSection);' in template
assert 'builtItems==rendered&&source.equals(builtFrom)' in template
playback = Path('app/src/main/java/app/onlyfy/PlaybackService.java').read_text()
assert '!next.equals(publishedState)' in playback and 'publishedState=null;' in playback
assert 'Next results' not in template and 'Previous results' not in template
assert 'playbackTemplate()' in template and 'PlaybackOptionsScreen' not in template
assert 'ic_car_now_playing' in template and 'if(!tabs)return content' not in template
assert 'setActiveTabContentId(tabs?target:session.root.target)' in template
activity = Path('app/src/main/java/app/onlyfy/MainActivity.java').read_text()
assert '.setSubtitle(Texts.t("Version %s", installedVersion()))' in activity
assert 'getPackageInfo(getPackageName(), 0).versionName' in activity
assert 'onMetadataChanged' in template and 'playingIcon' in template
assert 'if(id.equals(target)){if(!loading)load();return;}' not in template
assert 'button("Shuffle",R.drawable.ic_car_shuffle' in template
assert 'row.addText(Texts.t(kind))' in template
assert 'lastSearch' not in template and 'cancelInteractiveBrowse' in template
assert 'playList(String list,boolean shuffled)' in template
assert 'requestFromList("playList",list,target,shuffled' in template
catalog = Path('app/src/main/assets/appearance/car-catalog.js').read_text()
assert 'for(let i=0;i<80' in catalog and 'nextCursor={scroll:' in catalog
assert 'function searchSectionKind(row)' in catalog
print('PASS: live queue polling, list play actions, artwork shortcut and refreshed navigation')

# Installed extensions must be compared against the packaged manifest, not a stale Java literal.
fyapp = Path('app/src/main/java/app/onlyfy/FyApp.java').read_text()
assert 'getAssets().open(folder + "/manifest.json")' in fyapp
assert 'bundledExtensionVersion("appearance")' in fyapp
assert 'bundledExtensionVersion("ublock")' in fyapp
assert 'expectedVersion.equals(extension.metaData.version)' in fyapp
assert not re.search(r'reuseOrInstall\(installed,\s*"appearance",\s*"[^"]+",\s*"\d', fyapp)
print('PASS: cached extension versions follow bundled manifests')



assert 'requestVisibleSnapshot' in template
assert 'button("Refresh"' not in template and 'button("Clear search"' not in template
