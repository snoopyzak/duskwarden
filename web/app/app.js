const $ = s => document.querySelector(s);
const N = window.Native;                       // Android bridge; undefined in a browser
const framed = !N && window.parent !== window; // running inside the simulator page
const tell = (type, data) => framed && window.parent.postMessage({ dusk: type, ...data }, '*');
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => `&#${c.charCodeAt(0)};`);
const P = {
  home: 'M4 5h16v16H4zM4 10h16M8 3v4M16 3v4M8 15l2.5 2.5L16 13', list: 'M10 6h10M10 12h10M10 18h10M4 6l1 1 2-2M4 12l1 1 2-2M4 18l1 1 2-2',
  note: 'M5 3h10l4 4v14H5zM9 11h6M9 15h6', focus: 'M12 7v6l4 2M12 21a9 9 0 1 0 0-18a9 9 0 0 0 0 18', me: 'M12 3c-5 0-6 5-6 9l-2 9h16l-2-9c0-4-1-9-6-9zM9 11h1M14 11h1',
  x: 'M6 6l12 12M18 6L6 18', send: 'M5 12h14M13 6l6 6-6 6', plus: 'M12 5v14M5 12h14', pin: 'M9 3h6l-1 7 4 4H6l4-4zM12 14v7', bell: 'M6 17V11a6 6 0 0 1 12 0v6l2 1H4zM10 21h4'
};
const ic = n => `<svg class="ic" viewBox="0 0 24 24" aria-hidden="true"><path d="${P[n]}"/></svg>`;

const fresh = () => ({ v: 1, name: '', xp: 0, tasks: [], lists: [], notes: [], log: {}, focusMin: 0, image: '', opt: { buzz: true, remind: true, late: true }, focus: null });
const clean = o => {                            // accept only well-formed data (old saves, imported backups)
  const f = fresh(), arr = x => Array.isArray(x) ? x.filter(i => i && typeof i === 'object') : [];
  const str = x => typeof x === 'string' ? x : '', num = x => Number.isFinite(x) ? x : 0;
  const isKey = x => /^\d{4}-\d\d-\d\d$/.test(x), id = x => /^[\w-]{1,40}$/.test(x) ? x : uid();
  if (!o || typeof o !== 'object') return f;
  return { ...f, name: str(o.name), xp: Math.max(0, num(o.xp)), focusMin: num(o.focusMin), opt: { ...f.opt, ...o.opt },
    log: Object.fromEntries(Object.entries(o.log || {}).filter(([k, v]) => isKey(k) && v > 0)),
    image: /^data:image\/(jpeg|png|webp);base64,[\w+/=]+$/.test(o.image) ? o.image : '',
    focus: o.focus && num(o.focus.end) ? { end: num(o.focus.end), min: num(o.focus.min) } : null,
    tasks: arr(o.tasks).filter(t => isKey(t.date)).map(t => ({ id: id(t.id), title: str(t.title), notes: str(t.notes), date: t.date,
      time: /^\d\d:\d\d$/.test(t.time) ? t.time : '', pri: [1, 2, 3].includes(t.pri) ? t.pri : 1, lead: num(t.lead), remind: t.remind !== false,
      repeat: (Array.isArray(t.repeat) ? t.repeat : []).filter(d => d >= 0 && d < 7), done: { ...t.done }, skip: (Array.isArray(t.skip) ? t.skip : []).filter(isKey) })),
    lists: arr(o.lists).map(l => ({ id: id(l.id), title: str(l.title), items: arr(l.items).map(i => ({ id: id(i.id), t: str(i.t), d: !!i.d })) })),
    notes: arr(o.notes).map(n => ({ id: id(n.id), title: str(n.title), text: str(n.text), pin: !!n.pin, at: num(n.at) })) };
};
let S = fresh();
try { S = clean(JSON.parse((N ? N.load() : localStorage.getItem('duskwarden')) || 'null')); } catch { /* start fresh */ }
let tab = 'home', day = today(), seen = today(), openList = null, query = '', sheet = null, undo = null, focusLen = 25;

