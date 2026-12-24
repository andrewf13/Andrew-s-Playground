import './ui/style.css';
import { FACTS, KIND, MISSIONS, type Mission, SECRETS, factsOf } from './content';
import { Runner } from './missions';
import { FALL_SCREEN_SECONDS, IDLE, Sim } from './sim';
import { Furnace, IRON } from './furnace';
import { GIANT, shipRate, tide, traceLight } from './physics';
import { PRESETS, load, store } from './save';
import { Audio } from './audio';
import { Input } from './input';
import { View } from './render';
import { PLACE, THINGS } from './render/models';
import { icon } from './ui/icons';
import * as pages from './ui/screens';
import { type V3, add, clamp, dist, mul } from './vec';

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const text = (id: string, t: string) => { const e = $(id); if (e.textContent !== t) e.textContent = t; };
const box: Pick<Storage, 'getItem' | 'setItem'> = (() => { try { return localStorage; } catch { return { getItem: () => null, setItem: () => {} }; } })();

type Where = 'title' | 'menu' | 'fly' | 'pause' | 'furnace' | 'lab';
let where: Where = 'title', kind: 'mission' | 'free' | 'sandbox' = 'free', mission: Mission | null = null, run: Runner | null = null;
const save = load(box), sim = new Sim(), audio = new Audio();
const feel = save.feel ?? { preset: 1, ...PRESETS[1].feel, read: false };
if (!save.feel && matchMedia('(prefers-reduced-motion:reduce)').matches) Object.assign(feel, { preset: 0 }, PRESETS[0].feel);
const look = { first: false, pig: false, path: false, build: false, block: 'dirt' };
let furnace: Furnace | null = null, cardTime = 0, six = 0, follow = false, ending = '', confirmClear = false, taps: number[] = [], aimT = 0, preview: V3[] | null = null, backTo: Where = 'fly';
const keep = () => { save.feel = feel; store(save, box); };

let view: View;
try { view = new View($<HTMLCanvasElement>('gl')); } catch (e) { $('screen').innerHTML = pages.noGraphics(); throw e; }

/* ---------- talking to the player ---------- */
const speak = (t: string) => { $('live').textContent = t; if (!feel.read || !('speechSynthesis' in window)) return; speechSynthesis.cancel(); const u = new SpeechSynthesisUtterance(t); u.rate = 0.95; speechSynthesis.speak(u); };
function card(title: string, body: string, tag: string, long = 10) {
  const c = $('card'); c.children[0].textContent = title; c.children[1].textContent = body; c.children[2].textContent = tag; c.hidden = false; cardTime = long; speak(`${title}. ${body}`);
}
function learn(id: string, show = true) {
  if (save.facts.includes(id)) { if (show && kind === 'mission') card(FACTS[id].title, FACTS[id].text, KIND[FACTS[id].kind]); return; }
  save.facts.push(id); keep(); if (show) { card(FACTS[id].title, FACTS[id].text, KIND[FACTS[id].kind]); audio.note(660, 0.14); }
}
function secret(id: string) {
  if (save.secrets.includes(id)) return false;
  save.secrets.push(id); keep(); card(SECRETS[id].title, SECRETS[id].text, 'Secret found', 8); audio.tune(523, 659, 784, 1047); return true;
}

