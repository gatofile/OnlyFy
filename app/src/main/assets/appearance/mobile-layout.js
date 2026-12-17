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
  const NAV = '#global-nav-bar,[data-testid="global-nav-bar"]';
  const PLAYER = '[data-testid="now-playing-bar"]';
  let libraryOpen = false;
  let libraryControl = null;
  let libraryHeading = null;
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
    lyrics: '#lyrics-cinema,.Root__lyrics-cinema,[data-testid="lyrics-page"],[data-testid="lyrics-container"],.lyrics-lyrics-background,#main-view [style*="--lyrics-color-background"]',
    queue: '#queue-panel,[data-testid="queue-panel"],[data-testid="queue-page"],[data-testid="queue-tracklist"],.main-queue-queue'
  };
  let preferredPane = "lyrics";
  let playerPane = null;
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
  }

  function syncLibrary() {
    const nav = enabled && document.querySelector(NAV);
    const library = nav && document.querySelector(LIBRARY);
    const toggle = library ? libraryToggle(library) : null;
    // Signed-out Spotify renders a heading and has no separate collapse button.
    const heading = library && !toggle ? library.querySelector('nav h1:not([role]):not([tabindex]),h1[data-onlyfy-library-heading]') : null;
    const control = toggle || heading;
    if (heading !== libraryHeading) {
      libraryHeading?.removeAttribute("data-onlyfy-library-heading");
      libraryHeading?.removeAttribute("role");
      libraryHeading?.removeAttribute("tabindex");
      heading?.setAttribute("data-onlyfy-library-heading", "");
      heading?.setAttribute("role", "button");
      heading?.setAttribute("tabindex", "0");
      libraryHeading = heading;
    }
    if (control !== libraryControl) {
      libraryControl?.removeAttribute("data-onlyfy-library-control");
      libraryControl?.style.removeProperty("--of-library-top");
      control?.setAttribute("data-onlyfy-library-control", "");
      libraryControl = control;
    }
    if (!library || location.href !== previousLocation) {
      previousLocation = location.href;
      if (libraryOpen) showLibrary(false);
    }
    if (libraryOpen && toggle) expandLibrary(library);
    else if (control) {
      const {top, height} = nav.getBoundingClientRect();
      setPosition(control, "--of-library-top", top + height / 2);
    }
  }

  function setPosition(element, property, pixels) {
    const value = `${Math.round(pixels)}px`;
    if (element.style.getPropertyValue(property) !== value) element.style.setProperty(property, value);
  }

  function toggleLibrary(event) {
    event.preventDefault();
    event.stopImmediatePropagation();
    showLibrary(!libraryOpen);
    scheduleScan();
  }

  function libraryToggle(library) {
    // The same native header control can be called "collapse" even when
    // opening a collapsed rail. Prefer that control over create/maximize.
    const candidates = [...library.querySelectorAll(LIBRARY_TOGGLE)];
    return candidates.find(el => {
      const label = [el.getAttribute("aria-label"),el.title,el.dataset.testid].join(" ");
      return !/fullscreen|full.screen|maximi[sz]e|expand.button/i.test(label);
    }) || [...library.querySelectorAll('button,[role="button"]')].find(el => {
      if (el === libraryHeading || el.closest('[role="grid"],[data-encore-id="listRow"]')) return false;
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

  function findPlayerPane(kind, player) {
    const button = player.querySelector(PLAYER_BUTTONS[kind]);
    const pressed = button?.getAttribute("aria-pressed") ?? button?.getAttribute("aria-expanded");
    if (pressed === "false" && !(kind === "lyrics" && location.pathname === "/lyrics")) return null;
    const candidates = [...document.querySelectorAll(PLAYER_PANES[kind])];
    const id = button?.getAttribute("aria-controls");
    const controlled = id && document.getElementById(id);
    if (controlled && !controlled.matches('html,body,#main,#main-view,[data-testid="root"]')) candidates.unshift(controlled);
    if (kind === "lyrics") {
      const line = document.querySelector('#main-view [data-testid="lyrics-line"],#main-view [data-testid="lyrics-line-always-visible"]');
      if (line) candidates.push(line.parentElement);
    }
    const pane = candidates.find(el => el?.childElementCount && !el.closest('[hidden],[aria-hidden="true"]'));
    if (kind !== "queue" || !pane) return pane || null;
    // Restore the native rail around the queue so list menus and row controls work.
    return pane.closest('[data-testid="right-sidebar"],.Root__right-sidebar') ||
      pane.closest('#Desktop_PanelContainer_Id') || pane;
  }

  function syncPlayerPane() {
    const player = enabled && document.querySelector(PLAYER);
    const kinds = preferredPane === "queue" ? ["queue", "lyrics"] : ["lyrics", "queue"];
    let panel, kind;
    for (const candidate of kinds) {
      if (!player) break;
      panel = findPlayerPane(candidate, player);
      if (panel) { kind = candidate; break; }
    }
    panel ??= null;
    if (panel !== playerPane) {
      playerPane?.removeAttribute("data-onlyfy-player-pane");
      playerPane?.style.removeProperty("--of-player-pane-top");
      playerPane?.style.removeProperty("--of-player-pane-height");
      playerPane = panel || null;
    }
    document.documentElement.classList.toggle("onlyfy-player-pane-open", !!panel);
    if (panel) {
      if (panel.getAttribute("data-onlyfy-player-pane") !== kind) panel.setAttribute("data-onlyfy-player-pane", kind);
      const top = document.querySelector(NAV)?.getBoundingClientRect().bottom ?? 0;
      const bottom = player.getBoundingClientRect().top;
      setPosition(panel, "--of-player-pane-top", top);
      setPosition(panel, "--of-player-pane-height", Math.max(0, bottom - top));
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
      syncScrollOwner(syncPlayerPane());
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
      attributeFilter: ["class", "style", "aria-hidden", "aria-expanded", "aria-pressed", "aria-label", "title", "hidden", "role"]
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
      if (enabled && event.isTrusted && libraryControl?.contains(event.target)) {
        // Use Spotify's own header as the mobile Library control and keep
        // its compact/expanded state independent from the visible phone pane.
        toggleLibrary(event);
        return;
      }
      if (enabled && event.target.closest(PLAYER)) {
        for (const [kind, selector] of Object.entries(PLAYER_BUTTONS)) {
          if (!event.target.closest(selector)) continue;
          preferredPane = kind;
          if (libraryOpen) showLibrary(false);
          break;
        }
      }
      if (enabled && event.target.closest(FULLSCREEN)) {
        event.preventDefault();
        event.stopImmediatePropagation();
        return;
      }
      if (libraryOpen &&
          (event.target.closest('[data-testid="home-button"], [data-testid="search-input"], [data-testid="search-icon"]') ||
           (event.target.closest(LIBRARY) && event.target.closest("a[href]")))) {
        showLibrary(false);
      }
      scheduleScan();
    }, true);
    window.addEventListener("popstate", () => showLibrary(false));
    document.addEventListener("keydown", event => {
      if (enabled && event.target === libraryHeading && ["Enter", " "].includes(event.key)) {
        toggleLibrary(event);
        return;
      }
      if (event.key === "Escape") {
        if (libraryOpen) {
          showLibrary(false);
          libraryControl?.focus();
        }
        setTimeout(scheduleScan, 0);
      }
    }, true);
  }

  if (document.documentElement) start();
  else document.addEventListener("DOMContentLoaded", start, {once:true});
})();
