"""Static check: the experimental parked entry must reuse the genuine browser."""
from pathlib import Path
import xml.etree.ElementTree as ET
root=ET.parse(Path('app/src/main/AndroidManifest.xml')).getroot()
ns='{http://schemas.android.com/apk/res/android}'
app=root.find('application')
activities=[item for item in app.findall('activity') if any(
    category.get(ns+'name')=='android.intent.category.CAR_LAUNCHER'
    for category in item.findall('intent-filter/category'))]
assert len(activities)==1
activity=activities[0]
assert activity.get(ns+'name')=='.MainActivity'
assert activity.get(ns+'exported')=='true'
filters=[f for f in activity.findall('intent-filter') if any(
    c.get(ns+'name')=='android.intent.category.CAR_LAUNCHER' for c in f.findall('category'))]
assert len(filters)==1
assert {c.get(ns+'name') for c in filters[0].findall('category')} >= {
    'android.intent.category.CAR_LAUNCHER','android.intent.category.APP_BROWSER'}
assert filters[0].find('action').get(ns+'name')=='android.intent.action.MAIN'
assert app.get(ns+'appCategory')!='game'
assert not any(s.get(ns+'name')=='.CarMediaService' for s in app.findall('service'))
assert not any(m.get(ns+'name')=='com.google.android.gms.car.application' for m in app.findall('meta-data'))
assert not any(a.get(ns+'name')=='android.media.browse.MediaBrowserService' for a in app.findall('service/intent-filter/action'))
assert any(s.get(ns+'name')=='.PlaybackService' for s in app.findall('service'))
import json
for file in ['app/src/main/assets/appearance/manifest.json','app/src/debug/assets/appearance/manifest.json']:
    extension=json.loads(Path(file).read_text())
    assert all('car-browser.js' not in script['js'] for script in extension['content_scripts'])
    assert 'background' not in extension

print('PASS: parked browser launcher reuses MainActivity; native car media discovery and background bridge removed; phone playback retained')
