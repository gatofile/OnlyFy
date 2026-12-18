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
assert any(s.get(ns+'name')=='.CarMediaService' for s in app.findall('service'))
print('PASS: parked browser launcher reuses MainActivity; native media service retained, no game classification')