/* ---------- moving between screens ---------- */
function show(html: string, to: Where, say = '') {
  where = to; input.reset(); $('screen').innerHTML = html; $('screen').scrollTop = 0; $('hud').hidden = to !== 'fly'; confirmClear = false;
  if (html) { ($('screen').querySelector('.go,.wood[data-do],[data-do]') as HTMLElement | null)?.focus({ preventScroll: true }); if (say) speak(say); }
}
const fly = () => { show('', 'fly'); bar(); };
const shaft = () => { mission = run = null; ending = ''; sim.begin({}); $('card').hidden = true; show(pages.shaft(save), 'menu'); };
function begin(id: string) {
  const m = MISSIONS.find(x => x.id === id)!; mission = m; kind = 'mission'; ending = ''; preview = null; look.build = false; $('card').hidden = true; follow = false;
  sim.blocks = []; sim.invincible = false;
  if (m.kind === 'furnace') { furnace = new Furnace(); show(pages.furnace(), 'furnace'); drawFurnace(); return; }
  if (m.kind === 'lab') { show(pages.lab(), 'lab'); return; }
  sim.begin(m.start ?? {}); run = new Runner(m, sim); $('steer').hidden = false; fly(); goal(true);
}
function roam(sandbox: boolean) {
  mission = run = null; kind = sandbox ? 'sandbox' : 'free'; look.build = sandbox; follow = false; $('card').hidden = true;
  sim.begin(sandbox ? { suns: save.world.suns, disk: save.world.disk } : {}); sim.invincible = sandbox; sim.blocks = sandbox ? structuredClone(save.world.blocks).filter(b => b.kind in PLACE) : [];
  fly();
}
function complete() {
  const m = mission!; run = null; const all = factsOf(m); all.forEach(f => learn(f, false));
  if (!save.done.includes(m.id)) save.done.push(m.id);
  keep(); audio.tune(392, 523, 659, 784); $('card').hidden = true;
  const i = MISSIONS.indexOf(m); show(pages.done(m, all, MISSIONS[i + 1]), 'pause', `${m.title}. Mission done.`);
}

/* ---------- buttons ---------- */
const TOOLS = [['light', 'Light'], ['probe', 'Probe'], ['cam', 'Camera'], ['rewind', 'Rewind']];
function bar() {
  const blocks: Record<string, string> = { dirt: 'block', stone: 'stone', gold: 'gold', lamp: 'lamp', planet: 'planet', sign: 'sign' };
  $('bar').innerHTML = kind === 'sandbox' && look.build
    ? Object.entries(PLACE).map(([k, p]) => `<button class="slab ${k === look.block ? 'on' : ''}" data-do="block" data-v="${k}">${icon(blocks[k])}${p.name}</button>`).join('') + `<button class="slab" data-do="undoBlock">${icon('back')}Undo</button><button class="slab" data-do="build">${icon('cam')}Tools</button>`
    : TOOLS.map(([i, n]) => `<button class="slab" id="t-${i}" data-do="${i === 'rewind' ? '' : i}">${icon(i)}${n}</button>`).join('') + (kind === 'sandbox' ? `<button class="slab" data-do="build">${icon('block')}Build</button>` : '');
  const r = document.getElementById('t-rewind'); if (r) input.hold(r, input.rewind);
  $('placeB').hidden = !(kind === 'sandbox' && look.build); $('goal').hidden = kind !== 'mission';
}
/** Half-unit grid spot in front of the ship. */
const spot = (): V3 => { const p = add(sim.p, sim.forward, clamp(sim.r * 0.35, 1.6, 3.8)); return p.map(x => Math.round(x * 2) / 2) as V3; };
function place(message?: string) {
  if (kind !== 'sandbox' || !look.build || sim.inside || sim.falling) { if (sim.falling) card('They are falling', 'Open the menu to put your blocks back first.', 'Sandbox', 5); return; }
  if (look.block === 'sign' && message === undefined) { show(pages.signText(), 'pause'); $('signT').focus(); return; }
  const p = spot(); if (Math.hypot(...p) < 1.4) return;
  if (sim.blocks.length >= 400) { card('That is 400 blocks', 'The world is full. Undo some to place more.', 'Sandbox', 5); return; }
  sim.blocks = sim.blocks.filter(b => b.p.some((v, i) => v !== p[i])); sim.blocks.push({ p, kind: look.block, ...(message ? { text: message } : {}) });
  save.world.blocks = structuredClone(sim.blocks); keep(); audio.note(196, 0.07); audio.note(247, 0.06, 0.05);
}
const showSandbox = () => show(pages.sandbox(sim.suns, sim.disk, look.path, sim.falling), 'pause');
const setPreset = (i: number) => { Object.assign(feel, { preset: i }, PRESETS[i].feel); applyFeel(); };
const applyFeel = () => { audio.engine = feel.engine / 100; audio.music = feel.music / 100; sim.speed = 0.7 + feel.move / 170; sim.diskSpeed = 1.6 + feel.move / 40; keep(); };
let feelFrom: 'first' | 'pause' | 'sandbox' = 'first';
const refreshFeel = () => { const y = $('screen').scrollTop; if (feelFrom === 'pause') show(pages.pause(feel, kind), 'pause'); else show(pages.feel(feel), backTo === 'title' ? 'title' : 'pause'); $('screen').scrollTop = y; };

