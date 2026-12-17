(() => {
  "use strict";
  const KEY = "onlyfyMobileLayout";
  const ITEM_ID = "onlyfy-mobile-layout-toggle";
  const NATIVE_MODE_PROMPT = "__ONLYFY_DISPLAY_MODE__";
  const MENU_SELECTOR = '[role="menu"], [data-testid="context-menu"]';
  let enabled = false;
  let scanQueued = false;
  let accountMenu = false;
  const ACCOUNT = '[data-testid="user-widget-link"],[data-testid="user-widget-avatar"],[data-testid="user-widget-dropdown"],[data-testid="unauth-user-widget-link"],#global-nav-bar [aria-haspopup="menu"]';

  const LIBRARY = '#Desktop_LeftSidebar_Id, .Root__nav-bar, [data-testid="left-sidebar"]';
  const LIBRARY_BUTTON = "onlyfy-library";
  const NAV = '#global-nav-bar,[data-testid="global-nav-bar"]';
  const HOME = '[data-testid="home-button"]';
  const SEARCH = '[data-testid="search-input"]';
  const CREATE = '[data-testid="create-playlist-button"],[data-testid="library-create-button"],[data-testid="create-button"],button[aria-label^="Create" i],button[title^="Create" i]';
  let libraryOpen = false;
  let searchOpen = false;
  let previousLocation = "";
  let expansion = null;
  let scrollOwner = null;
  const LIBRARY_TOGGLE = [
    '[data-testid="collapse-library-button"]', '[data-testid="expand-library-button"]',
    '[data-testid="collapse-your-library"]', '[data-testid="expand-your-library"]',
    '[data-testid="collapse-library"]', '[data-testid="expand-library"]',
    'button[aria-label*="Your Library" i]', 'button[title*="Your Library" i]'
  ].join(",");
  const PLAYER = '[data-testid="now-playing-bar"]';
  const PLAYER_BUTTONS = {
    lyrics: '[data-testid="lyrics-button"],[data-testid="control-button-lyrics"],button[aria-label="Lyrics" i]',
    queue: '[data-testid="queue-button"],[data-testid="control-button-queue"],button[aria-label="Queue" i]'
  };
  const PLAYER_PANES = {
    lyrics: '#lyrics-cinema,.Root__lyrics-cinema,[data-testid="lyrics-page"],[data-testid="lyrics-container"],.lyrics-lyrics-background,.lyrics-lyricsContent-lyricsContent,#main-view [style*="--lyrics-color-background"]',
    queue: '#queue-panel,[data-testid="queue-panel"],[data-testid="queue-page"],[data-testid="queue-tracklist"],.main-queue-queue'
  };
  let player = null;
  let playerOpen = false;
  let playerPane = null;
  let paneElement = null;
  let paneStatusTimer = 0;
  let paneTimedOut = false;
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

  // Floating menus may be anchored to either edge or positioned by a
  // translated ancestor. Correct only the residual offset after CSS sizing.
  const positionedMenus = new Set();
  function fitMenus() {
    for (const el of positionedMenus) {
      if (enabled && el.isConnected && visible(el)) continue;
      el.style.removeProperty("--of-menu-x");
      el.style.removeProperty("--of-menu-y");
      positionedMenus.delete(el);
    }
    if (!enabled) return;
    const width = document.documentElement.clientWidth;
    const height = document.documentElement.clientHeight;
    for (const el of document.querySelectorAll(MENU_SELECTOR)) {
      if (el.parentElement?.closest(MENU_SELECTOR) || !visible(el)) continue;
      const rect = el.getBoundingClientRect();
      for (const [axis, start, end, size] of [
        ["x", rect.left, rect.right, width], ["y", rect.top, rect.bottom, height]
      ]) {
        const key = "--of-menu-" + axis;
        const old = parseFloat(el.style.getPropertyValue(key)) || 0;
        const shift = Math.round(Math.max(8 - start + old, Math.min(0, size - 8 - end + old)));
        if (shift !== old) {
          el.style.setProperty(key, shift + "px");
          positionedMenus.add(el);
        }
      }
    }
  }

  function showLibrary(open) {
    if (libraryOpen !== open) expansion = null;
    libraryOpen = open;
    document.documentElement.classList.toggle("onlyfy-library-open", open);
    setExpanded(document.getElementById(LIBRARY_BUTTON), open);
  }

  function setExpanded(button, open) {
    if (button && button.getAttribute("aria-expanded") !== String(open))
      button.setAttribute("aria-expanded", String(open));
  }

  function setHidden(element, hidden) {
    if (element.hidden !== hidden) element.hidden = hidden;
  }

  function showSearch(open) {
    searchOpen = open;
    document.documentElement.classList.toggle("onlyfy-search-open", open);
  }

  function makeButton(id, label, symbol, action) {
    const button = document.createElement("button");
    button.type = "button";
    button.id = id;
    const icon = document.createElement("span");
    icon.className = "onlyfy-icon";
    icon.setAttribute("aria-hidden", "true");
    icon.textContent = symbol;
    const text = document.createElement("span");
    text.textContent = label;
    button.append(icon, text);
    button.addEventListener("click", action);
    return button;
  }

  function syncLibrary() {
    let mobileNav = document.getElementById("onlyfy-navigation");
    const nav = enabled && document.querySelector(NAV);
    const library = nav && document.querySelector(LIBRARY);
    if (!nav) {
      mobileNav?.remove();
      showLibrary(false);
      showSearch(false);
      return;
    }
    if (location.href !== previousLocation) {
      previousLocation = location.href;
      if (libraryOpen) showLibrary(false);
      if (!location.pathname.startsWith("/search") && !document.activeElement?.matches(SEARCH)) showSearch(false);
    }
    if (libraryOpen && library) expandLibrary(library);
    const host = nav.parentElement;
    if (mobileNav?.parentElement !== host) {
      mobileNav?.remove();
      mobileNav = document.createElement("nav");
      mobileNav.id = "onlyfy-navigation";
      mobileNav.setAttribute("aria-label", "OnlyFy navigation");
      mobileNav.append(
        makeButton("onlyfy-home", "Home", "⌂", () => {
          showLibrary(false);
          showSearch(false);
          document.querySelector(NAV)?.querySelector(HOME)?.click();
          scheduleScan();
        }),
        makeButton("onlyfy-search", "Search", "", () => {
          showLibrary(false);
          showSearch(true);
          const currentNav = document.querySelector(NAV);
          currentNav?.querySelector('[data-testid="search-icon"]')?.closest('button')?.click();
          currentNav?.querySelector(SEARCH)?.focus();
          scheduleScan();
        }),
        makeButton(LIBRARY_BUTTON, "Library", "", () => {
          showSearch(false);
          showLibrary(!libraryOpen);
          scheduleScan();
        }),
        makeButton("onlyfy-create", "Create", "+", () => {
          showSearch(false);
          showLibrary(true);
          const currentLibrary = document.querySelector(LIBRARY);
          if (currentLibrary) expandLibrary(currentLibrary);
          requestAnimationFrame(() => currentLibrary?.querySelector(CREATE)?.click());
        })
      );
      host.appendChild(mobileNav);
    }
    const searching = !libraryOpen && (searchOpen || location.pathname.startsWith("/search"));
    const active = libraryOpen ? LIBRARY_BUTTON : searching ? "onlyfy-search" : "onlyfy-home";
    mobileNav.querySelectorAll("button").forEach(button => {
      if (button.id === active) button.setAttribute("aria-current", "page");
      else button.removeAttribute("aria-current");
    });
    const toggle = mobileNav.querySelector(`#${LIBRARY_BUTTON}`);
    setHidden(toggle, !library);
    setExpanded(toggle, libraryOpen);
    if (library?.id) toggle.setAttribute("aria-controls", library.id);
    setHidden(mobileNav.querySelector("#onlyfy-search"), !nav.querySelector(SEARCH));
    setHidden(mobileNav.querySelector("#onlyfy-create"), !library?.querySelector(CREATE));
  }

  function libraryToggle(library) {
    // The same native header control can be called "collapse" even when
    // opening a collapsed rail. Prefer that control over create/maximize.
    const candidates = [...library.querySelectorAll(LIBRARY_TOGGLE)];
    return candidates.find(el => {
      const label = [el.getAttribute("aria-label"),el.title,el.dataset.testid].join(" ");
      return !/fullscreen|full.screen|maximi[sz]e|expand.button/i.test(label);
    }) || [...library.querySelectorAll('button')].find(el => {
      if (el.closest('[role="grid"],[data-encore-id="listRow"]')) return false;
      const label = [el.getAttribute("aria-label"),el.title].join(" ");
      return /(?:expand|collapse) (?:your )?library/i.test(label);
    });
  }

  function compactLibrary(toggle) {
    if (!toggle) return false;
    const label = [toggle.getAttribute("aria-label"),toggle.title].join(" ");
    if (/(?:collapse|close|shrink) (?:your )?library/i.test(label) ||
        toggle.getAttribute("aria-expanded") === "true") return false;
    if (/(?:expand|open) (?:your )?library/i.test(label) ||
        toggle.getAttribute("aria-expanded") === "false") return true;
    // Localized labels and shared test IDs: the compact header has only
    // an icon. Expanded headers have actual visible text.
    const walker = document.createTreeWalker(toggle, NodeFilter.SHOW_TEXT);
    while (walker.nextNode()) {
      if (!walker.currentNode.textContent.trim()) continue;
      const range = document.createRange();
      range.selectNodeContents(walker.currentNode);
      const rect = range.getBoundingClientRect();
      if (rect.width >= 12 && rect.height >= 8 && visible(walker.currentNode.parentElement))
        return false;
    }
    return true;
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

  function nativePlayerPane(kind) {
    const button = player?.bar.querySelector(PLAYER_BUTTONS[kind]);
    const controlledId = button?.getAttribute("aria-controls");
    const candidates = [...document.querySelectorAll(PLAYER_PANES[kind])];
    if (controlledId) candidates.unshift(document.getElementById(controlledId));
    if (kind === "lyrics") {
      const line = document.querySelector('#main-view [data-testid="lyrics-line"],#main-view [data-testid="lyrics-line-always-visible"]');
      if (line) candidates.push(line.parentElement);
    }
    const panel = candidates.find(el => el?.childElementCount && !el.closest('[hidden],[aria-hidden="true"]'));
    if (!panel) return null;
    // The desktop queue is often nested inside a rail that mobile CSS hides.
    return kind === "queue" ? panel.closest('[data-testid="right-sidebar"],.Root__right-sidebar,#Desktop_PanelContainer_Id') || panel : panel;
  }

  function setPlayerPane(kind) {
    if (kind === playerPane) return;
    const before = playerPane;
    if (before) {
      const old = player?.bar.querySelector(PLAYER_BUTTONS[before]);
      const pressed = old?.getAttribute("aria-pressed") ?? old?.getAttribute("aria-expanded");
      if (pressed === "true" || (pressed === null && nativePlayerPane(before))) old.click();
    }
    playerPane = kind;
    clearTimeout(paneStatusTimer);
    paneTimedOut = false;
    if (kind) {
      const button = player?.bar.querySelector(PLAYER_BUTTONS[kind]);
      const pressed = button?.getAttribute("aria-pressed") ?? button?.getAttribute("aria-expanded");
      if (button && pressed !== "true" && (pressed === "false" || !nativePlayerPane(kind))) button.click();
      paneStatusTimer = setTimeout(() => { paneTimedOut = true; scheduleScan(); }, 3500);
    }
    scheduleScan();
  }

  function showPlayer(open) {
    playerOpen = open;
    if (!open) setPlayerPane(null);
    document.documentElement.classList.toggle("onlyfy-player-open", open);
    scheduleScan();
  }

  function mountPlayer(bar, row) {
    const header = document.createElement("div");
    header.id = "onlyfy-player-header";
    const title = document.createElement("h2");
    title.textContent = "Now Playing";
    const close = makeButton("onlyfy-minimize", "Minimize player", "⌄", () => {
      showPlayer(false);
      player?.open.focus();
    });
    const cover = document.createElement("img");
    cover.alt = "";
    cover.id = "onlyfy-player-cover";
    header.append(close, title, cover);

    const actions = document.createElement("div");
    actions.id = "onlyfy-player-actions";
    const open = makeButton("onlyfy-expand", "Open Now Playing", "⌃", () => showPlayer(true));
    const paneButtons = Object.fromEntries(Object.keys(PLAYER_BUTTONS).map(kind => [kind,
      makeButton(`onlyfy-${kind}`, kind === "lyrics" ? "Lyrics" : "Queue", kind === "lyrics" ? "♪" : "≡", () => {
        showPlayer(true);
        setPlayerPane(playerPane === kind ? null : kind);
      })
    ]));
    actions.append(open, ...Object.values(paneButtons));
    const status = document.createElement("div");
    status.id = "onlyfy-player-status";
    status.setAttribute("role", "status");
    status.hidden = true;
    row.setAttribute("data-onlyfy-transport", "");
    bar.prepend(header);
    bar.append(actions, status);
    return {bar, row, header, actions, cover, open, paneButtons, status};
  }

  function syncPlayer() {
    const bar = enabled && document.querySelector(PLAYER);
    const row = bar && bar.querySelector('[data-testid="player-controls"]')?.parentElement?.parentElement;
    if (player && player.row !== row) {
      player.row.removeAttribute("data-onlyfy-transport");
      player.header.remove();
      player.actions.remove();
      player.status.remove();
      showPlayer(false);
      player = null;
    }
    if (!player && row) player = mountPlayer(bar, row);
    if (player) {
      const art = bar.querySelector('[data-testid="now-playing-widget"] img,[data-testid="cover-art-image"] img,img[data-testid="cover-art-image"]');
      const src = art?.currentSrc || art?.getAttribute("src") || "";
      if (src && player.cover.getAttribute("src") !== src) player.cover.src = src;
      setHidden(player.cover, !src);
      for (const [kind, button] of Object.entries(player.paneButtons)) {
        setHidden(button, !bar.querySelector(PLAYER_BUTTONS[kind]));
        setExpanded(button, playerPane === kind);
      }
    }
    const panel = playerOpen && playerPane && nativePlayerPane(playerPane) || null;
    if (paneElement !== panel) {
      paneElement?.removeAttribute("data-onlyfy-player-pane");
      paneElement = panel;
    }
    if (panel && panel.getAttribute("data-onlyfy-player-pane") !== playerPane)
      panel.setAttribute("data-onlyfy-player-pane", playerPane);
    const root = document.documentElement;
    if (playerOpen && playerPane) root.dataset.onlyfyPlayerMode = playerPane;
    else delete root.dataset.onlyfyPlayerMode;
    if (player) {
      setHidden(player.status, !playerOpen || !playerPane || !!panel);
      const label = playerPane === "lyrics" ? "Lyrics" : "Queue";
      const message = player.status.hidden ? "" : paneTimedOut ? `${label} unavailable for this playback.` : `Loading ${label.toLowerCase()}…`;
      if (player.status.textContent !== message) player.status.textContent = message;
    }
    return panel;
  }

  function syncScrollOwner(playerPanel) {
    const pane = enabled && (playerOpen ? playerPanel :
      libraryOpen ? document.querySelector(LIBRARY) : document.querySelector("#main-view"));
    let owner = null;
    if (pane && visible(pane)) {
      // Keep Spotify's scroll node for virtual lists and sticky headings.
      // Select one scrollbar for the active pane, not a second outer bar.
      const native = pane.querySelector('.main-view-container__scroll-node-child')?.parentElement;
      const scrollable = el => el && el.clientHeight > 0 && el.scrollHeight > el.clientHeight + 2 &&
        /^(auto|scroll|overlay)$/.test(getComputedStyle(el).overflowY) && visible(el);
      if (scrollable(native)) owner = native;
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
    if (scrollOwner !== owner) {
      scrollOwner?.removeAttribute("data-onlyfy-scroll-owner");
      owner?.setAttribute("data-onlyfy-scroll-owner", "");
      scrollOwner = owner;
    }
  }

  // Gecko's mobile viewport still defaults to desktop width on pages without
  // a device-width viewport. Restore the site's original value on switch-off.
  let viewport, originalViewport;
  function syncViewport() {
    if (!document.head) return;
    if (enabled) {
      if (!viewport?.isConnected) {
        viewport = document.head.querySelector('meta[name="viewport"]');
        originalViewport = viewport?.getAttribute("content");
        if (!viewport) {
          viewport = document.createElement("meta");
          viewport.name = "viewport";
          document.head.appendChild(viewport);
        }
      }
      if (!/width\s*=\s*device-width/i.test(viewport.content))
        viewport.content = "width=device-width, initial-scale=1";
    } else if (viewport) {
      if (originalViewport === undefined) viewport.remove();
      else if (originalViewport === null) viewport.removeAttribute("content");
      else viewport.content = originalViewport;
      viewport = null;
    }
  }

  function apply() {
    document.documentElement?.classList.toggle("onlyfy-mobile-layout", enabled);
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

  function loadSetting() {
    try {
      browser.storage.local.get(KEY).then(result => {
        enabled = result[KEY] === true;
        apply();
        syncToggle();
        requestNativeMode();
      }).catch(apply);
    } catch (_) { apply(); }
  }

  const watchedMedia = new WeakSet();
  function forceMaximumVolume() {
    document.querySelectorAll("audio, video").forEach(media => {
      if (!watchedMedia.has(media)) {
        watchedMedia.add(media);
        media.addEventListener("volumechange", () => {
          if (media.volume !== 1) media.volume = 1;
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

  function syncToggle() {
    document.querySelectorAll("#" + ITEM_ID).forEach(item => {
      item.setAttribute("aria-checked", String(enabled));
      const state = item.querySelector(".onlyfy-toggle-state");
      const value = enabled ? "On" : "Off";
      if (state && state.textContent !== value) state.textContent = value;
    });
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
    if (item) {
      syncToggle();
      return;
    }

    item = document.createElement("button");
    item.id = ITEM_ID;
    item.type = "button";
    item.setAttribute("role", "menuitemcheckbox");
    item.style.cssText = "display:flex;align-items:center;justify-content:space-between;gap:20px;width:100%;min-height:48px;padding:12px 16px;border:0;border-radius:4px;background:transparent;color:inherit;font:inherit;text-align:left;cursor:pointer;";
    const label = document.createElement("span");
    label.textContent = "Mobile layout";
    const state = document.createElement("span");
    state.className = "onlyfy-toggle-state";
    state.setAttribute("aria-hidden", "true");
    item.append(label, state);
    item.addEventListener("pointerenter", () => { item.style.background = "rgba(255,255,255,.12)"; });
    item.addEventListener("pointerleave", () => { item.style.background = "transparent"; });
    item.addEventListener("click", async event => {
      event.preventDefault();
      event.stopPropagation();
      enabled = !enabled;
      apply();
      syncToggle();
      // Changing Gecko's viewport reloads the document. Save before requesting it.
      try { await browser.storage.local.set({[KEY]: enabled}); } catch (_) {}
      requestNativeMode();
    });
    menu.appendChild(item);
    syncToggle();
  }

  function scheduleScan() {
    if (scanQueued) return;
    scanQueued = true;
    requestAnimationFrame(() => {
      scanQueued = false;
      syncViewport();
      syncLibrary();
      syncScrollOwner(syncPlayer());
      addToActiveMenu();
      fitMenus();
      restoreTitles();
      forceMaximumVolume();
    });
  }

  function start() {
    loadSetting();
    scheduleScan();
    const observer = new MutationObserver(scheduleScan);
    observer.observe(document.documentElement, {
      childList: true, subtree: true, attributes: true,
      attributeFilter: ["class", "style", "aria-hidden", "aria-expanded", "aria-pressed", "aria-label", "title", "hidden", "role", "src"]
    });
    forceMaximumVolume();
    document.addEventListener("pointerdown", event => {
      if (!event.target.closest(MENU_SELECTOR)) accountMenu = !!event.target.closest(ACCOUNT);
      onTouch(event);
    }, true);
    document.addEventListener("fullscreenchange", exitMobileFullscreen);
    window.addEventListener("resize", scheduleScan);
    document.addEventListener("click", event => {
      if (!event.target.closest(MENU_SELECTOR)) accountMenu = !!event.target.closest(ACCOUNT);
      else if (!event.target.closest("#" + ITEM_ID)) accountMenu = false;
      if (enabled && event.isTrusted && libraryOpen) {
        const library = document.querySelector(LIBRARY);
        const toggle = library && libraryToggle(library);
        if (toggle?.contains(event.target) && !compactLibrary(toggle)) {
          // A phone has no useful icon-only rail. The top Library button
          // closes the panel, so leave the native expanded header in place.
          event.preventDefault();
          event.stopImmediatePropagation();
          return;
        }
      }
      if (enabled && player && !playerOpen &&
          event.target.closest('[data-testid="now-playing-widget"]') && !event.target.closest('button')) {
        event.preventDefault();
        event.stopImmediatePropagation();
        showPlayer(true);
        return;
      }
      if (enabled && playerOpen && paneElement?.contains(event.target) &&
          event.target.closest('[data-testid="queue-close-button"],button[aria-label="Close Queue" i],button[aria-label="Close Lyrics" i]')) {
        // Let Spotify dismiss its own panel before clearing the phone sheet.
        setTimeout(() => { setPlayerPane(null); }, 0);
      }
      if (enabled && event.target.closest(FULLSCREEN)) {
        event.preventDefault();
        event.stopImmediatePropagation();
        return;
      }
      if (libraryOpen && !event.target.closest("#" + LIBRARY_BUTTON) &&
          (event.target.closest('[data-testid="home-button"], [data-testid="search-input"], [data-testid="search-icon"]') ||
           (event.target.closest(LIBRARY) && event.target.closest("a[href]")))) {
        showLibrary(false);
      }
      scheduleScan();
    }, true);
    window.addEventListener("popstate", () => {
      showLibrary(false);
      showSearch(false);
      scheduleScan();
    });
    document.addEventListener("keydown", event => {
      if (event.key === "Escape") {
        if (playerOpen) {
          if (playerPane) setPlayerPane(null);
          else showPlayer(false);
        } else if (libraryOpen) {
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
