(() => {
  "use strict";
  const KEY = "onlyfyMobileLayout";
  const ITEM_ID = "onlyfy-mobile-layout-toggle";
  let enabled = false;

  function apply() {
    if (document.documentElement) {
      document.documentElement.classList.toggle("onlyfy-mobile-layout", enabled);
    }
  }

  function loadSetting() {
    try {
      browser.storage.local.get(KEY).then(result => {
        enabled = result[KEY] === true;
        apply();
      }).catch(apply);
    } catch (_) { apply(); }
  }

  function visible(element) {
    if (!element || !element.isConnected) return false;
    const rect = element.getBoundingClientRect();
    return rect.width > 0 && rect.height > 0;
  }

  function addToMenu(menu) {
    if (!visible(menu) || menu.querySelector("#" + ITEM_ID)) return;
    const item = document.createElement("button");
    item.id = ITEM_ID;
    item.type = "button";
    item.setAttribute("role", "menuitemcheckbox");
    item.setAttribute("aria-checked", String(enabled));
    item.style.cssText = "display:flex;align-items:center;justify-content:space-between;gap:24px;width:100%;min-height:44px;padding:10px 16px;border:0;border-radius:4px;background:transparent;color:inherit;font:inherit;text-align:left;cursor:pointer;";
    const label = document.createElement("span");
    label.textContent = "Mobile layout";
    const state = document.createElement("span");
    state.className = "onlyfy-toggle-state";
    state.textContent = enabled ? "On" : "Off";
    state.setAttribute("aria-hidden", "true");
    item.append(label, state);
    item.addEventListener("mouseenter", () => item.style.background = "rgba(255,255,255,.12)");
    item.addEventListener("mouseleave", () => item.style.background = "transparent");
    item.addEventListener("click", event => {
      event.preventDefault();
      event.stopPropagation();
      enabled = !enabled;
      apply();
      item.setAttribute("aria-checked", String(enabled));
      state.textContent = enabled ? "On" : "Off";
      try { browser.storage.local.set({[KEY]: enabled}); } catch (_) {}
    });
    menu.appendChild(item);
  }

  function scanMenus() {
    const menus = document.querySelectorAll(
      '[role="menu"], [data-testid*="context-menu"], [data-testid*="menu"], [role="dialog"]'
    );
    menus.forEach(addToMenu);
  }

  function start() {
    loadSetting();
    scanMenus();
    const observer = new MutationObserver(scanMenus);
    observer.observe(document.documentElement, {childList:true, subtree:true, attributes:true, attributeFilter:["class","style","aria-hidden"]});
    document.addEventListener("click", () => setTimeout(scanMenus, 0), true);
  }

  if (document.documentElement) start();
  else document.addEventListener("DOMContentLoaded", start, {once:true});
})();