function demo() {
  const n = today(), t = (title, time, pri, repeat = [], date = n, done = {}) => ({ id: uid(), title, notes: '', date, time, pri, repeat, lead: 0, remind: true, done, skip: [] });
  const all = [0, 1, 2, 3, 4, 5, 6], it = (t, d) => ({ id: uid(), t, d });
  S.name = 'Vesper'; S.xp = 2310; S.focusMin = 340;
  S.tasks = [t('Morning workout', '07:30', 2, all, shift(n, -6), { [n]: true }), t('Finish project report', '16:00', 3), t('Read 20 pages', '21:30', 1, all, shift(n, -6)), t('Buy groceries', '', 1), t('Call the dentist', '10:00', 2, [], shift(n, -1)), t('Football with friends', '18:00', 1, [], shift(n, 1))];
  S.lists = [{ id: uid(), title: 'Weekend trip', items: [it('Passport', true), it('Charger', true), it('Rain jacket', false), it('Book the bus', false)] }, { id: uid(), title: 'Groceries', items: [it('Eggs', false), it('Coffee', true), it('Tomatoes', false)] }];
  S.notes = [{ id: uid(), title: 'Gift ideas', text: 'Headphones for Sam\nA plant for the kitchen', pin: true, at: Date.now() }, { id: uid(), title: '', text: 'The spare key is with the neighbour on the second floor.', pin: false, at: Date.now() - 9e6 }];
  [1, 4, 3, 5, 2, 4].forEach((c, i) => { S.log[shift(n, -i)] = c; });
}

function schedule() {                           // what the native side needs to ring without the app open
  if (!S.opt.remind) return [];
  const old = shift(today(), -1);
  return S.tasks.filter(t => t.time && t.remind && (t.repeat.length || (t.date >= old && !isDone(t, t.date))))
    .map(t => ({ id: t.id, title: t.title, date: t.date, time: t.time, lead: t.lead, days: t.repeat, off: [...Object.keys(t.done).filter(k => k >= old), ...t.skip.filter(k => k >= old)] }));
}
function save() {
  const s = JSON.stringify(S);
  try { N ? (N.save(s), N.sync(JSON.stringify(schedule()))) : localStorage.setItem('duskwarden', s); }
  catch { toast('Could not save. Storage may be full.'); }
}
const buzz = ms => { if (S.opt.buzz) N ? N.vibrate(ms) : navigator.vibrate?.(ms); };
let toastTimer;
function toast(msg, undoFn) {
  undo = undoFn; clearTimeout(toastTimer);
  $('#toast').innerHTML = `<span>${esc(msg)}</span>${undoFn ? '<button data-act="undo">Undo</button>' : ''}`;
  $('#toast').hidden = false; toastTimer = setTimeout(() => { $('#toast').hidden = true; undo = null; }, undoFn ? 5000 : 2600);
}
function commit(msg) {                          // save + redraw; with a message, offers undo of the whole step
  const before = commit.last; commit.last = JSON.stringify(S); save(); draw();
  if (msg) toast(msg, () => { S = clean(JSON.parse(before)); commit(); });
}
commit.last = JSON.stringify(S);
function gain(xp, count) {
  const a = levelOf(S.xp); S.xp = Math.max(0, S.xp + xp);
  const k = today(); S.log[k] = Math.max(0, (S.log[k] || 0) + count); if (!S.log[k]) delete S.log[k];
  const b = levelOf(S.xp); if (b > a) levelUp(b, rankOf(b) > rankOf(a));
}
function levelUp(l, ranked) {
  buzz(200);
  if (!ranked) return setTimeout(() => toast(`Level ${l} reached`), 50);
  const r = rankOf(l);
  $('#rankup').innerHTML = `<div class="pic">${heroArt(r)}</div><div class="in"><h1>${RANKS[r][0]}</h1><p>You reached level ${l} and a new rank. Vesper’s lantern burns brighter.</p><button class="btn go" data-act="rankok">Continue</button></div>`;
  $('#rankup').hidden = false;
}
function toggle(t, k) {
  if (isDone(t, k)) { delete t.done[k]; gain(-TASK_XP[t.pri], -1); return false; }
  if (isLate(t, today())) k = t.date = today(); // a late task counts on the day it is finished
  t.done[k] = true; gain(TASK_XP[t.pri], 1); buzz(30); return true;
}

