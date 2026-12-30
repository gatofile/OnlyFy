(() => {
  "use strict";
  const KEY = "onlyfyMobileLayout";
  const ITEM_ID = "onlyfy-settings-button";
  let texts = {}, reportedLanguage = "";
  // Many of Spotify's buttons can only be told apart by a name in Spotify's own language.
  const says = (name,text) => !!globalThis.onlyfySpotify?.says(name,text);
  const mentions = (name,text) => !!globalThis.onlyfySpotify?.mentions(name,text);
  // A selector for a control by the name Spotify gives it, in every language.
  const named = (element,...names) => globalThis.onlyfySpotify?.named(element,...names) || ":not(*)";
  const APP_VERSION = "1.6.20261230.009b";
  const NATIVE_MODE_PROMPT = "__ONLYFY_DISPLAY_MODE__";
  const NATIVE_SETTINGS_PROMPT = "__ONLYFY_SETTINGS__";
  const DIALOG_SELECTOR = '[role="dialog"],[role="alertdialog"],[aria-modal="true"],dialog,[data-encore-id="dialog"],[data-encore-id="modal"],[data-testid*="dialog" i]:not(button),[data-testid*="modal" i]:not(button),#generic-modal';
  const INTERACTIVE_TIP = '[role="tooltip"]:has(button,a[href],input,select,textarea,[role="button"],[role="menuitem"])';
  const MENU_SELECTOR = '[role="menu"], [data-testid="context-menu"], #context-menu';
  const OPTION_POPUP = '[role="listbox"]:not(#search-dropdown,[data-testid="search-dropdown"],[data-orientation="horizontal"],[data-testid="carousel-scroller"] *)';
  // Spotify opens its list of devices in the panel on the right, or in a pop-up above a button the phone layout hides.
  const DEVICE_PANEL = '#Desktop_PanelContainer_Id:has([data-testid^="device-picker"]),' + named("aside","connectDevice");
  const DEVICE_PICKER = '[data-testid=connect-device-picker],[data-testid=device-picker-popover],[data-testid=device-picker],' +
    '[data-encore-id="popover"]:has([data-testid^="device-picker"]),' + DEVICE_PANEL;
  const FLOAT_SELECTOR = [MENU_SELECTOR,INTERACTIVE_TIP,DEVICE_PICKER,OPTION_POPUP].join(",");
  let enabled = false;
  let scanQueued = false;
  let scanTimer = null;
  let lastScan = -Infinity;
  // Passive React updates can arrive every animation frame. Coalesce them
  // without delaying explicit taps, navigation, mode switches or resizing.
  const PASSIVE_SCAN_INTERVAL = 120;
  const PLAYBACK_TICK = '[data-testid="playback-progressbar"],[data-testid="playback-position"],[data-testid="playback-duration"],[data-testid="progress-bar"],[data-testid="playback-progress-bar"],.playback-bar__progress-time,.playback-bar__progress-time-elapsed,.playback-bar__progress-time-remaining';
  function playbackTick(record) {
    const target = record.target.nodeType === 1 ? record.target : record.target.parentElement;
    // Ignore visual changes inside the playing-time/progress controls only.
    // Track metadata, playback buttons, menus, lyrics and queue structure
    // must continue to be observed.
    const tick = target?.closest(PLAYBACK_TICK);
    if (!tick || !tick.closest(PLAYER)) return false;
    if (record.type === "attributes") return ["class","style","aria-label","title"].includes(record.attributeName);
    if (record.type === "characterData") return true;
    return [...record.addedNodes,...record.removedNodes].every(node => node.nodeType === 3);
  }
  const POPUP = '[role="menu"],[role="listbox"]:not([data-orientation="horizontal"]),[role="dialog"],[role="alertdialog"],[aria-modal="true"],dialog,#context-menu,[data-testid="context-menu"],' +
    DEVICE_PICKER;
  function addsPopup(record) {
    if (record.type === "attributes") return record.attributeName === "role" && record.target.matches(POPUP);
    return [...record.addedNodes].some(node=>node.nodeType === 1 && (node.matches(POPUP) || node.querySelector(POPUP)));
  }
  function mark(el, attr) {
    if (!el.hasAttribute(attr)) el.setAttribute(attr, "");
  }
  let searchDismissQueued = false;
  let accountMenu = false;
  const ACCOUNT = '[data-testid="user-widget-link"],[data-testid="user-widget-avatar"],[data-testid="user-widget-dropdown"],[data-testid="unauth-user-widget-link"],#global-nav-bar [aria-haspopup="menu"]';

  const LIBRARY = '#Desktop_LeftSidebar_Id, .Root__nav-bar, [data-testid="left-sidebar"]';
  const LIBRARY_BUTTON = "onlyfy-library";
  const LIBRARY_ICON = '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">' +
    '<path d="M14.5 2.134a1 1 0 0 1 1 0l6 3.464a1 1 0 0 1 .5.866V21a1 1 0 0 1-1 1h-6a1 1 0 0 1-1-1V3a1 1 0 0 1 .5-.866M16 4.732V20h4V7.041zM3 22a1 1 0 0 1-1-1V3a1 1 0 0 1 2 0v18a1 1 0 0 1-1 1m6 0a1 1 0 0 1-1-1V3a1 1 0 0 1 2 0v18a1 1 0 0 1-1 1"/></svg>';
  const NAV = '#global-nav-bar,[data-testid="global-nav-bar"]';
  const HOME_BUTTON = '[data-testid="home-button"]';
  const NAV_SEARCH_BUTTON = '[data-testid="search-icon"],[data-testid="search-button"],' + named("button","search");
  const PLAYER = '[data-testid="now-playing-bar"]';
  const NATIVE_NOW_PLAYING_BUTTON = '[data-testid="control-button-npv"],' + named("button","nowPlayingView");
  const NATIVE_NOW_PLAYING_VIEW = '[data-testid="NPV_Panel_OpenDiv"],[data-testid="now-playing-view"],' + named("aside","nowPlayingView");
  const SEARCH_INPUT = '[data-testid="search-input"]';
  const SEARCH_DROPDOWN = '#search-dropdown,[data-testid="search-dropdown"]';
  const SEARCH_TRACK = '#main-view [data-testid="tracklist-row"]';
  const SEARCH_PLAY = '[data-testid="play-button"],[data-testid="play-track-button"],button[aria-label^="Play " i],button[aria-label^="Reproduzir " i]';
  const isPlay = el => !!el && (el.matches(SEARCH_PLAY) || el.matches("button") && says("play",el.getAttribute("aria-label")));
  const findPlay = row => row.querySelector(SEARCH_PLAY) || [...row.querySelectorAll("button[aria-label]")].find(isPlay);
  const CONNECT_BAR = '[data-testid="connect-bar"],.Root__connect-bar,.main-connectBar-connectBar,.EgAo7_ZXuNWqXBv5I4ag';
  const CONNECT_BUTTON = '[data-testid=connect-device-button],[data-testid=device-picker-button],button[aria-label*="Connect to a device" i],' + named("button","connectDevice");
  let libraryOpen = false;
  let libraryWanted = false;
  let libraryResizeButton = null;
  let shortcutGroups = [];
  let previousLocation = "";
  let expansion = null;
  let scrollOwner = null;
  const LIBRARY_TOGGLE = [
    '[data-testid="collapse-library-button"]', '[data-testid="expand-library-button"]',
    '[data-testid="collapse-your-library"]', '[data-testid="expand-your-library"]',
    '[data-testid="collapse-library"]', '[data-testid="expand-library"]',
    'button[aria-label*="Your Library" i]', '[role="button"][aria-label*="Your Library" i]',
    'button[title*="Your Library" i]'
  ].join(",");
  const PLAYER_BUTTONS = {
    lyrics: '[data-testid="lyrics-button"],[data-testid="control-button-lyrics"],' + named("button","lyrics"),
    queue: '[data-testid="queue-button"],[data-testid="control-button-queue"],' + named("button","queue")
  };
  const PLAYER_PANES = {
    lyrics: '[style*="--lyrics-color-background"],[data-testid="lyrics-page"],[data-testid="lyrics-container"],.lyrics-lyrics-background,#lyrics-cinema,.Root__lyrics-cinema',
    queue: '#queue-panel,[data-testid="queue-panel"],[data-testid="queue-container"],[data-testid="queue-page"],[data-testid="queue-tracklist"],.main-queue-queue'
  };
  let preferredPane = "lyrics";
  let paneRoute = location.pathname;
  let queuePrepareUntil = 0;
  let queueGridHost = null;
  let queuePath = [];
  let lyricsClosing = false;
  let dismissedLyricsPane = null;
  let playerPane = null;
  let shownPane = null; // the kind that already moved in
  let paneCover = null; // a still copy of the pane being left
  let paneCoverTimer = 0;
  let inactivePane = null;
  let paneAncestors = [];
  const FULLSCREEN = '[data-testid="fullscreen-mode-button"], [data-testid="control-button-fullscreen"], [data-testid="fullscreen-button"], [data-testid="full-screen-button"]';
  const suppressedTitles = new Map();

  // A native title can appear even when the site's tooltip is hidden. Keep
  // its accessible name and restore the original attributes in desktop mode.
  function onTouch(event) {
    if (!enabled || event.pointerType === "mouse") return;
    const target = event.target.closest('button,a,[role="button"],[role="menuitem"]');
    if (!target?.title || suppressedTitles.has(target)) return;
    const addedLabel = !target.hasAttribute("aria-label") &&
      !target.hasAttribute("aria-labelledby") && !target.textContent.trim();
    if (addedLabel) target.setAttribute("aria-label", target.title);
    suppressedTitles.set(target, {title:target.title, addedLabel});
    target.removeAttribute("title");
  }

  function restoreTitles() {
    for (const [el, original] of suppressedTitles) {
      if (enabled && el.isConnected && !el.hasAttribute("title")) continue;
      if (!el.hasAttribute("title")) el.title = original.title;
      if (original.addedLabel && el.getAttribute("aria-label") === original.title)
        el.removeAttribute("aria-label");
      suppressedTitles.delete(el);
    }
  }

  function exitMobileFullscreen() {
    if (enabled && document.fullscreenElement)
      document.exitFullscreen().catch(() => {});
  }

  // Preserve native menu elements and listeners. The manual popover top layer
  // escapes clipped/translated library, player and portal ancestors on phones.
  // Never reparent the React DOM or intercept the native menu action.
  const positionedMenus = new Map();
  const MENU_ITEM = '[role="menuitem"],[role="menuitemcheckbox"],[role="menuitemradio"]';
  const PLAYLIST_SEARCH = 'input[data-testid*="playlist" i],input[placeholder*="find a playlist" i],input[aria-label*="find a playlist" i],' + named("input","findPlaylist");
  let menuTrigger = null;
  let playlistPicker = null;

  function menuSurfaces() {
    return [...document.querySelectorAll(FLOAT_SELECTOR)].filter(el =>
      el.matches('[role="menu"],[role="listbox"]') || !el.querySelector('[role="menu"]'));
  }
  function isOptionPopup(el) {
    if (el.closest(SEARCH_DROPDOWN) || el.parentElement?.closest(MENU_SELECTOR + "," + DEVICE_PICKER)) return false;
    if (el.closest('[data-popper-placement],[data-tippy-root]')) return true;
    if (el.id && [...document.querySelectorAll('[aria-expanded="true"][aria-controls],[aria-expanded="true"][aria-owns]')].some(control =>
      (control.getAttribute("aria-controls") || control.getAttribute("aria-owns")).split(/\s+/).includes(el.id))) return true;
    return ["absolute","fixed"].includes(getComputedStyle(el).position);
  }
  function menuVisible(el) {
    if (el.closest('[hidden],[aria-hidden="true"]')) return false;
    if (!el.hasAttribute("data-onlyfy-menu-covered")) return visible(el);
    const rect = el.getBoundingClientRect();
    return rect.width > 0 && rect.height > 0 && Number(getComputedStyle(el).opacity) > 0;
  }
  function liftMenu(el, state) {
    if (el.hasAttribute("popover") || el.closest("dialog[open]") || typeof el.showPopover !== "function") return;
    try {
      el.setAttribute("popover","manual");
      el.showPopover();
      state.ownedPopover = true;
    } catch (_) { el.removeAttribute("popover"); }
  }
  function lowerMenu(el, state) {
    if (state.ownedPopover) {
      try { if (el.matches(":popover-open")) el.hidePopover(); } catch (_) {}
      if (el.getAttribute("popover") === "manual") el.removeAttribute("popover");
    }
    state.ownedPopover = false;
  }
  // Menus and pop-ups move in once, when they first show. Spotify removes its
  // own at once on closing, so only opening is animated.
  let animations = true;
  const openings = new Map();
  function canAnimate(el) {
    return animations && !document.hidden && typeof el.animate === "function" &&
      !matchMedia("(prefers-reduced-motion: reduce)").matches;
  }
  function openingFrames(el, kind) {
    // Never start at opacity 0: that counts as a menu which isn't there.
    if (kind === "sheet") return [{translate:"0 calc(100% + 8px)"},{translate:"0 0"}];
    if (kind === "pane") return [{translate:"0 72px",opacity:.01},{translate:"0 0",opacity:1}];
    if (kind === "submenu") return [{translate:"24px 0",opacity:.01},{translate:"0 0",opacity:1}];
    // Grow around the middle, also where a transform is what centers the card.
    const {transform} = getComputedStyle(el);
    const {e,f} = new DOMMatrix(transform === "none" ? "" : transform);
    const transformOrigin = `calc(50% + ${e}px) calc(50% + ${f}px)`;
    return [{scale:".94",opacity:.01,transformOrigin},{scale:"1",opacity:1,transformOrigin}];
  }
  function animateOpening(el, kind, frames) {
    if (!canAnimate(el)) return;
    stopOpening(el);
    const motion = el.animate(frames || openingFrames(el,kind),{duration:220,easing:"cubic-bezier(.2,.8,.2,1)"});
    openings.set(el,motion);
    el.setAttribute("data-onlyfy-opening",kind);
    motion.onfinish = ()=>{
      stopOpening(el);
      scheduleScan();
    };
    return motion;
  }
  function stopOpening(el) {
    const motion = openings.get(el);
    if (!motion) return;
    openings.delete(el);
    el.removeAttribute("data-onlyfy-opening");
    motion.onfinish = null;
    motion.cancel();
  }

  function clearMenu(el, state) {
    stopOpening(el);
    lowerMenu(el, state);
    state.back?.remove();
    for (const name of ["floating-menu","menu-sheet","menu-covered","playlist-list","devices"])
      el.removeAttribute("data-onlyfy-" + name);
    for (const key of ["left","top","width","height","bottom"]) el.style.removeProperty("--of-menu-" + key);
    positionedMenus.delete(el);
  }

  function findPlaylistPicker() {
    for (const input of document.querySelectorAll(PLAYLIST_SEARCH)) {
      if (!menuVisible(input) && !(playlistPicker?.panel.contains(input) &&
          playlistPicker.panel.hasAttribute("data-onlyfy-menu-covered") && input.getClientRects().length &&
          !input.closest('[hidden],[aria-hidden="true"]'))) continue;
      for (let panel = input.parentElement; panel && panel !== document.body; panel = panel.parentElement) {
        if (panel.matches('#main-view,#global-nav-bar,[data-testid="now-playing-bar"]')) break;
        const action = [...panel.querySelectorAll('button,[role="button"]')].find(button => {
          const label = normalized(button.getAttribute("aria-label") || button.textContent);
          return cancelLabel.test(label) || says("cancel",label) || says("done",label) ||
            /^(done|concluído|concluir|fertig|terminé|listo)$/i.test(label);
        });
        if (action) return {input,panel,action};
      }
    }
    return null;
  }

  function fitPlaylistPicker() {
    const next = enabled ? findPlaylistPicker() : null;
    if (playlistPicker && next?.panel === playlistPicker.panel && next.action === playlistPicker.action)
      return playlistPicker;
    const replaced = !!playlistPicker && !!next;
    if (playlistPicker) {
      const {panel,reserve,footer} = playlistPicker;
      stopOpening(panel);
      lowerMenu(panel,playlistPicker);
      panel.removeAttribute("data-onlyfy-playlist-picker");
      panel.removeAttribute("data-onlyfy-playlist-limited");
      panel.removeAttribute("data-onlyfy-menu-covered");
      footer.removeAttribute("data-onlyfy-playlist-footer");
      for (const key of ["left","width","height","bottom"]) panel.style.removeProperty("--of-menu-" + key);
      reserve.remove();
    }
    playlistPicker = next;
    if (!next) return null;
    const {panel,action} = next;
    panel.setAttribute("data-onlyfy-playlist-picker","");
    // Reserve room in the native panel for a list rendered in a separate portal.
    const reserve = document.createElement("div");
    reserve.setAttribute("data-onlyfy-playlist-space","");
    reserve.setAttribute("aria-hidden","true");
    let footer = action;
    while (footer.parentElement !== panel && !footer.parentElement.contains(next.input))
      footer = footer.parentElement;
    footer.before(reserve);
    footer.setAttribute("data-onlyfy-playlist-footer","");
    next.footer = footer;
    next.reserve = reserve;
    liftMenu(panel,next);
    if (!replaced) animateOpening(panel,"sheet");
    return next;
  }

  function showParentMenu(el, state) {
    const {parent,trigger} = state;
    (el.querySelector(MENU_ITEM) || el).dispatchEvent(new KeyboardEvent("keydown", {
      key:"ArrowLeft", code:"ArrowLeft", bubbles:true
    }));
    state.dismissed = true;
    parent.removeAttribute("data-onlyfy-menu-covered");
    el.setAttribute("data-onlyfy-menu-covered","");
    trigger?.focus({preventScroll:true});
    scheduleScan();
  }

  function rememberMenuTrigger(event) {
    if (!enabled || event.target.closest("[data-onlyfy-menu-back]")) return;
    const item = event.target.closest(MENU_ITEM + ',[data-onlyfy-floating-menu] button');
    const parent = item?.closest(MENU_SELECTOR);
    menuTrigger = parent ? {item,parent} : null;
    for (const state of positionedMenus.values())
      if ((item && item === state.trigger) || (!parent && !state.parent)) state.dismissed = false;
  }

  function fitMenus(picker,modal) {
    // Spotify can redraw an open menu as a new element; that one is already open.
    let replaced = false;
    const added = new Set();
    for (const [el, state] of positionedMenus) {
      if (!enabled || !menuVisible(el) || (modal && el.contains(modal)) || (!el.matches(FLOAT_SELECTOR) &&
          el.id !== picker?.input.getAttribute("aria-controls")) || (picker && el.contains(picker.panel)) ||
          el.closest('[data-onlyfy-confirmation]')) {
        replaced ||= el.hasAttribute("data-onlyfy-menu-sheet");
        clearMenu(el, state);
      }
    }
    if (!enabled) return;
    const viewport = window.visualViewport;
    const vw = viewport?.width || document.documentElement.clientWidth;
    const vh = viewport?.height || document.documentElement.clientHeight;
    const vx = viewport?.offsetLeft || 0, vy = viewport?.offsetTop || 0;
    const width = Math.max(1, Math.min(440, Math.floor(vw - 16)));
    const height = Math.max(1, Math.floor(vh - 16));
    const set = (el, key, value) => {
      const property = "--of-menu-" + key, pixels = Math.round(value) + "px";
      if (el.style.getPropertyValue(property) !== pixels) el.style.setProperty(property, pixels);
    };
    const candidates = menuSurfaces();
    const linkedList = picker?.input.getAttribute("aria-controls");
    const options = linkedList && document.getElementById(linkedList);
    if (options?.matches('[role="listbox"]') && !candidates.includes(options)) candidates.push(options);
    const surfaces = candidates.filter(el => (!picker || !el.contains(picker.panel)) &&
      menuVisible(el) && !el.closest('[data-onlyfy-confirmation]') && (!modal || !el.contains(modal)) &&
      (!el.matches(OPTION_POPUP) || picker?.panel.contains(el) || el === options || isOptionPopup(el)));
    const playlistList = picker && (surfaces.find(el => el === options) ||
      surfaces.find(el => picker.panel.contains(el)) ||
      surfaces.find(el => el.matches(MENU_SELECTOR) && [...el.querySelectorAll(MENU_ITEM)].some(item =>
        says("newPlaylist",item.textContent) || /^(new playlist|liked songs|nova playlist|músicas curtidas)$/i.test(item.textContent.trim()))));
    const covered = new Set();
    if (picker) {
      picker.panel.toggleAttribute("data-onlyfy-menu-covered",Boolean(modal && !modal.contains(picker.panel)));
      set(picker.panel,"width",width);
      set(picker.panel,"height",height);
      set(picker.panel,"left",vx+(vw-width)/2);
      set(picker.panel,"bottom",vy+vh-8);
    }
    for (const el of surfaces) {
      let state = positionedMenus.get(el);
      if (!state) {
        const rect = el.getBoundingClientRect();
        const ancestor = el.parentElement?.closest("[data-onlyfy-menu-sheet]");
        const parent = ancestor ||
          (el.matches(MENU_SELECTOR) && menuTrigger?.parent);
        const trigger = menuTrigger?.parent === parent ? menuTrigger?.item : null;
        state = {left:rect.left, top:rect.top, parent:parent !== el ? parent : null, trigger};
        positionedMenus.set(el, state);
        added.add(el);
      }
      const inline = el === playlistList && picker.panel.contains(el);
      const sheet = el.matches([MENU_SELECTOR,OPTION_POPUP,DEVICE_PICKER].join(",")) && el !== playlistList;
      el.toggleAttribute("data-onlyfy-devices", el.matches(DEVICE_PICKER));
      el.toggleAttribute("data-onlyfy-floating-menu", !inline);
      el.toggleAttribute("data-onlyfy-menu-sheet", sheet);
      el.toggleAttribute("data-onlyfy-playlist-list", el === playlistList);
      if (inline) lowerMenu(el,state);
      else liftMenu(el,state);
      const parent = state.parent?.isConnected && positionedMenus.has(state.parent) ? state.parent : null;
      if (sheet && parent && !state.back) {
        const back = document.createElement("button");
        back.type = "button";
        back.setAttribute("data-onlyfy-menu-back","");
        back.textContent = tr("‹ Back");
        back.addEventListener("click",event => {
          event.stopPropagation();
          showParentMenu(el,state);
        });
        el.prepend(back);
        state.back = back;
      }
      if (state.dismissed) covered.add(el);
      else if (parent) covered.add(parent);
      if (picker && (sheet || el.matches(INTERACTIVE_TIP)) && el !== playlistList) covered.add(el);
      if (modal && !modal.contains(el)) covered.add(el);
      if (inline || el === playlistList) continue;
      const menuWidth = sheet ? width : Math.min(340,width);
      set(el,"width",menuWidth);
      set(el,"height",height);
      set(el,"left",sheet ? vx+(vw-width)/2 : Math.min(Math.max(state.left,vx+8),vx+vw-menuWidth-8));
      if (sheet) {
        set(el,"bottom",vy+vh-8);
        continue;
      }
      set(el,"top",Math.min(Math.max(state.top,vy+8),Math.max(vy+8,vy+vh-el.offsetHeight-8)));
    }
    if (picker) {
      const detached = playlistList && !picker.panel.contains(playlistList);
      if (!detached) picker.reserve.style.removeProperty("--of-menu-space");
      picker.panel.toggleAttribute("data-onlyfy-playlist-limited",!!playlistList);
      if (playlistList) {
        const slot = detached ? picker.reserve : playlistList;
        // Measure the list separately so header and footer always fit, even
        // when the viewport shrinks as the phone keyboard opens.
        const panel = picker.panel;
        const chrome = panel.scrollHeight + panel.offsetHeight - panel.clientHeight - slot.offsetHeight;
        const available = Math.max(0,height-chrome);
        if (detached) {
          const listHeight = Math.min(playlistList.scrollHeight,available);
          set(picker.reserve,"space",listHeight);
          const rect = picker.reserve.getBoundingClientRect();
          set(playlistList,"width",rect.width);
          set(playlistList,"height",listHeight);
          set(playlistList,"left",rect.left);
          // While the panel still slides in, place the list where it will end up.
          const bounds = panel.getBoundingClientRect(), opening = openings.get(panel);
          set(playlistList,"top",rect.top-(opening ? bounds.bottom-Math.round(vy+vh-8) : 0));
          if (opening && added.has(playlistList)) {
            const motion = animateOpening(playlistList,"list",[{translate:`0 ${bounds.height+8}px`},{translate:"0 0"}]);
            if (motion) motion.currentTime = opening.currentTime;
          }
        } else set(playlistList,"height",available);
      }
    }
    for (const el of surfaces) {
      el.toggleAttribute("data-onlyfy-menu-covered",covered.has(el));
      if (!added.has(el) || covered.has(el) || el === playlistList) continue;
      const sheet = el.hasAttribute("data-onlyfy-menu-sheet");
      if (!sheet) animateOpening(el,"card");
      else if (positionedMenus.get(el).back) animateOpening(el,"submenu");
      else if (!replaced) animateOpening(el,"sheet");
    }
  }

  // Match a confirmation heading plus BOTH native actions, not the queue button.
  // Some Spotify confirmations are anonymous portal cards with no dialog role.
  const confirmations = new Map();
  const normalized = value => String(value || "").trim().replace(/\s+/g," ").toLowerCase();
  const clearHeading = /^(clear queue|clear the queue|limpar (?:a )?(?:fila|lista de espera)|esvaziar (?:a )?fila|borrar (?:la )?cola|vaciar (?:la )?cola|vider (?:la )?file d.attente|warteschlange leeren)\s*[?？]$/i;
  const cancelLabel = /^(cancel|cancelar|annuler|abbrechen|anuluj|annulla|not now)$/i;
  const clearLabel = /^(clear|clear queue|clear queue permanently|limpar|limpar fila|limpar a fila|esvaziar|borrar|vaciar|vider|leeren|löschen)$/i;
  const alreadyAdded = /^(already added|já (?:foi )?adicionad[oa])$/i;
  const dontAdd = /^(don['’]t add|do not add|não adicionar)$/i;
  const addAnyway = /^(add anyway|adicionar (?:mesmo assim|na mesma))$/i;
  const buttonSelector = 'button,[role="button"]';
  function findConfirmations() {
    const found = new Map();
    const headings = document.querySelectorAll('h1,h2,h3,h4,[role="heading"],[data-encore-id="type"],[data-encore-id="text"],p,span,div:not(:has(*)),#modal-root div,#generic-modal div');
    for (const heading of headings) {
      const label = normalized(heading.textContent);
      const type = clearHeading.test(label) || says("clearQueueQuestion",label) ? "queue" :
        alreadyAdded.test(label) || says("alreadyAdded",label) ? "duplicate" : null;
      if (!type || !visible(heading) ||
          heading.closest('[hidden],[aria-hidden="true"]')) continue;
      for (let panel = heading.parentElement, depth=0; panel && panel!==document.body && depth<8; panel=panel.parentElement,depth++) {
        const buttons = [...panel.querySelectorAll(buttonSelector)].filter(visible);
        const label = button => normalized(button.getAttribute("aria-label") || button.textContent);
        const cancel = buttons.find(button => (type==="queue" ? cancelLabel : dontAdd).test(label(button)) ||
          says(type==="queue" ? "cancel" : "dontAdd",label(button)));
        const clear = buttons.find(button => (type==="queue" ? clearLabel : addAnyway).test(label(button)) ||
          says(type==="queue" ? "clearQueue" : "addAnyway",label(button)));
        if (!cancel || !clear || cancel===clear) continue;
        if (buttons.length>8 || panel.matches('#main-view,[data-testid="now-playing-bar"]')) break;
        let row=cancel.parentElement;
        while (row && !row.contains(clear)) row=row.parentElement;
        if (!row || !panel.contains(row)) break;
        found.set(panel,{row,cancel,clear,type});
        break;
      }
    }
    return found;
  }
  function releaseConfirmation(panel,state) {
    stopOpening(panel);
    if (state.ownedPopover) {
      try { if (panel.matches(":popover-open")) panel.hidePopover(); } catch (_) {}
      if (panel.getAttribute("popover")==="manual") panel.removeAttribute("popover");
    }
    panel.removeAttribute("data-onlyfy-confirmation");
    state.cancel.removeAttribute("data-onlyfy-confirm-cancel");
    state.clear.removeAttribute("data-onlyfy-confirm-action");
    state.row.removeAttribute("data-onlyfy-confirmation-actions");
    for (const wrapper of state.wrappers || []) wrapper.removeAttribute("data-onlyfy-action-branch");
    panel.removeAttribute("data-onlyfy-direct-actions");
    panel.removeAttribute("data-onlyfy-long-actions");
    for (const key of ["width","height","left","top"]) panel.style.removeProperty("--of-confirm-"+key);
    confirmations.delete(panel);
  }
  function fitConfirmations() {
    const found = enabled ? findConfirmations() : new Map();
    let replaced = false;
    for (const [panel,state] of confirmations) {
      if (!found.has(panel) || (found.get(panel).row!==state.row || found.get(panel).clear!==state.clear ||
          found.get(panel).cancel!==state.cancel || found.get(panel).type!==state.type)) {
        replaced ||= found.size > 0;
        releaseConfirmation(panel,state);
      }
    }
    const viewport=window.visualViewport;
    const vw=viewport?.width || document.documentElement.clientWidth;
    const vh=viewport?.height || document.documentElement.clientHeight;
    const vx=viewport?.offsetLeft || 0, vy=viewport?.offsetTop || 0;
    for (const [panel,details] of found) {
      let state=confirmations.get(panel);
      const added=!state;
      if (!state) {
        state={...details,ownedPopover:false,wrappers:new Set()};
        for (const action of [details.cancel,details.clear]) for(let el=action.parentElement;el && el!==details.row;el=el.parentElement) {
          state.wrappers.add(el); el.setAttribute("data-onlyfy-action-branch","");
        }
        confirmations.set(panel,state);
        panel.setAttribute("data-onlyfy-confirmation", details.type);
        details.cancel.setAttribute("data-onlyfy-confirm-cancel","");
        details.clear.setAttribute("data-onlyfy-confirm-action","");
        panel.toggleAttribute("data-onlyfy-long-actions", Math.max(normalized(details.cancel.textContent).length,normalized(details.clear.textContent).length)>15);
        if (details.row===panel) panel.setAttribute("data-onlyfy-direct-actions","");
        else details.row.setAttribute("data-onlyfy-confirmation-actions","");
        // Keep native modal focus management; no reparenting or replacement of
        // Spotify's actions. Escape desktop portal clipping when possible.
        if (!panel.closest("dialog[open]") && !panel.hasAttribute("popover") && typeof panel.showPopover==="function") {
          try {
            panel.setAttribute("popover","manual"); panel.showPopover();
            state.ownedPopover=true;
          } catch (_) { panel.removeAttribute("popover"); }
        }
      }
      for (const [key,value] of [
        ["width",Math.max(1,Math.min(420,Math.floor(vw-24)))],
        ["height",Math.max(1,Math.floor(vh-24))],
        ["left",vx+vw/2],["top",vy+vh/2]
      ]) {
        const property="--of-confirm-"+key,pixels=Math.round(value)+"px";
        if (panel.style.getPropertyValue(property)!==pixels) panel.style.setProperty(property,pixels);
      }
      if (added && !replaced) animateOpening(panel,"card");
    }
    return [...found.keys()].at(-1);
  }

  // React modals often put role=dialog on a full-screen overlay and impose
  // a desktop min-width on several descendants (including the action footer).
  // Keep the focus trap/backdrop intact and fit the actual content surface.
  const fittedDialogs = new Map();
  function dialogPanel(root, vw, vh) {
    const backdrop = el => {
      const r = el.getBoundingClientRect();
      return r.width >= vw * .95 && r.height >= vh * .95;
    };
    if (root.tagName === "DIALOG" || !backdrop(root)) return root;
    // Find the first real surface inside the backdrop, not its decorative overlay.
    for (const el of root.querySelectorAll('div,section,article,form')) {
      if (visible(el) && !backdrop(el) && el.querySelector('button,[role="button"],input,textarea,select')) {
        return el;
      }
    }
    return root;
  }
  function restoreDialog(panel, state) {
    stopOpening(panel);
    panel.removeAttribute("data-onlyfy-dialog-panel");
    panel.removeAttribute("data-onlyfy-dialog-padding");
    for (const key of ["width","height","x","y","base-x","base-y"])
      panel.style.removeProperty("--of-dialog-" + key);
    for (const row of state.rows) {
      row.removeAttribute("data-onlyfy-dialog-actions");
      row.removeAttribute("data-onlyfy-dialog-grid");
    }
    fittedDialogs.delete(panel);
  }
  function fitDialogs() {
    const viewport = window.visualViewport;
    const vw = viewport?.width || document.documentElement.clientWidth;
    const vh = viewport?.height || document.documentElement.clientHeight;
    const vx = viewport?.offsetLeft || 0, vy = viewport?.offsetTop || 0;
    const active = new Set();
    if (enabled) for (const root of document.querySelectorAll(DIALOG_SELECTOR)) {
      if (!visible(root) || root.closest('[hidden],[aria-hidden="true"]')) continue;
      if (playlistPicker && root.contains(playlistPicker.panel)) continue;
      if (root.closest("[data-onlyfy-confirmation]") || root.querySelector("[data-onlyfy-confirmation]")) continue;
      if (root.parentElement?.closest(DIALOG_SELECTOR)) continue;
      if (root.closest(DEVICE_PICKER)) continue; // a sheet of its own
      let panel = [...fittedDialogs].find(([,state]) => state.root === root)?.[0];
      if (!panel?.isConnected || !root.contains(panel) || !visible(panel))
        panel = dialogPanel(root, vw, vh);
      if (!panel) continue;
      active.add(panel);
      let state = fittedDialogs.get(panel);
      const added = !state;
      const put = (key, value) => {
        const name = "--of-dialog-" + key;
        if (panel.style.getPropertyValue(name) !== value) panel.style.setProperty(name,value);
      };
      if (!state) {
        const style = getComputedStyle(panel);
        // Keep a native CSS translate (or transform, which is untouched).
        const base = !style.translate || style.translate === "none" ? [] : style.translate.split(/\s+/);
        put("base-x",base[0] || "0px");
        put("base-y",base[1] || "0px");
        if (parseFloat(style.paddingLeft) > 24 || parseFloat(style.paddingRight) > 24)
          panel.setAttribute("data-onlyfy-dialog-padding","");
        state = {root, rows:new Set()};
        fittedDialogs.set(panel,state);
        panel.setAttribute("data-onlyfy-dialog-panel","");
      }
      put("width",Math.max(1,Math.floor(vw-16))+"px");
      put("height",Math.max(1,Math.floor(vh-16))+"px");
      const rows = new Set();
      for (const row of panel.querySelectorAll("div,footer,section,form")) {
        const style = getComputedStyle(row);
        if (!/flex|grid/.test(style.display) || style.flexDirection === "column" || style.flexDirection === "column-reverse") continue;
        // Only wrap groups of sibling action controls, never general lists/grids.
        const actions = [...row.children].filter(child =>
          child.matches('button,[role="button"]') ||
          (child.querySelectorAll('button,[role="button"]').length === 1 && !child.querySelector('input,textarea,select')));
        if (actions.length < 2 || actions.length !== row.children.length) continue;
        rows.add(row);
        if (!state.rows.has(row)) {
          row.setAttribute("data-onlyfy-dialog-actions","");
          row.toggleAttribute("data-onlyfy-dialog-grid",style.display.includes("grid"));
        }
      }
      for (const row of state.rows) if (!rows.has(row)) {
        row.removeAttribute("data-onlyfy-dialog-actions");
        row.removeAttribute("data-onlyfy-dialog-grid");
      }
      state.rows=rows;
      if (openings.has(panel)) continue; // measured again once it is full size
      const rect=panel.getBoundingClientRect();
      for (const [axis,start,end,offset,size] of [
        ["x",rect.left,rect.right,vx,vw],["y",rect.top,rect.bottom,vy,vh]
      ]) {
        const old=parseFloat(panel.style.getPropertyValue("--of-dialog-"+axis))||0;
        const shift=Math.round(Math.max(offset+8-start+old,Math.min(0,size+offset-8-end+old)));
        put(axis,shift+"px");
      }
      if (added) animateOpening(panel,"card");
    }
    for (const [panel,state] of fittedDialogs)
      if (!active.has(panel)) restoreDialog(panel,state);
  }

  function showLibrary(open) {
    if (libraryOpen !== open) expansion = null;
    libraryOpen = open;
    document.documentElement.classList.toggle("onlyfy-library-open", open);
    const button = document.getElementById(LIBRARY_BUTTON);
    if (button && button.getAttribute("aria-expanded") !== String(open))
      button.setAttribute("aria-expanded", String(open));
  }

  function syncLibrary() {
    const button = document.getElementById(LIBRARY_BUTTON);
    const nav = enabled && document.querySelector(NAV);
    const home = nav && nav.querySelector(HOME_BUTTON);
    const library = home && document.querySelector(LIBRARY);
    if (!library || location.pathname !== previousLocation) {
      previousLocation = location.pathname;
      if (libraryOpen) showLibrary(false);
    }
    if (!library) {
      button?.remove();
      for (const group of shortcutGroups) group.removeAttribute("data-onlyfy-nav-shortcuts");
      shortcutGroups = [];
      return;
    }
    const shortcut = button || document.createElement("button");
    if (libraryWanted) {
      libraryWanted = false;
      closeExpandedPlayer(false);
      showLibrary(true);
    }
    if (!button) {
      shortcut.type = "button";
      shortcut.id = LIBRARY_BUTTON;
      nameControl(shortcut,"Library");
      shortcut.setAttribute("aria-expanded", String(libraryOpen));
      shortcut.innerHTML = LIBRARY_ICON;
      shortcut.addEventListener("click", () => {
        if (libraryOpen) exitScreen();
        showLibrary(!libraryOpen);
        scheduleScan();
      });
    }
    if (library.id && shortcut.getAttribute("aria-controls") !== library.id)
      shortcut.setAttribute("aria-controls", library.id);
    if (!shortcut.hasAttribute("data-onlyfy-native-icon")) {
      const toggle = libraryToggle(library);
      // The expanded rail swaps the Library glyph for its collapse arrow.
      const glyph = compactLibrary(toggle) && toggle.querySelector("svg path");
      if (glyph) {
        const icon = shortcut.querySelector("svg");
        icon.setAttribute("viewBox", glyph.ownerSVGElement.getAttribute("viewBox") || "0 0 24 24");
        icon.replaceChildren(glyph.cloneNode(true));
        shortcut.setAttribute("data-onlyfy-native-icon", "");
      }
    }
    if (home.nextElementSibling !== shortcut) home.after(shortcut);
    const search = nav.querySelector(NAV_SEARCH_BUTTON);
    const groups = [home.parentElement];
    if (search) {
      let row = home.parentElement;
      while (row !== nav && !row.contains(search)) row = row.parentElement;
      if (row !== nav && row !== groups[0]) groups.push(row);
    }
    for (const group of shortcutGroups) {
      if (!groups.includes(group)) group.removeAttribute("data-onlyfy-nav-shortcuts");
    }
    for (const group of groups) mark(group,"data-onlyfy-nav-shortcuts");
    shortcutGroups = groups;
    const homeBox = home.getBoundingClientRect();
    const libraryBox = shortcut.getBoundingClientRect();
    const searchBox = search?.getBoundingClientRect();
    if (homeBox.width && libraryBox.width && searchBox?.width) {
      const gapMidpoint = homeBox.left < searchBox.left
        ? (homeBox.right + searchBox.left) / 2 : (searchBox.right + homeBox.left) / 2;
      const offset = parseFloat(shortcut.style.getPropertyValue("--of-library-offset")) || 0;
      const next = Math.round((offset + gapMidpoint - (libraryBox.left + libraryBox.width / 2)) * 100) / 100;
      if (Math.abs(next - offset) > 0.1) shortcut.style.setProperty("--of-library-offset",next+"px");
    } else {
      shortcut.style.removeProperty("--of-library-offset");
    }
    if (libraryOpen) {
      expandLibrary(library);
      hideLibraryResizeButton(library);
    }
  }

  function hideLibraryResizeButton(library) {
    const buttons = [...library.querySelectorAll('button,[role="button"]')];
    const create = buttons.find(button => button.matches('[data-testid="library-create-button"],[data-testid="create-library-item"]') ||
      [button.textContent,button.getAttribute("aria-label")].some(label =>
        says("create",label) || /^(create|criar|crear|créer|erstellen)$/i.test((label || "").trim())));
    const rect = create?.getBoundingClientRect();
    const rtl = getComputedStyle(library).direction === "rtl";
    const resize = rect?.width && buttons.find(button => {
      if (button === create || !button.querySelector("svg") || button.textContent.trim() ||
          button.hasAttribute("aria-haspopup")) return false;
      if (button === libraryResizeButton) return true;
      const box = button.getBoundingClientRect();
      const gap = rtl ? rect.left-box.right : box.left-rect.right;
      return box.width > 0 && gap >= -2 && gap < 32 &&
        Math.abs(box.top+box.height/2-rect.top-rect.height/2) < Math.min(rect.height,box.height)/2;
    });
    if (resize !== libraryResizeButton) {
      libraryResizeButton?.removeAttribute("data-onlyfy-library-resize");
      libraryResizeButton = resize || null;
      libraryResizeButton?.setAttribute("data-onlyfy-library-resize","");
    }
  }

  function libraryToggle(library) {
    // The same native header control can be called "collapse" even when
    // opening a collapsed rail. Prefer that control over create/maximize.
    const candidates = [...library.querySelectorAll(LIBRARY_TOGGLE)];
    return candidates.find(el => {
      const label = [el.getAttribute("aria-label"),el.title,el.dataset.testid].join(" ");
      return !/fullscreen|full.screen|maximi[sz]e|expand.button/i.test(label);
    }) || [...library.querySelectorAll('button,[role="button"]')].find(el => {
      if (el.closest('[role="grid"],[data-encore-id="listRow"]')) return false;
      const label = [el.getAttribute("aria-label"),el.title].join(" ");
      return /(?:expand|collapse) (?:your )?library/i.test(label) || libraryState(el);
    }) || unnamedLibraryToggle(library);
  }

  /** What Spotify's own name for the library button says: "open", "close" or "". */
  function libraryState(button) {
    const names = [button.getAttribute("aria-label"),button.title];
    return names.some(name=>says("libraryOpen",name)) ? "open" : names.some(name=>says("libraryClose",name)) ? "close" : "";
  }

  /** The button that opens the narrow strip of covers, in a language whose names we do not have. */
  function unnamedLibraryToggle(library) {
    const rows = [...library.querySelectorAll('[role="grid"] [role="row"],[data-encore-id="listRow"]')].filter(visible).slice(0,6);
    if (!rows.length || rows.some(hasReadableText)) return null;
    return [...library.querySelectorAll('button,[role="button"]')].find(el=>visible(el) && el.querySelector("svg") &&
      !el.closest('[role="grid"],[data-encore-id="listRow"],[role="listbox"]') && !el.hasAttribute("aria-haspopup") &&
      !el.matches('[data-testid="library-create-button"],[data-testid="create-library-item"]') &&
      ![el.getAttribute("aria-label"),el.textContent].some(label=>says("create",label)));
  }

  function hasReadableText(element) {
    const walker = document.createTreeWalker(element, NodeFilter.SHOW_TEXT);
    while (walker.nextNode()) {
      if (!walker.currentNode.textContent.trim()) continue;
      const range = document.createRange();
      range.selectNodeContents(walker.currentNode);
      const rect = range.getBoundingClientRect();
      if (rect.width >= 12 && rect.height >= 8 && visible(walker.currentNode.parentElement)) return true;
    }
    return false;
  }

  function compactLibrary(toggle) {
    if (!toggle) return false;
    const label = [toggle.getAttribute("aria-label"),toggle.title].join(" ");
    const state = libraryState(toggle);
    if (state) return state === "open";
    if (/(?:collapse|close|shrink) (?:your )?library/i.test(label) ||
        toggle.getAttribute("aria-expanded") === "true") return false;
    if (/(?:expand|open) (?:your )?library/i.test(label) ||
        toggle.getAttribute("aria-expanded") === "false") return true;
    // Localized labels and shared test IDs: the compact header has only
    // an icon. Expanded headers have actual visible text.
    return !hasReadableText(toggle);
  }

  function expandLibrary(library) {
    const toggle = libraryToggle(library);
    if (!compactLibrary(toggle)) {
      expansion = null;
      return;
    }
    const now = performance.now();
    const attempts = expansion?.toggle === toggle ? expansion.attempts : 0;
    if (attempts >= 3 || (attempts && now - expansion.time < 400)) return;
    expansion = {toggle, attempts:attempts+1, time:now};
    toggle.click();
    // The site can update the header asynchronously. Retry only if it
    // is still compact, and never repeatedly toggle an expanded header.
    setTimeout(scheduleScan, 450);
  }

  function isPanelActive(button) {
    return button?.getAttribute("aria-pressed") === "true" ||
      button?.getAttribute("data-active") === "true" || button?.getAttribute("aria-expanded") === "true";
  }

  function findPlayerPane(kind, layout, button) {
    const available = el => el?.childElementCount && !el.closest('[hidden],[aria-hidden="true"]');
    const id = button?.getAttribute("aria-controls");
    const controlled = id && document.getElementById(id);
    const candidates = [...layout.querySelectorAll(PLAYER_PANES[kind])];
    if (controlled && controlled !== layout && layout.contains(controlled)) candidates.unshift(controlled);
    if (kind === "queue") {
      // A rail or portal alone does not identify a queue: both can exist
      // while empty, or contain Now Playing instead. Prefer the actual
      // native queue content, including content mounted outside the grid.
      const railSelector = '[data-testid="right-sidebar"],.Root__right-sidebar,#Desktop_PanelContainer_Id,#expanded-panel-portal';
      const surfaces = [...document.querySelectorAll(PLAYER_PANES.queue)].filter(available);
      if (available(controlled) && !controlled.matches(railSelector)) surfaces.unshift(controlled);
      const label = button.getAttribute("aria-label")?.trim().toLowerCase();
      const landmarks = [...document.querySelectorAll('#Desktop_PanelContainer_Id[aria-label]')].filter(el =>
        available(el) && !el.closest('[inert]') &&
        (el.getAttribute("aria-label").trim().toLowerCase() === label || el.querySelector(".Zd85PTpVPKbaRgAxiDDr")));
      surfaces.unshift(...landmarks);
      const heading = [...document.querySelectorAll('h1,h2,h3,[role="heading"]')].find(el =>
        (says("queue",el.textContent) || /^(queue|play queue|fila de reprodução|fila)$/i.test(el.textContent.trim())) &&
        !el.closest('[hidden],[aria-hidden="true"]'));
      if (heading) {
        const host = heading.closest(PLAYER_PANES.queue) || heading.closest('aside,section,[role="dialog"]') ||
          heading.closest(railSelector) ||
          [...layout.children].find(el => el.contains(heading) &&
            getComputedStyle(el).gridColumnStart === "right-sidebar");
        if (host) surfaces.unshift(host);
      }
      const hasRows = el => [...el.querySelectorAll('[data-testid="tracklist-row"],[data-testid="queue-track"],[role="row"],[role="listitem"],li')]
        .some(row => !row.closest('[hidden],[aria-hidden="true"]'));
      return surfaces.find(hasRows) || surfaces.find(el => el.textContent.trim()) || null;
    } else {
      // Spotify sends synchronized lyrics into a cinema branch outside main-view.
      // Follow each new lyrics surface as it loads or is replaced between tracks.
      const surface = candidates.find(el => available(el) && el.style.getPropertyValue("--lyrics-color-background"));
      if (surface) return surface;
      const line = [...layout.querySelectorAll('[data-testid="lyrics-line"],[data-testid="lyrics-line-always-visible"]')]
        .find(el=>!el.closest("[data-onlyfy-pane-cover]"));
      if (line) candidates.push(line.parentElement);
    }
    return candidates.find(available) || null;
  }

  function removePaneCover() {
    clearTimeout(paneCoverTimer);
    paneCover?.remove();
    paneCover = null;
  }

  // Spotify takes the old pane away well before the next one is ready. Without
  // a copy in between, the page behind them flashes on the whole screen.
  function coverPaneChange(kind, button) {
    removePaneCover();
    const old = playerPane, layout = document.getElementById("main-view")?.parentElement;
    if (!old?.isConnected || !layout || libraryOpen) return;
    const shown = old.getAttribute("data-onlyfy-player-pane");
    const otherKind = kind === "queue" ? "lyrics" : "queue";
    const next = shown !== kind ? !isPanelActive(button) && kind :
      isPanelActive(button) && isPanelActive(button.closest(PLAYER)?.querySelector(PLAYER_BUTTONS[otherKind])) && otherKind;
    const rect = old.getBoundingClientRect();
    if (!next || !rect.width || !rect.height) return;
    const cover = document.createElement("div");
    cover.setAttribute("data-onlyfy-pane-cover",next);
    cover.setAttribute("aria-hidden","true");
    for (const side of ["left","top","width","height"]) cover.style[side] = rect[side] + "px";
    cover.style.backgroundColor = getComputedStyle(old).backgroundColor;
    let scrolled = [];
    if (shown === "lyrics") {
      const copy = old.cloneNode(true), copies = [copy,...copy.querySelectorAll("*")];
      scrolled = [old,...old.querySelectorAll("*")].map((el,i)=>[copies[i],el.scrollTop]).filter(([,top])=>top);
      for (const el of copies) el.removeAttribute("id");
      copy.removeAttribute("data-onlyfy-opening");
      cover.append(copy);
    }
    layout.append(cover);
    for (const [el,top] of scrolled) el.scrollTop = top;
    paneCover = cover;
    paneCoverTimer = setTimeout(()=>{ removePaneCover(); scheduleScan(); },1800);
  }

  let touched = false, devicePanel = null, devicePath = [], devicesClosedAt = -Infinity, deviceListUntil = 0;
  function closeDevices(el) {
    const button = document.querySelector(PLAYER)?.querySelector(CONNECT_BUTTON);
    if (!button) return false;
    // The button also opens the list: never press it twice for one closing.
    if (el.isConnected && !el.matches("[data-exiting]") && performance.now()-devicesClosedAt > 600) {
      devicesClosedAt = performance.now();
      button.click();
    }
    return true;
  }
  /** The panel on the right stays hidden on a phone, except for the list of devices, which fitMenus shows as a sheet. */
  function syncDevicePanel() {
    const panel = enabled ? document.querySelector(DEVICE_PANEL) : null;
    // Spotify puts its own player view back where the list was, sometimes before the list has gone or only once it
    // has loaded. That must not open the full player.
    if (devicePanel || panel) deviceListUntil = performance.now()+10000;
    devicePanel = panel;
    const path = [], layout = document.getElementById("main-view")?.parentElement;
    // Spotify remembers an open list for the next start. Nobody asked for it then.
    if (panel && !touched) closeDevices(panel);
    else if (panel && layout?.contains(panel))
      for (let node = panel.parentElement; node && node !== layout; node = node.parentElement) path.push(node);
    for (const node of devicePath) if (!path.includes(node)) node.removeAttribute("data-onlyfy-devices-path");
    for (const node of path) mark(node,"data-onlyfy-devices-path");
    devicePath = path;
  }

  function syncPlayerPane() {
    const layout = enabled && document.getElementById("main-view")?.parentElement;
    const player = enabled && document.querySelector(PLAYER);
    const kinds = preferredPane === "queue" ? ["queue", "lyrics"] : ["lyrics", "queue"];
    let panel = null, kind = null;
    for (const candidate of kinds) {
      if (!player || !layout) break;
      const button = player.querySelector(PLAYER_BUTTONS[candidate]);
      if (candidate === "lyrics" && lyricsClosing) {
        if (isPanelActive(button) || location.pathname === "/lyrics") continue;
        lyricsClosing = false;
        document.documentElement.classList.remove("onlyfy-lyrics-closing");
      }
      if (!isPanelActive(button) && !(candidate === "lyrics" && location.pathname === "/lyrics")) continue;
      kind = candidate;
      panel = findPlayerPane(kind, layout, button);
      break;
    }
    let moved = null;
    if (panel !== playerPane) {
      moved = playerPane && openings.get(playerPane)?.currentTime;
      if (playerPane) stopOpening(playerPane);
      playerPane?.removeAttribute("data-onlyfy-player-pane");
      playerPane = panel;
    }
    if (panel && panel.getAttribute("data-onlyfy-player-pane") !== kind)
      panel.setAttribute("data-onlyfy-player-pane", kind);
    // Move in once for each opening. Spotify replaces the lyrics while they load
    // and between songs: a replacement only finishes a movement under way.
    if (kind !== shownPane) shownPane = moved = null;
    if (panel && (!shownPane || moved != null)) {
      shownPane = kind;
      if (!libraryOpen) {
        const motion = animateOpening(panel,"pane");
        if (motion && moved != null) motion.currentTime = moved;
      }
    }
    // Keep Spotify's queue landmark in the grid and size its container
    // query, absolute overlay and animated wrappers.
    const path = [];
    let gridHost = null;
    if (kind === "queue" && panel && layout.contains(panel) && !panel.closest("#main-view")) {
      for (let node = panel; node && node !== layout; node = node.parentElement) {
        gridHost = node;
        if (node !== panel) path.push(node);
      }
    }
    queuePath.filter(node => !path.includes(node)).forEach(node => node.removeAttribute("data-onlyfy-queue-path"));
    path.filter(node => !queuePath.includes(node)).forEach(node => node.setAttribute("data-onlyfy-queue-path", ""));
    queuePath = path;
    if (queueGridHost !== gridHost) {
      queueGridHost?.removeAttribute("data-onlyfy-queue-grid");
      gridHost?.setAttribute("data-onlyfy-queue-grid", "");
      queueGridHost = gridHost;
    }

    // Let the selected surface participate in the phone grid without moving
    // Spotify's elements or inheriting the desktop cinema viewport.
    const ancestors = [];
    for (let ancestor = kind === "queue" ? null : panel?.parentElement; ancestor && ancestor !== layout; ancestor = ancestor.parentElement)
      ancestors.push(ancestor);
    for (const ancestor of paneAncestors) {
      if (!ancestors.includes(ancestor)) ancestor.removeAttribute("data-onlyfy-pane-path");
    }
    for (const ancestor of ancestors) {
      if (!paneAncestors.includes(ancestor)) ancestor.setAttribute("data-onlyfy-pane-path", "");
    }
    paneAncestors = ancestors;

    // Queue can open while the cinema lyrics are still mounted. Hide the
    // inactive branch so it cannot cover the controls or the selected pane.
    const otherKind = kind === "queue" ? "lyrics" : "queue";
    const otherButton = kind && player.querySelector(PLAYER_BUTTONS[otherKind]);
    let other = isPanelActive(otherButton) ? findPlayerPane(otherKind, layout, otherButton) : null;
    if (other && panel && (other.contains(panel) || panel.contains(other))) other = null;
    while (other?.parentElement && other.parentElement !== layout && !other.parentElement.contains(panel))
      other = other.parentElement;
    if (panel?.hasAttribute("data-onlyfy-inactive-pane")) panel.removeAttribute("data-onlyfy-inactive-pane");
    if (inactivePane !== other) {
      inactivePane?.removeAttribute("data-onlyfy-inactive-pane");
      other?.setAttribute("data-onlyfy-inactive-pane", "");
      inactivePane = other;
    }
    if (paneCover && (!enabled || libraryOpen || !paneCover.isConnected ||
        panel && kind === paneCover.getAttribute("data-onlyfy-pane-cover") && !openings.has(panel))) removePaneCover();
    document.documentElement.classList.toggle("onlyfy-player-pane-open", !!panel || !!paneCover);
    document.documentElement.classList.toggle("onlyfy-queue-open", kind === "queue" && !!panel);
    document.documentElement.classList.toggle("onlyfy-queue-preparing", !!enabled &&
      (kind === "queue" || performance.now() < queuePrepareUntil));
    if (kind === "queue" || (enabled && performance.now() < queuePrepareUntil)) {
      const nav = document.querySelector(NAV)?.getBoundingClientRect();
      const bottom = (player?.closest('footer,.Root__now-playing-bar') || player)?.getBoundingClientRect();
      const root = document.documentElement;
      const top = Math.round(nav?.bottom || 0);
      const width = root.clientWidth || innerWidth;
      const height = Math.max(1, Math.floor((bottom?.top ?? innerHeight) - top));
      for (const [key, val] of [["--of-queue-top", top+"px"],["--of-queue-bottom", Math.max(0, Math.round(innerHeight-(bottom?.top ?? innerHeight)))+"px"],["--of-queue-width", width+"px"],["--of-queue-height", height+"px"]]) {
        if (root.style.getPropertyValue(key) !== val) root.style.setProperty(key,val);
      }
    }
    return playerPane;
  }

  // Keep the original three-dot buttons accessible in every song list,
  // including buttons concealed by hidden desktop hover wrappers.
  const SONG_ROW='[data-testid="tracklist-row"],[data-testid="queue-track"],[data-testid="queue-track-row"],[data-testid="track-row"],.main-trackList-trackListRow,[data-testid="search-track-row"]';
  const SONG_CARD='[data-encore-id="card"],[data-testid="card"],.main-card-card';
  const SONG_LINK='a[href*="/track/"],a[href^="spotify:track:"],a[href*="/episode/"],[data-uri^="spotify:track:"],[data-track-uri^="spotify:track:"]';
  const SONG_MORE='button[data-testid="more-button"],button[data-testid="context-menu-button"],[data-testid="context-menu-button"] button,button[aria-label^="More options" i],[role="button"][data-testid="more-button"],' + named("button","moreOptions","moreFor");
  const MORE_BUTTON=SONG_MORE + ',button[aria-haspopup="menu"]';
  const songRows=new Set(), songMenuNodes=new Set();
  function findNativeSongMenu(row, selector = MORE_BUTTON) {
    const valid=el=>!el.matches('[data-onlyfy-song-fallback],[data-onlyfy-player-song-menu],:disabled,[aria-disabled="true"]') &&
      !el.closest('[role="menu"],[role="dialog"]');
    const buttons=[...row.querySelectorAll(selector)].filter(valid);
    return buttons.find(el=>el.matches('[data-testid="more-button"],[data-testid="context-menu-button"],[data-testid="context-menu-button"] button')) || buttons[0] || null;
  }
  function showSongContext(row,button,event,selector,contextTarget) {
    event.preventDefault(); event.stopPropagation();
    const existing=findNativeSongMenu(row,selector);
    if(existing) { existing.click(); return; }
    const rect=button.getBoundingClientRect();
    const point={bubbles:true,cancelable:true,clientX:rect.left+rect.width/2,clientY:rect.top+rect.height/2};
    // Hover-mounted buttons are still Spotify's real React actions.
    try { row.dispatchEvent(new PointerEvent("pointerover",{...point,pointerType:"mouse"})); } catch(_) {}
    row.dispatchEvent(new MouseEvent("mouseover",point));
    requestAnimationFrame(()=>{
      if(!row.isConnected) return;
      const native=findNativeSongMenu(row,selector);
      if(native) { native.click(); return; }
      // A song row without a hover action can expose its original right-click menu.
      const target=contextTarget?.isConnected ? contextTarget : row.querySelector(SONG_LINK) || row;
      target.dispatchEvent(new MouseEvent("contextmenu",{...point,button:2,buttons:2}));
      setTimeout(()=>{
        if(!row.isConnected || activeMenu()) return;
        // Don't invent menu actions or share a guessed song.
        const native=findNativeSongMenu(row,selector);
        if(native) native.click();
      },180);
    });
  }
  function songMenuButton(attribute,label) {
    const button=document.createElement("button");
    button.type="button";
    button.setAttribute(attribute,"");
    nameControl(button,label);
    button.setAttribute("aria-haspopup","menu");
    button.innerHTML='<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><circle cx="5" cy="12" r="1.8"/><circle cx="12" cy="12" r="1.8"/><circle cx="19" cy="12" r="1.8"/></svg>';
    button.addEventListener("pointerdown",event=>event.stopPropagation());
    return button;
  }
  // Your Library only has its menus on a right click, which a phone does not have.
  const LIBRARY_ITEM = '[data-encore-id="listRow"],[data-encore-id="card"]';
  const libraryItems = new Set();
  function syncLibraryMenus() {
    const plans = [];
    for (const library of document.querySelectorAll(LIBRARY)) for (const item of library.querySelectorAll(LIBRARY_ITEM)) {
      if (item.parentElement.closest(LIBRARY_ITEM) || item.closest('[role="menu"],[role="dialog"]')) continue;
      // Not in the narrow strip of covers, where a button would hide them.
      const card = item.matches('[data-encore-id="card"]');
      if (item.clientWidth >= (card ? 88 : 180)) plans.push({item,card,
        relative:item.hasAttribute("data-onlyfy-library-relative") || getComputedStyle(item).position === "static"});
    }
    const wanted = new Set(plans.map(plan => plan.item));
    for (const item of libraryItems) if (!wanted.has(item)) {
      for (const name of ["item","card","relative"]) item.removeAttribute("data-onlyfy-library-"+name);
      item.querySelector(":scope > [data-onlyfy-library-menu]")?.remove();
      libraryItems.delete(item);
    }
    for (const {item,card,relative} of plans) {
      libraryItems.add(item);
      mark(item,"data-onlyfy-library-item");
      if (card) mark(item,"data-onlyfy-library-card");
      if (relative) mark(item,"data-onlyfy-library-relative");
      if (item.querySelector(":scope > [data-onlyfy-library-menu]")) continue;
      const button = songMenuButton("data-onlyfy-library-menu","More options");
      // The row opens its list on these, also when they are meant for the button.
      for (const type of ["mousedown","touchstart","dblclick","keydown"]) button.addEventListener(type,event=>event.stopPropagation(),{passive:true});
      button.addEventListener("click",event => {
        event.preventDefault(); event.stopPropagation();
        // The list reuses its rows, so the title is looked up on each tap.
        const target = item.querySelector('[id^="listrow-title-"]') || item, box = button.getBoundingClientRect();
        target.dispatchEvent(new MouseEvent("contextmenu",{bubbles:true,cancelable:true,button:2,buttons:2,
          clientX:box.left+box.width/2,clientY:box.top+box.height/2}));
      });
      item.append(button);
    }
  }
  const PLAYER_TRACK = '[data-testid="now-playing-track-link"],[data-testid="context-item-link"],' + SONG_LINK;
  const PLAYER_TITLE = '[data-testid="context-item-info-title"],[data-testid="now-playing-track-title"]';
  const PLAYER_ARTIST = '[data-testid="context-item-info-artist"],[data-testid="now-playing-artist"]';
  function currentSong(player) {
    if (!player) return null;
    const widget = player.querySelector('[data-testid="now-playing-widget"]') || player;
    return [...widget.querySelectorAll(PLAYER_TRACK)].find(link=>!link.closest('[data-onlyfy-now-playing-feature]')) ||
      widget.querySelector(PLAYER_TITLE);
  }
  const PLAYER_ART = 'img[data-testid="cover-art-image"],[data-testid="cover-art"] img';
  let coverTrigger = null;
  let playerMetadata = {};
  let expandedPlayer = null;
  let expandRequest = null;
  let phoneSurface = !browser.runtime?.connectNative;
  let nativeNowPlayingOpen = false;
  let phoneInteracted = false;
  let paneInteractionUntil = 0;

  function hasOtherPlayerPane(player) {
    return !!playerPane || performance.now() < paneInteractionUntil ||
      location.pathname === "/lyrics" ||
      Object.values(PLAYER_BUTTONS).some(selector=>isPanelActive(player?.querySelector(selector)));
  }

  function hasNativeNowPlaying() {
    return phoneSurface &&
      [...document.querySelectorAll(NATIVE_NOW_PLAYING_VIEW)].some(panel=>!panel.closest('[hidden],[aria-hidden="true"]'));
  }

  function redirectNativeNowPlaying(open) {
    if (!open) nativeNowPlayingOpen = false;
    else if (!nativeNowPlayingOpen && coverTrigger && !document.hidden) {
      nativeNowPlayingOpen = true;
      // Spotify shows its own by itself once the queue or the lyrics are closed.
      if (performance.now() < deviceListUntil || performance.now()-paneClosedAt < 2500 || PLAYER_BUTTONS[trail.at(-1)?.view]) return;
      if (phoneInteracted && !hasOtherPlayerPane(coverTrigger.player)) requestExpandedPlayer();
    }
  }

  function requestExpandedPlayer() {
    if (expandedPlayer || expandRequest || document.hidden) return;
    expandRequest = {expires:performance.now()+3000, dismissUntil:0};
    setTimeout(scheduleScan, 3000);
    scheduleScan();
  }

  function finishExpandRequest(modal) {
    if (!expandRequest) return;
    const now = performance.now();
    if (document.hidden || now >= expandRequest.expires) {
      expandRequest = null;
      return;
    }
    if (!coverTrigger || modal || playlistPicker) return;
    const {player} = coverTrigger;
    const panes = Object.entries(PLAYER_BUTTONS).map(([kind,selector])=>[kind,player.querySelector(selector)]);
    const selected = panes.filter(([kind,button])=>button &&
      (isPanelActive(button) || (kind==="lyrics" && location.pathname==="/lyrics")));
    if (selected.length && !expandRequest.dismissUntil) {
      expandRequest.dismissUntil = now+1000;
      for (const [,button] of selected) button.click();
      setTimeout(scheduleScan, 1000);
      return;
    }
    if (selected.length && now < expandRequest.dismissUntil) return;
    expandRequest = null;
    openExpandedPlayer();
  }

  // Remember where the small player and its cover sit, measured from the bottom
  // of the screen, so closing still lands there after a rotation.
  function smallPlayerPosition(player, image) {
    const bar = player.getBoundingClientRect(), cover = image.getBoundingClientRect();
    if (!bar.height || !cover.width) return null;
    return {bar:innerHeight-bar.top, height:bar.height, cover:innerHeight-cover.top, left:cover.left, width:cover.width};
  }

  // The color seen behind the small player: its own, or the page's below it.
  function smallPlayerColor(player) {
    for (let el = player.querySelector('[data-testid="player-controls"]')?.parentElement || player; el; el = el.parentElement) {
      const color = getComputedStyle(el).backgroundColor;
      if (/^rgb\(/.test(color)) return color;
    }
    return "#000";
  }

  // The full player rises out of the small one while its cover grows from the
  // small cover's place. Both use the same timing, so their movements add up.
  function movePlayer(opening) {
    const {player,art,origin} = expandedPlayer;
    const still = matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (!animations || !origin || still || document.hidden || typeof player.animate !== "function") return [];
    const rise = Math.max(0,innerHeight-origin.bar);
    const place = art.getBoundingClientRect();
    const timing = {fill:"both",duration:opening ? 380 : 280,
      easing:opening ? "cubic-bezier(.2,.8,.2,1)" : "cubic-bezier(.4,0,.2,1)"};
    const run = (el,frames,options=timing)=>
      el.animate(opening ? frames : [...frames].reverse(),options);
    // Near the small player it has that player's color, so nothing flashes when they swap.
    const cover = {translate:"0 " + player.scrollTop + "px"};
    const shade = [{...cover,opacity:1,offset:0},{...cover,opacity:1,offset:.3},{...cover,opacity:0,offset:1}];
    if (!opening) shade.forEach(frame=>{ frame.offset = 1-frame.offset; });
    const motions = [run(player,[{translate:"0 " + rise + "px"},{translate:"0 0"}]),
      run(player,shade,{...timing,pseudoElement:"::before"})];
    if (place.width) {
      const x = origin.left-place.left, y = innerHeight-origin.cover-rise-place.top;
      motions.push(run(art,[
        {transformOrigin:"0 0",transform:`translate(${x}px,${y}px) scale(${origin.width/place.width})`},
        {transformOrigin:"0 0",transform:"none"}
      ]));
    }
    return motions;
  }

  let playerFades = [];
  /** Fade everything but the cover, starting from how visible it is now. */
  function fadePlayer({player,header,feature,art}, showing, timing, from) {
    const parts = [...player.children,...feature.children].filter(el=>el !== feature && el !== art);
    const start = parts.map(el=>from ?? getComputedStyle(el).opacity);
    playerFades.forEach(fade=>fade.cancel());
    playerFades = parts.map((el,i)=>el.animate([{opacity:start[i]},{opacity:showing ? 1 : 0}],
      {...timing,fill:showing ? "none" : "forwards"}));
    return playerFades[0];
  }

  // The small and full players share their buttons, so only one of them can be
  // shown at a time. Closing hides the full one's first, then gives them their
  // small form at the top of the moving player, where they appear as it lands.
  function fadeToSmallPlayer(state, remaining) {
    const hide = Math.min(90,remaining*.35);
    fadePlayer(state,false,{duration:hide,easing:"linear"}).onfinish = ()=>{
      if (expandedPlayer !== state || state.small) return;
      showSmallControls(state);
      fadePlayer(state,true,{duration:remaining-hide,easing:"ease-in"},0);
    };
  }

  function showSmallControls(state) {
    const {player,feature,origin} = state;
    const from = player.getBoundingClientRect(), place = feature.getBoundingClientRect();
    // Hold the cover where it is while everything around it changes.
    const position = {left:place.left-from.left,top:place.top-from.top,width:place.width};
    for (const side in position) feature.style[side] = position[side] + "px";
    player.style.setProperty("--of-small-height",origin.height + "px");
    player.style.setProperty("--of-player-scroll",player.scrollTop + "px");
    player.removeAttribute("data-onlyfy-now-playing");
    player.setAttribute("data-onlyfy-player-closing","");
    state.small = true;
  }

  function stopPlayerMotion(state) {
    clearTimeout(state.motionTimer);
    const motions = state.motions;
    state.motions = [];
    motions.forEach(motion=>motion.cancel());
  }

  /** Run once the movement ends, even if the page is hidden halfway through. */
  function afterPlayerMotion(state, done) {
    clearTimeout(state.motionTimer);
    const finish = ()=>{ if (expandedPlayer === state && state.motions.length) done(); };
    state.motions[0].onfinish = finish;
    state.motionTimer = setTimeout(finish,600);
  }

  function closeExpandedPlayer(restoreFocus = true) {
    if (!expandedPlayer) return;
    resetCover();
    // Navigation and other panes replace the player at once. Only leaving it
    // for the small player is animated.
    if (restoreFocus) {
      const state = expandedPlayer;
      if (state.closing) return;
      exitScreen();
      let remaining = 280;
      if (state.motions.length && animations) {
        remaining = Number(state.motions[0].currentTime) || 0;
        state.motions.forEach(motion=>motion.reverse());
      } else state.motions = movePlayer(false);
      if (state.motions.length) {
        state.closing = true;
        fadeToSmallPlayer(state,remaining);
        playerSongFallback?.remove();
        afterPlayerMotion(state,()=>finishClosingPlayer(true));
        syncPhoneMenuState();
        return;
      }
    }
    finishClosingPlayer(restoreFocus);
  }

  function finishClosingPlayer(restoreFocus) {
    const state = expandedPlayer, {player,header,feature} = state;
    stopPlayerMotion(state);
    // Landed before the buttons could change: let them appear from here instead.
    if (!restoreFocus || !state.closing) playerFades.forEach(fade=>fade.cancel());
    else if (!state.small) fadePlayer(state,true,{duration:120,easing:"linear"});
    playerSongFallback?.remove();
    lowerMenu(player,expandedPlayer);
    player.removeAttribute("data-onlyfy-now-playing");
    player.removeAttribute("data-onlyfy-player-closing");
    for (const name of ["small-player","small-height","player-scroll"]) player.style.removeProperty("--of-" + name);
    expandedPlayer = null;
    document.documentElement.classList.toggle("onlyfy-mobile-layout",enabled);
    syncViewport();
    syncPlayerSongMenu(player);
    header.remove();
    feature.remove();
    coverTrigger?.control.setAttribute("aria-expanded","false");
    if (restoreFocus) coverTrigger?.control.focus({preventScroll:true});
    syncPhoneMenuState();
  }

  function openExpandedPlayer() {
    if (expandedPlayer || !coverTrigger) return;
    const {player,image,control} = coverTrigger;
    const header = document.createElement("header");
    header.setAttribute("data-onlyfy-now-playing-header","");
    const close = document.createElement("button");
    close.type = "button";
    close.setAttribute("data-onlyfy-player-back","");
    nameControl(close,"Close Now Playing");
    close.addEventListener("click",()=>closeExpandedPlayer());
    header.append(close);
    addSleepButton(header);
    const art = document.createElement("img");
    art.setAttribute("data-onlyfy-now-playing-art","");
    art.alt = "";
    art.src = image.currentSrc || image.src;
    art.draggable = false;
    const feature = document.createElement("div");
    feature.setAttribute("data-onlyfy-now-playing-feature","");
    const title = document.createElement("a");
    title.setAttribute("data-onlyfy-now-playing-title","");
    title.addEventListener("click",event=>{
      const action = playerMetadata.action;
      if (!action || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
      event.preventDefault();
      action.click();
    });
    title.addEventListener("keydown",event=>{
      if (title.getAttribute("role") === "button" && ["Enter"," "].includes(event.key)) {
        event.preventDefault();
        title.click();
      }
    });
    feature.append(art,title);
    const origin = enabled ? smallPlayerPosition(player,image) : null;
    player.style.setProperty("--of-small-player",smallPlayerColor(player));
    player.prepend(header,feature);
    expandedPlayer = {player,header,art,feature,title,origin,motions:[],closing:false};
    document.documentElement.classList.add("onlyfy-mobile-layout");
    syncViewport();
    syncExpandedTitle();
    player.setAttribute("data-onlyfy-now-playing","");
    control.setAttribute("aria-expanded","true");
    syncPlayerSongMenu(player);
    liftMenu(player,expandedPlayer);
    close.focus({preventScroll:true});
    const state = expandedPlayer;
    state.motions = movePlayer(true);
    if (state.motions.length) {
      fadePlayer(state,true,{duration:380,easing:"cubic-bezier(.2,.8,.2,1)"},0);
      afterPlayerMotion(state,()=>stopPlayerMotion(state));
    }
    syncPhoneMenuState();
  }

  function syncExpandedTitle() {
    if (!expandedPlayer) return;
    const {title} = expandedPlayer;
    const {title:source,action} = playerMetadata;
    const text = source?.textContent.trim() || "";
    if (title.textContent !== text) title.textContent = text;
    const href = action?.getAttribute("href");
    if (href && title.getAttribute("href") !== href) title.setAttribute("href",href);
    if (!href) title.removeAttribute("href");
    const isButton = !!action && !href;
    title.toggleAttribute("tabindex",isButton);
    if (isButton) {
      if (title.getAttribute("role") !== "button") title.setAttribute("role","button");
      if (title.tabIndex !== 0) title.tabIndex = 0;
    } else title.removeAttribute("role");
  }

  function syncPlayerMetadata(player) {
    const widget = player?.querySelector('[data-testid="now-playing-widget"]') || player;
    const title = widget?.querySelector(PLAYER_TITLE) || (player && currentSong(player));
    const next = title?.nextElementSibling;
    const artist = widget?.querySelector(PLAYER_ARTIST) ||
      (next?.textContent.trim() && !next.matches(buttonSelector) && !next.querySelector(buttonSelector) ? next : null) ||
      widget?.querySelector('a[href*="/artist/"]');
    const action = title?.matches('a[href],button,[role="button"]') ? title :
      title?.querySelector('a[href],button,[role="button"]');
    let region = title;
    if (artist && title) {
      while (region !== widget && region && !region.contains(artist)) region = region.parentElement;
    }
    const metadata = {title,artist,region};
    for (const [part,node] of Object.entries(metadata)) {
      const attr = "data-onlyfy-player-" + part;
      if (playerMetadata[part] !== node) playerMetadata[part]?.removeAttribute(attr);
      if (node) mark(node,attr);
    }
    playerMetadata = {...metadata,action};
    syncExpandedTitle();
  }

  function opensExpandedPlayer(target) {
    if (target.closest(PLAYER) && target.closest(NATIVE_NOW_PLAYING_BUTTON)) return true;
    if (!enabled || expandedPlayer || !coverTrigger) return false;
    if (coverTrigger.control.contains(target)) return true;
    const {region,title,artist} = playerMetadata;
    if (!region?.contains(target)) return false;
    const action = target.closest('a,button,[role="button"],input');
    return !action || title?.contains(action) || artist?.contains(action);
  }

  function syncPlayerCover(player) {
    const widget = player?.querySelector('[data-testid="now-playing-widget"]');
    const image = player?.querySelector(PLAYER_ART) || widget?.querySelector("img");
    const hasSource = image && (image.getAttribute("src") || image.getAttribute("srcset"));
    const control = hasSource && (image.closest("button,a[href]") || image);
    if (coverTrigger && coverTrigger.control !== control) {
      for (const [name,value] of coverTrigger.attributes) {
        if (value === null) coverTrigger.control.removeAttribute(name);
        else coverTrigger.control.setAttribute(name,value);
      }
      coverTrigger.control.removeAttribute("data-onlyfy-open-player");
      coverTrigger = null;
    }
    if (expandedPlayer && (expandedPlayer.player !== player || !control)) closeExpandedPlayer(false);
    if (!control) return;
    if (!coverTrigger) {
      const attributes = new Map(["role","tabindex","aria-label","aria-expanded"].map(name=>[name,control.getAttribute(name)]));
      coverTrigger = {player,image,control,attributes};
      control.setAttribute("data-onlyfy-open-player","");
      if (!control.matches("button,a[href]")) {
        control.setAttribute("role","button");
        control.tabIndex = 0;
      }
      control.setAttribute("aria-label",tr("Open Now Playing"));
      control.setAttribute("aria-expanded",String(!!expandedPlayer));
    }
    coverTrigger.image = image;
    const src = image.currentSrc || image.src;
    if (expandedPlayer && expandedPlayer.art.src !== src) expandedPlayer.art.src = src;
  }

  let playerSongMenu = null;
  let playerSongFallback = null;
  let playerMenuTrigger = null;
  let sleepButton = null;
  let sleepTimer = {song:false,until:0};
  let openingPlayerSongMenu = false;

  function songPath(link) {
    const href = link?.getAttribute("href");
    if (!href || !URL.canParse(href,location.href)) return null;
    const url = new URL(href,location.href);
    if (url.origin !== location.origin) return null;
    const path = url.pathname.replace(/^\/intl-[^/]+/,"");
    return /^\/(?:track|episode)\/[a-z\d]+\/?$/i.test(path) ? path.replace(/\/$/,"") : null;
  }

  function showPlayerSongFallback(player) {
    const add = player.querySelector('[data-testid="add-button"],[data-testid="add-to-playlist-button"],' +
      named("button","addToPlaylist","removeFromPlaylist","addToLikedSongs"));
    const artists = playerMetadata.artist?.matches("a[href]") ? [playerMetadata.artist] :
      [...(playerMetadata.artist?.querySelectorAll('a[href*="/artist/"]') || [])];
    const actions = [
      [add?.getAttribute("aria-label") || tr("Add to playlist"),add],
      [tr("Open song"),playerMetadata.action || currentSong(player)?.closest("a[href],button")],
      ...artists.map(artist=>[tr("Go to %s",artist.textContent.trim()),artist])
    ];
    showPlayerMenu(tr("Current song options"),playerSongMenu,actions
      .filter(([,control])=>control && !control.disabled)
      .map(([label,control])=>[label,()=>control.click()]));
  }

  /** A menu of OnlyFy's own, placed and closed like Spotify's. An item is a name or a finished button. */
  function showPlayerMenu(name, trigger, actions, prepare) {
    const menu = document.createElement("div");
    // Spotify hides every div right below the body that has no id or class.
    menu.id = "onlyfy-player-menu";
    menu.setAttribute("role","menu");
    menu.setAttribute("aria-label",name);
    for (const [label,action] of actions) {
      const item = document.createElement("button");
      item.type = "button";
      item.setAttribute("role","menuitem");
      if (label instanceof Node) {
        item.append(...label.childNodes);
        for (const {name:key,value} of label.attributes) item.setAttribute(key,value);
      } else item.textContent = label;
      item.addEventListener("click",()=>{
        menu.remove();
        action();
      });
      menu.append(item);
    }
    if (!menu.childElementCount) return;
    prepare?.(menu);
    menu.addEventListener("keydown",event=>{
      if (event.key==="Escape") {
        menu.remove();
        trigger?.focus({preventScroll:true});
      }
    });
    playerSongFallback = menu;
    playerMenuTrigger = trigger;
    document.body.append(menu);
    scheduleScan();
    requestAnimationFrame(()=>menu.querySelector(MENU_ITEM)?.focus({preventScroll:true}));
  }

  /** Such as "1 h 19 min". */
  function sleepTimeLeft() {
    const minutes = Math.max(1,Math.ceil((sleepTimer.until-performance.now())/60000)), hours = Math.floor(minutes/60);
    return [hours && tr("%s h",hours),minutes%60 && tr("%s min",minutes%60)].filter(Boolean).join(" ");
  }

  const WHEEL_ROW = 48; // as in dark.css
  let sleepChoice = {hours:0,minutes:30};
  /** A wheel of numbers, turned with a finger or the arrow keys. A round one starts over after the last number. */
  function sleepWheel(kind, name, count, start, round, changed) {
    const el = document.createElement("div"), copies = round ? 5 : 1, middle = Math.floor(copies/2)*count;
    el.setAttribute("data-onlyfy-sleep","wheel");
    el.setAttribute("role","spinbutton");
    el.tabIndex = 0;
    for (const [key,value] of Object.entries({label:name,valuemin:0,valuemax:count-1})) el.setAttribute("aria-"+key,value);
    for (let i=0;i<copies*count;i++) {
      const row = document.createElement("div");
      row.textContent = round ? String(i%count).padStart(2,"0") : i;
      row.addEventListener("click",()=>{ if (!wheel.locked) el.scrollTo({top:i*WHEEL_ROW,behavior:"smooth"}); });
      el.append(row);
    }
    let chosen = null;
    const wheel = {el,kind,value:start,locked:false,
      place(value) {
        wheel.value = value;
        el.scrollTop = (middle+value)*WHEEL_ROW;
        show();
      },
      lock(locked) {
        wheel.locked = locked;
        el.toggleAttribute("data-onlyfy-locked",locked);
        el.setAttribute("aria-disabled",String(locked));
        if (locked) wheel.place(0);
      }};
    const show = ()=>{
      const row = el.children[Math.max(0,Math.min(copies*count-1,Math.round(el.scrollTop/WHEEL_ROW)))];
      if (row !== chosen) {
        chosen?.removeAttribute("data-onlyfy-chosen");
        row.setAttribute("data-onlyfy-chosen","");
        chosen = row;
      }
      el.setAttribute("aria-valuenow",wheel.value);
    };
    el.addEventListener("scroll",()=>{
      // A hidden wheel has no position.
      if (!el.clientHeight) return;
      // A turn that was still going when the wheel was locked.
      if (wheel.locked) {
        if (Math.round(el.scrollTop/WHEEL_ROW) !== middle) wheel.place(0);
        return;
      }
      wheel.value = Math.round(Math.max(0,el.scrollTop)/WHEEL_ROW)%count;
      show();
      changed();
    },{passive:true});
    // Back to the middle once it stands still, so that it never reaches an end.
    if (round) el.addEventListener("scrollend",()=>{
      const row = Math.round(el.scrollTop/WHEEL_ROW);
      if (Math.abs(row-middle-count/2) > count) wheel.place(row%count);
    });
    el.addEventListener("keydown",event=>{
      const step = {ArrowUp:1,ArrowDown:-1}[event.key];
      if (!step || wheel.locked) return;
      event.preventDefault();
      event.stopPropagation();
      wheel.place(round ? (wheel.value+step+count)%count : Math.max(0,Math.min(count-1,wheel.value+step)));
      changed();
    });
    // The menu gets its size only after it was added to the page.
    new ResizeObserver(()=>{ if (el.clientHeight) wheel.place(wheel.value); }).observe(el);
    return wheel;
  }

  function syncSleepButton() {
    if (!sleepButton) return;
    const active = sleepTimer.song || sleepTimer.until > 0;
    sleepButton.toggleAttribute("data-onlyfy-active",active);
    const label = tr(sleepTimer.song ? "Sleep timer, on until this song ends" : active ? "Sleep timer, on" : "Sleep timer");
    if (sleepButton.getAttribute("aria-label") !== label) sleepButton.setAttribute("aria-label",label);
  }

  function showSleepMenu(event) {
    event.preventDefault();
    event.stopPropagation();
    if (playerSongFallback?.isConnected) {
      playerSongFallback.remove();
      return;
    }
    // The app keeps the time, so that a reload or a locked phone cannot lose it.
    const set = wanted=>()=>{ try { phonePort?.postMessage({sleepTimer:wanted}); } catch (_) {} };
    const part = (tag,kind,text)=>{
      const el = document.createElement(tag);
      el.setAttribute("data-onlyfy-sleep",kind);
      if (text) el.textContent = text;
      return el;
    };
    const song = part("div","song");
    song.setAttribute("aria-label",tr("Stop when this song ends"));
    song.innerHTML = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9 18V6l10-2v12"/><circle cx="6.5" cy="18" r="2.5"/><circle cx="16.5" cy="16" r="2.5"/></svg><span></span>';
    song.querySelector("span").textContent = tr("End of this song");
    song.toggleAttribute("data-onlyfy-active",sleepTimer.song);
    let start;
    const chosen = ()=>hours.value*60+minutes.value;
    const changed = ()=>{
      // A whole day is the longest.
      if ((hours.value === 24) !== minutes.locked) minutes.lock(!minutes.locked);
      if (start) start.disabled = !chosen();
    };
    const hours = sleepWheel("hours",tr("Hours"),25,sleepChoice.hours,false,changed);
    const minutes = sleepWheel("minutes",tr("Minutes"),60,sleepChoice.minutes,true,changed);
    const actions = [
      [part("div","start",tr("Start timer")),()=>{
        sleepChoice = {hours:hours.value,minutes:minutes.value};
        set({minutes:chosen()})();
      }],
      [song,set({song:true})]
    ];
    const active = sleepTimer.song || sleepTimer.until > 0;
    if (active) actions.push([part("div","off",tr("Turn off timer")),set({})]);
    showPlayerMenu(tr("Sleep timer"),sleepButton,actions,menu=>{
      menu.setAttribute("data-onlyfy-sleep-menu","");
      // OnlyFy may speak Arabic or Hebrew while Spotify does not.
      menu.dir = "auto";
      const header = part("div","header"), words = part("div","words");
      const icon = part("span","icon");
      icon.innerHTML = sleepButton.innerHTML;
      words.append(part("b","title",tr("Sleep timer")),part("span","status",sleepTimer.song ? tr("Music stops when this song ends") :
        active ? tr("Music stops in %s",sleepTimeLeft()) : tr("Choose when the music stops")));
      header.toggleAttribute("data-onlyfy-active",active);
      header.append(icon,words);
      const time = part("div","time");
      for (const {el,kind} of [hours,minutes]) time.append(part("span",kind,el.getAttribute("aria-label")),el);
      menu.prepend(header,time);
      start = menu.querySelector('[data-onlyfy-sleep="start"]');
    });
    hours.place(hours.value);
    minutes.place(minutes.value);
    changed();
  }

  async function showPlayerSongOptions(event) {
    event.preventDefault();
    event.stopPropagation();
    if (playerSongFallback?.isConnected) {
      playerSongFallback.remove();
      return;
    }
    const expanded = expandedPlayer;
    if (openingPlayerSongMenu || !expanded) return;
    const {player} = expanded;
    const trigger = event.currentTarget;
    const song = currentSong(player);
    const path = songPath(song);
    const title = normalized(song?.textContent);
    openingPlayerSongMenu = true;
    trigger.setAttribute("aria-busy","true");
    const menuText = menu=>[...menu.querySelectorAll(MENU_ITEM)].map(item=>normalized(item.textContent)).join("|");
    const originalMenus = new Map(menuSurfaces().filter(visible).map(menu=>[menu,menuText(menu)]));
    const rect = trigger.getBoundingClientRect();
    const point = {bubbles:true,cancelable:true,button:2,buttons:2,
      clientX:rect.left+rect.width/2,clientY:rect.top+rect.height/2};
    const stillCurrent = ()=>{
      if(expandedPlayer!==expanded)return false;
      const current=currentSong(player);
      const currentPath=songPath(current);
      if(path&&currentPath)return path===currentPath;
      const currentTitle=normalized(current?.textContent);
      return !title||!currentTitle||title===currentTitle;
    };
    const context = target=>target?.dispatchEvent(new MouseEvent("contextmenu",point));
    const menuOpened = ()=>menuSurfaces().some(menu=>visible(menu) &&
      (!originalMenus.has(menu) || originalMenus.get(menu)!==menuText(menu)));
    const waitForMenu = async () => {
      for (let i=0;i<8;i++) {
        if (!stillCurrent() || menuOpened()) return true;
        await new Promise(resolve=>setTimeout(resolve,30));
      }
      return !stillCurrent() || menuOpened();
    };
    try {
      const native = findNativeSongMenu(player,SONG_MORE);
      if (native && !native.disabled) {
        native.click();
        if (await waitForMenu()) return;
      }
      // Spotify can replace the metadata while the native menu mounts.
      // Re-read the live node so the context event reaches the active widget.
      context(currentSong(player) || playerMetadata.title || player.querySelector('[data-testid="now-playing-widget"]'));
      if (await waitForMenu()) return;
      const row = path && [...document.querySelectorAll(SONG_ROW)].find(row=>visible(row) &&
        [...row.querySelectorAll('a[href]')].some(link=>songPath(link)===path));
      if (row) {
        const more = findNativeSongMenu(row,SONG_MORE);
        if (more && !more.disabled) more.click();
        else context(row);
        if (await waitForMenu()) return;
      }
      if (stillCurrent()) showPlayerSongFallback(player);
    } finally {
      openingPlayerSongMenu = false;
      trigger.removeAttribute("aria-busy");
    }
  }

  const TRANSPORT_CONTROLS = [
    '[data-testid="control-button-shuffle"],[data-testid="shuffle-button"],[aria-label*="shuffle" i],' + named("button","shuffle"),
    '[data-testid="control-button-skip-back"],[data-testid="control-button-previous"],' + named("button","previous"),
    '[data-testid="control-button-playpause"],[data-testid="play-pause-button"],' + named("button","play","pause"),
    '[data-testid="control-button-skip-forward"],[data-testid="control-button-next"],' + named("button","next"),
    '[data-testid="control-button-repeat"],[data-testid="repeat-button"],[aria-label*="repeat" i],' + named("button","repeat")
  ];
  let lastShuffleTap = null;
  function guardShuffleTap(event) {
    if (!enabled || !event.isTrusted) return;
    const button = event.target.closest('button');
    const player = button?.closest(PLAYER);
    if (!player || !button.matches(TRANSPORT_CONTROLS[0] + ',[data-onlyfy-transport-slot="1"]') ||
        !button.closest('[data-onlyfy-playback-controls]') || button.disabled) return;
    const now = performance.now();
    if (lastShuffleTap?.player === player && now-lastShuffleTap.time < 300) {
      event.preventDefault();
      event.stopImmediatePropagation();
      return;
    }
    lastShuffleTap = {player,time:now};
  }
  let transportSlots = new Map(), transportPaths = new Set();
  function syncTransportSlots(transport) {
    const slots = new Map(), paths = new Set();
    if (transport) {
      const buttons = TRANSPORT_CONTROLS.map(selector=>[...transport.querySelectorAll(selector)]
        .filter(node=>node.matches("button,[role=button]"))
        .sort((a,b)=>Number(visible(b))-Number(visible(a)) || Number(b.hasAttribute("data-testid"))-Number(a.hasAttribute("data-testid")))[0]);
      // Shuffle has only a name, in Spotify's language: go by its place next to Play.
      if (buttons[2] && !buttons.every(Boolean)) {
        const all = [...transport.querySelectorAll("button,[role=button]")];
        const row = visible(buttons[2]) ? all.filter(visible) : all;
        const middle = row.indexOf(buttons[2]);
        buttons.forEach((button,index)=>{ if (!button) buttons[index] = row[middle+index-2]; });
      }
      if (buttons.every(Boolean) && new Set(buttons).size===buttons.length) {
        buttons.forEach((button,index)=>{
          slots.set(button,String(index+1));
          for (let wrapper=button.parentElement;wrapper && wrapper!==transport;wrapper=wrapper.parentElement)
            paths.add(wrapper);
        });
      }
    }
    for (const button of transportSlots.keys())
      if (!slots.has(button)) button.removeAttribute("data-onlyfy-transport-slot");
    for (const [button,slot] of slots)
      if (button.getAttribute("data-onlyfy-transport-slot") !== slot) button.setAttribute("data-onlyfy-transport-slot",slot);
    for (const wrapper of transportPaths)
      if (!paths.has(wrapper)) wrapper.removeAttribute("data-onlyfy-transport-path");
    for (const wrapper of paths) mark(wrapper,"data-onlyfy-transport-path");
    transportSlots=slots;
    transportPaths=paths;
  }
  function syncPlayerSongMenu(player) {
    const transport = player &&
      (player.querySelector('[data-testid="general-controls"]') ||
       player.querySelector('[data-testid="control-button-repeat"]')?.parentElement);
    syncTransportSlots(transport);
    if (transport) mark(transport,"data-onlyfy-playback-controls");
    const host = player && currentSong(player) && expandedPlayer?.header;
    if (!host) {
      playerSongMenu?.remove();
      return;
    }
    if (!playerSongMenu) {
      playerSongMenu = songMenuButton("data-onlyfy-player-song-menu","More options for current song");
      playerSongMenu.addEventListener("click",showPlayerSongOptions);
    }
    if (playerSongMenu.parentElement !== host) host.appendChild(playerSongMenu);
  }
  function addSleepButton(header) {
    if (!sleepButton) {
      sleepButton = songMenuButton("data-onlyfy-sleep-timer","Sleep timer");
      sleepButton.innerHTML = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" aria-hidden="true"><path d="M20 14.2A8.3 8.3 0 0 1 9.8 4a8.3 8.3 0 1 0 10.2 10.2z"/></svg>';
      sleepButton.addEventListener("click",showSleepMenu);
    }
    syncSleepButton();
    header.append(sleepButton);
  }

  // Swipes. Every listener is passive: the page keeps scrolling at full speed,
  // and a finger that moved this far is never also a tap.
  const SWIPE_IGNORES = 'input,textarea,[role="slider"],[data-testid="playback-progressbar"],[data-testid="progress-bar"],[data-testid="volume-bar"],[role="menu"],[role="dialog"]';
  let swipe = null;
  function scrolledDown(target, surface) {
    for (let el=target;el;el=el.parentElement) {
      if (el.scrollTop > 0 && /auto|scroll/.test(getComputedStyle(el).overflowY)) return true;
      if (el === surface) return false;
    }
    return false;
  }
  function swipeSurface(target) {
    if (expandedPlayer) return !expandedPlayer.closing && expandedPlayer.player.contains(target) ? ["player",expandedPlayer.player] : [];
    const player = target.closest(PLAYER);
    if (player) return [];
    return !libraryOpen && playerPane?.isConnected && playerPane.contains(target) ? ["pane",playerPane] : [];
  }
  function startSwipe(event) {
    dropCover();
    const target = event.target;
    if (!enabled || event.touches.length !== 1 || !(target instanceof Element) || target.closest(SWIPE_IGNORES) ||
        [...positionedMenus.keys()].some(visible) || fittedDialogs.size || confirmations.size || playlistPicker) return;
    const [kind,surface] = swipeSurface(target);
    if (!surface) return;
    const {clientX:x,clientY:y} = event.touches[0];
    // Only a cover that sits still can be pulled aside.
    const cover = kind === "player" && target === expandedPlayer.art && !expandedPlayer.motions.length && !coverMove;
    // Lyrics follow the song and are rarely at their top, so the upper edge always works.
    const closes = !scrolledDown(target,surface) || kind === "pane" && y < surface.getBoundingClientRect().top + 80;
    if (cover || closes) swipe = {kind,surface,cover,closes,x,y,time:event.timeStamp};
  }
  /** The cover follows the finger sideways. */
  function moveSwipe(event) {
    if (!swipe?.cover) return;
    if (event.touches.length !== 1 || !expandedPlayer || expandedPlayer.closing) return dropCover();
    const touch = event.touches[0], dx = touch.clientX-swipe.x, dy = touch.clientY-swipe.y;
    if (!swipe.axis) {
      if (Math.hypot(dx,dy) < 10) return;
      swipe.axis = Math.abs(dx) > Math.abs(dy) ? "x" : "y";
    }
    if (swipe.axis === "x") {
      swipe.dx = dx;
      expandedPlayer.art.style.translate = dx + "px 0";
    }
  }
  let coverMove = null; // the running change of cover, if any
  function resetCover() {
    coverMove?.stop();
    coverMove = null;
    if (expandedPlayer) expandedPlayer.art.style.translate = "";
  }
  /** A touch that ended without a choice: put the cover back. */
  function dropCover() {
    const begun = swipe;
    swipe = null;
    if (begun?.axis === "x" && expandedPlayer) slideCover(begun.dx,0).then(resetCover);
  }
  function slideCover(from, to) {
    const {art} = expandedPlayer;
    art.style.translate = to + "px 0";
    if (!canAnimate(art)) return Promise.resolve();
    const motion = art.animate([{translate:from + "px 0"},{translate:to + "px 0"}],{duration:180,easing:"cubic-bezier(.2,.8,.2,1)"});
    // Also when the page is hidden halfway, which holds movements still.
    return Promise.race([motion.finished.catch(()=>{}),new Promise(resolve=>setTimeout(resolve,400))]).then(()=>motion.cancel());
  }
  function playedSeconds(player) {
    const parts = player.querySelector('[data-testid="playback-position"]')?.textContent.trim().split(":").map(Number);
    return parts?.length > 1 && parts.every(Number.isFinite) ? parts.reduce((sum,part)=>sum*60+part,0) : 0;
  }
  const waitFor = async (condition, limit)=>{
    for (const end = performance.now()+limit; performance.now() < end;) {
      if (condition()) return true;
      await new Promise(resolve=>setTimeout(resolve,40));
    }
    return condition();
  };
  async function changeCoverSong(dx) {
    const state = expandedPlayer, {player,art} = state;
    const next = dx < 0, side = next ? -1 : 1, away = innerWidth;
    const button = ()=>[...player.querySelectorAll(TRANSPORT_CONTROLS[next ? 3 : 1])]
      .find(node=>node.matches("button,[role=button]") && visible(node) && !node.disabled);
    if (!button()) return slideCover(dx,0).then(resetCover);
    let stopped = false;
    const move = coverMove = {stop:()=>{ stopped = true; }};
    const current = ()=>!stopped && expandedPlayer === state && !state.closing;
    const song = ()=>songPath(currentSong(player)) + "\n" + normalized(currentSong(player)?.textContent);
    const before = song(), changed = ()=>!current() || song() !== before;
    const late = !next && playedSeconds(player) > 2;
    button().click();
    const answered = (async ()=>{
      // Spotify's Previous first goes back to the start of a song that has been playing for a while.
      if (late && await waitFor(()=>changed() || playedSeconds(player) <= 2,1500) && !changed()) button()?.click();
      await waitFor(changed,1200);
      if (current()) await Promise.race([art.decode?.().catch(()=>{}),new Promise(resolve=>setTimeout(resolve,500))]);
    })();
    await slideCover(dx,side*away);
    await answered;
    if (current()) await slideCover(-side*away,0);
    if (coverMove === move) resetCover();
  }
  function endSwipe(event) {
    const begun = swipe;
    if (begun?.axis !== "x") swipe = null;
    if (!begun || !enabled || event.touches.length || !begun.surface.isConnected) return;
    const touch = event.changedTouches[0];
    const dx = touch.clientX-begun.x, dy = touch.clientY-begun.y;
    const quick = event.timeStamp-begun.time < 250;
    if (begun.axis === "x") {
      if (!expandedPlayer || expandedPlayer.closing || Math.abs(dx) < (quick ? 40 : 80)) return dropCover();
      swipe = null;
      changeCoverSong(dx);
      return;
    }
    if (!begun.closes || dy < (quick ? 40 : 80) || dy < 1.5*Math.abs(dx)) return;
    if (begun.kind === "player") {
      if (expandedPlayer?.player === begun.surface) closeExpandedPlayer();
      return;
    }
    if (playerPane !== begun.surface) return;
    const kind = playerPane.getAttribute("data-onlyfy-player-pane");
    const button = document.querySelector(PLAYER)?.querySelector(PLAYER_BUTTONS[kind]);
    if (button && isPanelActive(button)) { exitScreen(); button.click(); }
  }
  function syncSongMenus(nativeNowPlaying) {
    const player = enabled || expandedPlayer || expandRequest || nativeNowPlaying ? document.querySelector(PLAYER) : null;
    syncPlayerCover(player);
    syncPlayerMetadata(player);
    syncPlayerSongMenu(player);
    const nextRows=new Set(), nextNodes=new Set();
    { // Permanent options are independent of the mobile layout preference.
      for(const row of document.querySelectorAll(SONG_ROW)) if(!row.querySelector('[role="columnheader"]') && !row.closest('[hidden],[aria-hidden="true"]')) nextRows.add(row);
      // Queue builds sometimes omit both track links and semantic row IDs.
      // Restrict artwork-based discovery to the active queue and a single
      // row-sized ancestor containing a visible text label.
      const queue=document.querySelector('[data-onlyfy-player-pane="queue"]') || [...document.querySelectorAll(PLAYER_PANES.queue)].find(visible);
      const queueWidth = queue?.clientWidth || 0;
      if(queue) for(const artwork of queue.querySelectorAll("img")) {
        let row=artwork.closest(SONG_ROW+",[role=row],[role=listitem],li");
        if(!row) for(let el=artwork.parentElement,depth=0;el&&el!==queue&&depth<7;el=el.parentElement,depth++) {
          const box=el.getBoundingClientRect();
          if(box.width>=queueWidth*.65 && box.height>=40 && box.height<=180 && el.textContent.trim() && el.querySelectorAll("img").length===1) { row=el;break; }
        }
        if(row && !row.closest('[hidden],[aria-hidden="true"]')) nextRows.add(row);
      }
      // Search rows without track links can still expose native track actions.
      for(const row of document.querySelectorAll('#main-view [role="row"],#search-dropdown [role="option"],#search-dropdown [role="listitem"]')) {
        if(findPlay(row) && findNativeSongMenu(row) && !row.closest('[hidden],[aria-hidden="true"]')) nextRows.add(row);
      }
      // Search suggestions, home song cards and alternative queue markup.
      for(const link of document.querySelectorAll(SONG_LINK)) {
        if(link.closest(PLAYER+', [role="menu"],[role="dialog"],[hidden],[aria-hidden="true"]')) continue;
        let row=link.closest(SONG_ROW+', [role="row"],[role="listitem"],li,'+SONG_CARD);
        if(!row && queue?.contains(link)) {
          for(let el=link.parentElement,depth=0;el && depth<5 && el!==queue && !el.hasAttribute("data-onlyfy-player-pane");el=el.parentElement,depth++) {
            if(el.querySelector('img') && el.querySelectorAll(SONG_LINK).length<=2) { row=el; break; }
          }
        }
        if(row && !row.querySelector('[role="columnheader"]')) nextRows.add(row);
      }
    }
    for(const row of nextRows) {
      for(let el=row.parentElement;el;el=el.parentElement) if(nextRows.has(el)) { nextRows.delete(row); break; }
    }
    for(const row of songRows) if(!nextRows.has(row)) {
      row.removeAttribute("data-onlyfy-song-row"); row.removeAttribute("data-onlyfy-song-card"); row.removeAttribute("data-onlyfy-song-relative");
      row.querySelector(':scope > [data-onlyfy-song-fallback]')?.remove();
    }
    // Read all geometry/style before marking rows. Interleaving writes
    // with getComputedStyle on every track forced repeated synchronous layout.
    const plans = [];
    for(const row of nextRows) {
      const native=findNativeSongMenu(row);
      const fallback=row.querySelector(':scope > [data-onlyfy-song-fallback]');
      const wrappers=[];
      if(native && !fallback) {
        for(let el=native.parentElement;el && el!==row;el=el.parentElement)
          wrappers.push([el,el.hasAttribute("data-onlyfy-song-menu-unhide") || getComputedStyle(el).display==="none"]);
      }
      plans.push({row,native,fallback,wrappers,
        relative:(!native || fallback) && (row.hasAttribute("data-onlyfy-song-relative") || getComputedStyle(row).position==="static")});
    }
    for(const {row,native,wrappers,relative,...plan} of plans) {
      let {fallback}=plan;
      if(native && !fallback) {
        row.removeAttribute("data-onlyfy-song-row"); row.removeAttribute("data-onlyfy-song-card"); row.removeAttribute("data-onlyfy-song-relative");
        mark(native,"data-onlyfy-song-menu"); nextNodes.add(native);
        for(const [el,unhide] of wrappers) {
          mark(el,"data-onlyfy-song-menu-path"); nextNodes.add(el);
          if(unhide) mark(el,"data-onlyfy-song-menu-unhide");
        }
      } else {
        if(native) { mark(native,"data-onlyfy-song-proxied"); nextNodes.add(native); }
        mark(row,"data-onlyfy-song-row");
        if(relative) mark(row,"data-onlyfy-song-relative");
        if(row.matches(SONG_CARD)) mark(row,"data-onlyfy-song-card");
        if(!fallback) {
          fallback=songMenuButton("data-onlyfy-song-fallback","More song options");
          fallback.addEventListener("click",e=>showSongContext(row,fallback,e)); row.appendChild(fallback);
        }
      }
    }
    for(const el of songMenuNodes) if(!nextNodes.has(el)) for(const attr of ["data-onlyfy-song-menu","data-onlyfy-song-menu-path","data-onlyfy-song-menu-unhide","data-onlyfy-song-proxied"]) el.removeAttribute(attr);
    songRows.clear(); nextRows.forEach(row=>songRows.add(row));
    songMenuNodes.clear(); nextNodes.forEach(el=>songMenuNodes.add(el));
  }

  let queueHeader=null, queueHeaderPath=[];
  function syncQueueHeader(panel) {
    const queue=panel?.getAttribute("data-onlyfy-player-pane")==="queue"?panel:null;
    const heading=queue && [...queue.querySelectorAll('h1,h2,h3,header,[role="heading"],[data-encore-id="type"],span,div:not(:has(*))')].find(el=>
      (says("queue",el.textContent) || /^(queue|play queue|fila|fila de reprodução|warteschlange)$/i.test(el.textContent.trim())) && visible(el));
    let header=heading && (heading.closest("header") || heading.parentElement !== queue && heading.parentElement?.querySelector("button") && heading.parentElement || heading);
    // Spotify sometimes puts the visible heading and close action inside a
    // separate sticky/absolute wrapper. Keep that wrapper in normal flow.
    if(header && queue?.contains(header)) for(let el=header.parentElement;el && el!==queue;el=el.parentElement) {
      if(el.querySelector("[data-testid=tracklist-row],[data-testid=queue-track],[role=row],[role=listitem],li,ol")) break;
      if(el.querySelector("button") && !/now playing|next in queue|next from/i.test(el.textContent) && !mentions("queueSection",el.textContent)) header=el;
      else break;
    }
    const path=[];
    if(header && queue?.contains(header)) for(let el=heading;el&&el!==header;el=el.parentElement) if(el.hasAttribute("data-onlyfy-queue-header-inner") || /^(absolute|fixed|sticky)$/.test(getComputedStyle(el).position)) path.push(el);
    for(const el of queueHeaderPath) if(!path.includes(el)) el.removeAttribute("data-onlyfy-queue-header-inner");
    for(const el of path) mark(el,"data-onlyfy-queue-header-inner");
    queueHeaderPath=path;
    if (header!==queueHeader) {
      queueHeader?.removeAttribute("data-onlyfy-queue-header");
      queueHeader=header || null;
      queueHeader?.setAttribute("data-onlyfy-queue-header","");
    }
  }

  let lastScrollPane = null;
  let homeEnd = null;
  function trimHomeEnd(pane) {
    const home = pane?.id === "main-view" && /^\/(?:intl-[^/]+\/?)?$/.test(location.pathname)
      ? pane.querySelector('[data-testid="home-page"]') || pane.querySelector('main') : null;
    const content = home?.closest('.main-view-container__scroll-node-child') || home;
    if (homeEnd && homeEnd !== content) {
      homeEnd.removeAttribute("data-onlyfy-home-end");
      homeEnd.style.removeProperty("--of-home-end");
    }
    homeEnd = content || null;
    if (!content) return;
    const top = content.getBoundingClientRect().top;
    let bottom = 0;
    const items = home.querySelectorAll(
      '[data-encore-id="card"],[data-testid="card"],a[href],video,img,h1,h2,h3,[role="heading"]');
    for (const item of items) {
      if (item.closest('[data-onlyfy-page-footer],[data-onlyfy-onboarding-hidden],[hidden],[aria-hidden="true"]')) continue;
      const rect = item.getBoundingClientRect();
      if (rect.height && rect.width && getComputedStyle(item).position !== "fixed")
        bottom = Math.max(bottom,rect.bottom-top);
    }
    const cap = Math.ceil(bottom+24);
    if (bottom && content.scrollHeight > cap+96 && !home.querySelector('[aria-busy="true"],[role="progressbar"]')) {
      const value = cap+"px";
      if (content.style.getPropertyValue("--of-home-end") !== value) content.style.setProperty("--of-home-end",value);
      mark(content,"data-onlyfy-home-end");
    } else if (content.hasAttribute("data-onlyfy-home-end")) {
      // Clipping can reduce scrollHeight to the previously applied cap.
      // Keep that cap until actual content or loading state changes.
      if (bottom && content.style.getPropertyValue("--of-home-end") === cap+"px" &&
          !home.querySelector('[aria-busy="true"],[role="progressbar"]')) return;
      content.removeAttribute("data-onlyfy-home-end");
      content.style.removeProperty("--of-home-end");
    }
  }
  function syncScrollOwner(panel, remeasure) {
    const pane = enabled && (libraryOpen ? document.querySelector(LIBRARY) :
      panel || document.querySelector("#main-view"));
    trimHomeEnd(pane || null);
    let owner = null;
    if (pane && visible(pane)) {
      // Keep Spotify's scroll node for virtual lists and sticky headings.
      // Select one scrollbar for the active pane, not a second outer bar.
      const native = pane.querySelector('.main-view-container__scroll-node-child')?.parentElement;
      const scrollable = el => el && el.clientHeight > 0 && el.scrollHeight > el.clientHeight + 2 &&
        /^(auto|scroll|overlay)$/.test(getComputedStyle(el).overflowY) && visible(el);
      if (scrollable(native)) owner = native;
      else if (!remeasure && pane === lastScrollPane && pane.contains(scrollOwner) && scrollable(scrollOwner)) owner = scrollOwner;
      else {
        const candidates = [pane,...pane.querySelectorAll('div,main,section,nav,[role="grid"]')]
          .filter(scrollable);
        // Ignore small independent controls. Prefer the largest usable
        // scroll viewport, using its inner node when the sizes match.
        owner = candidates.reduce((best, el) => !best ||
          el.clientWidth * el.clientHeight >= best.clientWidth * best.clientHeight * .95
          ? el : best, null);
      }
    }
    lastScrollPane = pane;
    if (scrollOwner !== owner) {
      scrollOwner?.removeAttribute("data-onlyfy-scroll-owner");
      owner?.setAttribute("data-onlyfy-scroll-owner", "");
      scrollOwner = owner;
    }
  }

  // Gecko's mobile viewport still defaults to desktop width on pages without
  // a device-width viewport. Restore the site's original value on switch-off.
  let viewport, originalViewport;
  const PHONE_VIEWPORT = "width=device-width, initial-scale=1";
  // The phone layout already fits the screen, so two fingers or a double tap must not zoom it.
  const NO_ZOOM = ", maximum-scale=1, user-scalable=no";
  function syncViewport() {
    if (!document.head) return;
    if (enabled || expandedPlayer) {
      if (!viewport?.isConnected) {
        viewport = document.head.querySelector('meta[name="viewport"]');
        originalViewport = viewport?.getAttribute("content");
        if (!viewport) {
          viewport = document.createElement("meta");
          viewport.name = "viewport";
          document.head.appendChild(viewport);
        }
      }
      const content = PHONE_VIEWPORT + (enabled ? NO_ZOOM : "");
      if (viewport.content !== content) viewport.content = content;
    } else if (viewport) {
      if (originalViewport === undefined) viewport.remove();
      else if (originalViewport === null) viewport.removeAttribute("content");
      else viewport.content = originalViewport;
      viewport = null;
    }
  }

  function apply() {
    document.documentElement?.classList.toggle("onlyfy-mobile-layout", enabled || !!expandedPlayer);
    syncViewport();
    syncLibrary();
    restoreTitles();
    exitMobileFullscreen();
    scheduleScan();
  }

  function requestNativeMode() {
    // MainActivity handles this prompt as an internal bridge; it never shows a dialog.
    try { window.prompt(NATIVE_MODE_PROMPT, enabled ? "mobile" : "desktop"); } catch (_) {}
  }

  let settingRevision=0;
  async function changeLayout(mobile) {
    settingRevision++;
    enabled = mobile;
    apply();
    // Persist before the viewport changes and reloads the document.
    try { await browser.storage.local.set({[KEY]: enabled}); } catch (_) {}
    requestNativeMode();
  }
  function loadSetting(attempt=0) {
    const revision=settingRevision;
    try {
      browser.storage.local.get(KEY).then(result => {
        if(revision!==settingRevision)return;
        enabled = result[KEY] !== false;
        apply();
        requestNativeMode();
      }).catch(()=>{if(attempt<2)setTimeout(()=>{if(revision===settingRevision)loadSetting(attempt+1);},400*(attempt+1));});
    } catch (_) { if(attempt<2)setTimeout(()=>{if(revision===settingRevision)loadSetting(attempt+1);},400*(attempt+1)); }
  }

  // Spotify's player need not be part of the page, so remember what was played.
  const playedMedia = [];
  const ownVolumes = new WeakMap();
  let fadeLevel = 1;
  function watchPlayedMedia() {
    try {
      const page = window.wrappedJSObject || window;
      const proto = page.HTMLMediaElement.prototype;
      const play = proto.play;
      const share = typeof exportFunction === "function" ? action=>exportFunction(action,page) : action=>action;
      proto.play = share(function() {
        try { remember(this); } catch (_) {}
        return play.call(this);
      });
    } catch (_) {}
  }
  /** When sound last began, whatever Spotify's buttons say. Looping covers are muted. */
  let soundStartedAt = -1;
  const followedMedia = new WeakSet();
  function followMedia(media) {
    if (followedMedia.has(media)) return;
    followedMedia.add(media);
    media.addEventListener("pause", ()=>{pausedAt = performance.now();});
    media.addEventListener("playing", ()=>{if (!media.muted) soundStartedAt = performance.now();});
  }
  function remember(media) {
    followMedia(media);
    if (!playedMedia.includes(media)) playedMedia.unshift(media);
    playedMedia.length = Math.min(playedMedia.length,4);
    if (fadeLevel < 1) fadeMedia();
  }
  /** The sleep timer's fade: a part of each player's own volume, which comes back afterwards. */
  function fadeMedia() {
    for (const media of new Set([...playedMedia,...document.querySelectorAll("audio, video")])) {
      if (fadeLevel < 1) {
        if (!ownVolumes.has(media)) ownVolumes.set(media,media.volume);
        media.volume = ownVolumes.get(media)*fadeLevel;
      } else if (ownVolumes.has(media)) {
        media.volume = ownVolumes.get(media);
        ownVolumes.delete(media);
      }
    }
  }
  watchPlayedMedia();

  const watchedMedia = new WeakSet();
  function forceMaximumVolume() {
    if (fadeLevel < 1) return;
    document.querySelectorAll("audio, video").forEach(media => {
      if (!watchedMedia.has(media)) {
        watchedMedia.add(media);
        followMedia(media);
        media.addEventListener("volumechange", () => {
          if (fadeLevel === 1 && media.volume !== 1) media.volume = 1;
        });
      }
      if (media.volume !== 1) media.volume = 1;
    });
  }

  function visible(element) {
    if (!element?.isConnected || element.getAttribute("aria-hidden") === "true") return false;
    const rect = element.getBoundingClientRect();
    const style = getComputedStyle(element);
    return rect.width > 0 && rect.height > 0 &&
      style.display !== "none" && style.visibility !== "hidden" &&
      Number(style.opacity || 1) > 0;
  }

  function menuDepth(element) {
    let depth = 0;
    for (let node = element; node; node = node.parentElement) depth++;
    return depth;
  }

  function activeMenu() {
    const menus = [...document.querySelectorAll(MENU_SELECTOR)].filter(visible);
    if (!menus.length) return null;
    // Spotify can expose a menu and one or more nested menu wrappers at once.
    // Prefer the deepest visible menu, then the visually topmost/smallest one.
    menus.sort((a, b) => {
      const depth = menuDepth(b) - menuDepth(a);
      if (depth) return depth;
      const za = parseInt(getComputedStyle(a).zIndex, 10) || 0;
      const zb = parseInt(getComputedStyle(b).zIndex, 10) || 0;
      if (za !== zb) return zb - za;
      const ra = a.getBoundingClientRect(), rb = b.getBoundingClientRect();
      return (ra.width * ra.height) - (rb.width * rb.height);
    });
    return menus[0];
  }

  function addToActiveMenu() {
    const active = activeMenu();
    const menu = active && (accountMenu || active.closest('[data-testid="user-widget-dropdown"]') ||
      active.querySelector('a[href*="/account/"],[data-testid="user-widget-dropdown-logout"],[data-testid="logout-button"]'))
      ? active : null;
    const existing = [...document.querySelectorAll("#" + ITEM_ID)];
    if (!menu) {
      existing.forEach(item => item.remove());
      return;
    }
    let item = menu.querySelector("#" + ITEM_ID);
    existing.forEach(other => { if (other !== item) other.remove(); });
    if (item) return;

    item = document.createElement("button");
    item.id = ITEM_ID;
    item.type = "button";
    item.setAttribute("role", "menuitem");
    item.setAttribute("aria-haspopup", "dialog");
    item.style.cssText = "display:flex;align-items:center;width:100%;min-height:48px;padding:12px 16px;border:0;border-radius:4px;background:transparent;color:inherit;font:inherit;text-align:left;cursor:pointer;";
    item.textContent = tr("OnlyFy settings");
    item.addEventListener("pointerenter", () => { item.style.background = "rgba(255,255,255,.12)"; });
    item.addEventListener("pointerleave", () => { item.style.background = "transparent"; });
    item.addEventListener("click", async event => {
      event.preventDefault();
      event.stopPropagation();
      let mode = null;
      try { mode = window.prompt(NATIVE_SETTINGS_PROMPT, enabled ? "mobile" : "desktop"); } catch (_) {}
      if (mode !== "mobile" && mode !== "desktop") return;
      const next = mode === "mobile";
      if (next !== enabled) changeLayout(next);
    });
    menu.appendChild(item);
  }

  function hideProfileUpdates() {
    const pattern = /^(?:your updates|as tuas atualizações|suas atualizações)(?:\s*\d+)?$/i;
    const updates = {test:text=>pattern.test(text) || says("updates",text.replace(/\s*\d+$/,""))};
    for (const action of document.querySelectorAll(
      '[data-testid="your-updates-menu-item"],[data-testid*="user-widget-dropdown-whats-new"],' +
      '[data-testid="user-widget-dropdown"] li,' + MENU_SELECTOR.split(",").map(selector=>
        selector.trim() + ' :is(li,a[href],button,[role="menuitem"])').join(","))) {
      if (action.matches('[data-testid="your-updates-menu-item"],[data-testid*="user-widget-dropdown-whats-new"]') ||
          /\/(?:whats-new|updates)\/?(?:[?#]|$)/i.test(action.getAttribute("href") || "") ||
          [action, ...action.querySelectorAll('span')].some(el=>updates.test(el.textContent.trim()) ||
            updates.test(el.getAttribute("aria-label") || ""))) {
        mark(action.closest('li,[role="menuitem"]') || action,"data-onlyfy-profile-updates");
      }
    }
    const settings = document.getElementById(ITEM_ID);
    const menu = settings?.parentElement;
    if (!menu) return;
    for (let scope=menu,depth=0;scope && scope!==document.body && depth<4;scope=scope.parentElement,depth++) {
      for (const label of scope.querySelectorAll('h1,h2,h3,h4,[role="heading"],[data-encore-id="type"],p,span,div:not(:has(*))')) {
        if (!updates.test(label.textContent.trim())) continue;
        // The feed may be inside the menu or sit beside it in the same popup.
        // Stop at the branch boundary so account actions remain available.
        let feed = label;
        while (feed.parentElement !== scope && feed.parentElement !== menu &&
               !feed.parentElement.contains(settings)) {
          feed = feed.parentElement;
        }
        mark(feed,"data-onlyfy-profile-updates");
        for (let tail=feed.nextElementSibling; tail; tail=tail.nextElementSibling) {
          if (tail.contains(settings) || tail.matches(MENU_ITEM) || tail.querySelector(MENU_ITEM)) break;
          if (mentions("updates",tail.textContent) || mentions("followers",tail.textContent)) mark(tail,"data-onlyfy-profile-updates");
        }
      }
    }
  }

  function hideDesktopAppActions() {
    const label = /^(?:open in (?:the )?desktop app|abrir n[oa] (?:aplicativo|aplicação)(?: (?:para|de))? (?:computador|desktop))$/i;
    const download = /^(?:download|install app|transferir|descarregar|baixar|instalar (?:a )?(?:app|aplicação|aplicativo))$/i;
    const surfaces = MENU_SELECTOR + ',[data-testid="user-widget-dropdown"]';
    const actions = 'button,a[href],' + MENU_ITEM;
    for (const surface of document.querySelectorAll(surfaces)) {
      // Only the profile menu offers Spotify's own app; song menus stay as they are.
      const profile = !!surface.querySelector("#" + ITEM_ID + ',[data-testid="user-widget-dropdown-logout"]') ||
        !!surface.closest('[data-testid="user-widget-dropdown"]');
      for (const action of surface.querySelectorAll(actions)) {
        const names = [action.getAttribute("aria-label"),action.title,action.textContent].map(normalized);
        const hidden = action.matches('[data-testid*="open-in-desktop" i]') || names.some(text=>label.test(text) || says("desktopApp",text)) ||
          profile && action.id !== ITEM_ID &&
            (/\/download\/?(?:[?#]|$)/i.test(action.getAttribute("href") || "") || names.some(text=>download.test(text) || says("installApp",text)));
        const row = action.closest("li");
        const target = row && surface.contains(row) && row.querySelectorAll(actions).length === 1 ? row : action;
        target.toggleAttribute("data-onlyfy-open-in-desktop",hidden);
      }
    }
  }

  function hideSmartShuffleNotices(root) {
    const pattern = /^(?:(?:added|removed) smart shuffle recommendations(?: (?:to|from) (?:the )?queue)?|(?:adicionadas|removidas) recomendações (?:da |do )?(?:reprodução aleatória inteligente|smart shuffle)(?: (?:à|da) fila)?)[.!]?$/i;
    const notice = {test:text=>pattern.test(text) || says("shuffleNotice",text)};
    if (!/smart shuffle|aleatória inteligente/i.test(root?.textContent || "") && !mentions("shuffleNotice",root?.textContent)) return;
    for (const label of [root, ...root.querySelectorAll('div,p,span,[role="status"],[role="alert"],[aria-live]')]) {
      if (!notice.test(normalized(label.textContent))) continue;
      if (label.closest('#main-view,' + MENU_SELECTOR + ',' + PLAYER)) continue;
      let toast = label;
      for (let depth=0;depth<4 && toast.parentElement && toast.parentElement!==document.body;depth++) {
        const parent = toast.parentElement;
        if (!notice.test(normalized(parent.textContent))) break;
        toast = parent;
        if (toast.matches('[role="status"],[role="alert"],[data-testid*="toast" i],[class*="snackbar" i]')) break;
      }
      mark(toast,"data-onlyfy-smart-shuffle-notice");
    }
  }

  // One message at a time: a new one takes the place of the one before, which goes away at once.
  // A message closes when it is tapped. An old one is closed that way, because Spotify does not
  // show a message again while the same one is still there.
  const messageStacks = document.getElementsByClassName("notistack-SnackbarContainer");
  function keepNewestMessage() {
    for (const stack of messageStacks) {
      if (stack.childElementCount < 2) continue;
      const shown = [...stack.children].filter(item=>!item.matches("[data-onlyfy-smart-shuffle-notice]") &&
        !item.querySelector("[data-onlyfy-smart-shuffle-notice]"));
      for (const old of shown.slice(0,-1)) {
        if (old.hasAttribute("data-onlyfy-old-message")) continue;
        old.setAttribute("data-onlyfy-old-message","");
        // An open menu could take the tap as one beside it. The hidden message then ends by itself.
        if (!openMenus().length) old.querySelector('[role="alert"]')?.click();
      }
    }
  }

  // The style sheet cannot know Spotify's names in every language, so what it hides by name is marked.
  const NAMED = {
    "data-onlyfy-friends":`:is(${NAV}) ` + named("button","friendActivity"),
    "data-onlyfy-now-playing-view":named("aside","nowPlayingView"),
    "data-onlyfy-connect":PLAYER + " " + named("button","connectDevice"),
    "data-onlyfy-pane-button":PLAYER + " " + named("button","queue","lyrics"),
    "data-onlyfy-recent-searches":`:is(${SEARCH_DROPDOWN},#main-view,.Root__main-view) ` + named("[aria-label]","recentSearches")
  };
  function markNamed() {
    for (const [attribute,selector] of Object.entries(NAMED)) {
      // Spotify can use the same element again under another name.
      for (const el of document.querySelectorAll(`[${attribute}]`)) if (!el.matches(selector)) el.removeAttribute(attribute);
      for (const el of document.querySelectorAll(selector)) mark(el,attribute);
    }
  }

  function hidePageFooter() {
    const main = document.querySelector("#main-view");
    if (!main) return;
    for (const footer of main.querySelectorAll(
      'footer,[role="contentinfo"],.main-footer-container,[data-testid*="footer"],' +
      ':is(section,nav):has(a[href*="newsroom.spotify.com"]):has(a[href*="artists.spotify.com"])')) {
      if (footer.closest(DIALOG_SELECTOR + "," + MENU_SELECTOR + "," + PLAYER)) continue;
      let shell = footer;
      while (shell.parentElement !== main && shell.parentElement.childElementCount === 1 &&
             !shell.parentElement.matches('main,[role="main"],[data-testid="home-page"],.main-view-container__scroll-node-child')) {
        shell = shell.parentElement;
      }
      mark(shell,"data-onlyfy-page-footer");
    }
  }

  // New-account education is a presentation-only concern. Leave native
  // account state, playback, recommendations and security dialogs untouched.
  const EDUCATION = [
    '[data-testid*="onboarding" i]', '[data-testid*="getting-started" i]',
    '[data-testid*="product-tour" i]', '[data-testid*="feature-tour" i]',
    '[data-testid*="coachmark" i]', '[data-testid*="education-shelf" i]',
    '[data-testid*="educational-banner" i]', '[data-testid*="new-user-tips" i]'
  ].join(",");
  const PROFILE = '[data-testid="user-widget-link"],[data-testid="user-widget-avatar"]';
  const EDUCATION_HEADING = /^(getting started(?: with spotify)?|get started(?: with spotify)?|primeiros passos|introdução|começar(?: a utilizar o spotify)?|como começar|dicas para começar|primeros pasos|para empezar|bien démarrer|erste schritte)$/i;
  const TIP_COPY = /(?:try (?:it|the miniplayer)|show more tips|learn how|more tips|experimenta|experimentar|mais dicas|ver dicas|mini.?player|tutorial)/i;
  const PROFILE_TIP = /(?:getting started|get started|show more tips|more tips|complete (?:your|the) profile|profile (?:completion|progress)|onboarding|primeiros passos|mais dicas|complet[ae] (?:o |seu |teu )?perfil|primeros pasos|completa tu perfil)/i;
  const PROFILE_CONTROL = 'button,a[href],[role="button"],[aria-haspopup="menu"]';
  const PROFILE_PROGRESS = '[role="progressbar"],progress,[data-testid*="progress-ring" i],[data-testid*="profile-progress" i],[data-testid*="onboarding" i],[data-testid*="getting-started" i],svg:has(circle[stroke-dasharray]),svg:has(circle[stroke-dashoffset]),svg:has(path[stroke-dasharray])';
  function profileEducationText(el) {
    const names = [el.getAttribute("aria-label"),el.getAttribute("title"),el.textContent];
    return PROFILE_TIP.test([...names,el.getAttribute("data-testid")].filter(Boolean).join(" ").replace(/[-_]/g," ")) ||
      names.some(name=>says("gettingStarted",name) || mentions("moreTips",name));
  }

  // Spotify's new-account checklist sits behind the avatar as its own button:
  // a gradient ring with a "3/5" count that slides out when the avatar is used.
  const CHECKLIST = '[style*="--onboarding-circle-percentage"]';
  function checklistCounter(el) {
    return !el.matches(PROFILE) && !el.querySelector(PROFILE) &&
      (el.matches(CHECKLIST) || !!el.querySelector(CHECKLIST) || /^\s*\d{1,2}\s*\/\s*\d{1,2}\s*$/.test(el.textContent));
  }

  // Find the actual avatar picture or initial, then strip decorative siblings
  // of that visual all the way up to the dedicated account wrapper. Progress
  // rings can be plain SVG arcs, absolutely positioned layers, borders, or
  // CSS pseudo-elements without any stable class or test ID.
  function cleanProfileDecorations(ring, gradient, frames, before, after, hidden, pill, backing) {
    const controls = new Set();
    for (const widget of document.querySelectorAll(PROFILE)) {
      const nav = widget.closest(NAV);
      if (!nav) continue;
      const control = widget.closest(PROFILE_CONTROL) ||
        widget.querySelector(PROFILE_CONTROL) || widget;
      if (controls.has(control)) continue;
      controls.add(control);
      const marked = control.matches('[data-testid="user-widget-avatar"]') ? control :
        control.querySelector('[data-testid="user-widget-avatar"]');
      const area = marked || control;
      const picture = area.matches('img') ? area : area.querySelector('img,picture img,[data-encore-id="avatar"] img');
      const initial = [area,...area.querySelectorAll('span,div')].find(el =>
        !el.childElementCount && /^[\p{L}\p{N}]{1,3}$/u.test(el.textContent.trim()) &&
        !el.matches('[role="progressbar"]'));
      const background = [area,...area.querySelectorAll('span,div')].find(el =>
        getComputedStyle(el).backgroundImage.includes('url('));
      const avatar = picture || initial || background || (marked && marked !== control ? marked : null);
      const layers = new Set([control]);
      // Stop before any wider toolbar that also owns independent navigation,
      // notifications, connect controls, or another account menu.
      for (let parent = control.parentElement; parent && parent !== nav; parent = parent.parentElement) {
        const other = [...parent.querySelectorAll(PROFILE_CONTROL)].some(el =>
          el !== control && !control.contains(el) && !el.contains(control) && !profileEducationText(el) && !checklistCounter(el));
        if (other || parent.querySelector('[role="menu"],[role="dialog"]')) break;
        layers.add(parent);
      }
      // The gray circle around the avatar is the background of these wrappers.
      if (avatar) for (const el of layers) if (el !== avatar) backing.add(el);
      if (avatar && control.contains(avatar)) {
        for (let el = avatar; el && el !== control; el = el.parentElement) layers.add(el);
      }
      for (const el of layers) {
        frames.add(el);
        for (const [pseudo, set] of [["::before",before],["::after",after]]) {
          const content = getComputedStyle(el,pseudo).content;
          // Real text/initials generated by CSS are not decoration.
          if (content === 'none' || content === 'normal' || content === '""' || content === "''" ||
              /^["']\s*["']$/.test(content) || el.hasAttribute(pseudo === "::before" ? "data-onlyfy-profile-before" : "data-onlyfy-profile-after"))
            set.add(el);
        }
        const bg = getComputedStyle(el).backgroundImage;
        if ((bg.includes("gradient(") && !bg.includes("url(")) || el.hasAttribute("data-onlyfy-onboarding-gradient")) gradient.add(el);
        for (const child of el.children) {
          if (child === control || child.contains(control) || child === avatar || (avatar && child.contains(avatar))) continue;
          if (child.matches(PROFILE) || child.querySelector(PROFILE)) continue;
          if (child.matches('[role="menu"],[role="dialog"]') || child.querySelector('[role="menu"],[role="dialog"]')) continue;
          if (checklistCounter(child)) { ring.add(child); pill.add(el); continue; }
          if (profileEducationText(child)) { ring.add(child); continue; }
          if (child.matches(PROFILE_CONTROL) || child.querySelector(PROFILE_CONTROL)) continue;
          // Known separate avatar visual: unlabelled empty/SVG/canvas siblings
          // are redundant decoration, even if they have no progress metadata.
          if (avatar && (child.matches('svg,canvas') || (!child.textContent.trim() &&
              (child.querySelector('svg,canvas') || !child.querySelector('img,picture'))))) ring.add(child);
        }
      }
      for (const scope of layers) for (const el of scope.querySelectorAll(PROFILE_PROGRESS)) {
        if (el === control || el === avatar || el.matches(PROFILE) || el.querySelector(PROFILE) ||
            (avatar && el.contains(avatar))) continue;
        ring.add(el);
      }
      // Never hide any wrapper that also owns the real account visual/control.
      for (const set of [ring,hidden]) for (const el of set) {
        if (el === control || el.contains(control) || (avatar && (el === avatar || el.contains(avatar)))) set.delete(el);
      }
      for (const id of ((control.getAttribute("aria-describedby") || "") + " " + (control.getAttribute("aria-controls") || "")).trim().split(/\s+/)) {
        const popup = id && document.getElementById(id);
        if (popup && profileEducationText(popup) && !popup.matches('[role="menu"]')) hidden.add(popup);
      }
    }
    // Portal tooltips may be mounted outside the navbar with no test ID.
    for (const tip of document.querySelectorAll('[role="tooltip"]')) {
      if (profileEducationText(tip) && !tip.querySelector('[role="menuitem"]')) hidden.add(tip);
    }
  }

  function syncOnboardingClutter() {
    const hidden = new Set();
    const ring = new Set();
    const gradient = new Set();
    const frames = new Set(), before = new Set(), after = new Set(), pill = new Set(), backing = new Set();
    const home = document.querySelector('[data-testid="home-page"]') ||
      (location.pathname === "/" ? document.querySelector('#main-view') : null);
    for (const el of document.querySelectorAll(EDUCATION)) {
      // An onboarding marker on the actual profile control must not hide it.
      if (el.matches(PROFILE) || el.querySelector(PROFILE)) continue;
      if (el.closest(PROFILE)) { ring.add(el); continue; }
      if (home?.contains(el)) {
        const shelf = el.closest('[data-testid="component-shelf"]');
        hidden.add(shelf || el);
      } else if (el.matches('[role="tooltip"],[role="dialog"],[role="alertdialog"],[data-testid*="coachmark" i]') ||
          !el.closest('#main-view')) {
        // Hide the native education popup, not arbitrary interactive menus.
        const popup = el.closest('[role="tooltip"],[role="dialog"],[role="alertdialog"]');
        hidden.add(popup && !popup.querySelector(PROFILE) ? popup : el);
      }
    }
    if (home) for (const heading of home.querySelectorAll('h1,h2,h3,h4,[role="heading"]')) {
      const title = heading.textContent.replace(/\s+/g," ").trim();
      if (!EDUCATION_HEADING.test(title) && !says("gettingStarted",title)) continue;
      // Preserve actual playlist/album links and content carrying this title.
      const mediaLink = 'a[href*="/playlist/"],a[href*="/album/"],a[href*="/track/"],a[href*="/artist/"]';
      if (heading.closest(mediaLink) || heading.querySelector(mediaLink)) continue;
      const shelf = heading.closest('[data-testid="component-shelf"],section,[role="region"]');
      if (!shelf || shelf === home || shelf.querySelector('[data-testid="tracklist-row"]')) continue;
      if (TIP_COPY.test(shelf.textContent) || mentions("moreTips",shelf.textContent) || !shelf.querySelector('a[href*="/playlist/"],a[href*="/album/"],a[href*="/track/"],a[href*="/artist/"]')) hidden.add(shelf);
    }
    cleanProfileDecorations(ring, gradient, frames, before, after, hidden, pill, backing);
    for (const [attribute, targets] of [
      ["data-onlyfy-onboarding-hidden",hidden],
      ["data-onlyfy-onboarding-ring",ring],
      ["data-onlyfy-onboarding-gradient",gradient],
      ["data-onlyfy-profile-frame",frames],
      ["data-onlyfy-profile-before",before],
      ["data-onlyfy-profile-after",after],
      ["data-onlyfy-profile-pill",pill],
      ["data-onlyfy-profile-backing",backing]
    ]) {
      document.querySelectorAll("["+attribute+"]").forEach(el => {if (!targets.has(el)) el.removeAttribute(attribute);});
      targets.forEach(el => {if (!el.hasAttribute(attribute)) el.setAttribute(attribute,"");});
    }
  }

  function scheduleScan(passive = false) {
    if (passive === true && !scanQueued && performance.now() - lastScan < PASSIVE_SCAN_INTERVAL) {
      if (scanTimer === null) scanTimer = setTimeout(() => {
        scanTimer = null;
        scheduleScan(true);
      }, Math.max(1, PASSIVE_SCAN_INTERVAL - (performance.now() - lastScan)));
      return;
    }
    if (scanTimer !== null) { clearTimeout(scanTimer); scanTimer = null; }
    if (scanQueued) return;
    scanQueued = true;
    requestAnimationFrame(() => {
      scanQueued = false;
      lastScan = performance.now();
      document.documentElement?.classList.toggle("onlyfy-mobile-layout",enabled || !!expandedPlayer);
      syncViewport();
      const route = location.pathname;
      if (route !== paneRoute) {
        const previous = paneRoute;
        paneRoute = route;
        closeExpandedPlayer(false);
        // A native SPA navigation may not emit popstate. Dismiss overlays
        // after content navigation, not when merely changing a queue item.
        if (enabled && route !== "/lyrics" && previous !== "/lyrics") dismissPlayerPanesForSearch();
      }
      syncLibrary();
      syncRequestedHome();
      syncSearch();
      syncOnboardingClutter();
      if (enabled) for (const bar of document.querySelectorAll(CONNECT_BAR)) {
        const remote = !!bar.textContent.trim() && (!bar.matches(".EgAo7_ZXuNWqXBv5I4ag") || !!bar.querySelector(".Di786CSUVvZf8FY_rEXk") || /playing on|a tocar em|a reproduzir em/i.test(bar.textContent) || says("playingOn",bar.textContent));
        bar.toggleAttribute("data-onlyfy-remote-playback", remote);
        if (remote && !bar.matches("button,a,[role=button]") && !bar.querySelector("button,a,[role=button]")) {
          bar.setAttribute("role","button"); bar.tabIndex = 0;
          bar.dataset.onlyfyConnectProxy = "";
        }
      }
      syncDevicePanel();
      const pane=syncPlayerPane();
      const nativeNowPlaying = hasNativeNowPlaying();
      syncSongMenus(nativeNowPlaying);
      syncLibraryMenus();
      syncResumeAfterReload();
      redirectNativeNowPlaying(nativeNowPlaying);
      syncQueueHeader(pane);
      addToActiveMenu();
      hideProfileUpdates();
      hideDesktopAppActions();
      markNamed();
      hidePageFooter();
      syncScrollOwner(pane, passive !== true);
      const confirmation = fitConfirmations();
      const picker = fitPlaylistPicker();
      fitDialogs();
      const modal = confirmation || [...fittedDialogs.values()].map(({root})=>root)
        .findLast(root=>root.matches('dialog[open],[aria-modal="true"],[role="alertdialog"]'));
      fitMenus(picker,modal);
      shieldMenus();
      finishExpandRequest(modal);
      noteScreen();
      syncPhoneMenuState();
      restoreTitles();
      forceMaximumVolume();
    });
  }

  function isSearchPage() {
    return /^\/search(?:\/|$)/.test(location.pathname);
  }

  // Keep the search surface blank, including portal-mounted suggestions,
  // until the field contains a non-whitespace query. Do not clear the user's
  // account history or remove React-owned elements.
  function syncSearchVisibility() {
    const root = document.documentElement;
    if (!root) return;
    const input = document.querySelector(SEARCH_INPUT);
    const hasQuery = Boolean(input?.value?.trim());
    const searchPage = isSearchPage();
    root.toggleAttribute("data-onlyfy-search-has-query", hasQuery);
    root.toggleAttribute("data-onlyfy-search-route", searchPage);
    root.toggleAttribute("data-onlyfy-search-empty", searchPage && !hasQuery);
  }

  /** The app's Search shortcut: the field gets the cursor as soon as Spotify shows it, and the app opens the keyboard. */
  let searchWantedUntil = 0;
  let searchFocused = false;
  function openSearch() {
    searchWantedUntil = Date.now()+30_000;
    searchFocused = false;
    goToPage("/search");
    scheduleScan();
  }
  function focusSearch() {
    if (!searchWantedUntil || !phoneSurface || document.hidden) return;
    if (Date.now() > searchWantedUntil) { searchWantedUntil = 0; return; }
    const input = isSearchPage() && document.querySelector(SEARCH_INPUT);
    if (!input || document.activeElement === input && searchFocused) return;
    input.focus({preventScroll:true});
    if (document.activeElement !== input) return;
    if (searchFocused) return;
    searchFocused = true;
    input.select?.();
    // Spotify can still replace the field while the page opens.
    searchWantedUntil = Math.min(searchWantedUntil,Date.now()+2000);
    try { phonePort?.postMessage({searchFocused:true}); } catch (_) {}
  }

  function syncSearch() {
    syncSearchVisibility();
    const root = document.documentElement;
    const searchPage = enabled && isSearchPage();
    if (searchPage && !root.classList.contains("onlyfy-search-page")) dismissPlayerPanesForSearch();
    root.classList.toggle("onlyfy-search-page", searchPage);
    focusSearch();
    const input = enabled && document.querySelector(SEARCH_INPUT);
    if (!input || input.getAttribute("aria-expanded") !== "true") return;
    const top = Math.ceil(input.getBoundingClientRect().bottom) + 6;
    const viewport = window.visualViewport;
    const viewportBottom = viewport ? viewport.offsetTop + viewport.height : innerHeight;
    const dockTop = document.querySelector(PLAYER)?.getBoundingClientRect().top;
    const bottom = dockTop > top ? Math.min(dockTop, viewportBottom) : viewportBottom;
    const height = Math.max(0, Math.floor(bottom - top - 8));
    for (const [key, value] of [["--of-search-top", top + "px"], ["--of-search-height", height + "px"]]) {
      if (root.style.getPropertyValue(key) !== value) root.style.setProperty(key, value);
    }
  }

  function dismissPlayerPanesForSearch() {
    if (!enabled || searchDismissQueued) return;
    searchDismissQueued = true;
    requestAnimationFrame(() => {
      searchDismissQueued = false;
      if (!enabled) return;
      const player = document.querySelector(PLAYER);
      for (const selector of Object.values(PLAYER_BUTTONS)) {
        const button = player?.querySelector(selector);
        if (isPanelActive(button)) button.click();
      }
    });
  }

  // The way to the screen that is shown: pages, and over a page the library, the song page, the queue or the lyrics.
  // Spotify's history only knows the pages. Leaving a screen, by Back or its own button, returns to the one before it.
  let trail = [], left = [], restore = null, exitUntil = 0, paneClosedAt = -Infinity, pagePath = location.pathname;
  function shownScreen() {
    return expandedPlayer ? (expandedPlayer.closing ? null : "player") : libraryOpen ? "library" : shownPane;
  }
  function screenPath() {
    if (location.pathname !== "/lyrics") pagePath = location.pathname;
    return pagePath;
  }
  function exitScreen() { exitUntil = performance.now() + 2000; }
  function restoreScreen(path,view) {
    exitUntil = 0;
    left = [];
    // Spotify's side panes are closed a frame after the page changes, and only then can one be opened.
    restore = {path,view,from:performance.now()+(PLAYER_BUTTONS[view] ? 120 : 0),until:performance.now()+3000,asked:false};
    scheduleScan();
  }
  function openRestored() {
    const wait = restore.from-performance.now();
    if (wait > 0 || expandedPlayer) { setTimeout(scheduleScan,Math.max(wait,60)); return; }
    if (restore.asked) return;
    restore.asked = true;
    setTimeout(scheduleScan,3050);
    if (restore.view === "library") {
      previousLocation = location.pathname;
      showLibrary(true);
    } else if (restore.view === "player") requestExpandedPlayer();
    else {
      const button = document.querySelector(PLAYER)?.querySelector(PLAYER_BUTTONS[restore.view]);
      if (button && !isPanelActive(button)) button.click();
    }
    scheduleScan();
  }
  function noteScreen() {
    if (!enabled) { trail = []; left = []; restore = null; return; }
    if (document.hidden) return;
    const path = screenPath(), view = shownScreen();
    if (restore && (path !== restore.path || view === restore.view || performance.now() > restore.until)) restore = null;
    if (restore) { openRestored(); return; }
    const top = trail.at(-1);
    if (!top) { trail.push({path,view:null}); if (view) trail.push({path,view}); return; }
    if (path !== top.path) {
      // The screen a link was on is closed before the page changes.
      if (left[0]?.path === top.path) trail.push(...left);
      left = [];
      trail.push({path,view:null});
      if (trail.length > 200) trail.splice(0,100);
      return;
    }
    if (view === top.view) return;
    const exiting = performance.now() < exitUntil;
    let first = trail.length;
    while (first && trail[first-1].path === path) first--;
    const known = trail.findIndex((screen,index)=>index >= first && screen.view === view);
    if (known >= 0 || !view) {
      const closed = trail.splice(known < 0 ? first : known+1);
      if (known < 0) trail.push({path,view});
      if (closed.some(screen=>PLAYER_BUTTONS[screen.view])) paneClosedAt = performance.now();
      left = view ? [] : closed;
      const before = !view && exiting && closed.at(-2);
      if (before) {
        trail.push(...closed.slice(0,-1));
        restoreScreen(path,before.view);
      }
    } else {
      // A pane that was open behind the one that was closed.
      if (exiting) trail.pop();
      const again = left.findIndex(screen=>screen.view === view);
      if (left[0]?.path === path) trail.push(...(again < 0 ? left : left.slice(0,again)));
      left = [];
      trail.push({path,view});
    }
    exitUntil = 0;
  }
  /** One page back. The browser's own Back skips pages that were not tapped on, also when they were seen.
      The car leaves the same page in the history more than once: those count as one. */
  function previousPage() {
    try {
      const {navigation} = window, entries = navigation.entries(), at = navigation.currentEntry.index;
      let to = at-1;
      while (to >= 0 && entries[to].url === entries[at].url) to--;
      return to >= 0 ? ()=>window.history.go(to-at) : null;
    } catch (_) { return null; } // The app goes back.
  }
  /** Spotify went back to a page: show what was open over it when it was left. */
  function returnedToPage() {
    const lyrics = location.pathname === "/lyrics" && trail.findLast(screen=>screen.view === "lyrics");
    if (lyrics) pagePath = lyrics.path;
    const path = screenPath();
    if (!trail.length || path === trail.at(-1).path) return;
    const index = trail.findLastIndex(screen=>screen.path === path);
    trail = index < 0 ? [{path,view:null}] : trail.slice(0,index+1);
    left = [];
    restore = null;
    exitUntil = 0;
    const {view} = trail.at(-1);
    if (view && enabled) restoreScreen(path,view);
  }

  let phonePort = null;
  let reportedPhoneState = null;
  let requestedHome = false;
  let clickedHome = false;

  function syncRequestedHome() {
    if (!requestedHome || !phoneSurface || document.hidden) return;
    if (/^\/(?:intl-[^/]+\/?)?$/.test(location.pathname)) {
      requestedHome = false;
      clickedHome = false;
      try { phonePort?.postMessage({homeOpened:true}); } catch (_) {}
      return;
    }
    const nav = document.querySelector(NAV);
    const home = nav?.querySelector(HOME_BUTTON) || nav?.querySelector('a[href="/"]');
    if (home && !clickedHome) {
      clickedHome = true;
      home.click();
    }
  }
  let startupCandidate = null;
  let startupSettled = false;
  const backTried = new WeakSet(); // what Back could not close must not keep it from working
  function phoneMenu() {
    if (!enabled && !expandedPlayer) return null;
    const confirmation = [...confirmations.values()].findLast(({cancel})=>visible(cancel));
    if (confirmation) return ()=>confirmation.cancel.click();
    const modal = [...fittedDialogs.values()].findLast(({root})=>
      root.matches('dialog[open],[aria-modal="true"],[role="alertdialog"]') && visible(root));
    if (modal) return ()=>dismissNativePopup(modal.root);
    if (playlistPicker && visible(playlistPicker.panel)) return ()=>dismissNativePopup(playlistPicker.panel);
    const floating = [...positionedMenus.entries()].findLast(([el])=>visible(el));
    if (floating) {
      const [el,state] = floating;
      return () => {
        if (state.parent?.isConnected) showParentMenu(el,state);
        else {
          dismissNativePopup(el);
          if (visible(el)) {
            state.dismissed = true;
            el.setAttribute("data-onlyfy-menu-covered","");
          }
        }
      };
    }
    // One that has only just opened, or that OnlyFy does not know.
    const other = [...document.querySelectorAll([MENU_SELECTOR,OPTION_POPUP,DEVICE_PICKER,'[role="dialog"],[role="alertdialog"],dialog[open]'].join(","))]
      .findLast(el=>!backTried.has(el) && !positionedMenus.get(el)?.dismissed && visible(el) && !el.closest(PLAYER));
    if (other) return ()=>{ backTried.add(other); dismissNativePopup(other); };
    if (expandedPlayer && !expandedPlayer.closing) return ()=>closeExpandedPlayer();
    if (libraryOpen) return ()=>{ exitScreen(); showLibrary(false); };
    const player = document.querySelector(PLAYER);
    // The one in front first: Spotify can leave the other open behind it.
    const selected = player && Object.keys(PLAYER_BUTTONS).sort((a,b)=>(b === shownPane)-(a === shownPane))
      .map(kind=>player.querySelector(PLAYER_BUTTONS[kind])).find(isPanelActive);
    return selected ? ()=>{ exitScreen(); selected.click(); } : null;
  }

  function dismissNativePopup(el) {
    if (el.matches(DEVICE_PICKER) && closeDevices(el)) return;
    const cancel = [...el.querySelectorAll(buttonSelector)].find(button => visible(button) &&
      (cancelLabel.test(normalized(button.getAttribute("aria-label") || button.textContent)) ||
      says("cancel",button.getAttribute("aria-label") || button.textContent)));
    if (cancel) {
      cancel.click();
      return;
    }
    if (el.matches("dialog[open]") && typeof el.requestClose === "function") {
      el.requestClose();
      return;
    }
    const target = el.contains(document.activeElement) ? document.activeElement : el.querySelector(MENU_ITEM) || el;
    target.dispatchEvent(new KeyboardEvent("keydown",{key:"Escape",code:"Escape",bubbles:true,cancelable:true}));
    if (visible(el)) document.body.dispatchEvent(new PointerEvent("pointerdown",{bubbles:true,pointerType:"touch"}));
  }

  // A tap beside an open menu only closes it. Spotify closes a menu when the
  // finger comes down, so the click that follows would open whatever lay behind.
  let tapBeside = null, tapBesideEnd = 0; // the menus that were open when the finger came down
  function isMenu(el) { return !el.matches(INTERACTIVE_TIP) || el.matches(MENU_SELECTOR); }
  function openMenus() {
    const open = [...positionedMenus.keys()].filter(el=>isMenu(el) && visible(el));
    if (playlistPicker && visible(playlistPicker.panel)) open.push(playlistPicker.panel);
    if (playerSongFallback?.isConnected && !open.includes(playerSongFallback)) open.push(playerSongFallback);
    return open;
  }
  // The phone highlights whatever a finger touches, also when its click is stopped.
  // So an empty layer lies between an open menu and the page until the tap is over.
  // Left behind it would block the whole page, so while it is there it is also checked without a change or a drawn frame.
  let menuShield = null, shieldWatch = 0;
  function shieldMenus() {
    const open = enabled ? openMenus() : [];
    // A menu opened from a dialog leaves that dialog in reach.
    const behind = open.length && document.elementsFromPoint(innerWidth/2,innerHeight/2)
      .find(el=>el !== menuShield && !open.some(menu=>menu.contains(el)));
    const needed = open.length > 0 && typeof open[0].showPopover === "function" &&
      open.every(el=>el.closest(":popover-open,:modal")) &&
      !behind?.closest(DIALOG_SELECTOR);
    if (needed && !menuShield?.isConnected) {
      menuShield = document.createElement("div");
      menuShield.id = "onlyfy-menu-shield";
      menuShield.setAttribute("aria-hidden","true");
      document.body.append(menuShield);
      clearInterval(shieldWatch);
      shieldWatch = setInterval(shieldMenus,400);
    } else if (!needed && menuShield && !tapBeside) {
      clearInterval(shieldWatch);
      menuShield.remove();
      menuShield = null;
    }
  }
  function closeMenusBeside(open) {
    if (open.has(playerSongFallback)) playerSongFallback.remove();
    if (open.has(playlistPicker?.panel) && visible(playlistPicker.panel)) dismissNativePopup(playlistPicker.panel);
    // The latest first: a submenu, then the menu it came from.
    for (const [el,state] of [...positionedMenus].reverse()) {
      if (!open.has(el) || !el.isConnected || state.dismissed || !isMenu(el) || !menuVisible(el)) continue;
      const devices = el.matches(DEVICE_PICKER) && closeDevices(el);
      if (!devices) dismissNativePopup(el);
      if (!devices && menuVisible(el)) {
        state.dismissed = true;
        el.setAttribute("data-onlyfy-menu-covered","");
      }
    }
    scheduleScan();
  }
  /** A link or shortcut shows its page with nothing left open over it, also none of Spotify's own menus. */
  function closeEverythingOpen() {
    for (const {cancel} of [...confirmations.values()].reverse()) if (visible(cancel)) cancel.click();
    closeMenusBeside(new Set([...openMenus(),...positionedMenus.keys()]));
    // Dialogs, and menus that have only just opened or that the normal layout leaves alone.
    const others = [MENU_SELECTOR,OPTION_POPUP,DEVICE_PICKER,'[role="dialog"],[role="alertdialog"],[aria-modal="true"],dialog[open]'].join(",");
    for (const el of [...document.querySelectorAll(others)].reverse())
      if (el.isConnected && visible(el) && !positionedMenus.get(el)?.dismissed && !el.closest(PLAYER + "," + SEARCH_DROPDOWN)) dismissNativePopup(el);
  }
  function guardMenuTap(event) {
    if (!event.isTrusted) return;
    if (event.type === "pointerdown") {
      clearTimeout(tapBesideEnd);
      const open = openMenus(), all = new Set([...open,...positionedMenus.keys()]);
      tapBeside = open.length && event.target instanceof Element && ![...all].some(el=>el.contains(event.target)) &&
        !event.target.closest(DIALOG_SELECTOR) ? all : null;
    }
    if (!tapBeside) return;
    event.stopImmediatePropagation();
    // The rest of a scroll is the page's own.
    if (event.type === "pointercancel") { tapBeside = null; scheduleScan(); return; }
    if (["mousedown","click","contextmenu"].includes(event.type)) event.preventDefault();
    if (event.type.startsWith("touch") || event.type === "contextmenu") return;
    // Spotify closes its menu itself: for its listeners the empty page was tapped.
    const init = {bubbles:true,cancelable:true,composed:true,button:event.button,buttons:event.buttons,
      clientX:event.clientX,clientY:event.clientY};
    document.body.dispatchEvent(event.type.startsWith("pointer") ?
      new PointerEvent(event.type,{...init,pointerId:event.pointerId,pointerType:event.pointerType,isPrimary:event.isPrimary}) :
      new MouseEvent(event.type,init));
    // A long press has no click.
    if (event.type === "pointerup") tapBesideEnd = setTimeout(()=>{ tapBeside = null; scheduleScan(); },700);
    if (event.type === "click") {
      clearTimeout(tapBesideEnd);
      setTimeout(closeMenusBeside,60,tapBeside);
      tapBeside = null;
    }
  }

  /** Spotify's servers sometimes answer with a bare error text, and Spotify itself can stop with nothing but
      "Something went wrong". Both need a reload, which the app does. */
  function failedPage() {
    if (document.readyState !== "complete" || !document.body) return null;
    const status = performance.getEntriesByType?.("navigation")[0]?.responseStatus || 0;
    if (!document.querySelector("script") && (document.contentType === "text/plain" || status >= 500)) return "answer";
    if (document.querySelector('#main-view,#global-nav-bar,main,[data-testid="login-button"],input,' + PLAYER)) return null;
    const dialogs = [...document.querySelectorAll('[role="dialog"]')].filter(visible);
    const dialog = dialogs.length === 1 && dialogs[0];
    return dialog && dialog.querySelectorAll("h1").length === 1 && dialog.querySelectorAll("p").length === 1 &&
      dialog.querySelectorAll("button,a").length === 1 && dialog.querySelector("button") ? "dialog" : null;
  }

  function startupPageReady() {
    if (startupSettled) return true;
    const main = document.querySelector('#main-view main,#main-view [role="main"],#main-view,[data-testid="main-view"],main');
    const login = document.querySelector('[data-testid="login-button"],input[type="password"]');
    const home = /^\/(?:intl-[^/]+\/?)?$/.test(location.pathname);
    const contentSelector = home
      ? 'a[href*="/playlist/"],a[href*="/album/"],a[href*="/artist/"],a[href*="/track/"],[data-encore-id="card"]'
      : 'h1,h2,[role="heading"],[data-testid="tracklist-row"],[data-testid="search-input"]';
    const content = main && [...main.querySelectorAll(contentSelector + ',[data-testid="empty-state"],[data-testid="error-page"]')].find(visible);
    const busy = main?.closest('[aria-busy="true"]') || content?.closest('[aria-busy="true"],[data-testid*="skeleton" i]');
    const ready = document.readyState !== "loading" && (visible(login) || (content && !busy));
    if (!ready) {
      startupCandidate = null;
      return false;
    }
    const imagePending = !visible(login) && [...main.querySelectorAll('img:not([loading="lazy"])')].some(img=>{
      if (img.complete || !img.getAttribute("src")) return false;
      const rect = img.getBoundingClientRect();
      return rect.width && rect.height && rect.bottom>0 && rect.top<innerHeight;
    });
    // Slow artwork must not keep an otherwise ready player behind the splash.
    const anchor = visible(login) ? login : content;
    if (startupCandidate?.anchor !== anchor || startupCandidate.path !== location.pathname) {
      startupCandidate = {anchor,path:location.pathname,since:performance.now()};
      setTimeout(scheduleScan,270);
      if (imagePending) setTimeout(scheduleScan,1250);
      return false;
    }
    const age = performance.now()-startupCandidate.since;
    startupSettled = age >= (imagePending ? 1200 : 250);
    return startupSettled;
  }

  function syncPhoneMenuState() {
    const failed = failedPage();
    if (failed) {
      if (reportedPhoneState === "failed") return;
      reportedPhoneState = "failed";
      try {
        if (phonePort) phonePort.postMessage({pageFailed:failed});
        else browser.runtime.sendMessage({onlyfyPhoneFailed:failed}).catch(()=>{
          if (reportedPhoneState === "failed") reportedPhoneState = null;
          if (!document.hidden) setTimeout(scheduleScan,1000);
        });
      } catch (_) { reportedPhoneState = null; }
      return;
    }
    const pageReady = startupPageReady();
    if (!phonePort) {
      if (pageReady && reportedPhoneState !== "ready-via-background" && browser.runtime?.sendMessage) {
        reportedPhoneState = "ready-via-background";
        browser.runtime.sendMessage({onlyfyPhoneReady:true}).catch(()=>{
          if (reportedPhoneState === "ready-via-background") reportedPhoneState = null;
          if (!document.hidden) setTimeout(scheduleScan,1000);
        });
      }
      return;
    }
    const menuOpen = !!phoneMenu();
    const state = menuOpen + ":" + pageReady;
    if (state === reportedPhoneState) return;
    try {
      phonePort.postMessage({menuOpen,pageReady});
      reportedPhoneState = state;
    } catch (_) {
      phonePort = null;
    }
  }

  // OnlyFy's own words follow Spotify's language, or the one chosen in the settings. The app has the translations.
  function tr(english,part) {
    const text = Object.hasOwn(texts,english) ? texts[english] : english;
    return part === undefined ? text : text.replace("%s",()=>part);
  }
  /** A name that follows a later change of language. */
  function nameControl(el,english) {
    el.setAttribute("data-onlyfy-name",english);
    el.setAttribute("aria-label",tr(english));
  }
  function showTexts(received) {
    texts = received;
    const named = [playerSongMenu,...document.querySelectorAll("[data-onlyfy-name]")];
    for (const el of named) if (el?.hasAttribute("data-onlyfy-name")) nameControl(el,el.getAttribute("data-onlyfy-name"));
    syncSleepButton();
    coverTrigger?.control.setAttribute("aria-label",tr("Open Now Playing"));
    const settings = document.getElementById(ITEM_ID);
    if (settings) settings.textContent = tr("OnlyFy settings");
  }
  function reportLanguage(again) {
    const language = document.documentElement?.lang;
    if (!phonePort || !language || !again && language === reportedLanguage) return;
    reportedLanguage = language;
    try { phonePort.postMessage({language}); } catch (_) {}
  }

  function goToPage(path) {
    closeEverythingOpen();
    requestedHome = false;
    expandRequest = null;
    closeExpandedPlayer(false);
    dismissPlayerPanesForSearch();
    showLibrary(false);
    if (location.pathname+location.search === path) return;
    // Spotify follows the address, as with the browser's back button.
    window.history.pushState(null,"",path);
    window.dispatchEvent(new PopStateEvent("popstate",{state:null}));
  }

  function connectPhoneUi() {
    if (phonePort) return;
    try {
      phonePort = browser.runtime?.connectNative?.("onlyfy_phone") || null;
      if (!phonePort) return;
      phonePort.onMessage.addListener(message=>{
        if (typeof message?.resumeTrack === "string")
          resumeAfterReload = {track:message.resumeTrack,path:message.path,expires:Date.now()+15000};
        if (message?.openHome && !requestedHome) {
          requestedHome = true;
          phoneInteracted = false;
          closeEverythingOpen();
          expandRequest = null;
          closeExpandedPlayer(false);
          dismissPlayerPanesForSearch();
          scheduleScan();
        }
        if (typeof message?.openPage === "string") {
          searchWantedUntil = 0;
          goToPage(message.openPage);
        }
        if (message?.openSearch) openSearch();
        if (message?.openLibrary) {
          closeEverythingOpen();
          libraryWanted = true;
          scheduleScan();
        }
        if (typeof message?.phoneSurface === "boolean") {
          phoneSurface = message.phoneSurface;
          if (!phoneSurface) {
            expandRequest = null;
            closeExpandedPlayer(false);
          }
          scheduleScan();
        }
        if (message?.type === "texts") showTexts(message.texts || {});
        if (message?.type === "playerAnimation") animations = message.enabled !== false;
        if (message?.type === "theme") globalThis.onlyfyTheme?.(message);
        if (message?.type === "volume") {
          fadeLevel = Math.max(0,Math.min(1,Number(message.level)));
          if (!Number.isFinite(fadeLevel)) fadeLevel = 1;
          fadeMedia();
        }
        if (message?.type === "update") document.documentElement?.toggleAttribute("data-onlyfy-update",message.available === true);
        if (message?.type === "sleepTimer") {
          const left = Number(message.left);
          sleepTimer = {song:message.song === true,until:left > 0 ? performance.now()+left : 0};
          // The time that was used last, also before a restart.
          const last = message.last;
          if (Number.isInteger(last) && last >= 1 && last <= 1440) sleepChoice = {hours:Math.floor(last/60),minutes:last%60};
          syncSleepButton();
        }
        if (message?.type === "layout") {
          changeLayout(message.mobile === true);
        } else if (message?.type === "back") {
          // The app has gone back itself by then.
          if (message.expires && Date.now() > message.expires) return;
          const close = phoneMenu() || previousPage();
          if (message.id) phonePort?.postMessage({back:message.id,handled:!!close});
          close?.();
          scheduleScan();
        } else if (message?.type === "probe") {
          if (message.refresh) {
            reportedPhoneState = null;
            scheduleScan();
          }
          phonePort?.postMessage({pong:message.id});
        }
      });
      reportedPhoneState = null;
      reportLanguage(true);
      const connectedPort = phonePort;
      phonePort.onDisconnect.addListener(()=>{
        if (phonePort !== connectedPort) return;
        phonePort = null;
        reportedPhoneState = null;
        setTimeout(() => { if (!document.hidden) connectPhoneUi(); },1000);
      });
      syncPhoneMenuState();
    } catch (_) { phonePort = null; }
  }

  function closeSearchSuggestions() {
    if (!enabled) return;
    setTimeout(() => {
      const input = document.querySelector(SEARCH_INPUT);
      input?.closest("form")?.querySelector('[data-testid="clear-button"]')?.click();
      input?.dispatchEvent(new KeyboardEvent("keydown", {key:"Escape", code:"Escape", bubbles:true}));
      input?.blur();
    }, 0);
  }

  const PLAY_PAUSE = '[data-testid="control-button-playpause"],[data-testid="play-pause-button"]';
  const PAUSE_LABEL = /^(pause|pausar|pausa|mettre en pause|anhalten)\b/i;
  const pauses = label => PAUSE_LABEL.test(normalized(label)) || says("pause",label);
  let playbackCheck;
  let pausedAt = performance.now();
  let resumeAfterReload;

  function transportPlaying(transport) {
    return pauses(transport?.getAttribute("aria-label")) ||
      navigator.mediaSession?.playbackState === "playing" ||
      [...document.querySelectorAll("audio,video")].some(media=>!media.paused&&!media.ended&&media.readyState>=3);
  }

  function syncResumeAfterReload() {
    if (!resumeAfterReload) return;
    const {track,path,expires} = resumeAfterReload;
    if (Date.now() >= expires || location.pathname !== path) {
      resumeAfterReload = null;
      return;
    }
    if (!phoneSurface || document.hidden) return;
    const player = document.querySelector(PLAYER);
    const transport = player?.querySelector(PLAY_PAUSE);
    if (!transport || transport.disabled || transport.getAttribute("aria-disabled") === "true" ||
        songPath(currentSong(player)) !== track) return;
    resumeAfterReload = null;
    if (!transportPlaying(transport)) {
      checkPlaybackStart(transport,false);
      transport.click();
    }
  }

  function checkPlaybackStart(control,allowIdleRecovery = true) {
    clearTimeout(playbackCheck);
    const label=normalized(control.getAttribute("aria-label")||control.textContent);
    const transportTap = control.matches(PLAY_PAUSE);
    if (transportTap && pauses(label)) pausedAt = performance.now();
    if (control.disabled || control.getAttribute("aria-disabled")==="true" ||
        pauses(label)) return;
    const path = location.pathname;
    const track = transportTap && songPath(currentSong(control.closest(PLAYER)));
    const idleResume = allowIdleRecovery && phoneSurface && track && performance.now() - pausedAt >= 60_000;
    const asked = performance.now();
    const check = (retry)=>{
      if (document.hidden || location.pathname !== path) return;
      const transport = document.querySelector(PLAY_PAUSE);
      if (transportPlaying(transport)) {
        // Spotify can show that it plays while it is silent, as after a call. The app knows whether it does.
        playbackCheck = setTimeout(()=>{
          if (document.hidden || location.pathname !== path || !transportPlaying(document.querySelector(PLAY_PAUSE))) return;
          try { phonePort?.postMessage({playbackShown:true,resumeTrack:track || null,path}); } catch (_) {}
        },6000);
        return;
      }
      // It did start, and was paused since, as from the notification.
      if (soundStartedAt >= asked) return;
      if (idleResume && (!transport || !transport.closest(PLAYER) ||
          songPath(currentSong(transport.closest(PLAYER))) !== track)) return;
      if (retry && transport && !transport.disabled && transport.getAttribute("aria-disabled") !== "true") {
        transport.click();
        playbackCheck = setTimeout(()=>check(false),4000);
        return;
      }
      try {
        if (phonePort) {
          phonePort.postMessage({playbackStalled:true,resumeTrack:idleResume ? track : null,path,waited:Math.round(performance.now()-asked)});
          return;
        }
      } catch (_) {}
      browser.runtime?.sendMessage?.({onlyfyPhonePlaybackStalled:true})?.catch(()=>{});
    };
    playbackCheck = setTimeout(()=>check(idleResume),idleResume ? 2000 : 10000);
  }

  function start() {
    loadSetting();
    connectPhoneUi();
    window.addEventListener("load",scheduleScan,{once:true});
    syncSearchVisibility();
    scheduleScan();
    hideSmartShuffleNotices(document.body);
    const observer = new MutationObserver(records => {
      for (const record of records) {
        if (record.type === "characterData") hideSmartShuffleNotices(record.target.parentElement);
        for (const node of record.addedNodes) hideSmartShuffleNotices(node.nodeType===1 ? node : node.parentElement);
      }
      keepNewestMessage();
      // Take over a new menu before it is painted in its desktop place.
      // The same goes for lyrics or a queue that was just asked for.
      if (enabled && !scanQueued && (records.some(addsPopup) || shownPane !== preferredPane && performance.now() < paneInteractionUntil &&
          records.some(record => !playbackTick(record)))) scheduleScan();
      else if (location.pathname !== paneRoute || records.some(record => !playbackTick(record)))
        scheduleScan(true);
    });
    new MutationObserver(() => reportLanguage()).observe(document.documentElement,{attributes:true,attributeFilter:["lang"]});
    observer.observe(document.documentElement, {
      childList: true, subtree: true, characterData: true, attributes: true,
      attributeFilter: ["class", "style", "popover", "aria-hidden", "aria-expanded", "aria-pressed", "aria-label", "aria-busy", "title", "hidden", "role", "data-active", "data-testid", "stroke-dasharray", "stroke-dashoffset", "aria-describedby", "aria-controls", "src", "srcset", "href"]
    });
    document.addEventListener("load",event=>{
      if (expandedPlayer && event.target === coverTrigger?.image) syncPlayerCover(expandedPlayer.player);
      if (!startupSettled && event.target instanceof HTMLImageElement) scheduleScan();
    },true);
    document.addEventListener("error",event=>{
      if (!startupSettled && event.target instanceof HTMLImageElement) scheduleScan();
    },true);
    forceMaximumVolume();
    for (const type of ["pointerdown","pointerup","pointercancel","touchstart","touchend","mousedown","mouseup","click","contextmenu"])
      window.addEventListener(type,guardMenuTap,{capture:true,passive:false});
    document.addEventListener("pointerdown", event => {
      if (playerSongFallback?.isConnected && !playerSongFallback.contains(event.target) &&
          !playerMenuTrigger?.contains(event.target)) playerSongFallback.remove();
      if (!event.target.closest(MENU_SELECTOR)) accountMenu = !!event.target.closest(ACCOUNT);
      onTouch(event);
      rememberMenuTrigger(event);
    }, true);
    document.addEventListener("click", rememberMenuTrigger, true);
    const passive = {capture:true,passive:true};
    document.addEventListener("touchstart", startSwipe, passive);
    document.addEventListener("touchend", endSwipe, passive);
    document.addEventListener("touchmove", moveSwipe, passive);
    document.addEventListener("touchcancel", dropCover, passive);
    document.addEventListener("click", guardShuffleTap, true);
    function openDevices(event) {
      if (!enabled) return;
      const bar = event.target.closest?.("[data-onlyfy-remote-playback]");
      if (!bar) return;
      if (!bar.hasAttribute("data-onlyfy-connect-proxy")) {
        // Only the words are Spotify's button; the rest of the bar does the same.
        if (event.type === "click" && !event.target.closest("button,a,[role=button]"))
          (bar.querySelector(".Di786CSUVvZf8FY_rEXk") || bar.querySelector("button,[role=button]"))?.click();
        return;
      }
      if (event.type === "keydown" && !["Enter"," "].includes(event.key)) return;
      const control = document.querySelector(PLAYER)?.querySelector(CONNECT_BUTTON);
      if (control && !bar.contains(control)) { event.preventDefault(); control.click(); }
    }
    document.addEventListener("click", openDevices);
    document.addEventListener("keydown", openDevices);
    document.addEventListener("fullscreenchange", exitMobileFullscreen);
    document.addEventListener("transitionend", event => { if (event.target.closest?.(FLOAT_SELECTOR + "," + DIALOG_SELECTOR)) scheduleScan(); }, true);
    // A Gecko session may be moved from the car's virtual display back to
    // the handset without a page reload. Reapply the layout and remeasure
    // after its viewport settles rather than retaining car-sized scroll state.
    let viewportRepair;
    function repairViewport() {
      scheduleScan();
      clearTimeout(viewportRepair);
      viewportRepair=setTimeout(()=>{
        if(document.hidden)return;
        scrollOwner?.removeAttribute("data-onlyfy-scroll-owner");
        scrollOwner=null;
        lastScrollPane=null;
        apply();
        scheduleScan();
      },180);
    }
    globalThis.onlyfyRestorePhoneLayout=mobile=>{
      settingRevision++;
      enabled=mobile;
      showLibrary(false);
      dismissPlayerPanesForSearch();
      apply();
      repairViewport();
    };
    window.addEventListener("resize", repairViewport);
    const refreshVisiblePage = () => {
      if (document.hidden) return;
      connectPhoneUi();
      repairViewport();
      loadSetting();
    };
    window.addEventListener("pageshow",refreshVisiblePage);
    document.addEventListener("visibilitychange",refreshVisiblePage);
    window.visualViewport?.addEventListener("resize", repairViewport);
    window.visualViewport?.addEventListener("scroll", scheduleScan);
    document.addEventListener("focusin", event => {
      if (event.target.matches(SEARCH_INPUT)) {
        syncSearchVisibility();
        dismissPlayerPanesForSearch();
      }
    });
    for (const type of ["input", "change"]) document.addEventListener(type, event => {
      if (event.target.matches(SEARCH_INPUT)) {
        syncSearchVisibility();
        scheduleScan();
      }
    }, true);
    window.addEventListener("pointerdown", event => { if (event.isTrusted) { touched = true; left = []; exitUntil = 0; searchWantedUntil = 0; } },true);
    document.addEventListener("click", event => {
      if (event.isTrusted) resumeAfterReload = null;
      if (event.isTrusted && phoneSurface) phoneInteracted = true;
      if (opensExpandedPlayer(event.target)) {
        event.preventDefault();
        event.stopImmediatePropagation();
        requestExpandedPlayer();
        return;
      }
      if (!event.target.closest(MENU_SELECTOR)) accountMenu = !!event.target.closest(ACCOUNT);
      else if (!event.target.closest("#" + ITEM_ID)) accountMenu = false;
      if (enabled && event.isTrusted && libraryOpen) {
        const library = document.querySelector(LIBRARY);
        const toggle = library && libraryToggle(library);
        if (toggle?.contains(event.target) && !compactLibrary(toggle)) {
          event.preventDefault();
          event.stopImmediatePropagation();
          return;
        }
      }
      if (event.target.closest(PLAYER)) {
        for (const [kind, selector] of Object.entries(PLAYER_BUTTONS)) {
          const button = event.target.closest(selector);
          if (!button) continue;
          if (event.isTrusted) {
            expandRequest = null;
            paneInteractionUntil = performance.now() + 2000;
            if (!expandedPlayer && shownPane === kind && isPanelActive(button)) exitScreen();
          }
          closeExpandedPlayer(false);
          if (!enabled) break;
          preferredPane = kind;
          if (libraryOpen) showLibrary(false);
          coverPaneChange(kind,button);
          if (kind === "queue") {
            if (!isPanelActive(event.target.closest(selector))) {
              queuePrepareUntil = performance.now() + 1800;
              document.documentElement.classList.add("onlyfy-queue-preparing");
              // Flush geometry before Spotify's own click handler measures
              // the rail; leave the native event and React tree intact.
              void document.documentElement.offsetWidth;
              setTimeout(scheduleScan, 1850);
            } else {
              queuePrepareUntil = 0;
            }
          } else {
            queuePrepareUntil = 0;
            lyricsClosing = isPanelActive(event.target.closest(selector)) ||
              playerPane?.getAttribute("data-onlyfy-player-pane") === "lyrics";
            document.documentElement.classList.toggle("onlyfy-lyrics-closing", lyricsClosing);
            dismissedLyricsPane?.removeAttribute("data-onlyfy-dismissed-lyrics");
            dismissedLyricsPane = lyricsClosing && playerPane?.getAttribute("data-onlyfy-player-pane") === "lyrics" ? playerPane : null;
            dismissedLyricsPane?.setAttribute("data-onlyfy-dismissed-lyrics", "");
          }
          break;
        }
      } else {
        removePaneCover();
        if (event.isTrusted && playerPane?.contains(event.target) && !event.target.closest("a[href]")) exitScreen();
      }
      if (enabled && event.target.closest(FULLSCREEN)) {
        event.preventDefault();
        event.stopImmediatePropagation();
        return;
      }
      if (libraryOpen &&
          (event.target.closest('[data-testid="home-button"], [data-testid="search-input"], [data-testid="search-icon"]') ||
           (event.target.closest(LIBRARY) && event.target.closest("a[href]") && !event.target.closest("[data-onlyfy-library-menu]")))) {
        // Do not collapse the source rail in capture phase, before the
        // site's own navigation handler receives the click.
        setTimeout(()=>{if(libraryOpen)showLibrary(false);},0);
      }
      const menuAction = event.target.closest('a,button,[role="menuitem"]');
      if (enabled && menuAction?.closest(MENU_SELECTOR)) {
        const label = (menuAction.getAttribute("aria-label") || menuAction.textContent || "").trim();
        const href = menuAction.getAttribute("href") || "";
        if (/^(?:go to (?:artist|album|song|playlist|radio)|(?:ir para|ir ao|ir à|ver) (?:o |a )?(?:artista|álbum|album|música|playlist|rádio))/i.test(label) || says("goTo",label) ||
            /^\/(?:artist|album|track|playlist)\//.test(href)) {
          // Let Spotify process the action first; never interfere with menu events.
          setTimeout(dismissPlayerPanesForSearch, 0);
        }
      }
      const control = event.target.closest('button,[role="button"]');
      if (control?.matches('[data-testid="search-icon"]')) dismissPlayerPanesForSearch();
      if (isPlay(control) && control.closest(SEARCH_DROPDOWN)) closeSearchSuggestions();
      if(event.isTrusted&&(isPlay(control)||control?.matches(PLAY_PAUSE)))
        checkPlaybackStart(control);
      scheduleScan();
    }, true);
    window.addEventListener("onlyfy:car-library-open",()=>{
      if(!enabled)return;
      const rail=document.querySelector(LIBRARY);
      if(rail){previousLocation=location.pathname;showLibrary(true);expandLibrary(rail);scheduleScan();}
    });
    window.addEventListener("popstate", event => { closeExpandedPlayer(false); if (location.pathname !== previousLocation) showLibrary(false); if (event.isTrusted) returnedToPage(); syncSearchVisibility(); scheduleScan(); });
    document.addEventListener("keydown", event => {
      if (event.isTrusted && phoneSurface) phoneInteracted = true;
      if (["Enter"," "].includes(event.key) && opensExpandedPlayer(event.target)) {
        event.preventDefault();
        requestExpandedPlayer();
        return;
      }
      if (event.key === "Escape") {
        if (expandedPlayer && event.isTrusted && !playlistPicker && !confirmations.size && !fittedDialogs.size &&
            ![...positionedMenus.keys()].some(visible)) {
          event.preventDefault();
          closeExpandedPlayer();
          return;
        }
        // OnlyFy closes a menu with an Escape of its own, and one key press closes one thing.
        if (libraryOpen && event.isTrusted && !openMenus().length && !confirmations.size && !fittedDialogs.size) {
          showLibrary(false);
          document.getElementById(LIBRARY_BUTTON)?.focus();
        }
        setTimeout(scheduleScan, 0);
      }
    }, true);
  }

  if (document.documentElement) start();
  else document.addEventListener("DOMContentLoaded", start, {once:true});
})();


