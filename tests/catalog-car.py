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
# Only Android Auto's own screens, so OnlyFy looks the same in every car.
assert [x.get('name') for x in ET.parse('app/src/main/res/xml/automotive_app_desc.xml').findall('uses')] == ['media']
assert 'androidx.car.app' not in ET.tostring(manifest, encoding='unicode')
assert not Path('app/src/main/java/app/onlyfy/CarPlaybackTemplateService.java').exists()
assert not any('androidx.car.app.model' in path.read_text(encoding='utf-8') for path in Path('app/src/main/java').rglob('*.java'))
assert 'app-projected' not in Path('app/build.gradle').read_text()
services = [item for item in app.findall('service')
            if any(node.get(ns+'name') == 'android.media.browse.MediaBrowserService' for node in item.findall('.//action'))]
assert [item.get(ns+'name') for item in services] == ['.CarMediaService']
assert services[0].get(ns+'label') == 'OnlyFy' and services[0].get(ns+'icon') == '@mipmap/ic_launcher'
service = Path('app/src/main/java/app/onlyfy/CarMediaService.java').read_text()
# Android Auto shows only its circle until it has the session, and starting the browser holds that up.
connected = service.split('onServiceConnected(', 1)[1].split('onServiceDisconnected(', 1)[0]
assert connected.index('setSessionToken(') < connected.index('handler.post(prewarm)')
assert 'if(getSessionToken()!=null)handler.post(prewarm);else handler.postDelayed(prewarm,3000L);' in service
# Three tabs. A fifth one would become "More".
root = service.split('if (ROOT.equals(parentId)) {')[1].split('result.sendResult(')[0]
assert re.findall(r'items\.add\(tab\("(\w+)"', root) == ['home', 'library', 'queue'] and root.count('items.add(') == 3
# Play and Shuffle come above the songs, and every song is on that one page.
rows = service.split('private List<MediaBrowser.MediaItem> songRows(', 1)[1].split('private static MediaBrowser.MediaItem nav(', 1)[0]
assert rows.index('Texts.t("Play")') < rows.index('Texts.t("Shuffle")') < rows.index('rows.addAll(songs')
assert 'Next songs' not in service and 'Previous songs' not in service and 'MAX_ROWS=10_000' in service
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
# Stable 1.6.20261225.011 does the same for beta 1.6.20261225.011b.
elif gradle_version == '1.6.20261225.011':
    extension_version = '1.6.20261225.110'
elif gradle_version == '1.6.20261226.002':
    extension_version = '1.6.20261226.20'
elif gradle_version == '1.6.20261228.002':
    extension_version = '1.6.20261228.20'
elif gradle_version == '1.6.20261230.006':
    extension_version = '1.6.20261230.60'
elif gradle_version == '1.6.20270101.003':
    extension_version = '1.6.20270101.30'
# Beta 1.6.20261231.001b came after the stable release with its number.
elif gradle_version == '1.6.20261231.001b':
    extension_version = '1.6.20261231.10'
for kind in ['main','debug']:
    ext = json.loads(Path(f'app/src/{kind}/assets/appearance/manifest.json').read_text())
    assert ext['version'] == extension_version
    js = [p for script in ext['content_scripts'] for p in script['js']]
    assert 'car-player.js' in js and 'car-catalog.js' in js and 'car-browser.js' not in js
print('PASS: native media discovery, native catalog and Android Auto\'s own screens only')

assert 'FLAG_BROWSABLE' in service and 'KEY_SEARCH_SUPPORTED,true' in service and 'onlyfy:player' not in service
player = Path('app/src/main/java/app/onlyfy/PlaybackService.java').read_text()
assert player.index('state.addCustomAction(CAR_SHUFFLE') < player.index('state.addCustomAction(CAR_REPEAT')
assert 'hide_for_you' not in ''.join(path.read_text(encoding='utf-8') for path in Path('app/src/main/java').rglob('*.java'))
print('PASS: no Player folder; custom actions ordered shuffle then loop')

# A list opens at the chosen size, the whole list by default.
assert all(sizes in Path('app/src/main/java/app/onlyfy/CatalogPagination.java').read_text() for sizes in ('MIN_PAGE = 10, MAX_PAGE = 100, PAGE_STEP = 5;', 'DEFAULT_PAGE = WHOLE_LIST;'))
assert 'Math.min(app.carListSize(),MAX_ROWS)' in service
# The cover cache is never rescanned for each download.
artwork = Path('app/src/main/java/app/onlyfy/CarArtworkProvider.java').read_text()
assert artwork.count('pruneOccasionally(') == 2 and artwork.count(' prune(') == 2
playback = Path('app/src/main/java/app/onlyfy/PlaybackService.java').read_text()
assert '!next.equals(publishedState)' in playback and 'publishedState=null;' in playback
activity = Path('app/src/main/java/app/onlyfy/MainActivity.java').read_text()
assert '.setSubtitle(Texts.t("Version %s", installedVersion()))' in activity
assert 'getPackageInfo(getPackageName(), 0).versionName' in activity
catalog = Path('app/src/main/assets/appearance/car-catalog.js').read_text()
assert 'for(let i=0;i<80' in catalog and 'nextCursor={scroll:' in catalog
assert 'function searchSectionKind(row)' in catalog
print('PASS: list sizes, cover cache, playback updates and catalog reading')

# Installed extensions must be compared against the packaged manifest, not a stale Java literal.
fyapp = Path('app/src/main/java/app/onlyfy/FyApp.java').read_text()
assert 'getAssets().open(folder + "/manifest.json")' in fyapp
assert 'bundledExtensionVersion("appearance")' in fyapp
assert 'bundledExtensionVersion("ublock")' in fyapp
assert 'expectedVersion.equals(extension.metaData.version)' in fyapp
assert not re.search(r'reuseOrInstall\(installed,\s*"appearance",\s*"[^"]+",\s*"\d', fyapp)
print('PASS: cached extension versions follow bundled manifests')