// ---------- views ----------
const heroPic = () => S.image ? `<img src="${S.image}" alt="Your hero picture">` : heroArt(rankOf(levelOf(S.xp)));
function levelBar() {
  const l = levelOf(S.xp), a = xpAt(l), b = xpAt(l + 1);
  return `<div class="lvl"><b>Level ${l}</b><div class="bar"><i style="width:${(S.xp - a) / (b - a) * 100}%"></i></div><span class="dim">${S.xp - a} / ${b - a} XP</span></div>`;
}
function taskRow(t, k, late) {
  const d = isDone(t, k), sub = [late && 'From ' + fromKey(t.date).toLocaleDateString([], { weekday: 'short', day: 'numeric', month: 'short' }), repeatText(t.repeat), t.notes.split('\n')[0]].filter(Boolean).join(' · ');
  return `<div class="task p${t.pri} ${d ? 'done' : ''} ${late ? 'late' : ''}"><button class="chk" data-act="toggle" data-id="${t.id}" data-k="${k}" role="checkbox" aria-checked="${d}" aria-label="${esc(t.title)}"><i></i></button>
  <button class="body" data-act="edit" data-id="${t.id}"><span dir="auto">${esc(t.title)}</span>${sub ? `<small dir="auto">${esc(sub)}</small>` : ''}</button>${t.time ? `<span class="when">${clock(t.time)}</span>` : ''}</div>`;
}
const V = {
  home() {
    const now = today(), list = tasksOn(S.tasks, day), late = day === now && S.opt.late ? S.tasks.filter(t => isLate(t, now)) : [];
    const left = list.filter(t => !isDone(t, day)).length, h = new Date().getHours(), l = rankOf(levelOf(S.xp));
    const days = Array.from({ length: 16 }, (_, i) => shift(now, i - 2));
    if (!days.includes(day)) day < days[0] ? days.unshift(day) : days.push(day);
    const head = day === now ? (list.length ? (left ? `${left} to go` : 'Day cleared') : 'A clear night') : fromKey(day).toLocaleDateString([], { weekday: 'long', day: 'numeric', month: 'long' });
    const hi = h < 5 ? 'Still up' : h < 12 ? 'Good morning' : h < 18 ? 'Good afternoon' : 'Good evening';
    return `<div id="hero" class="${S.image ? 'photo' : ''}">${heroPic()}<div class="cap"><div><p>${hi}${S.name ? ', ' + esc(S.name) : ''}</p><h1>${head}</h1></div><b style="color:var(--moon)">${RANKS[l][0]}</b></div></div>
    ${levelBar()}<div class="row" id="days">${days.map(k => `<button class="day ${S.tasks.some(t => occurs(t, k) && !isDone(t, k)) ? 'has' : ''}" data-act="day" data-k="${k}" aria-pressed="${k === day}">${k === now ? 'Today' : DAYS[fromKey(k).getDay()]}<b>${fromKey(k).getDate()}</b></button>`).join('')}
    <label class="day" style="position:relative">Pick<b>${'…'}</b><input type="date" id="jump" aria-label="Go to a date" style="position:absolute;inset:0;opacity:0;width:100%"></label></div>
    <form class="quick" id="quick"><input id="q" autocomplete="off" enterkeyhint="done" placeholder="Try “gym 6pm tomorrow”" aria-label="Quick add a task"><button aria-label="Add task, or open the full form">${ic('plus')}</button></form><div id="hint"></div>
    ${late.length ? `<div class="sec"><h2 style="color:var(--ember)">Carried over</h2><button data-act="movelate">Move to today</button></div>${late.map(t => taskRow(t, t.date, true)).join('')}` : ''}
    ${late.length && list.length ? '<div class="sec"><h2>Tasks</h2></div>' : ''}${list.map(t => taskRow(t, day)).join('')}
    ${!list.length && !late.length ? `<div class="empty"><h2>Nothing planned</h2><p>Type above, or start a daily habit:</p><div class="chips">${['Drink water 9:00', 'Workout 18:00', 'Study 20:00', 'Read 21:30'].map(x => `<button class="chip" data-act="habit" data-t="${x}">${x.replace(/ [\d:]+$/, '')}</button>`).join('')}</div></div>` : ''}`;
  },
  list() {
    const l = S.lists.find(x => x.id === openList);
    if (l) {
      const d = l.items.filter(i => i.d).length;
      return `<header class="top"><h1 dir="auto">${esc(l.title)}</h1><button class="iconb" data-act="back" aria-label="Back to all lists">${ic('x')}</button></header>
      <div class="bar"><i style="width:${l.items.length ? d / l.items.length * 100 : 0}%"></i></div>
      <form class="quick" id="additem"><input id="item" autocomplete="off" enterkeyhint="done" placeholder="Add an item" aria-label="Add an item"><button aria-label="Add item">${ic('send')}</button></form>
      ${[...l.items].sort((a, b) => a.d - b.d).map(i => `<div class="task ${i.d ? 'done' : ''}"><button class="chk" data-act="item" data-id="${i.id}" role="checkbox" aria-checked="${i.d}" aria-label="${esc(i.t)}"><i></i></button><button class="body" data-act="edititem" data-id="${i.id}"><span dir="auto">${esc(i.t)}</span></button><button class="iconb" data-act="delitem" data-id="${i.id}" aria-label="Remove ${esc(i.t)}">${ic('x')}</button></div>`).join('') || '<div class="empty"><h2>Empty list</h2><p>Add your first item above. Paste several lines to add them all.</p></div>'}
      <div class="chips"><button class="chip" data-act="reset">Uncheck all</button><button class="chip" data-act="cleardone">Remove checked</button><button class="chip" data-act="listedit" data-id="${l.id}">Rename</button><button class="chip" data-act="copylist">Duplicate</button><button class="chip" data-act="dellist">Delete</button></div>`;
    }
    return `<header class="top"><h1>Checklists</h1></header>${S.lists.map(l => { const d = l.items.filter(i => i.d).length; return `<button class="card" data-act="openlist" data-id="${l.id}"><div class="hd"><h2 dir="auto">${esc(l.title)}</h2><span class="num" style="color:var(--moon)">${d}/${l.items.length}</span></div><div class="bar"><i style="width:${l.items.length ? d / l.items.length * 100 : 0}%"></i></div></button>`; }).join('')
      || '<div class="empty"><h2>No checklists yet</h2><p>Packing, groceries, a morning routine. Tap + to make one.</p></div>'}`;
  },
  note() {
    return `<header class="top"><h1>Remember</h1></header>${S.notes.length ? `<input class="search" id="search" type="search" placeholder="Search notes" aria-label="Search notes" value="${esc(query)}">` : ''}<div id="notes">${noteCards()}</div>`;
  },
  focus() {
    const f = S.focus;
    return `<header class="top"><h1>Focus</h1></header><p class="dim">One task, one lantern. You earn 1 XP for every minute you finish.</p>
    <div class="dial"><svg viewBox="0 0 200 200"><circle cx="100" cy="100" r="90" fill="none" stroke="#1c303b" stroke-width="10"/><circle id="arc" cx="100" cy="100" r="90" fill="none" stroke="#6cf2cb" stroke-width="10" stroke-linecap="round" pathLength="100" stroke-dasharray="100 100"/></svg><div class="num"><span id="left">${focusLen}:00</span><small>${f ? 'Keep going' : 'Ready'}</small></div></div>
    ${f ? '<button class="btn full bad" data-act="stopfocus">Stop early</button>' : `<div class="seg">${[5, 15, 25, 45, 60].map(m => `<button class="chip" data-act="len" data-m="${m}" aria-pressed="${m === focusLen}">${m} min</button>`).join('')}</div><button class="btn go full" data-act="startfocus">Start focus</button>`}
    <p class="dim" style="text-align:center;margin-top:18px">${S.focusMin} minutes focused so far</p>`;
  },
  me() {
    const l = levelOf(S.xp), r = rankOf(l), now = today(), wk = Array.from({ length: 7 }, (_, i) => shift(now, i - 6)), max = Math.max(1, ...wk.map(k => S.log[k] || 0));
    const total = Object.values(S.log).reduce((a, b) => a + b, 0), next = RANKS[r + 1], sw = (k, a, b) => `<button class="set" role="switch" aria-checked="${!!S.opt[k]}" data-act="opt" data-k="${k}"><span>${a}<small>${b}</small></span><i class="sw"></i></button>`;
    return `<div id="hero" class="${S.image ? 'photo' : ''}">${heroPic()}<div class="cap"><div><p>${esc(S.name || 'Warden')}</p><h1>${RANKS[r][0]}</h1></div></div></div>${levelBar()}
    <p class="dim">${next ? `Next rank: ${next[0]} at level ${next[1]}` : 'You hold the highest rank.'}</p>
    <div class="stats" style="margin-top:18px"><div><div class="num">${streakOf(S.log, now)}</div><span>day streak</span></div><div><div class="num">${total}</div><span>things done</span></div><div><div class="num">${S.focusMin}</div><span>focus minutes</span></div></div>
    <h2>Last 7 days</h2><div class="week">${wk.map(k => `<div>${S.log[k] || 0}<i style="height:${(S.log[k] || 0) / max * 80}px"></i>${DAYS[fromKey(k).getDay()]}</div>`).join('')}</div>
    <div class="sec"><h2>Settings</h2></div>
    <button class="set" data-act="name"><span>Your name<small>${esc(S.name || 'Not set')}</small></span></button>
    <button class="set" data-act="image"><span>Hero picture<small>${S.image ? 'Using your own picture' : 'Use any picture from your phone'}</small></span></button>
    ${S.image ? '<button class="set" data-act="noimage"><span>Bring Vesper back<small>Return to the original art</small></span></button>' : ''}
    ${sw('remind', 'Reminders', 'Notify me when a timed task is due')}${sw('late', 'Carry over', 'Show unfinished tasks from past days')}${sw('buzz', 'Vibration', 'A short buzz when you finish something')}
    <button class="set" data-act="test"><span>Send a test reminder<small>Check that notifications reach you</small></span></button>
    <button class="set" data-act="export"><span>Back up<small>${N ? 'Save everything to a file' : 'Copy everything as text'}</small></span></button>
    <button class="set" data-act="import"><span>Restore a backup<small>Replaces what is in the app now</small></span></button>`;
  }
};
function noteCards() {
  const q = query.toLowerCase(), ns = S.notes.filter(n => (n.title + ' ' + n.text).toLowerCase().includes(q)).sort((a, b) => b.pin - a.pin || b.at - a.at);
  return ns.map(n => `<button class="card" data-act="note" data-id="${n.id}">${n.title || n.pin ? `<div class="hd"><h2 dir="auto">${esc(n.title)}</h2>${n.pin ? `<span style="color:var(--moon)">${ic('pin')}</span>` : ''}</div>` : ''}${n.text ? `<p dir="auto">${esc(n.text)}</p>` : ''}</button>`).join('')
    || `<div class="empty"><h2>${q ? 'No match' : 'Nothing to remember yet'}</h2><p>${q ? 'Try another word.' : 'Codes, ideas, things people told you. Tap + to write one.'}</p></div>`;
}
let drawn = '';
function draw() {
  const v = $('#view'), where = tab + openList, y = where === drawn ? v.scrollTop : 0, x = where === drawn ? $('#days')?.scrollLeft : 0;
  v.innerHTML = V[tab](); v.scrollTop = y; if ($('#days')) $('#days').scrollLeft = x || 0; drawn = where;
  $('#nav').innerHTML = [['home', 'Tasks'], ['list', 'Lists'], ['note', 'Notes'], ['focus', 'Focus'], ['me', 'Warden']].map(([k, n]) => `<button data-act="tab" data-t="${k}" ${k === tab ? 'aria-current="page"' : ''}>${ic(k)}${n}</button>`).join('');
  $('#fab').hidden = tab === 'home' || tab === 'focus' || tab === 'me' || (tab === 'list' && !!openList);
  tickFocus();
}

