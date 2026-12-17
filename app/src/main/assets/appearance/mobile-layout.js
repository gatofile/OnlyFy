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
  let libraryOpen = false;
  let previousLocation = "";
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
    libraryOpen = open;
    document.documentElement.classList.toggle("onlyfy-library-open", open);
    document.getElementById(LIBRARY_BUTTON)?.setAttribute("aria-expanded", String(open));
  }

  function syncLibrary() {
    const button = document.getElementById(LIBRARY_BUTTON);
    const nav = enabled && document.querySelector('#global-nav-bar, [data-testid="global-nav-bar"]');
    const library = nav && document.querySelector(LIBRARY);
    if (!library) {
      button?.remove();
      if (libraryOpen) showLibrary(false);
      return;
    }
    if (location.href !== previousLocation) {
      previousLocation = location.href;
      if (libraryOpen) showLibrary(false);
    }
    // A compact desktop rail can survive a layout switch. Expand it once
    // when the user enters Library, without changing filters or sort order.
    if (libraryOpen && !library.hasAttribute("data-onlyfy-checked")) {
      const expand = library.querySelector('[data-testid="expand-library-button"],button[aria-label="Expand Your Library" i]');
      if (expand && (expand.getAttribute("aria-expanded") === "false" ||
          !library.querySelector('[role="gridcell"] a, [data-encore-id="listRow"]'))) {
        library.setAttribute("data-onlyfy-checked", "");
        expand.click();
      }
    }
    if (!libraryOpen) library.removeAttribute("data-onlyfy-checked");
    if (button && nav.contains(button)) return;
    button?.remove();
    const toggle = document.createElement("button");
    toggle.id = LIBRARY_BUTTON;
    toggle.type = "button";
    toggle.textContent = "Library";
    toggle.setAttribute("aria-expanded", String(libraryOpen));
    if (library.id) toggle.setAttribute("aria-controls", library.id);
    toggle.addEventListener("click", () => showLibrary(!libraryOpen));
    nav.appendChild(toggle);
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
      attributeFilter: ["class", "style", "aria-hidden", "role"]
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
    window.addEventListener("popstate", () => showLibrary(false));
    document.addEventListener("keydown", event => {
      if (event.key === "Escape") {
        if (libraryOpen) {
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
