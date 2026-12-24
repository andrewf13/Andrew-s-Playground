/** The game world. One step(dt, control) function; nothing here knows how it is drawn. */
import { type V3, add, angle, basis, clamp, dist, dot, len, mix, mul, nrm } from './vec';
import { GIANT, type LightPath, engineGrip, fallHeight, fallSeconds, infall, orbitRate, shipRate, tide, traceLight } from './physics';

export interface Control { x: number; y: number; go: number; rewind: boolean }
export const IDLE: Control = { x: 0, y: 0, go: 0, rewind: false };
export type SimEvent = 'crossed' | 'cooked' | 'centre' | 'swallowed' | 'bent' | 'looped' | 'probe' | 'gate' | 'rewound';
export interface Gate { p: V3; passed: boolean }
export interface Placed { p: V3; kind: string; text?: string; r?: number }
export interface Start { p?: V3; yaw?: number; pitch?: number; suns?: number; disk?: boolean; star?: V3; gates?: V3[]; fallIn?: boolean }

const CLOCK_SPEED = 60;                       // outside, clocks run 60 times fast
const BREAKS_AT = 20;                         // g across 2 metres
export const FALL_SCREEN_SECONDS = fallSeconds(GIANT); // the giant hole falls in real time
const SNAPS = 6000;
interface Snap { p: V3; yaw: number; pitch: number; ship: number; home: number; inside: boolean; tau: number }

export class Sim {
  p: V3 = [0, 2.6, 13.6]; yaw = 0; pitch = -0.19; r = 14;
  turnX = 0; turnY = 0; thrust = 0;
  ship = 0; home = 0; time = 0; diskTime = 0;
  inside = false; tau = 0; dead: '' | 'cooked' | 'centre' = '';
  suns = GIANT; disk = true; diskSpeed = 3; invincible = false; star: V3 | null = null; speed = 1; altSky = false;
  probe: { p: V3; r: number; t: number; landed: boolean } | null = null;
  ray: (LightPath & { shown: number; told: boolean }) | null = null;
  gates: Gate[] = []; blocks: Placed[] = []; falling = false;
  history: Snap[] = []; autoRewind = false; events: SimEvent[] = [];
  /** Running totals that mission goals measure against. */
  seen = { turned: 0, bend: 0, loops: 0, probes: 0, rewound: 0, rode: 0, gates: 0 };
  riding = false;
  private tick = 0;

  constructor(s: Start = {}) { this.begin(s); }

  begin(s: Start) {
    Object.assign(this, { thrust: 0, turnX: 0, turnY: 0, ship: 0, home: 0, inside: false, tau: 0, dead: '', probe: null, ray: null, history: [], autoRewind: false, falling: false, altSky: false, events: [] });
    this.seen = { turned: 0, bend: 0, loops: 0, probes: 0, rewound: 0, rode: 0, gates: 0 };
    this.p = s.p ? [...s.p] : [0, 2.6, 13.6];
    this.suns = s.suns ?? GIANT; this.disk = s.disk ?? true; this.star = s.star ? nrm(s.star) : null;
    this.gates = (s.gates ?? []).map(p => ({ p, passed: false }));
    this.r = len(this.p);
    this.face([0, 0, 0]);
    if (s.yaw !== undefined) this.yaw = s.yaw;
    if (s.pitch !== undefined) this.pitch = s.pitch;
    // really fly in, so that rewind has a true past to play back
    if (s.fallIn) { for (let i = 0; i < 6000 && !(this.inside && this.r < 0.9); i++) this.step(1 / 60, { x: 0, y: 0, go: this.inside ? 0 : 1, rewind: false }); this.events = []; }
  }

  face(at: V3) { const d = nrm(add(at, this.p, -1)); this.pitch = clamp(Math.asin(d[1]), -1.45, 1.45); this.yaw = Math.atan2(-d[0], -d[2]); }
  get forward(): V3 { return basis(this.yaw, this.pitch).f; }
  get tide() { return tide(Math.max(this.r, 0.012), this.suns); }
  get gain() { return this.home - this.ship; }
  /** How far the ship is from putting the hole exactly in front of the marked star, in degrees. */
  get lineup() { return this.star ? angle(mul(this.p, -1), this.star) : 180; }
  /** 1 when looking straight back out at the sky. */
  get lookingOut() { return dot(this.forward, nrm(this.p)); }

  private enter() { this.inside = true; this.tau = (1 - Math.min(1, this.r) ** 1.5) * FALL_SCREEN_SECONDS; this.probe = null; this.ray = null; this.events.push('crossed'); }

  fire() {
    if (this.inside || this.dead) return false;
    this.ray = { ...traceLight(this.p, this.forward), shown: 0, told: false };
    return true;
  }
  drop() {
    if (this.inside || this.dead) return false;
    const p = add(this.p, this.forward, 0.7);
    this.probe = { p, r: len(p), t: 0, landed: false };
    return true;
  }
  rewindOut() { this.dead = ''; this.autoRewind = true; }

