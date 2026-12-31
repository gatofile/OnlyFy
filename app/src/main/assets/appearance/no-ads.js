// Runs in Spotify's own page, before its player. Spotify sends the player a list of what comes next, with the ads in it.
// The ads are taken out of the way in there, so that one song leads straight to the next and no ad is ever started.
// Whatever does not look as expected is passed on unchanged.
(() => {
  if (window !== window.top || window.onlyfyNoAds) return;
  Object.defineProperty(window, "onlyfyNoAds", {value:true});
  const PLAYBACK = /\/track-playback\/v1\/devices(?:[/?]|$)/, STATE = /\/track-playback\/v1\/devices\/[^/?]+\/state(?:\?|$)/;
  const COMMAND = /^hm:\/\/track-playback\/v1/;
  const NUDGE_MS = 1500, STUCK_MS = 6000;
  let on = true;
  const tell = data => { try { document.dispatchEvent(new CustomEvent("onlyfy-player", {detail:JSON.stringify(data)})); } catch (_) {} };
  document.addEventListener("onlyfy-ads-off", () => { on = false; });

  const trackOf = (machine, state) => machine?.tracks?.[state?.track];
  const uriOf = track => String(track?.metadata?.uri || "");
  function isAd(machine, state) {
    const track = trackOf(machine, state), uri = uriOf(track);
    return track?.content_type === "AD" || uri.startsWith("spotify:ad:") ||
      !!state?.ad_break_context && !!track && !/^spotify:(?:track|episode|local|chapter):/.test(uri);
  }
  /** The first song at or after this place, or null when the list ends before one. */
  function past(machine, ref) {
    const seen = new Set();
    let index = ref.state_index, paused = !!ref.paused;
    while (isAd(machine, machine.states[index])) {
      const next = machine.states[index].transitions?.advance;
      if (seen.has(index) || !next || !machine.states[next.state_index]) return null;
      seen.add(index);
      index = next.state_index; paused = paused || !!next.paused;
    }
    return machine.states[index] ? {...ref, state_index:index, paused} : null;
  }

  // What the player does now, as it reports to Spotify, and the list it does it with.
  let machine = null, now = null, reported = "", socket = null, adSince = 0, timer, nudges = 0, stuckTold = false, movedAt = 0;
  const stateNow = () => machine?.states?.find(state => state?.state_id === now?.state_id);
  function report() {
    const state = stateNow(), next = state?.transitions?.advance;
    const data = {song:now?.state_id || "", going:!!now && now.paused !== true, next:!!next && !next.paused};
    const key = JSON.stringify(data);
    if (key !== reported) { reported = key; tell({type:"state", ...data}); }
  }
  function follow() {
    report();
    const state = stateNow(), ad = on && !!state && now.paused !== true && isAd(machine, state);
    if (!ad) { clearTimeout(timer); timer = undefined; adSince = 0; nudges = 0; movedAt = 0; stuckTold = false; return; }
    if (!adSince) { adSince = Date.now(); tell({type:"ad", what:"reached the player"}); }
    moveOn();
    if (timer === undefined) timer = setTimeout(watch, NUDGE_MS);
  }
  /** An ad the list ended with is in the player. As soon as Spotify tells what comes after it, go there. */
  function moveOn() {
    if (!socket || nudges >= 3 || Date.now() - movedAt < 1000) return;
    const index = machine.states.indexOf(stateNow()), target = past(machine, {state_index:index, paused:false});
    if (!target || target.state_index === index) return;
    nudges++; movedAt = Date.now();
    const command = {type:"replace_state", state_machine:machine, state_ref:target, prev_state_ref:now, seek_to:0};
    const data = JSON.stringify({type:"message", uri:"hm://track-playback/v1/command", headers:{"content-type":"application/json"}, payloads:[command]});
    // Spotify's player takes the list of the last answer first.
    setTimeout(() => {
      const state = stateNow();
      if (on && socket && state && state.state_id === command.prev_state_ref.state_id) socket.dispatchEvent(new MessageEvent("message", {data}));
    }, 60);
  }
  function watch() {
    timer = undefined;
    const state = stateNow();
    if (!on || !state || now.paused === true || !isAd(machine, state)) return follow();
    const waited = Date.now() - adSince;
    // The blocked ad is a second of silence. Its end is what makes the player go on.
    for (const media of players) {
      if (media.paused && !media.ended) continue;
      try { if (Number.isFinite(media.duration) && media.currentTime < media.duration) media.currentTime = media.duration; } catch (_) {}
      if (waited > NUDGE_MS * 2) media.dispatchEvent(new Event("ended"));
    }
    nudges = Math.min(nudges, 2);
    moveOn();
    if (waited >= STUCK_MS && !stuckTold) { stuckTold = true; tell({type:"stuck"}); }
    timer = setTimeout(watch, NUDGE_MS);
  }

  // The player's own audio elements are not part of the page.
  const players = new Set(), play = HTMLMediaElement.prototype.play;
  HTMLMediaElement.prototype.play = function() {
    if (!players.has(this)) { if (players.size >= 6) players.delete(players.values().next().value); players.add(this); }
    return play.apply(this, arguments);
  };

  /** Changes the list itself. The places of the songs and their names stay, because Spotify checks those. */
  function clean(list) {
    if (!on || !Array.isArray(list?.states) || !Array.isArray(list.tracks)) return 0;
    let skipped = 0;
    for (const state of list.states) {
      if (!state?.transitions || isAd(list, state)) continue;
      for (const [name, ref] of Object.entries(state.transitions)) {
        if (!ref || !isAd(list, list.states[ref.state_index])) continue;
        const target = past(list, ref);
        if (target) { state.transitions[name] = target; if (name === "advance") skipped++; }
      }
    }
    return skipped;
  }
  const told = new Set();
  function cleaned(list, skipped) {
    if (!skipped || told.has(list.state_machine_id)) return;
    if (told.size > 50) told.clear();
    told.add(list.state_machine_id);
    tell({type:"ad", what:"taken out of the list"});
  }
  function command(item) {
    if (item?.type !== "replace_state" || !Array.isArray(item.state_machine?.states)) return;
    const list = item.state_machine;
    cleaned(list, clean(list));
    if (on && item.state_ref && isAd(list, list.states[item.state_ref.state_index])) {
      const target = past(list, item.state_ref);
      if (target) { item.state_ref = target; if (item.seek_to !== undefined) item.seek_to = 0; tell({type:"ad", what:"skipped"}); }
    }
  }
  function answer(body) {
    if (Array.isArray(body?.commands)) body.commands.forEach(command);
    const list = body?.state_machine;
    if (!Array.isArray(list?.states)) return;
    cleaned(list, clean(list));
    const ref = body.updated_state_ref, state = ref && list.states[ref.state_index];
    // An answer to an older report says nothing about what plays now.
    if (!state || state.state_id !== now?.state_id) return;
    machine = list;
    now = {state_machine_id:list.state_machine_id, state_id:state.state_id, paused:!!ref.paused};
    // After the player had the answer.
    setTimeout(follow, 0);
  }

  const fetched = window.fetch;
  window.fetch = function(input, init) {
    let url = "";
    try { url = String(input?.url || input); } catch (_) {}
    if (!PLAYBACK.test(url)) return fetched.apply(this, arguments);
    if (STATE.test(url)) try {
      const ref = JSON.parse(init.body).state_ref;
      if (ref !== undefined) { now = ref; follow(); }
    } catch (_) {}
    return fetched.apply(this, arguments).then(async response => {
      if (response.status !== 200) return response;
      const text = await response.text();
      let body = text;
      try { const data = JSON.parse(text); answer(data); body = JSON.stringify(data); } catch (_) {}
      const changed = new Response(body, {status:response.status, statusText:response.statusText, headers:response.headers});
      try { Object.defineProperty(changed, "url", {value:response.url}); } catch (_) {}
      return changed;
    });
  };

  const messages = new WeakMap(), data = Object.getOwnPropertyDescriptor(MessageEvent.prototype, "data");
  Object.defineProperty(MessageEvent.prototype, "data", {...data, get() {
    const value = data.get.call(this);
    if (typeof value !== "string" || !(this.target instanceof WebSocket)) return value;
    if (messages.has(this)) return messages.get(this);
    let result = value;
    if (value.includes("track-playback/v1") || !socket) try {
      const message = JSON.parse(value);
      if (/(?:^|[/.-])dealer/.test(this.target.url) || COMMAND.test(message?.uri || "")) socket = this.target;
      if (COMMAND.test(message?.uri || "") && Array.isArray(message.payloads)) {
        message.payloads.forEach(command);
        const item = message.payloads[0];
        if (item?.type === "replace_state") {
          // The player reports the change itself; the list is needed to understand the report.
          if (Array.isArray(item.state_machine?.states)) machine = item.state_machine;
          if (!item.state_ref) { now = null; setTimeout(follow, 0); }
        }
        result = JSON.stringify(message);
      }
    } catch (_) {}
    messages.set(this, result);
    return result;
  }});
})();