// ---------- sheets ----------
function show(html, state) { sheet = state || {}; $('#toast').hidden = true; $('#sheet').innerHTML = html; $('#sheet').hidden = $('#veil').hidden = false; $('#sheet').scrollTop = 0; }
function hide() { sheet = null; $('#sheet').hidden = $('#veil').hidden = true; document.activeElement?.blur(); }
const seg = (name, opts, val) => `<div class="seg">${opts.map(([v, l]) => `<button type="button" class="chip" data-act="seg" data-n="${name}" data-v="${v}" aria-pressed="${v === val}">${l}</button>`).join('')}</div>`;
function taskSheet(t) {
  const e = t || { title: '', notes: '', date: day, time: '', pri: 1, repeat: [], lead: 0, remind: true };
  show(`<h2>${t ? 'Edit task' : 'New task'}</h2><form id="ftask"><label for="tt">What needs doing?</label><input id="tt" dir="auto" autocomplete="off" value="${esc(e.title)}">
  <div class="two"><div><label for="td">${e.repeat.length ? 'Starts' : 'Date'}</label><input id="td" type="date" value="${e.date}"></div><div><label for="tm">Time (optional)</label><input id="tm" type="time" value="${e.time}"></div></div>
  <div class="lab">Priority</div>${seg('pri', [[1, 'Normal'], [2, 'Important'], [3, 'Urgent']], e.pri)}
  <div class="lab">Repeat on</div><div class="seg">${[1, 2, 3, 4, 5, 6, 0].map(d => `<button type="button" class="chip" data-act="rep" data-d="${d}" aria-pressed="${e.repeat.includes(d)}">${DAYS[d]}</button>`).join('')}</div>
  <label for="tl">Reminder</label><select id="tl">${[[0, 'At the time'], [5, '5 minutes before'], [10, '10 minutes before'], [30, '30 minutes before'], [60, '1 hour before'], [-1, 'No reminder']].map(([v, l]) => `<option value="${v}" ${(e.remind ? e.lead : -1) === v ? 'selected' : ''}>${l}</option>`).join('')}</select>
  <label for="tn">Notes</label><textarea id="tn" dir="auto">${esc(e.notes)}</textarea>
  <div class="acts">${t ? '<button type="button" class="btn bad" data-act="deltask">Delete</button>' : ''}<button class="btn go">Save</button></div>
  ${t && t.repeat.length ? '<button type="button" class="btn full" data-act="skip">Skip only this day</button>' : ''}</form>`, { id: t?.id, pri: e.pri, repeat: [...e.repeat] });
  if (!t) $('#tt').focus();
}
function noteSheet(n) {
  show(`<h2>${n ? 'Edit note' : 'New note'}</h2><form id="fnote"><label for="nt">Title</label><input id="nt" dir="auto" autocomplete="off" value="${esc(n?.title)}"><label for="nx">Note</label><textarea id="nx" dir="auto" style="min-height:180px">${esc(n?.text)}</textarea>
  <div class="chips"><button type="button" class="chip" data-act="pin" aria-pressed="${!!n?.pin}">Pin to top</button>${n ? '<button type="button" class="chip" data-act="totask">Make it a task</button>' : ''}</div>
  <div class="acts">${n ? '<button type="button" class="btn bad" data-act="delnote">Delete</button>' : ''}<button class="btn go">Save</button></div></form>`, { id: n?.id, pin: !!n?.pin });
  if (!n) $('#nx').focus();
}
function askText(title, label, value, ok) {
  show(`<h2>${title}</h2><form id="fask"><label for="ask">${label}</label><input id="ask" dir="auto" autocomplete="off" value="${esc(value)}"><div class="acts"><button type="button" class="btn" data-act="close">Cancel</button><button class="btn go">Save</button></div></form>`, { ok }); $('#ask').focus();
}
const newTask = o => ({ id: uid(), notes: '', lead: 0, remind: true, done: {}, skip: [], ...o });
function wantNotify(t) { if (t.time && t.remind) N?.askNotify(); }
const byId = (a, id) => a.find(x => x.id === id);