  private back(n: number) {
    for (let i = 0; i < n; i++) {
      const s = this.history.pop();
      if (!s) { this.autoRewind = false; break; }
      Object.assign(this, s); this.p = [...s.p]; this.seen.rewound += 1 / 15;
    }
    this.r = len(this.p); this.thrust = 0; this.dead = '';
    if (this.autoRewind && this.r > 3.4) { this.autoRewind = false; }
    if (!this.autoRewind) this.events.push('rewound');
  }

  step(dt: number, c: Control) {
    this.time += dt; this.diskTime += dt * this.diskSpeed;
    if (c.rewind || this.autoRewind) this.back(this.autoRewind ? 3 : 1);
    else if (!this.dead) this.fly(dt, c);
    this.things(dt);
  }

  private fly(dt: number, c: Control) {
    if (this.tick++ % 4 === 0) {
      this.history.push({ p: [...this.p], yaw: this.yaw, pitch: this.pitch, ship: this.ship, home: this.home, inside: this.inside, tau: this.tau });
      if (this.history.length > SNAPS) this.history.shift();
    }
    const k = 1 - Math.exp(-dt * 7);
    this.turnX = mix(this.turnX, clamp(c.x, -1, 1), k); this.turnY = mix(this.turnY, clamp(c.y, -1, 1), k);
    this.yaw -= this.turnX * dt * 1.15; this.pitch = clamp(this.pitch + this.turnY * dt * 0.95, -1.45, 1.45);
    this.seen.turned += (Math.abs(this.turnX) + Math.abs(this.turnY)) * dt;
    this.thrust = mix(this.thrust, clamp(c.go, -1, 1), 1 - Math.exp(-dt * 4));

    if (this.inside) {
      const hurry = 1 + 2.5 * Math.max(0, this.thrust);
      this.tau += dt * hurry; this.ship += dt * hurry * this.suns / GIANT;
      this.r = Math.max(0.012, fallHeight(this.tau / FALL_SCREEN_SECONDS)); this.p = mul(nrm(this.p), this.r);
      if (this.r < 0.013) this.end('centre'); else if (!this.invincible && this.tide > 2 * BREAKS_AT && this.suns < GIANT / 10) this.end('cooked');
      return;
    }
    const v = clamp((this.r - 0.8) * 0.42, 0.1, 4) * this.speed, from = this.p;
    let p = add(from, this.forward, this.thrust * v * dt);
    // gas in the disk carries the ship around with it
    const flat = Math.hypot(p[0], p[2]);
    this.riding = this.disk && Math.abs(p[1]) < 0.45 && flat > 3 && flat < 9.5;
    if (this.riding) {
      const a = orbitRate(flat) * dt * this.diskSpeed, s = Math.sin(a), co = Math.cos(a);
      p = [p[0] * co + p[2] * s, p[1], p[2] * co - p[0] * s]; this.yaw += a; this.seen.rode += a * 180 / Math.PI;
    }
    const r0 = len(p); p = mul(p, (r0 - (1 - engineGrip(r0)) * 0.3 * dt) / r0);
    if (len(p) > 24) p = mul(p, 24 / len(p));
    this.p = p; this.r = len(p);
    this.home += dt * CLOCK_SPEED; this.ship += dt * CLOCK_SPEED * shipRate(this.r);
    const g = this.gates.find(q => !q.passed);
    if (g && dist(g.p, p) < 0.95) { g.passed = true; this.seen.gates++; this.events.push('gate'); }
    if (this.r < 1) this.enter(); else if (!this.invincible && this.tide > BREAKS_AT) this.end('cooked');
  }
  private end(how: 'cooked' | 'centre') { this.dead = how; this.events.push(how); }

  /** Probes, light and loose blocks keep going even while the ship rewinds. */
  private things(dt: number) {
    const o = this.probe;
    if (o) {
      o.t += dt;
      // what a distant watcher sees: it slows and never quite arrives
      if (o.r > 1.0005) { o.r = Math.max(1.0004, o.r - dt * 1.7 * (1 - 1 / o.r) * infall(o.r)); o.p = mul(nrm(o.p), o.r); }
      if (o.r < 1.03 && !o.landed) { o.landed = true; if (this.r > 1.1) { this.seen.probes++; this.events.push('probe'); } }
    }
    const y = this.ray;
    if (y) {
      y.shown += dt * 110;
      if (y.shown >= y.points.length && !y.told) {
        y.told = true;
        if (y.out === 'swallowed') this.events.push('swallowed');
        else { this.seen.bend = Math.max(this.seen.bend, y.loops > 0.75 ? 180 : y.bend); this.seen.loops = Math.max(this.seen.loops, y.loops); this.events.push(y.loops >= 1 ? 'looped' : 'bent'); }
      }
    }
    if (this.falling) for (const b of this.blocks) { const r = b.r ?? len(b.p); b.r = Math.max(1.0004, r - dt * 1.7 * (1 - 1 / r) * infall(r)); b.p = mul(nrm(b.p), b.r); }
  }
}