const ACT: Record<string, (v: string) => void> = {
  play: () => { if (save.feel) shaft(); else { feelFrom = 'first'; backTo = 'title'; show(pages.feel(feel), 'title'); } },
  preset: v => { setPreset(+v); refreshFeel(); audio.tune(330, 440); },
  read: () => { feel.read = !feel.read; keep(); if (!feel.read && 'speechSynthesis' in window) speechSynthesis.cancel(); refreshFeel(); if (feel.read) speak('I will read things to you.'); },
  feelDone: () => { keep(); if (feelFrom === 'sandbox') showSandbox(); else shaft(); },
  feelMenu: () => { feelFrom = 'sandbox'; backTo = 'pause'; show(pages.feel(feel), 'pause'); },
  shaft, free: () => roam(false), sandbox: () => roam(true),
  brief: v => { const m = MISSIONS.find(x => x.id === v)!; show(pages.brief(m), 'menu', `${m.title}. ${m.brief.do} ${m.brief.happens}`); },
  start: begin, restart: () => begin(mission!.id),
  log: v => { const y = $('screen').scrollTop; show(pages.log(save, v || save.facts.at(-1) || ''), 'menu'); if (v) { $('screen').scrollTop = y; const f = $('fact'); if (innerWidth < 760) f.scrollIntoView({ block: 'start' }); speak(`${FACTS[v].title}. ${FACTS[v].text}`); } },
  shelf: () => show(pages.shelf(save), 'menu'),
  pause: () => { if (kind === 'sandbox') showSandbox(); else { feelFrom = 'pause'; show(pages.pause(feel, kind), 'pause'); } },
  resume: fly, stay: () => { kind = 'free'; mission = null; sim.star = sim.altSky ? null : sim.star; fly(); },
  undo: () => { sim.rewindOut(); fly(); },
  finish: complete,
  bed: () => { fly(); if (!secret('bed')) card(SECRETS.bed.title, SECRETS.bed.text, 'Still true', 6); },
  card: () => { $('card').hidden = true; cardTime = 0; },
  dist: () => { const t = performance.now(); taps = [...taps.filter(x => t - x < 2500), t]; if (taps.length >= 5) { taps = []; look.pig = !look.pig; secret('pig'); audio.note(180, 0.2); audio.note(140, 0.25, 0.15); } },
  hint: () => { const h = run?.step?.hints; if (!h) return; card(`Hint ${run!.hints + 1} of ${h.length}`, h[run!.hints], 'Hint', 9); run!.hints = (run!.hints + 1) % h.length; },
  light: () => { if (sim.fire()) audio.note(1200, 0.25, 0, 'sine', 0.05); else if (sim.inside) card('Light cannot get out either', 'Down here, even light aimed straight up falls down.', KIND.predicted, 6); },
  probe: () => { if (sim.drop()) audio.note(330, 0.2); },
  cam: () => { look.first = !look.first; if (run) run.cameras++; audio.note(440); },
  build: () => { look.build = !look.build; bar(); }, place: () => place(),
  block: v => { look.block = v; bar(); audio.note(300, 0.05); },
  undoBlock: () => { if (sim.falling) return; if (sim.blocks.pop()) { save.world.blocks = structuredClone(sim.blocks); keep(); audio.note(150, 0.1); } },
  diskT: () => { sim.disk = save.world.disk = !sim.disk; keep(); showSandbox(); }, pathT: () => { look.path = !look.path; showSandbox(); },
  letGo: () => { sim.falling = true; fly(); card('Watch them go', 'They slow down and turn red at the edge, but you never see one cross it.', KIND.predicted); },
  putBack: () => { sim.falling = false; sim.blocks = structuredClone(save.world.blocks); showSandbox(); },
  clear: () => { if (!confirmClear) { confirmClear = true; const b = $('screen').querySelector('[data-do=clear]')!; b.textContent = 'Really clear all?'; return; } sim.blocks = []; save.world.blocks = []; sim.falling = false; keep(); showSandbox(); },
  smelt: v => smelt(+v), ironTry: () => { const i = furnace!.cells.indexOf(IRON); if (i >= 0) smelt(i); else text('fm', 'No iron yet. Keep smelting.'); },
  labPick: v => { if (v === 'giant') complete(); else { text('lm', 'Brave. You would be spaghetti. Look at the stretch numbers again.'); audio.note(130, 0.3); } },
  ending: v => {
    ending = v; if (!save.endings.includes(v)) save.endings.push(v); keep(); run!.ending = true; run!.update(1);
    if (v === 'wormhole') { sim.begin({ p: [0, 3, 13], suns: 6.5e9 }); sim.altSky = true; fly(); card('Somewhere else entirely', 'New stars. A different black hole. Wormholes fit the maths, but nobody has ever found one.', KIND['made-up'], 9); setTimeout(() => { if (ending === 'wormhole' && where === 'fly') complete(); }, 11000); }
    else if (v === 'white') { fly(); card('Time runs backwards', 'A white hole is a black hole played in reverse. So this is just Rewind, and that is the joke.', KIND.predicted, 9); sim.rewindOut(); }
    else { sim.tau = Math.max(sim.tau, FALL_SCREEN_SECONDS * 0.8); fly(); }
  },
};
document.addEventListener('click', e => { audio.wake(); const b = (e.target as Element).closest<HTMLElement>('[data-do]'); if (b?.dataset.do) ACT[b.dataset.do]?.(b.dataset.v ?? ''); });
document.addEventListener('submit', e => { e.preventDefault(); const t = $<HTMLInputElement>('signT').value.trim(); fly(); if (t) place(t); });
document.addEventListener('input', e => {
  const t = e.target as HTMLInputElement;
  if (t.dataset.feel) { (feel as unknown as Record<string, number>)[t.dataset.feel] = +t.value; feel.preset = -1; applyFeel(); document.querySelectorAll('[data-do=preset]').forEach(b => b.classList.remove('on')); }
  if (t.dataset.lab) { const r = Math.exp(Math.log(6) * (1 - +t.value / 100)); text('lr', r.toFixed(2)); $('labs').innerHTML = pages.labShips(r); if (r < 1.02 && !document.querySelector('[data-do=labPick]')) { text('lm', 'Both ships are at the edge. Which black hole would you rather visit?'); $('la').innerHTML = pages.labAsk(); speak('Which black hole would you rather visit?'); } }
  if (t.dataset.mass) { sim.suns = save.world.suns = pages.slideToMass(+t.value); text('mt', pages.sunsText(sim.suns)); $('hf').innerHTML = pages.holeFacts(sim.suns); if (+t.value === 0) secret('marble'); keep(); }
});

