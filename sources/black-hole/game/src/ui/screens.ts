/** Full-page screens as HTML. No game logic: buttons carry data-do and data-v, handled in main.ts. */
import { FACTS, KIND, MISSIONS, type Mission, SECRETS } from '../content';
import { ELEMENTS, type Furnace, IRON } from '../furnace';
import { GIANT, horizonKm, tide } from '../physics';
import { PRESETS, type Feel, type Save } from '../save';
import { clamp } from '../vec';
import { icon } from './icons';

const btn = (d: string, label: string, v = '', cls = '') => `<button type="button" class="slab bt ${cls}" data-do="${d}" data-v="${v}">${label}</button>`;
const page = (body: string, cls = 'solid', wide = false) => `<div class="pg ${cls}"><div class="in ${wide ? 'wide' : ''}">${body}</div></div>`;
export const esc = (s: string) => s.replace(/[&<>"']/g, c => `&#${c.charCodeAt(0)};`);

export const title = () => `<div class="pg title"><div><h1 class="wood px">Never dig straight down</h1><div class="wood post"></div></div>
<div><p>A black hole you can fly into. The gravity, the light and the clocks follow real physics.</p>${btn('play', 'Play')}</div></div>`;

const SLIDES: [keyof Feel, string][] = [['engine', 'Engine and effects sound'], ['music', 'Music'], ['glow', 'Glow'], ['move', 'Movement']];
const feelBody = (f: Feel) => `<div class="rowx">${PRESETS.map((p, i) => btn('preset', p.name, String(i), f.preset === i ? 'on' : '')).join('')}</div>
${SLIDES.map(([k, n]) => `<div><label for="f-${k}">${n}</label><input type="range" id="f-${k}" data-feel="${k}" min="0" max="100" value="${f[k]}"></div>`).join('')}
<div class="rowx"><b style="flex:1">Read words aloud</b><button class="slab bt ${f.read ? 'on' : ''}" style="flex:0 1 90px" data-do="read" aria-pressed="${f.read}">${f.read ? 'On' : 'Off'}</button></div>`;
export const feel = (f: Feel) => page(`<div class="slab box"><h2>Set the feel</h2><p>Change it any time from the menu.</p>${feelBody(f)}</div>${btn('feelDone', 'Looks good', '', 'go')}`, 'dim');

export const shaft = (s: Save) => {
  const next = MISSIONS.findIndex(m => !s.done.includes(m.id));
  return page(`<div class="hd"><h2>The shaft</h2></div><ul class="mine">${MISSIONS.map((m, i) => {
    const done = s.done.includes(m.id), now = i === next;
    return `<li><button class="${now ? 'wood' : done ? 'slab' : 'slab far'}" data-do="brief" data-v="${m.id}">${icon(m.icon)}<span><b>${m.title}</b><small>${m.tag}</small></span><i>${done ? 'Done' : now ? 'Play' : 'Skip to'}</i></button></li>`;
  }).join('')}</ul><div class="rowx">${btn('free', 'Fly freely')}${btn('sandbox', 'Sandbox')}</div><div class="rowx">${btn('log', `Discoveries ${s.facts.length}/${Object.keys(FACTS).length}`)}${btn('shelf', `Secrets ${s.secrets.length}/${Object.keys(SECRETS).length}`)}</div>`);
};

export const brief = (m: Mission) => page(`<div class="wood box"><h2>${m.title}</h2></div><div class="slab box"><dl><div><dt>What you do</dt><dd>${m.brief.do}</dd></div><div><dt>What will happen</dt><dd>${m.brief.happens}</dd></div>
<div><dt>How long</dt><dd>About ${m.brief.minutes} minutes. No timer.</dd></div><div><dt>Done when</dt><dd>${m.brief.done}</dd></div></dl></div><div class="rowx">${btn('shaft', 'Back')}${btn('start', 'Start', m.id, 'go')}</div>`);

export const pause = (f: Feel, mode: string) => page(`<div class="slab box"><h2>Paused</h2>${btn('resume', 'Keep flying', '', 'go')}<div class="rowx">${mode === 'mission' ? btn('restart', 'Start again') : ''}${btn('shaft', 'Leave')}${btn('bed', 'Go to bed')}</div></div><div class="slab box"><h3>Feel</h3>${feelBody(f)}</div>`, 'dim');

export const ended = (how: 'cooked' | 'centre', g: number, last: boolean) => page(`<div class="slab box"><h2>${how === 'cooked' ? "You're cooked" : 'The centre'}</h2>${how === 'cooked'
  ? `<p>The front of your ship was pulled ${g.toFixed(0)} g harder than the back, across just 2 metres. Now it is spaghetti.</p><p>Strange but true: a bigger black hole is gentler at the edge.</p>`
  : `<p>${FACTS.centre.text}</p><p>What really happens? Nobody knows yet. That job is still open.</p>`}</div>${last ? btn('finish', 'Finish', '', 'go') : btn('undo', 'Rewind', '', 'go')}`, 'dim');

export const done = (m: Mission, facts: string[], next: Mission | undefined) => page(`<div class="wood box"><h2>${next ? 'Mission done' : 'You did the lot'}</h2><p>${m.title}</p></div>
${facts.map(f => `<div class="slab box"><h3>${FACTS[f].title}</h3><p>${FACTS[f].text}</p><details><summary class="bt" style="padding:8px 0">More</summary><p>${FACTS[f].more}</p></details><span class="tag">${KIND[FACTS[f].kind]}</span></div>`).join('')}
${next ? btn('brief', `Next: ${next.title}`, next.id, 'go') : btn('sandbox', 'Go and build something', '', 'go')}<div class="rowx">${m.kind === 'flight' ? btn('stay', 'Keep flying here') : ''}${m.kind === 'endings' ? btn('start', 'Try another ending', m.id) : ''}${btn('shaft', 'The shaft')}</div>`, m.kind === 'flight' || m.kind === 'endings' ? 'dim' : 'solid');

const DOORS = [
  ['singularity', 'back', 'The singularity', 'Follow the maths until it breaks.', 'predicted'],
  ['wormhole', 'hole', 'The wormhole', 'Pop out somewhere else entirely.', 'made-up'],
  ['white', 'light', 'The white hole', 'Get spat back out.', 'predicted'],
] as const;
export const endings = (seen: string[]) => page(`<div class="wood box"><h2>Pick an ending</h2></div>${DOORS.map(([id, i, n, t, k]) => `<button class="slab bt" style="display:flex;gap:14px;text-align:left;align-items:center" data-do="ending" data-v="${id}">${icon(i, true)}<span><b style="font-size:20px">${n}</b><br><span style="font-weight:400">${t}</span><br><span class="tag">${id === 'white' ? 'Allowed by the maths, never seen' : KIND[k]}</span>${seen.includes(id) ? ' <span class="tag">Tried</span>' : ''}</span></button>`).join('')}`, 'dim');

const chart = `<p>One hour hovering at each height is this long back home:</p><div class="bars">${([['10', 1.05], ['3.0', 1.22], ['1.5', 1.73], ['1.1', 3.32], ['1.01', 10.05]] as const).map(([r, h]) => `<span>${r}</span><i style="width:${h * 9.9}%"></i><span>${h.toFixed(h > 9 ? 1 : 2)} h</span>`).join('')}</div>`;
export const log = (s: Save, pick: string) => {
  const f = s.facts.includes(pick) ? FACTS[pick] : null;
  return page(`<div class="hd"><h2>Discoveries</h2>${btn('shaft', 'Back')}</div><div class="logs"><ul class="list">${Object.entries(FACTS).map(([id, x]) => s.facts.includes(id) ? `<li><button class="slab ${id === pick ? 'on' : ''}" data-do="log" data-v="${id}">${icon('star')}<b>${x.title}</b></button></li>` : `<li><div class="slab no">${icon('lock')}<span>Not found yet</span></div></li>`).join('')}</ul>
<div class="slab box" id="fact">${f ? `<h2>${f.title}</h2><p>${f.text}</p>${pick === 'clock' ? chart : ''}<p>${f.more}</p><span class="tag">${KIND[f.kind]}</span>` : '<h2>Nothing here yet</h2><p>Go and find something strange. It will turn up here.</p>'}</div></div>`, 'solid', true);
};
export const shelf = (s: Save) => page(`<div class="hd"><h2>Secrets</h2>${btn('shaft', 'Back')}</div><ul class="list">${Object.entries(SECRETS).map(([id, x]) => s.secrets.includes(id) ? `<li><div class="wood">${icon('star')}<span><b>${x.title}</b><br>${x.text}</span></div></li>` : `<li><div class="slab no">${icon('lock')}<span>${x.hint}</span></div></li>`).join('')}</ul>`);

export const furnace = () => page(`<div class="wood box"><h3>Keep the star alive</h3><p id="fm" aria-live="polite">Tap two or more matching blocks that touch. They smelt into something heavier.</p></div>
<div class="fur"><div class="core" id="core"></div><div style="display:grid;gap:12px"><div class="slab box" id="ff"></div><div class="slab box"><b>Gravity pushing in</b><div class="meter"><i id="fg" style="background:#8a6fe0"></i></div><b>Energy pushing out</b><div class="meter"><i id="fe" style="background:var(--home)"></i></div></div><div class="els" id="els"></div><div class="rowx">${btn('ironTry', 'Smelt the iron')}${btn('shaft', 'Leave')}</div></div></div>`, 'star', true);
export const furnaceCells = (f: Furnace) => f.cells.map((c, i) => `<button data-do="smelt" data-v="${i}" style="background:${ELEMENTS[c].c}" aria-label="${ELEMENTS[c].n}">${ELEMENTS[c].s}</button>`).join('');
export const furnaceFuel = (f: Furnace) => f.done ? '<b>The core is iron</b><p>The fire is out. Gravity wins.</p>' : `<b>Burning: ${ELEMENTS[f.stage].n}</b><p>In a star 25 times heavier than the Sun, this fuel lasts ${ELEMENTS[f.stage].lasts}.</p>`;
export const furnaceRow = (f: Furnace) => ELEMENTS.map((e, i) => `<div class="slab ${i === (f.done ? IRON : f.stage) ? 'now' : ''}"><span style="color:${e.c}">${e.s}</span><small>${e.n}</small></div>`).join('');

const PARTS = ['#ffa04d', '#e9e4f5', '#4fc9d6', '#e9e4f5', '#8a6fe0', '#e9e4f5', '#4a4266'];
const num = (g: number) => g >= 1 ? `${g < 10 ? g.toFixed(1) : Math.round(g)} g` : `${g.toPrecision(1).replace(/e.*/, '') && g.toFixed(7).replace(/(\.0*[1-9]).*/, '$1')} g`;
export const labShips = (r: number) => ([['Small hole', '5,000 Suns', 5000], ['Giant hole', '4.3 million Suns', GIANT]] as const).map(([n, m, suns]) => {
  const g = tide(r, suns), s = 1 + g * 0.1, broke = g > 20, h = 17 * Math.min(s, 6) ** 0.62, w = 32 / Math.sqrt(Math.min(s, 9)), gap = broke ? h * 1.35 : h * 1.02;
  return `<div class="slab box"><h3>${n}</h3><p>${m}</p><div class="tube">${PARTS.map((c, i) => `<i style="width:${w}px;height:${h}px;margin-left:${-w / 2}px;top:calc(50% + ${(i - 3) * gap - h / 2}px);background:${c}"></i>`).join('')}</div><b>Stretch</b><div class="meter"><i style="width:${clamp((Math.log10(g) + 8) / 10, 0.02, 1) * 100}%;background:${broke ? 'var(--bad)' : 'var(--ship)'}"></i></div><b style="font-size:20px;color:${broke ? 'var(--bad)' : 'var(--ship)'}">${num(g)}</b><p>${broke ? 'Spaghetti' : g > 1 ? 'Ouch' : 'Did not feel a thing'}</p></div>`;
}).join('');
export const lab = () => page(`<div class="wood box"><h3>Which one is safer?</h3><p id="lm" aria-live="polite">Lower both ships to the edge and find out.</p></div><div class="slab box"><label for="lh">Height: <span id="lr">6.00</span></label><input type="range" id="lh" min="0" max="100" value="0" data-lab="1"></div><div class="rowx" id="la"></div><div class="labs" id="labs">${labShips(6)}</div>${btn('shaft', 'Leave')}`, 'solid', true);
export const labAsk = () => btn('labPick', 'I pick the small hole', 'small') + btn('labPick', 'I pick the giant hole', 'giant');

const short = (n: number, u: string) => `${n >= 1000 ? Math.round(n).toLocaleString('en-AU') : n >= 100 ? n.toFixed(0) : n >= 10 ? n.toPrecision(3).replace(/\.0$/, '') : n.toPrecision(2)} ${u}`;
export const sunsText = (s: number) => s < 1e-3 ? `${short(s / 3.003e-6, 'Earths')}` : s >= 1e9 ? short(s / 1e9, 'billion Suns') : s >= 1e6 ? short(s / 1e6, 'million Suns') : short(s, 'Suns');
export const sizeText = (s: number) => { const km = horizonKm(s); return km < 0.001 ? short(km * 1e6, 'mm') : km < 1 ? short(km * 1000, 'metres') : km >= 1e9 ? short(km / 1e9, 'billion km') : km >= 1e6 ? short(km / 1e6, 'million km') : short(km, 'km'); };
export const holeFacts = (s: number) => { const g = tide(1, s); return `<p>From centre to edge: <b>${sizeText(s)}</b></p><p>Stretch at the edge: <b>${g > 1e6 ? 'off the scale' : g < 1e-4 ? 'too small to feel' : `${g.toPrecision(2)} g`.replace(/(\d)\.?(\d)?e\+(\d+)/, (_, a, b, e) => Number(`${a}.${b ?? 0}e${e}`).toLocaleString('en-AU'))}</b></p>`; };
export const sandbox = (suns: number, disk: boolean, path: boolean, falling: boolean) => page(`<div class="slab box"><h2>Your black hole</h2><p>Nothing here can go wrong.</p><div><label for="mass">Weight: <span id="mt">${sunsText(suns)}</span></label><input type="range" id="mass" data-mass="1" min="0" max="1000" value="${massToSlide(suns)}"></div><div id="hf">${holeFacts(suns)}</div>
<div class="rowx">${btn('diskT', `Gas disk ${disk ? 'on' : 'off'}`, '', disk ? 'on' : '')}${btn('pathT', `Light paths ${path ? 'on' : 'off'}`, '', path ? 'on' : '')}</div></div>
<div class="slab box"><h3>Your blocks</h3><div class="rowx">${falling ? btn('putBack', 'Put them back') : btn('letGo', 'Let them fall in')}${btn('clear', 'Clear all')}</div></div>${btn('resume', 'Keep building', '', 'go')}<div class="rowx">${btn('bed', 'Go to bed')}${btn('feelMenu', 'Feel')}${btn('shaft', 'Leave')}</div>`, 'dim');
const LO = Math.log(3.003e-6), HI = Math.log(4e10);
export const massToSlide = (s: number) => Math.round((Math.log(s) - LO) / (HI - LO) * 1000);
export const slideToMass = (v: number) => Math.exp(LO + (HI - LO) * v / 1000);
export const signText = () => page(`<form class="slab box" data-form="sign"><h2>Hide a sign</h2><p>Anyone who flies up to it can read it.</p><input type="text" id="signT" maxlength="80" aria-label="Message" placeholder="Type a message" autocomplete="off"><div class="rowx">${btn('resume', 'Cancel')}<button class="slab bt go" type="submit">Place sign</button></div></form>`, 'dim');
export const noGraphics = () => page('<div class="slab box"><h2>This browser cannot draw the black hole</h2><p>The game needs WebGL 2. Try the newest Chrome, Edge, Firefox or Safari.</p></div>');
