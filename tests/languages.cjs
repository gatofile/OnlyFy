// Every text of the app must have its translations, with the same places for numbers and names.
const assert = require('node:assert/strict'), fs = require('node:fs'), path = require('node:path');
const root = path.join(__dirname,'..'), main = path.join(root,'app/src/main');
const {languages,page,app} = JSON.parse(fs.readFileSync(path.join(main,'assets/languages.json'),'utf8'));
const read = file=>fs.readFileSync(file,'utf8').replace(/\r\n/g,'\n');
const text = literal=>{ try { return JSON.parse(literal.replace(/\\'/g,"'").replace(/\\0/g,'\\u0000')); } catch (_) { return literal; } };
const LITERAL = /"(?:[^"\\\n]|\\.)*"/g;

assert.deepEqual(languages,['es','pt','fr','de','it']);
const places = value=>(value.match(/%(?:\d+\$)?[sd]/g) || []).sort();
for (const [part,texts] of Object.entries({page,app})) for (const [english,translated] of Object.entries(texts)) {
  assert.equal(translated.length,languages.length,`${part}: "${english}" lacks a language`);
  translated.forEach((value,i)=>{
    assert.ok(value.trim(),`${part}: "${english}" is empty in ${languages[i]}`);
    assert.deepEqual(places(value),places(english),`${part}: "${english}" lost a number or name in ${languages[i]}`);
    assert.equal(value.split('\n\n').length,english.split('\n\n').length,`${part}: "${english}" lost a paragraph in ${languages[i]}`);
  });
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
  for (const [,literal] of source.matchAll(/\bnew OnlyFyDialog\.Builder\([^)]*\)\s*\.setTitle\(("(?:[^"\\\n]|\\.)*")/g)) used.add(text(literal));
}
assert.ok(used.size > 100,'The texts of the app were not found: ' + used.size);
const missing = [...used].filter(value=>!NOT_TEXT.test(value) && !(value in app));
assert.deepEqual(missing,[],'Texts without translations');
const strings = Object.fromEntries([...read(path.join(main,'res/values/update_strings.xml')).matchAll(/<string name="(\w+)"[^>]*>([\s\S]*?)<\/string>/g)]
  .map(([,name,value])=>[name,value.replace(/\\'/g,"'").replace(/\\n/g,'\n').replace(/&amp;/g,'&').replace(/^"|"$/g,'')]));
for (const [name,value] of Object.entries(strings)) { literals.add(value); if (value !== 'OnlyFy %1$s') assert.ok(value in app,`${name} has no translations: ${value}`); }

const script = read(path.join(main,'assets/appearance/mobile-layout.js'));
const named = [...calls(script,'tr('),...calls(script,'nameControl(')].flatMap(args=>(args.match(LITERAL) || []).map(text));
assert.ok(named.length > 15,'The texts of the page were not found');
assert.deepEqual(named.filter(value=>/[A-Z%]|^(?:min|hour)$/.test(value) && !(value in page)),[],'Page texts without translations');
const inScript = new Set((script.match(LITERAL) || []).map(text));
const other = ['car-background.js','car-browser.js','car-catalog.js','car-player.js'].map(name=>path.join(main,'assets/appearance',name)).map(read).join('\n');
assert.deepEqual(Object.keys(page).filter(value=>!inScript.has(value)),[],'Translations of page texts that no longer exist');
assert.deepEqual(Object.keys(app).filter(value=>!literals.has(value) && !other.includes(value)),[],'Translations of texts that no longer exist');

// The widget's texts are read by Android itself.
const names = file=>[...read(file).matchAll(/<string name="(\w+)"/g)].map(match=>match[1]).sort();
const spanish = names(path.join(main,'res/values-es/widget_strings.xml'));
assert.ok(spanish.length);
for (const language of languages) assert.deepEqual(names(path.join(main,`res/values-${language}/widget_strings.xml`)),spanish);
console.log(`PASS: ${Object.keys(app).length+Object.keys(page).length} texts in ${languages.length} languages, none missing.`);