const A = {
  tab(d) { if (tab === d.t) openList = null; tab = d.t; draw(); },
  day(d) { day = d.k; draw(); },
  add() { tab === 'home' ? taskSheet() : tab === 'note' ? noteSheet() : A.listedit({}); },
  close: hide, undo() { const f = undo; $('#toast').hidden = true; undo = null; f?.(); }, rankok() { $('#rankup').hidden = true; },
  back() { openList = null; draw(); },
  toggle(d, el) {
    const t = byId(S.tasks, d.id); if (!t) return;
    const on = toggle(t, d.k); el.parentNode.classList.toggle('done', on); if (on) el.classList.add('pop');
    commit.last = JSON.stringify(S); save(); setTimeout(draw, on ? 380 : 0);
    const list = tasksOn(S.tasks, today());
    if (on && $('#rankup').hidden) toast(list.length > 1 && list.every(x => isDone(x, today())) ? 'Day cleared. Rest well.' : `+${TASK_XP[t.pri]} XP`);
  },
  edit(d) { taskSheet(byId(S.tasks, d.id)); },
  movelate() { const n = today(); S.tasks.filter(t => isLate(t, n)).forEach(t => { t.date = n; }); commit('Moved to today'); },
  habit(d) { const p = parseQuick(d.t, today()), t = newTask({ ...p, repeat: [0, 1, 2, 3, 4, 5, 6] }); S.tasks.push(t); wantNotify(t); commit(`${t.title} added, every day at ${clock(t.time)}`); },
  seg(d, el) { sheet[d.n] = +d.v; el.parentNode.querySelectorAll('button').forEach(b => b.setAttribute('aria-pressed', b === el)); },
  rep(d, el) { const n = +d.d, i = sheet.repeat.indexOf(n); i < 0 ? sheet.repeat.push(n) : sheet.repeat.splice(i, 1); el.setAttribute('aria-pressed', i < 0); },
  deltask() { S.tasks = S.tasks.filter(t => t.id !== sheet.id); hide(); commit('Task deleted'); },
  skip() { byId(S.tasks, sheet.id).skip.push(day); hide(); commit('Skipped for this day'); },
  openlist(d) { openList = d.id; draw(); },
  listedit(d) {
    const l = byId(S.lists, d.id);
    askText(l ? 'Rename list' : 'New checklist', 'Name', l?.title, v => { if (l) l.title = v; else { S.lists.unshift({ id: openList = uid(), title: v, items: [] }); } commit(); });
  },
  item(d) { const i = byId(byId(S.lists, openList).items, d.id); i.d = !i.d; gain(i.d ? 3 : -3, i.d ? 1 : -1); if (i.d) buzz(20); commit(); },
  edititem(d) { const i = byId(byId(S.lists, openList).items, d.id); askText('Edit item', 'Item', i.t, v => { i.t = v; commit(); }); },
  delitem(d) { const l = byId(S.lists, openList); l.items = l.items.filter(i => i.id !== d.id); commit('Item removed'); },
  reset() { byId(S.lists, openList).items.forEach(i => { i.d = false; }); commit('List reset'); },
  cleardone() { const l = byId(S.lists, openList); l.items = l.items.filter(i => !i.d); commit('Checked items removed'); },
  copylist() { const l = byId(S.lists, openList); S.lists.unshift({ id: openList = uid(), title: l.title + ' copy', items: l.items.map(i => ({ id: uid(), t: i.t, d: false })) }); commit('List duplicated'); },
  dellist() { S.lists = S.lists.filter(l => l.id !== openList); openList = null; commit('List deleted'); },
  note(d) { noteSheet(byId(S.notes, d.id)); },
  pin(d, el) { sheet.pin = !sheet.pin; el.setAttribute('aria-pressed', sheet.pin); },
  delnote() { S.notes = S.notes.filter(n => n.id !== sheet.id); hide(); commit('Note deleted'); },
  totask() { const title = $('#nt').value.trim() || $('#nx').value.trim().split('\n')[0], notes = $('#nx').value.trim(); hide(); day = today(); tab = 'home'; draw(); taskSheet(); $('#tt').value = title; $('#tn').value = notes === title ? '' : notes; },
  len(d) { focusLen = +d.m; draw(); },
  startfocus() { S.focus = { end: Date.now() + focusLen * 6e4, min: focusLen }; N?.askNotify(); N?.focus(S.focus.end); buzz(30); commit(); },
  stopfocus() { S.focus = null; N?.focus(0); commit(); toast('Focus stopped'); },
  opt(d) { S.opt[d.k] = !S.opt[d.k]; if (d.k === 'remind' && S.opt.remind) N?.askNotify(); commit(); },
  name() { askText('Your name', 'What should Vesper call you?', S.name, v => { S.name = v; commit(); }); },
  image() { $('#pick-image').click(); }, noimage() { S.image = ''; commit('Vesper is back'); },
  test() { if (N) { N.askNotify(); N.test(); toast('Arriving in 5 seconds'); } else { ring('test', today(), 'Your reminders work'); } },
  export() {
    const s = JSON.stringify(S);
    if (N) return N.exportFile(`duskwarden-${today()}.json`, s);
    (navigator.clipboard?.writeText(s) || Promise.reject()).then(() => toast('Backup copied'), () => toast('Copying is blocked here'));
  },
  import() { $('#pick-backup').click(); }
};
document.addEventListener('click', e => { const el = e.target.closest('[data-act]'); if (el) A[el.dataset.act]?.(el.dataset, el); });
document.addEventListener('submit', e => {
  e.preventDefault(); const id = e.target.id;
  if (id === 'quick') {
    const p = parseQuick($('#q').value, day); if (!p.title) return taskSheet();
    const t = newTask(p); S.tasks.push(t); wantNotify(t); commit(); $('#q').focus();
    toast(p.date === day ? 'Task added' : `Added for ${fromKey(p.date).toLocaleDateString([], { weekday: 'long', day: 'numeric', month: 'short' })}`);
  } else if (id === 'additem') {
    const v = $('#item').value.trim(); if (!v) return;
    byId(S.lists, openList).items.push({ id: uid(), t: v, d: false }); commit(); $('#item').focus();
  } else if (id === 'ftask') {
    const title = $('#tt').value.trim(); if (!title) return $('#tt').focus();
    const lead = +$('#tl').value, o = { title, notes: $('#tn').value.trim(), date: $('#td').value || day, time: $('#tm').value.slice(0, 5), pri: sheet.pri, repeat: sheet.repeat, remind: lead >= 0, lead: Math.max(0, lead) };
    let t = byId(S.tasks, sheet.id);
    if (t) { if (!t.repeat.length && !o.repeat.length && t.done[t.date]) t.done = { [o.date]: true }; Object.assign(t, o); } else S.tasks.push(t = newTask(o));
    if (!t.repeat.length) { t.skip = []; day = t.date; }
    hide(); wantNotify(t); commit(); toast('Saved');
  } else if (id === 'fnote') {
    const o = { title: $('#nt').value.trim(), text: $('#nx').value.trim(), pin: sheet.pin, at: Date.now() }, n = byId(S.notes, sheet.id);
    if (o.title || o.text) { n ? Object.assign(n, o) : S.notes.push({ id: uid(), ...o }); commit(); } hide();
  } else if (id === 'fask') { const v = $('#ask').value.trim(), ok = sheet.ok; if (!v) return; hide(); ok(v); }
});
document.addEventListener('input', e => {
  if (e.target.id === 'q') {
    const v = e.target.value, p = parseQuick(v, day);
    $('#hint').textContent = p.title && p.title !== v.trim() ? [fromKey(p.date).toLocaleDateString([], { weekday: 'short', day: 'numeric', month: 'short' }), p.time && clock(p.time), repeatText(p.repeat), ['', '', 'Important', 'Urgent'][p.pri]].filter(Boolean).join(' · ') : '';
  } else if (e.target.id === 'search') { query = e.target.value; $('#notes').innerHTML = noteCards(); }
});
document.addEventListener('paste', e => {       // several pasted lines become several checklist items
  if (e.target.id !== 'item') return;
  const lines = e.clipboardData.getData('text').split('\n').map(x => x.replace(/^\s*(?:[-*•]|\[.?\])\s*/, '').trim()).filter(Boolean);
  if (lines.length > 1) { e.preventDefault(); byId(S.lists, openList).items.push(...lines.map(t => ({ id: uid(), t, d: false }))); commit(`${lines.length} items added`); }
});
document.addEventListener('change', async e => {
  const f = e.target.files?.[0];
  if (e.target.id === 'jump' && e.target.value) { day = e.target.value; draw(); }
  else if (e.target.id === 'pick-image' && f) {
    const url = URL.createObjectURL(f), im = new Image(); im.src = url;
    try {
      await im.decode(); const k = Math.min(1, 1000 / Math.max(im.width, im.height)), c = document.createElement('canvas');
      c.width = im.width * k; c.height = im.height * k; c.getContext('2d').drawImage(im, 0, 0, c.width, c.height);
      S.image = c.toDataURL('image/jpeg', .82); commit('Hero picture changed');
    } catch { toast('That picture could not be opened'); }
    URL.revokeObjectURL(url); e.target.value = '';
  } else if (e.target.id === 'pick-backup' && f) {
    try { const o = JSON.parse(await f.text()); if (!Array.isArray(o.tasks)) throw 0; S = clean(o); openList = null; commit('Backup restored'); } catch { toast('That file is not a Duskwarden backup'); }
    e.target.value = '';
  }
});
document.addEventListener('keydown', e => { if (e.key === 'Escape') window.goBack(); });

