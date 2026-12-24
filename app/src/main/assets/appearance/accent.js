// The black theme and the accent color of OnlyFy settings. Spotify names most of its greens, and dark.css
// changes those. The others are written out in Spotify's style sheets, under names that change with every
// version, so this reads the sheets and adds the same rules again in the chosen color.
(() => {
  "use strict";
  const SAVED = "onlyfy-theme", MOST_SHEETS = 60;
  const SHEET = /^https:\/\/open\.spotifycdn\.com\/.*\.css(?:\?|$)/;
  const GREEN = /#(1ed760|1db954|1ed75f|1cdf63|3be477|1fdf64|1abc54|169c46|65d46e|127e38|12833a|159542|169f47)([0-9a-f]{2})?(?![0-9a-f])|%23(?:1ed760|1db954)|rgba?\(\s*(?:30[\s,]+215[\s,]+96|29[\s,]+185[\s,]+84)(?:\s*[,/]\s*([\d.]+%?))?\s*\)/gi;
  const LIGHTER = /^(?:3be477|1fdf64|1cdf63|65d46e)$/i, DARKER = /^(?:1abc54|169c46)$/i;
  // For text and icons on white.
  const DARK = /^(?:127e38|12833a|159542|169f47)$/i;
  const has = text => { GREEN.lastIndex = 0; return GREEN.test(text); };

  function recolor(text,accent) {
    return text.replace(GREEN,(found,hex,alpha,part)=>{
      if (found[0] === "%") return "%23" + accent.slice(1);
      const mix = !hex ? "" : LIGHTER.test(hex) ? "#fff 14%" : DARKER.test(hex) ? "#000 14%" : DARK.test(hex) ? "#000 35%" : "";
      const color = mix ? `color-mix(in srgb,var(--of-accent),${mix})` : "var(--of-accent)";
      const seen = alpha ? parseInt(alpha,16)/2.55 : part ? parseFloat(part)*(part.endsWith("%") ? 1 : 100) : 100;
      return seen >= 100 ? color : `color-mix(in srgb,${color} ${Math.round(seen*10)/10}%,transparent)`;
    });
  }
  /** Only the rules with a green in them, as strong as the originals: they win by coming later. */
  function greenRules(css,accent) {
    if (!has(css)) return "";
    css = css.replace(/\/\*[\s\S]*?\*\//g,"");
    const stack = [{head:"",kept:""}], brace = /[{}]/g;
    let at = 0, match;
    while ((match = brace.exec(css))) {
      const text = css.slice(at,match.index);
      at = match.index+1;
      if (match[0] === "{") { stack.push({head:text.slice(text.lastIndexOf(";")+1).trim(),kept:""}); continue; }
      if (stack.length === 1) continue;
      const {head,kept} = stack.pop(), parent = stack.at(-1), moves = /^@(?:-\w+-)?keyframes/.test(parent.head);
      if (head[0] === "@") {
        if (kept && (!/keyframes/.test(head) || kept.includes("--of-accent"))) parent.kept += `${head}{${kept}}`;
      } else if (moves) parent.kept += `${head}{${recolor(text,accent)}}`;
      else {
        const green = text.split(/;(?![^(]*\))/).filter(has).map(line=>recolor(line.trim(),accent));
        if (green.length) parent.kept += `${head}{${green.join(";")}}`;
      }
    }
    return stack[0].kept;
  }

  /** Turns Spotify's green into the color, the shades between green and white in step, and keeps white, grays and black. */
  function shift(accent) {
    const green = [30,215,96].map(part=>part/255), gray = (green[0]+green[1]+green[2])/3;
    const strength = green.reduce((sum,part)=>sum+(part-gray)*part,0);
    return green.map((part,row)=>{
      const moved = parseInt(accent.slice(1+row*2,3+row*2),16)/255-part;
      return [...green.map((other,column)=>((row === column ? 1 : 0)+moved*(other-gray)/strength).toFixed(4)),0,0].join(" ");
    }).join(" ") + " 0 0 0 1 0";
  }

  let shown = {black:false,accent:""}, sheets = {}, style = null, observer = null, saving = null;
  const reading = new Set();
  function save() {
    clearTimeout(saving);
    // Read before the next page draws; the app's answer comes later.
    saving = setTimeout(()=>{
      const kept = Object.fromEntries(Object.entries(sheets).slice(-MOST_SHEETS));
      try { localStorage.setItem(SAVED,JSON.stringify({...shown,sheets:kept})); } catch (_) {}
    },shown.accent ? 300 : 0);
  }
  function draw() {
    const root = document.documentElement;
    if (!shown.accent) { style?.remove(); return; }
    if (!style) { style = document.createElement("style"); style.id = "onlyfy-accent-rules"; }
    const rules = Object.values(sheets).join("\n");
    if (style.textContent !== rules) style.textContent = rules;
    // After Spotify's sheets, also when the page began without any.
    const last = document.body || document.head;
    if (!style.isConnected || last && style.compareDocumentPosition(last) & Node.DOCUMENT_POSITION_FOLLOWING) root.append(style);
    // For Spotify's green pictures.
    if (document.body && !document.getElementById("onlyfy-tint"))
      document.body.insertAdjacentHTML("beforeend",'<svg id="onlyfy-tint-holder" aria-hidden="true" width="0" height="0" style="position:absolute"><filter id="onlyfy-tint" color-interpolation-filters="sRGB"><feFlood style="flood-color:var(--of-accent)"/><feComposite in2="SourceAlpha" operator="in"/></filter><filter id="onlyfy-shift" x="-3" y="-3" width="7" height="7" color-interpolation-filters="sRGB"><feColorMatrix type="matrix"/></filter></svg>');
    // For the animations of the + and the sleep timer: they are drawn where no style of the page reaches.
    const matrix = document.querySelector("#onlyfy-shift feColorMatrix"), values = shift(shown.accent);
    if (matrix && matrix.getAttribute("values") !== values) matrix.setAttribute("values",values);
  }
  async function read(link) {
    const url = link.href, accent = shown.accent;
    if (!SHEET.test(url) || url in sheets || reading.has(url)) return;
    reading.add(url);
    try {
      // The manifest allows this address; the page itself may not read it.
      const answer = await fetch(url,{credentials:"omit"});
      if (!answer.ok) return;
      const rules = greenRules(await answer.text(),accent);
      if (accent !== shown.accent) return;
      sheets[url] = rules;
      if (rules) draw();
      save();
    } catch (_) { /* The named greens still change. */ }
    finally { reading.delete(url); }
    if (shown.accent && accent !== shown.accent) read(link);
  }
  function readAll() {
    if (!shown.accent) return;
    for (const link of document.querySelectorAll('link[rel~="stylesheet"]')) read(link);
    draw();
  }
  function show({black,accent}) {
    const root = document.documentElement;
    const color = /^#[0-9a-f]{6}$/i.test(accent || "") ? accent : "";
    // Pictures inside the rules have the color itself in them.
    if (color !== shown.accent) sheets = {};
    shown = {black:black === true,accent:color};
    if (!root) {
      new MutationObserver((_,watch)=>{ if (document.documentElement) { watch.disconnect(); show(shown); } }).observe(document,{childList:true});
      return;
    }
    root.toggleAttribute("data-onlyfy-black",shown.black);
    root.toggleAttribute("data-onlyfy-accent",!!color);
    if (color) root.style.setProperty("--of-accent",color);
    else root.style.removeProperty("--of-accent");
    draw();
    if (!color) { observer?.disconnect(); observer = null; return; }
    readAll();
    if (observer) return;
    // Spotify loads more sheets as pages open.
    let watched = null;
    observer = new MutationObserver(records=>{
      if (!watched && document.head) { watched = document.head; observer.disconnect(); observer.observe(watched,{childList:true}); observer.observe(document.documentElement,{childList:true}); readAll(); return; }
      if (!document.getElementById("onlyfy-tint") || records.some(record=>record.target === document.documentElement)) draw();
      for (const record of records) for (const node of record.addedNodes)
        if (node.nodeName === "LINK" && /\bstylesheet\b/.test(node.rel)) read(node);
    });
    if (document.head) { watched = document.head; observer.observe(watched,{childList:true}); }
    observer.observe(root,{childList:true});
  }

  globalThis.onlyfyTheme = theme => { show(theme); save(); };
  try {
    const saved = JSON.parse(localStorage.getItem(SAVED));
    if (saved && typeof saved === "object") {
      show({black:saved.black,accent:""});
      if (saved.accent) {
        shown.accent = saved.accent;
        sheets = saved.sheets && typeof saved.sheets === "object" ? saved.sheets : {};
        show(saved);
      }
    }
  } catch (_) { /* The app sends it. */ }
  document.addEventListener("DOMContentLoaded",readAll,{once:true});
})();