/* ---------- the furnace ---------- */
const HOT = ['#3f5fa8', '#7a5fc0', '#a8582a', '#b8622a', '#c9742e', '#d99a4a', '#7a2f1a'];
function drawFurnace() { const f = furnace!; $('core').innerHTML = pages.furnaceCells(f); $('ff').innerHTML = pages.furnaceFuel(f); $('els').innerHTML = pages.furnaceRow(f); ($('screen').firstElementChild as HTMLElement).style.setProperty('--hot', HOT[f.done ? IRON : f.stage]); }
function smelt(i: number) {
  const f = furnace!, r = f.tap(i);
  if (r === 'iron' || (r === 'done' && f.cells[i] === IRON && $('core').dataset.over)) { text('fm', 'This does not smelt. Fusing iron uses energy instead of making it.'); secret('iron'); audio.note(90, 0.3); return; }
  if (r === 'alone') { const b = $('core').children[i]; b.classList.add('no'); setTimeout(() => b.classList.remove('no'), 300); text('fm', 'That one is on its own. Find two that touch.'); return; }
  drawFurnace(); audio.note(260 + f.stage * 60, 0.12, 0, 'triangle', 0.08);
  if (r === 'stage') { text('fm', 'That fuel is nearly gone. The core gets hotter and starts burning the next one.'); audio.tune(330, 392, 494); }
  if (r === 'done') { $('core').dataset.over = '1'; text('fm', 'You made iron! Go on, try to smelt it. Then watch what gravity does.'); $('screen').querySelector('[data-do=shaft]')!.outerHTML = '<button class="slab bt go" data-do="collapse">Watch it collapse</button>'; }
}
ACT.collapse = () => {
  const c = $('core'); if (c.classList.contains('fallin')) return; c.classList.add('fallin'); text('fm', 'No energy, no push. The whole core falls in.'); [220, 185, 147, 110, 73].forEach((n, i) => audio.note(n, 0.5, i * 0.4, 'triangle', 0.1));
  setTimeout(() => { if (where === 'furnace') complete(); }, 3000);
};

