(() => {
  "use strict";
  const KEY = "onlyfyMobileLayout";
  const ITEM_ID = "onlyfy-mobile-layout-toggle";
  const VERSION_ID = "onlyfy-app-version";
  const APP_VERSION = "1.3.1.03";
  const NATIVE_MODE_PROMPT = "__ONLYFY_DISPLAY_MODE__";
  const MENU_SELECTOR = '[role="menu"], [data-testid="context-menu"]';
  let enabled = false;
  let scanQueued = false;
  let searchDismissQueued = false;
  let accountMenu = false;
  const ACCOUNT = '[data-testid="user-widget-link"],[data-testid="user-widget-avatar"],[data-testid="user-widget-dropdown"],[data-testid="unauth-user-widget-link"],#global-nav-bar [aria-haspopup="menu"]';

  const LIBRARY = '#Desktop_LeftSidebar_Id, .Root__nav-bar, [data-testid="left-sidebar"]';
  const LIBRARY_BUTTON = "onlyfy-library";
  const NAV = '#global-nav-bar,[data-testid="global-nav-bar"]';
  const PLAYER = '[data-testid="now-playing-bar"]';
  const SEARCH_INPUT = '[data-testid="search-input"]';
  const SEARCH_DROPDOWN = '#search-dropdown,[data-testid="search-dropdown"]';
  const SEARCH_TRACK = '#main-view [data-testid="tracklist-row"]';
  const SEARCH_PLAY = '[data-testid="play-button"],[data-testid="play-track-button"],button[aria-label^="Play " i],button[aria-label^="Reproduzir " i]';
  const CONNECT_BAR = '[data-testid="connect-bar"],.Root__connect-bar,.main-connectBar-connectBar';
  let libraryOpen = false;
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
    lyrics: '[data-testid="lyrics-button"],[data-testid="control-button-lyrics"],button[aria-label="Lyrics" i]',
    queue: '[data-testid="queue-button"],[data-testid="control-button-queue"],button[aria-label="Queue" i]'
  };
  const PLAYER_PANES = {
    lyrics: '[style*="--lyrics-color-background"],[data-testid="lyrics-page"],[data-testid="lyrics-container"],.lyrics-lyrics-background,#lyrics-cinema,.Root__lyrics-cinema',
    queue: '#queue-panel,[data-testid="queue-panel"],[data-testid="queue-page"],[data-testid="queue-tracklist"],.main-queue-queue'
  };
  let preferredPane = "lyrics";
  let queuePrepareUntil = 0;
  let queueGridHost = null;
  let queuePath = [];
  let lyricsClosing = false;
  let dismissedLyricsPane = null;
  let playerPane = null;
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
    const button = document.getElementById(LIBRARY_BUTTON);
    if (button && button.getAttribute("aria-expanded") !== String(open))
      button.setAttribute("aria-expanded", String(open));
  }

  function syncLibrary() {
    const button = document.getElementById(LIBRARY_BUTTON);
    const nav = enabled && document.querySelector(NAV);
    const library = nav && document.querySelector(LIBRARY);
    if (!library || location.pathname !== previousLocation) {
      previousLocation = location.pathname;
      if (libraryOpen) showLibrary(false);
    }
    if (!library) {
      button?.remove();
      return;
    }
    if (libraryOpen) expandLibrary(library);
    if (button && nav.contains(button)) return;
    button?.remove();
    const shortcut = document.createElement("button");
    shortcut.type = "button";
    shortcut.id = LIBRARY_BUTTON;
    shortcut.textContent = "Library";
    shortcut.setAttribute("aria-expanded", String(libraryOpen));
    if (library.id) shortcut.setAttribute("aria-controls", library.id);
    shortcut.addEventListener("click", () => {
      showLibrary(!libraryOpen);
      scheduleScan();
    });
    nav.appendChild(shortcut);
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
        /^(queue|play queue|fila de reprodução|fila)$/i.test(el.textContent.trim()) &&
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
      const line = layout.querySelector('[data-testid="lyrics-line"],[data-testid="lyrics-line-always-visible"]');
      if (line) candidates.push(line.parentElement);
    }
    return candidates.find(available) || null;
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
    if (panel !== playerPane) {
      playerPane?.removeAttribute("data-onlyfy-player-pane");
      playerPane = panel;
    }
    if (panel && panel.getAttribute("data-onlyfy-player-pane") !== kind)
      panel.setAttribute("data-onlyfy-player-pane", kind);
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
    document.documentElement.classList.toggle("onlyfy-player-pane-open", !!panel);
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

  function syncScrollOwner(panel) {
    const pane = enabled && (libraryOpen ? document.querySelector(LIBRARY) :
      panel || document.querySelector("#main-view"));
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
    document.querySelectorAll("#" + VERSION_ID).forEach(version => {
      if (version.parentElement !== menu) version.remove();
    });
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
    menu.querySelector("#" + VERSION_ID)?.remove();
    const version = document.createElement("div");
    version.id = VERSION_ID;
    version.style.cssText = "padding:8px 16px;font-size:12px;color:var(--text-subdued,#b3b3b3);";
    version.textContent = "OnlyFy " + APP_VERSION;
    item.after(version);
    syncToggle();
  }

  function scheduleScan() {
    if (scanQueued) return;
    scanQueued = true;
    requestAnimationFrame(() => {
      scanQueued = false;
      syncViewport();
      syncLibrary();
      syncSearch();
      if (enabled) for (const bar of document.querySelectorAll(CONNECT_BAR))
        bar.toggleAttribute("data-onlyfy-remote-playback", !!bar.textContent.trim());
      syncScrollOwner(syncPlayerPane());
      addToActiveMenu();
      fitMenus();
      restoreTitles();
      forceMaximumVolume();
    });
  }

  function isSearchPage() {
    return /^\/search(?:\/|$)/.test(location.pathname);
  }

  function syncSearch() {
    const root = document.documentElement;
    const searchPage = enabled && isSearchPage();
    if (searchPage && !root.classList.contains("onlyfy-search-page")) dismissPlayerPanesForSearch();
    root.classList.toggle("onlyfy-search-page", searchPage);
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
      const player = document.querySelector(P…1956 tokens truncated…ettings.VIEWPORT_MODE_DESKTOP).build());
        session.setMediaSessionDelegate(new org.mozilla.geckoview.MediaSession.Delegate() {
            @Override public void onActivated(GeckoSession s, org.mozilla.geckoview.MediaSession m) { media = m; }
            @Override public void onDeactivated(GeckoSession s, org.mozilla.geckoview.MediaSession m) {
                playing = false; media = null; if (playback != null) playback.stop();
                PlaybackService.ended();
                MainActivity current = activity.get(); if (current != null) ui.post(current::updateMiniPlayer);
                session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT);
            }
            @Override public void onPlay(GeckoSession s, org.mozilla.geckoview.MediaSession m) {
                if (closing) return;
                media = m; playing = true; positionUpdatedAt = SystemClock.elapsedRealtime();
                PlaybackService.playing(FyApp.this);
                session.setPriorityHint(GeckoSession.PRIORITY_HIGH);
                MainActivity current = activity.get();
                if (current != null) { ui.post(current::updateMiniPlayer); ui.post(current::showSpotifyConflictWarning); }
            }
            @Override public void onPause(GeckoSession s, org.mozilla.geckoview.MediaSession m) {
                position = currentPosition(); positionUpdatedAt = SystemClock.elapsedRealtime();
                playing = false; if (playback != null) playback.pause();
                PlaybackService.refresh();
                MainActivity current = activity.get(); if (current != null) ui.post(current::updateMiniPlayer);
                session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT);
            }
            @Override public void onStop(GeckoSession s, org.mozilla.geckoview.MediaSession m) {
                playing = false; if (playback != null) playback.stop();
                PlaybackService.ended();
                MainActivity current = activity.get(); if (current != null) ui.post(current::updateMiniPlayer);
                session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT);
            }
            @Override public void onMetadata(GeckoSession s, org.mozilla.geckoview.MediaSession m, org.mozilla.geckoview.MediaSession.Metadata data) {
                String nextTitle = data.title == null ? "Spotify" : data.title;
                if (!title.equals(nextTitle)) artwork = null;
                title = nextTitle;
                artist = data.artist == null ? "" : data.artist;
                PlaybackService.refresh();
                MainActivity current = activity.get(); if (current != null) ui.post(current::updateMiniPlayer);
                long request = ++artworkGeneration;
                if (data.artwork != null) data.artwork.getBitmap(384).accept(bitmap -> ui.post(() -> {
                    if (!closing && request == artworkGeneration) { artwork = bitmap; PlaybackService.refresh(); }
                }), error -> { /* Metadata and controls still work without artwork. */ });
            }
            @Override public void onPositionState(GeckoSession s, org.mozilla.geckoview.MediaSession m, org.mozilla.geckoview.MediaSession.PositionState state) {
                position = Double.isFinite(state.position) ? Math.max(0, state.position) : 0;
                duration = state.duration;
                playbackRate = Double.isFinite(state.playbackRate) && state.playbackRate > 0 ? state.playbackRate : 1;
                positionUpdatedAt = SystemClock.elapsedRealtime();
                PlaybackService.refresh();
            }
            @Override public void onFeatures(GeckoSession s, org.mozilla.geckoview.MediaSession m, long features) {
                mediaFeatures = features; PlaybackService.refresh();
            }
        });
        session.open(runtime);
        session.setPriorityHint(GeckoSession.PRIORITY_HIGH);
        installExtensions();
    }

    void installExtensions() {
        if (loading) return;
        error = null; loading = true; pending = 2;
        runtime.getWebExtensionController().list().accept(installed -> ui.post(() -> useInstalled(installed)),
            exception -> ui.post(() -> useInstalled(java.util.Collections.emptyList())));
    }

    private void useInstalled(List<WebExtension> installed) {
        reuseOrInstall(installed, "ublock", "uBlock0@raymondhill.net", "1.76.0");
        reuseOrInstall(installed, "appearance", "appearance@onlyfy.app", "1.3.1.3");
    }

    private void reuseOrInstall(List<WebExtension> installed, String folder, String id, String version) {
        for (WebExtension extension : installed) {
            if (id.equals(extension.id) && extension.metaData != null &&
                version.equals(extension.metaData.version) && extension.metaData.disabledFlags == 0) {
                register(folder, extension);
                return;
            }
        }
        install(folder, id);
    }

    private void register(String folder, WebExtension extension) {
        if (closing) return;
        extensions.put(folder, extension);
        Log.i("OnlyFy", "Started extension: " + folder +
                (extension.metaData == null ? "" : " " + extension.metaData.version));
        extension.setTabDelegate(new WebExtension.TabDelegate() {});
        startPageWhenProtected();
        completeInstall();
    }

    private void startPageWhenProtected() {
        if (!navigationStarted && error == null && extensions.containsKey("ublock") && extensions.containsKey("appearance")) {
            navigationStarted = true;
            runtime.getWebExtensionController().setTabActive(session, true);
            session.loadUri("https://open.spotify.com/");
        }
    }

    private void install(String folder, String id) {
        runtime.getWebExtensionController().ensureBuiltIn("resource://android/assets/" + folder + "/", id).accept(extension -> ui.post(() -> {
            register(folder, extension);
        }), exception -> ui.post(() -> {
            Log.e("OnlyFy", "Extension installation failed: " + folder, exception);
            error = "Could not start " + folder + ". Tap Retry to try again.";
            completeInstall();
        }));
    }

    private void completeInstall() {
        if (closing) return;
        if (--pending > 0) return;
        loading = false;
        if (error == null) {
            ready = true;
            startPageWhenProtected();
        }
        MainActivity a = activity.get(); if (a != null) a.showStartupState();
    }

    void holdPlaybackFocus() {
        if (closing || !playing) return;
        if (playback == null) playback = new PlaybackController(this);
        playback.play();
    }

    double currentPosition() {
        double value = position + (playing ? (SystemClock.elapsedRealtime() - positionUpdatedAt) * playbackRate / 1000.0 : 0);
        return Double.isFinite(duration) && duration > 0 ? Math.min(duration, value) : value;
    }

    void closeApp() {
        if (closing) return;
        closing = true;
        playing = false;
        if (media != null) media.stop();
        if (playback != null) { playback.dispose(); playback = null; }
        stopService(new Intent(this, TaskLifecycleService.class));
        stopService(new Intent(this, PlaybackService.class));
        if (runtime == null) { android.os.Process.killProcess(android.os.Process.myPid()); return; }
        runtime.setDelegate(new GeckoRuntime.Delegate() {
            @Override public void onShutdown() {
                android.os.Process.killProcess(android.os.Process.myPid());
            }
        });
        session.close();
        runtime.shutdown();
        ui.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 5_000L);
    }
}
