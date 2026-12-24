/** Runs a mission's list of goals against the simulation. */
import type { Goal, Mission, Step } from './content';
import type { Sim } from './sim';
import { angle, mul } from './vec';

export class Runner {
  index = 0; hints = 0; held = 0; cameras = 0; ending = false;
  private base: Sim['seen']; private gain0: number;
  constructor(public mission: Mission, private sim: Sim) { this.base = { ...sim.seen }; this.gain0 = sim.gain; }
  get step(): Step | undefined { return this.mission.steps[this.index]; }
  get finished() { return this.index >= this.mission.steps.length; }
  get gained() { return (this.sim.gain - this.gain0) / 60; }
  get rode() { return this.sim.seen.rode - this.base.rode; }

  met(g: Goal): boolean {
    const s = this.sim, since = (k: keyof Sim['seen']) => s.seen[k] - this.base[k];
    if (g.orDead && s.dead) return true;
    return (g.turned === undefined || since('turned') >= g.turned)
      && (g.gates === undefined || since('gates') >= g.gates)
      && (g.camera === undefined || this.cameras >= g.camera)
      && (g.rewound === undefined || since('rewound') >= g.rewound)
      && (g.line === undefined || s.lineup <= g.line)
      && (g.lookHole === undefined || angle(s.forward, mul(s.p, -1)) <= g.lookHole)
      && (g.below === undefined || s.r < g.below)
      && (g.above === undefined || (s.r > g.above && !s.dead))
      && (g.gain === undefined || this.gained >= g.gain)
      && (!g.riding || s.riding)
      && (g.rode === undefined || since('rode') >= g.rode)
      && (g.bend === undefined || s.seen.bend >= g.bend)
      && (g.loops === undefined || s.seen.loops >= g.loops)
      && (!g.inside || s.inside)
      && (g.lookOut === undefined || s.lookingOut >= g.lookOut)
      && (!g.dead || !!s.dead)
      && (!g.ending || this.ending);
  }
  /** Returns the step just completed, if any. */
  update(dt: number): Step | null {
    const step = this.step;
    if (!step) return null;
    const ok = this.met(step.until);
    this.held = ok ? this.held + dt : 0;
    if (!ok || this.held < (step.until.hold ?? 0)) return null;
    this.index++; this.hints = 0; this.held = 0; this.cameras = 0;
    this.base = { ...this.sim.seen }; this.gain0 = this.sim.gain; this.sim.seen.bend = 0; this.sim.seen.loops = 0;
    return step;
  }
}
