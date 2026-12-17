(() => {
  "use strict";
  const KEY = "onlyfyMobileLayout";
  const ITEM_ID = "onlyfy-mobile-layout-toggle";
  let enabled = false;
  let profileMenuRequested = false;
  function apply() { document.documentElement.classList.toggle("onlyfy-mobile-layout", enabled); }
  function loadSetting() {
    try { browser.storage.local.get(KEY).then(result => { enabled = result[KEY] === true; apply(); }).catch(apply); }
    catch (_) { apply(); }
  }
  function visible(element) {
    if (!element || !element.isConnected) return false;
    const rect = element.getBoundingClientRect();
    return rect.width > 0 && rect.height > 0;
  }
  function findProfileMenu() {
    return Array.from(document.querySelectorAll('[role="menu"], [data-testid="context-menu"]')).find(visible) || null;
  }
  function addMenuItem() {
    if (!profileMenuRequested) return;
    const menu = findProfileMenu();
    if (!menu || menu.querySelector("#" + ITEM_ID)) return;
    const item = document.createElement("button");
    item.id = ITEM_ID;
    item.type = "button";
    item.setAttribute("role", "menuitemcheckbox");
    item.setAttribute("aria-checked", String(enabled));
    item.style.cssText = "display:flex;align-items:center;justify-content:space-between;gap:24px;width:100%;min-height:44px;padding:10px 16px;border:0;border-radius:4px;background:transparent;color:inherit;font:inherit;text-align:left;cursor:pointer;";
    item.innerHTML = '<span>Mobile layout</span><span class="onlyfy-toggle-state" aria-hidden="true"></span>';
    item.querySelector(".onlyfy-toggle-state").textContent = enabled ? "On" : "Off";
    item.addEventListener("mouseenter", () => item.style.background = "rgba(255,255,255,.12)");
    item.addEventListener("mouseleave", () => item.style.background = "transparent");
    item.addEventListener("click", event => {
      event.preventDefault(); event.stopPropagation();
      enabled = !enabled; apply();
      item.setAttribute("aria-checked", String(enabled));
      item.querySelector(".onlyfy-toggle-state").textContent = enabled ? "On" : "Off";
      try { browser.storage.local.set({[KEY]: enabled}); } catch (_) {}
    });
    menu.appendChild(item);
  }
  document.addEventListener("click", event => {
    const target = event.target instanceof Element ? event.target : null;
    if (!target) return;
    const profile = target.closest('[data-testid="user-widget-link"], [aria-label*="profile" i], [aria-label*="account" i]');
    if (profile) {
      profileMenuRequested = true;
      setTimeout(addMenuItem, 80); setTimeout(addMenuItem, 250); setTimeout(addMenuItem, 600);
    } else if (!target.closest("#" + ITEM_ID) && !target.closest('[role="menu"]')) profileMenuRequested = false;
  }, true);
  const observer = new MutationObserver(() => { if (profileMenuRequested) addMenuItem(); });
  const start = () => { loadSetting(); observer.observe(document.documentElement, {childList:true,subtree:true}); };
  if (document.documentElement) start();
  else document.addEventListener("DOMContentLoaded", start, {once:true});
})();