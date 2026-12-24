// Every text of the app must have its translations, with the same places for numbers and names.
const assert = require('node:assert/strict'), fs = require('node:fs'), path = require('node:path');
const root = path.join(__dirname,'..'), main = path.join(root,'app/src/main');
const folder = path.join(main,'assets/languages');
const languages = fs.readdirSync(folder).map(name=>name.replace('.json','')).sort();
const texts = Object.fromEntries(languages.map(language=>[language,JSON.parse(fs.readFileSync(path.join(folder,language+'.json'),'utf8'))]));
const {page,app} = texts.es;
const read = file=>fs.readFileSync(file,'utf8').replace(/\r\n/g,'\n');
const text = literal=>{ try { return JSON.parse(literal.replace(/\\'/g,"'").replace(/\\0/g,'\\u0000')); } catch (_) { return literal; } };
const LITERAL = /"(?:[^"\\\n]|\\.)*"/g;

// Every language that Spotify has.
const wanted = 'ar cs da de el en es es-419 fi fil fr he hi hu id it ja ko nb nl pl pt pt-BR ro ru sv th tr uk vi zh-CN zh-TW'.split(' ');
assert.deepEqual(languages,wanted.filter(language=>language !== 'en'));
const list = name=>[...read(path.join(main,'java/app/onlyfy/Texts.java')).match(new RegExp(name + ' = List\\.of\\(([^)]*(?:\\)[^;][^)]*)*)\\);'))[1].matchAll(/"([^"]+)"/g)].map(match=>match[1]);
assert.deepEqual(list('CODES').sort(),wanted);
assert.equal(new Set(list('NAMES')).size,wanted.length);
const places = value=>(value.match(/%(?:\d+\$)?[sd]/g) || []).sort();
for (const [language,parts] of Object.entries(texts)) for (const [part,expected] of Object.entries({page,app})) {
  assert.deepEqual(Object.keys(parts[part]).sort(),Object.keys(expected).sort(),`${language} lacks texts`);
  for (const [english,value] of Object.entries(parts[part])) {
    assert.ok(value.trim(),`${part}: "${english}" is empty in ${language}`);
    assert.deepEqual(places(value),places(english),`${part}: "${english}" lost a number or name in ${language}`);
    assert.equal(value.split('\n\n').length,english.split('\n\n').length,`${part}: "${english}" lost a paragraph in ${language}`);
  }
}

// The arguments of a call, up to its closing bracket.
function calls(source,name) {
  const found = [];
  for (let at=source.indexOf(name);at>=0;at=source.indexOf(name,at+1)) {
    if (/\w/.test(source[at-1] || '') && /\w/.test(name[0])) continue;
    let depth = 0, end = at+name.length-1, quoted = false;
    for (;end<source.length;end++) {
      const c = source[end];
      if (quoted) { if (c === '\\') end++; else if (c === '"') quoted = false; continue; }
      if (c === '"') quoted = true;
      else if (c === '(') depth++;
      else if (c === ')' && !--depth) break;
    }
    found.push(source.slice(at+name.length,end));
  }
  return found;
}
const java = path.join(main,'java/app/onlyfy'), used = new Set(), literals = new Set();
const NOT_TEXT = /^(?:onlyfy-.*|[\s·:\n]*|(?:home|library|search|queue)|package:|text\/plain|Problem in OnlyFy |OnlyFy )$/;
for (const file of fs.readdirSync(java)) {
  const source = read(path.join(java,file)).replace(/"\s*\+\s*(?=")/g,'\u0001').replace(/\u0001"/g,'');
  for (const literal of source.match(LITERAL) || []) literals.add(text(literal));
  const add = args=>{ for (const literal of args.match(LITERAL) || []) if (!NOT_TEXT.test(text(literal))) used.add(text(literal)); };
  if (file !== 'Texts.java') calls(source,'Texts.t(').forEach(add);
  for (const call of ['.setPositiveButton(','.setNegativeButton(','.setNeutralButton(','.setMessage(','settingsButton(','settingsSwitch(','settingsText(','.section(','.entry(','.toggle('])
    calls(source,call).forEach(args=>{
      const own = args.replace(/->\s*\{[\s\S]*/,'').replace(/Texts\.t\([\s\S]*/,'');
      if (/^\s*(?:"|R\.|this,)/.test(own)) add(own);
    });
  // Names that are kept in a list or given to a slider.
  for (const [,names] of source.matchAll(/\bString\[\] (?:NAMES|PRESETS)\s*=\s*\{([^}]*)\}/g)) add(names);
  for (const [literal] of source.matchAll(/"(?:Bass|Treble): %s"/g)) add(literal);
  for (const [,literal] of source.matchAll(/\bnew OnlyFyDialog\.Builder\([^)]*\)\s*\.setTitle\(("(?:[^"\\\n]|\\.)*")/g)) used.add(text(literal));
}
assert.ok(used.size > 100,'The texts of the app were not found: ' + used.size);
const missing = [...used].filter(value=>!NOT_TEXT.test(value) && !(value in app) && !(value in page));
assert.deepEqual(missing,[],'Texts without translations');
const strings = Object.fromEntries([...read(path.join(main,'res/values/update_strings.xml')).matchAll(/<string name="(\w+)"[^>]*>([\s\S]*?)<\/string>/g)]
  .map(([,name,value])=>[name,value.replace(/\\'/g,"'").replace(/\\n/g,'\n').replace(/&amp;/g,'&').replace(/^"|"$/g,'')]));
for (const [name,value] of Object.entries(strings)) { literals.add(value); if (value !== 'OnlyFy %1$s') assert.ok(value in app,`${name} has no translations: ${value}`); }

const script = read(path.join(main,'assets/appearance/mobile-layout.js'));
const named = [...calls(script,'tr('),...calls(script,'nameControl(')].flatMap(args=>(args.match(LITERAL) || []).map(text));
assert.ok(named.length > 15,'The texts of the page were not found');
assert.deepEqual(named.filter(value=>/[A-Z%]/.test(value) && !(value in page)),[],'Page texts without translations');
const inScript = new Set((script.match(LITERAL) || []).map(text));
const other = ['car-background.js','car-browser.js','car-catalog.js','car-player.js'].map(name=>path.join(main,'assets/appearance',name)).map(read).join('\n');
assert.deepEqual(Object.keys(page).filter(value=>!inScript.has(value)),[],'Translations of page texts that no longer exist');
assert.deepEqual(Object.keys(app).filter(value=>!literals.has(value) && !other.includes(value)),[],'Translations of texts that no longer exist');

// The widget's texts are read by Android itself.
const names = file=>[...read(file).matchAll(/<string name="(\w+)"/g)].map(match=>match[1]).sort();
const spanish = names(path.join(main,'res/values-es/widget_strings.xml'));
assert.ok(spanish.length);
const folders = {'es-419':'b+es+419',he:'iw',id:'in','pt-BR':'pt-rBR','zh-CN':'zh-rCN','zh-TW':'zh-rTW'};
for (const language of languages) assert.deepEqual(names(path.join(main,`res/values-${folders[language] || language}/widget_strings.xml`)),spanish);
console.log(`PASS: ${Object.keys(app).length+Object.keys(page).length} texts in ${languages.length} languages, none missing.`);
