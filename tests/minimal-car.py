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
assert {x.get('name') for x in ET.parse('app/src/main/res/xml/automotive_app_desc.xml').findall('uses')} == {'media','template'}
for kind in ['main','debug']:
    ext = json.loads(Path(f'app/src/{kind}/assets/appearance/manifest.json').read_text())
    assert ext['version'] == '1.4.1.5'
    js = [p for script in ext['content_scripts'] for p in script['js']]
    assert 'car-player.js' in js and 'car-browser.js' not in js
print('PASS: native media discovery, no browser launcher or old catalog script')

service = Path('app/src/main/java/app/onlyfy/CarMediaService.java').read_text()
assert 'FLAG_BROWSABLE' not in service and 'onlyfy:player' not in service
player = Path('app/src/main/java/app/onlyfy/PlaybackService.java').read_text()
assert player.index('state.addCustomAction(CAR_SHUFFLE') < player.index('state.addCustomAction(CAR_REPEAT')
print('PASS: no Player folder; custom actions ordered shuffle then loop')

template_service=next(x for x in app.findall('service') if x.get(ns+'name') == '.CarPlaybackTemplateService')
assert template_service.get(ns+'exported') == 'true'
assert any(x.get(ns+'name') == 'androidx.car.app.category.MEDIA' for x in template_service.findall('.//category'))
assert any(x.get(ns+'name') == 'androidx.car.app.CarAppService' for x in template_service.findall('.//action'))
assert any(x.get(ns+'name') == 'androidx.car.app.MEDIA_TEMPLATES' for x in manifest.findall('uses-permission'))
assert any(x.get(ns+'name') == 'androidx.car.app.minCarApiLevel' and x.get(ns+'value') == '8' for x in app.findall('meta-data'))
template=Path('app/src/main/java/app/onlyfy/CarPlaybackTemplateService.java').read_text()
assert 'registerMediaPlaybackToken(browser.getSessionToken())' in template
assert 'new MediaPlaybackTemplate.Builder()' in template
assert template.count('.addEndHeaderAction(') == 2
assert 'ScreenManager' not in template and 'ListTemplate' not in template
print('PASS: dedicated Now Playing template with two icon actions and shared session')

gradle = Path('app/build.gradle').read_text()
assert "implementation 'androidx.car.app:app:1.8.0'" in gradle
assert "implementation 'androidx.car.app:app-projected:1.8.0'" in gradle
print('PASS: core and projected Car App Library dependencies explicitly declared')
