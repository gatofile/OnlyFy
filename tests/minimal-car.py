import json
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
assert ET.parse('app/src/main/res/xml/automotive_app_desc.xml').find('uses').get('name') == 'media'
for kind in ['main','debug']:
    ext = json.loads(Path(f'app/src/{kind}/assets/appearance/manifest.json').read_text())
    assert ext['version'] == '1.4.1.3'
    js = [p for script in ext['content_scripts'] for p in script['js']]
    assert 'car-player.js' in js and 'car-browser.js' not in js
print('PASS: native media discovery, no browser launcher or old catalog script')

service = Path('app/src/main/java/app/onlyfy/CarMediaService.java').read_text()
assert 'FLAG_BROWSABLE' not in service and 'onlyfy:player' not in service
player = Path('app/src/main/java/app/onlyfy/PlaybackService.java').read_text()
assert player.index('state.addCustomAction(CAR_SHUFFLE') < player.index('state.addCustomAction(CAR_REPEAT')
print('PASS: no Player folder; custom actions ordered shuffle then loop')