/* ---------- flying ---------- */
const input = new Input($<HTMLCanvasElement>('gl'), () => where === 'fly', p => { if (p === 'menu') { if (where === 'fly') ACT.pause(''); else if (where === 'pause' && $('screen').querySelector('[data-do=resume]')) fly(); } else if (where === 'fly') ACT[p === 'camera' ? 'cam' : p](''); }, () => audio.wake());
$('menuB').innerHTML = icon('menu'); $('goB').innerHTML = `${icon('go')}Go`; $('bkB').innerHTML = `${icon('back')}Back`;
input.hold($('goB'), input.thrust(1)); input.hold($('bkB'), input.thrust(-1));
if (matchMedia('(pointer:fine) and (min-width:760px)').matches) $('steer').textContent = 'Drag or arrow keys to steer. W and S for Go and Back. F light, E probe, C camera, R rewind, H hint';
document.addEventListener('visibilitychange', () => { if (document.hidden && where === 'fly') ACT.pause(''); });

const yOf = (r: number) => r > 1 ? 82 - 72 * Math.log(r) / Math.log(20) : 82 + 18 * (1 - r);
$('marks').innerHTML = ([[12, 'Space'], [3, 'Last safe orbit'], [1.5, 'Light circles'], [1, 'The edge']] as const).map(([r, n]) => `<span style="top:${yOf(r)}%">${n}</span>`).join('');
const clock = (s: number) => { s = Math.floor(Math.max(0, s)); const d = Math.floor(s / 86400); return `${d ? `${d}d ` : ''}${Math.floor(s % 86400 / 3600)}:${String(Math.floor(s % 3600 / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`; };
function goal(first = false) {
  const s = run?.step; $('goal').hidden = !s; if (!s) return;
  text('g1', s.title); text('g2', s.text); $('hint').hidden = !s.hints; if (first) speak(`${s.title}. ${s.text}`);
}
function hud() {
  text('cs', clock(sim.ship)); text('ch', sim.inside ? 'No signal' : clock(sim.home));
  const y = clamp(yOf(sim.r), 0, 99); $('dot').style.top = $('dist').style.top = `${y}%`; text('dist', sim.r.toFixed(sim.r < 3 ? 2 : 1));
  for (const s of $('marks').children as HTMLCollectionOf<HTMLElement>) s.style.opacity = Math.abs(parseFloat(s.style.top) - y) < 9 ? '0' : '.9';
  if (cardTime <= 0) $('card').hidden = true;
  goal();
  const m = run?.step?.meter, t = m === 'line' ? `Line-up ${sim.lineup.toFixed(1)}` : m === 'gain' ? `Home is ${Math.max(0, run!.gained).toFixed(1)} minutes ahead` : m === 'rode' ? `${Math.min(180, run!.rode).toFixed(0)} of 180 degrees` : sim.inside && !ending ? `Centre in ${Math.max(0, FALL_SCREEN_SECONDS - sim.tau).toFixed(0)} s${sim.suns < GIANT / 2 || sim.suns > GIANT * 2 ? ' of game time' : ''}` : '';
  $('meter').hidden = !t; text('meter', t);
  const g = sim.gates.find(q => !q.passed), a = $('arrow'); a.hidden = true;
  if (g) {
    const q = view.project(sim, g.p); let { x, y: v } = q; if (q.behind || Math.max(Math.abs(x), Math.abs(v)) > 0.9) {
      if (q.behind && Math.abs(x) < 0.3) x = 0.3 * (Math.sign(x) || 1);
      const k = 0.8 / Math.max(Math.abs(x), Math.abs(v)); x *= k; v *= k;
      a.hidden = false; a.style.transform = `translate(${(x * 0.5 + 0.5) * innerWidth}px,${(0.5 - v * 0.42) * innerHeight}px) rotate(${Math.atan2(x, v)}rad)`;
    }
  }
}
function events() {
  for (const e of sim.events.splice(0)) {
    if (e === 'crossed') { audio.note(65, 1.4, 0, 'triangle', 0.12); if (kind !== 'mission') learn('horizon'); }
    if (e === 'gate') audio.tune(523, 784);
    if (e === 'probe') learn('probe');
    if (e === 'swallowed') card('Swallowed', 'That light is not coming back. Aim a little further from the black circle.', 'Light gun', 6);
    if (e === 'bent') { const b = sim.ray!.bend; card(`Bent by ${b.toFixed(0)} degrees`, b < 25 ? 'Aim closer to the black circle to bend it more.' : 'Light always takes the straightest path. Here, space itself is curved.', 'Light gun', 6); }
    if (e === 'looped') { const n = sim.ray!.loops; if (!(n >= 2 && secret('boomerang'))) card('It looped!', `Your light went ${n.toFixed(1)} times around the hole, then escaped. That is a hard shot.`, 'Light gun', 8); }
    if (e === 'cooked' || e === 'centre') { audio.note(110, 0.8, 0, 'triangle', 0.1); if (kind !== 'mission') learn(e === 'cooked' ? 'tide' : 'centre', false); if (run) tickGoals(1 / 60); show(pages.ended(e, sim.tide, ending === 'singularity'), 'pause', e === 'cooked' ? "You're cooked." : FACTS.centre.text); }
    if (e === 'rewound' && ending === 'white') setTimeout(() => { if (ending === 'white' && where === 'fly') complete(); }, 4000);
  }
}
function tickGoals(dt: number) {
  const s = run?.update(dt); if (!s) return;
  if (s.fact) learn(s.fact); audio.tune(392, 523);
  if (run!.finished) { if (mission!.kind !== 'endings') { const r = run; setTimeout(() => { if (run === r && where === 'fly') complete(); }, s.fact ? 4500 : 900); } } else goal(true);
}
function explore(dt: number) {
  if (sim.inside || sim.dead || sim.autoRewind) return;
  if (!sim.altSky) for (const t of THINGS) if (dist(t.id === 'magpie' ? view.magpie : t.p, sim.p) < t.near) { if (t.id === 'magpie') follow = true; secret(t.id); }
  for (const b of sim.blocks) if (b.text && cardTime <= 0 && dist(b.p, sim.p) < 1.6) card('A sign', b.text, 'Written by you', 3);
  if (sim.gain > 3600) secret('lag');
  six = sim.r >= 6.65 && sim.r < 6.75 && Math.abs(sim.thrust) < 0.04 ? six + dt : 0; if (six > 1.2) secret('six');
  if (kind === 'mission' || cardTime > 0) return;
  const near: [string, boolean][] = [['disk', sim.disk && sim.r < 9.5], ['lens', sim.r < 5], ['isco', sim.disk && sim.r < 3], ['clock', sim.r < 2.2], ['photon', sim.r < 1.55], ['tide', kind === 'free' && sim.tide > 4]];
  const f = near.find(([id, yes]) => yes && !save.facts.includes(id)); if (f) learn(f[0]);
}
function aim(dt: number) {
  const on = (mission?.aim && kind === 'mission') || (kind === 'sandbox' && look.path); aimT -= dt; if (aimT > 0) return; aimT = 0.1;
  const y = on && !sim.inside ? traceLight(sim.p, sim.forward, 0.04) : null; preview = y && kind === 'sandbox' ? y.points : null;
  $('aim').className = !y ? '' : y.out === 'swallowed' ? 'bad' : y.loops >= 1 ? 'hit' : '';
}