// ---------- time ----------
function tickFocus() {
  const f = S.focus; if (!f) return;
  const ms = f.end - Date.now();
  if (ms <= 0) {
    S.focus = null; S.focusMin += f.min; gain(f.min, 1); commit(); buzz(300); if ($('#rankup').hidden) toast(`Focus complete. +${f.min} XP`);
    if (!N) ring('focus', '', 'Focus complete'); return;
  }
  if (tab !== 'focus' || !$('#left')) return;
  const s = Math.ceil(ms / 1000); $('#left').textContent = `${Math.floor(s / 60)}:${pad(s % 60)}`;
  $('#arc').setAttribute('stroke-dasharray', `${ms / (f.min * 600)} 100`);
}
// In a browser there is no alarm service, so the page rings for itself while open.
const rung = new Set(), snoozed = []; let last = Date.now();
function ring(id, k, title) { framed ? tell('notify', { id, k, title }) : toast(title); }
function tickReminders() {
  const now = Date.now(), n = today();
  if (S.opt.remind) for (const k of [n, shift(n, 1)]) for (const t of S.tasks) {
    if (!t.time || !t.remind || !occurs(t, k) || isDone(t, k)) continue;
    const at = remindAt(t, k); if (at > last && at <= now && !rung.has(t.id + k + at)) { rung.add(t.id + k + at); ring(t.id, k, t.title); }
  }
  for (const s of snoozed.splice(0)) s.at <= now ? ring(s.id, s.k, s.title) : snoozed.push(s);
  last = now;
}
setInterval(() => {
  tickFocus(); if (!N) tickReminders();
  if (today() !== seen) { if (day === seen) day = today(); seen = today(); if (!sheet) draw(); }
}, 1000);

