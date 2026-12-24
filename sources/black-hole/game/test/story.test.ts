import { describe, expect, it } from 'vitest';
import { FACTS, KIND, MISSIONS, SECRETS, factsOf } from '../src/content';
import { ICON } from '../src/ui/icons';
import { IDLE, Sim } from '../src/sim';
import { Runner } from '../src/missions';
import { traceLight } from '../src/physics';
import { Furnace, IRON, SIZE } from '../src/furnace';
import { blank, load, store } from '../src/save';
import { type V3, basis, mul } from '../src/vec';

const DT = 1 / 60;
/** A robot pilot: plays each goal the way its instructions describe. */
function play(id: string) {
  const m = MISSIONS.find(x => x.id === id)!, sim = new Sim(m.start), run = new Runner(m, sim), facts: string[] = [];
  let t = 0;
  const go = (at: V3 | null, thrust: number, extra = {}) => { if (at) sim.face(at); sim.step(DT, { ...IDLE, go: thrust, ...extra }); };
  while (!run.finished && t < 240) {
    t += DT;
    const g = run.step!.until, gate = sim.gates.find(x => !x.passed), hole: V3 = [0, 0, 0];
    if (sim.autoRewind) go(null, 0);
    else if (g.turned) go(null, 0, { x: 1 });
    else if (g.gates) go(gate!.p, 1);
    else if (g.camera) { run.cameras++; go(null, 0); }
    else if (g.rewound) go(null, 0, { rewind: true });
    else if (g.line) { const spot = mul(sim.star!, -12); if (sim.lineup > g.line * 0.6) go(spot, 1); else go(hole, 0); if (g.line > 10) go(hole, 0); }
    else if (g.gain) go(hole, sim.r > 1.6 ? 1 : 0);
    else if (g.riding) go([0, -0.2, 6], 1);
    else if (g.rode) go(null, 0);
    else if (g.bend || g.loops) {
      if (!sim.ray || sim.ray.told) {
        sim.face(hole); const yaw = sim.yaw; let best = 0, pick = yaw;
        for (let a = 0; a < 2.6; a += 0.002) { const y = traceLight(sim.p, basis(yaw + a, sim.pitch).f, 0.04); if (y.out === 'escaped' && y.loops > best) { best = y.loops; pick = yaw + a; } }
        sim.yaw = pick; sim.fire();
      }
      go(null, 0);
    }
    else if (g.above && g.below) go(hole, sim.r > (g.above + g.below) / 2 ? 0.4 : 0);
    else if (g.lookOut && sim.inside) { sim.pitch = 0; sim.yaw = Math.atan2(-sim.p[0], -sim.p[2]); go(null, 0); }
    else if (g.dead) go(null, 1);
    else if (g.above) { if (sim.dead) sim.rewindOut(); go(hole, -1); }
    else if (g.ending) { run.ending = true; go(null, 0); }
    else go(hole, 1);
    const s = run.update(DT);
    if (s?.fact) facts.push(s.fact);
  }
  return { run, t, facts, sim };
}

describe('content', () => {
  it('every fact says how sure science is', () => { for (const f of Object.values(FACTS)) { expect(KIND[f.kind]).toBeTruthy(); expect(f.more.length).toBeGreaterThan(20); } });
  it('missions point at real facts and icons', () => {
    expect(MISSIONS).toHaveLength(9);
    for (const m of MISSIONS) { expect(ICON).toHaveProperty(m.icon); for (const f of factsOf(m)) expect(FACTS).toHaveProperty(f); }
  });
  it('every fact can be found', () => {
    const found = new Set([...MISSIONS.flatMap(factsOf), 'probe']); // the probe fact comes from dropping one
    expect(Object.keys(FACTS).filter(f => !found.has(f))).toEqual([]);
  });
  it('has twelve secrets with hints', () => { expect(Object.keys(SECRETS)).toHaveLength(12); for (const s of Object.values(SECRETS)) expect(s.hint).toBeTruthy(); });
});

describe('every flying mission can be finished', () => {
  for (const m of MISSIONS.filter(x => x.kind === 'flight' || x.kind === 'endings')) it(m.title, () => {
    const { run, t } = play(m.id);
    expect(run.finished, `stuck on "${run.step?.title}" after ${t.toFixed(0)}s`).toBe(true);
    expect(t).toBeLessThan(m.brief.minutes * 60);
  });
});

describe('the world', () => {
  it('hovering holds still', () => { const s = new Sim({ p: [0, 0, 1.4] }); for (let i = 0; i < 3600; i++) s.step(DT, IDLE); expect(s.r).toBeCloseTo(1.4, 6); });
  it('a small hole breaks the ship before the edge, a giant one does not', () => {
    const small = new Sim({ p: [0, 0, 5], suns: 5000 }), giant = new Sim({ p: [0, 0, 5] });
    for (let i = 0; i < 1500; i++) for (const s of [small, giant]) s.step(DT, { ...IDLE, go: 1 });
    expect(small.dead).toBe('cooked'); expect(small.r).toBeGreaterThan(1); expect(giant.inside).toBe(true);
  });
  it('rewind restores the past exactly', () => {
    const s = new Sim(); const before = [...s.p];
    for (let i = 0; i < 300; i++) s.step(DT, { ...IDLE, go: 1, x: 0.4 });
    for (let i = 0; i < 400; i++) s.step(DT, { ...IDLE, rewind: true });
    expect(s.p).toEqual(before); expect(s.home).toBe(0);
  });
  it('rewind gets you out from the centre', () => { const { sim } = play('dig'); expect(sim.r).toBeGreaterThan(1.3); expect(sim.inside).toBe(false); });
});

describe('the furnace', () => {
  it('always reaches iron, whatever the luck', () => {
    for (let seed = 1; seed <= 200; seed++) {
      let x = seed; const f = new Furnace(() => (x = x * 16807 % 2147483647) / 2147483647); let taps = 0;
      while (!f.done && taps < 60) { const i = f.cells.findIndex((c, k) => c === f.stage && f.group(k).length > 1); expect(i).toBeGreaterThanOrEqual(0); f.tap(i); taps++; }
      expect(f.done).toBe(true); expect(f.cells).toContain(IRON); expect(f.cells).toHaveLength(SIZE * SIZE);
    }
  });
});

describe('saving', () => {
  const box = (init: Record<string, string> = {}) => ({ getItem: (k: string) => init[k] ?? null, setItem: (k: string, v: string) => { init[k] = v; } });
  it('round-trips', () => { const b = box(), s = blank(); s.done = ['school']; store(s, b); expect(load(b)).toEqual(s); });
  it('keeps secrets from the concept', () => { expect(load(box({ nds1: '{"eggs":["bear"]}' })).secrets).toEqual(['bear']); });
  it('survives damage and blocked storage', () => {
    expect(load(box({ 'never-dig': '{oops' }))).toEqual(blank());
    expect(load({ getItem() { throw new Error('blocked'); }, setItem() { throw new Error('blocked'); } })).toEqual(blank());
  });
});