/* ---------- the loop ---------- */
const STEP = 1 / 60; let last = performance.now(), owed = 0, idle = 0, endT = 0;
function frame(now: number) {
  requestAnimationFrame(frame); const raw = (now - last) / 1000; last = now; const dt = Math.min(raw, 0.1);
  if (where === 'fly') {
    owed += dt; const c = input.read();
    while (owed >= STEP) { owed -= STEP; sim.step(STEP, c); if (run) tickGoals(STEP); events(); if (where !== 'fly') { owed = 0; break; } }
    if (where === 'fly') {
      cardTime -= dt; explore(dt); aim(dt); hud();
      if (mission?.kind === 'endings' && !ending) { endT += dt; if (endT > 5) { endT = 0; show(pages.endings(save.endings), 'pause', 'Pick an ending.'); } } else endT = 0;
    }
  } else { input.read(); if (where === 'title') { idle += dt; sim.p = [Math.sin(idle * 0.05) * 13, 2.1, Math.cos(idle * 0.05) * 13]; sim.r = 13.2; sim.face([0, innerHeight > innerWidth ? 0 : -0.4, 0]); sim.diskTime += dt * sim.diskSpeed; } }
  if (where === 'furnace' && furnace) { furnace.tick(dt); $('fg').style.width = `${furnace.done ? 100 : 52 + furnace.stage * 7}%`; $('fe').style.width = `${furnace.done ? 4 : furnace.energy}%`; }
  audio.update(where === 'fly', sim.inside ? 0 : shipRate(Math.max(1.01, sim.r)), sim.thrust);
  if (where === 'title' || where === 'fly' || where === 'pause') view.render(sim, { first: look.first && where !== 'title', pig: look.pig, ties: save.secrets.includes('magpie'), glow: feel.glow / 100, move: feel.move / 100, ship: where !== 'title', ghost: kind === 'sandbox' && look.build && !sim.falling && where === 'fly' ? { p: spot(), kind: look.block } : null, path: preview, follow }, raw);
}
applyFeelQuietly(); show(pages.title(), 'title'); requestAnimationFrame(frame);
function applyFeelQuietly() { const f = save.feel; applyFeel(); save.feel = f; store(save, box); }
Object.assign(window, { game: { sim, save, view, look, ACT, get run() { return run; }, get where() { return where; }, get furnace() { return furnace; }, IDLE, tide, mul } });