function finish(id, k) { const t = byId(S.tasks, id); if (t && !isDone(t, k) && occurs(t, k)) toggle(t, k); }
window.goBack = () => {                         // returns true when the app handled Back
  if (!$('#rankup').hidden) return A.rankok(), true;
  if (sheet) return hide(), true;
  if (openList && tab === 'list') return A.back(), true;
  if (tab !== 'home') return A.tab({ t: 'home' }), true;
  return false;
};
window.appResume = () => {                      // actions taken on notifications, and text shared from other apps
  if (!N) return;
  const did = JSON.parse(N.drain()); did.forEach(x => finish(x.id, x.date)); if (did.length) commit();
  const s = N.takeShare(); if (s) { S.notes.push({ id: uid(), title: '', text: s, pin: false, at: Date.now() }); tab = 'note'; commit(); toast('Saved to notes'); }
};
window.addEventListener('message', e => {
  if (!framed || e.source !== window.parent) return; const m = e.data || {};
  if (m.dusk === 'back' && !window.goBack()) tell('home', {});
  if (m.dusk === 'done') { finish(m.id, m.k); commit(); }
  if (m.dusk === 'snooze') snoozed.push({ id: m.id, k: m.k, title: m.title, at: Date.now() + 6e5 });
  if (m.dusk === 'reset') { S = fresh(); if (m.sample) demo(); day = today(); tab = 'home'; openList = null; hide(); commit(); }
});
if (framed && !S.tasks.length && !S.lists.length && !S.notes.length && !S.xp) demo();
commit(); window.appResume(); tell('ready', {});
