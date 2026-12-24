import * as THREE from 'three';
import type { Sim } from '../sim';
import { type V3, add, basis, clamp, dist, dot, len, mix, mul, nrm } from '../vec';
import { engineGrip, infall } from '../physics';
import { BLOCK_FRAG, BLOCK_VERT, COPY_FRAG, HOLE_FRAG, SCREEN_VERT } from './shaders';
import { type Box, MODELS, type ModelName, PLACE, THINGS } from './models';

export interface Look { first: boolean; pig: boolean; ties: boolean; glow: number; move: number; ship: boolean; ghost: { p: V3; kind: string } | null; path: V3[] | null; follow: boolean }

const cubeGeometry = () => new THREE.BoxGeometry(1, 1, 1);
class Blocks {
  mesh: THREE.Mesh<THREE.InstancedBufferGeometry, THREE.RawShaderMaterial>;
  private room = 0;
  constructor(boxes: Box[], light: { value: THREE.Vector3 }) {
    const base = cubeGeometry(), g = new THREE.InstancedBufferGeometry();
    g.index = base.index; g.setAttribute('position', base.attributes.position); g.setAttribute('normal', base.attributes.normal);
    const m = new THREE.RawShaderMaterial({
      glslVersion: THREE.GLSL3, vertexShader: BLOCK_VERT, fragmentShader: BLOCK_FRAG,
      uniforms: { sd: { value: new THREE.Vector3(0, 1, 0) }, li: light, st: { value: 1 }, ti: { value: new THREE.Vector4(1, 1, 1, 1) } },
    });
    this.mesh = new THREE.Mesh(g, m); this.mesh.frustumCulled = false; this.mesh.matrixAutoUpdate = false;
    this.set(boxes);
  }
  set(boxes: Box[]) {
    const g = this.mesh.geometry, n = boxes.length;
    if (n > this.room || !g.getAttribute('c')) {
      this.room = Math.max(8, Math.ceil(n * 1.5));
      for (const [name, size] of [['c', 3], ['s', 3], ['k', 4]] as const) g.setAttribute(name, new THREE.InstancedBufferAttribute(new Float32Array(this.room * size), size).setUsage(THREE.DynamicDrawUsage));
    }
    const c = g.getAttribute('c'), s = g.getAttribute('s'), k = g.getAttribute('k');
    boxes.forEach((b, i) => { c.setXYZ(i, b[0], b[1], b[2]); s.setXYZ(i, b[3], b[4], b[5]); k.setXYZW(i, b[6], b[7], b[8], b[9]); });
    c.needsUpdate = s.needsUpdate = k.needsUpdate = true;
    g.instanceCount = n; this.mesh.visible = n > 0;
  }
  tint(r: number, g: number, b: number) { this.mesh.material.uniforms.ti.value.set(r, g, b, 1); }
  stretch(dir: V3, amount: number) { this.mesh.material.uniforms.sd.value.set(...dir); this.mesh.material.uniforms.st.value = amount; }
}

export class View {
  private gl: THREE.WebGLRenderer;
  private screen = new THREE.Mesh(new THREE.BufferGeometry(), undefined as unknown as THREE.RawShaderMaterial);
  private flat = new THREE.Scene(); private world = new THREE.Scene(); private near = new THREE.Scene();
  private still = new THREE.Camera(); private eye = new THREE.PerspectiveCamera(); private cabin = new THREE.PerspectiveCamera();
  private hole: THREE.RawShaderMaterial; private copy: THREE.RawShaderMaterial; private target = new THREE.WebGLRenderTarget(64, 64, { depthBuffer: false });
  private light = { value: new THREE.Vector3(0, 1, 0) };
  private m = {} as Record<ModelName, Blocks>;
  private trail: Blocks; private path: Blocks; private built: Blocks; private ghost: Blocks; private gates: Blocks[] = [];
  /** Black hole resolution as a share of screen size; adjusts itself. */
  quality = 0.6; auto = true; private frameMs = 33; private count = 0;
  magpie: V3 = [...THINGS[4].p]; private magpieYaw = 0;
  tan: [number, number] = [1, 1];

  constructor(private canvas: HTMLCanvasElement) {
    this.gl = new THREE.WebGLRenderer({ canvas, antialias: true, powerPreference: 'high-performance' });
    this.gl.autoClear = false; this.gl.outputColorSpace = THREE.LinearSRGBColorSpace;
    this.screen.geometry.setAttribute('position', new THREE.Float32BufferAttribute([-1, -1, 0, 3, -1, 0, -1, 3, 0], 3));
    this.screen.frustumCulled = false; this.flat.add(this.screen);
    const raw = (fragmentShader: string, u: Record<string, unknown>) => new THREE.RawShaderMaterial({
      glslVersion: THREE.GLSL3, vertexShader: SCREEN_VERT, fragmentShader, depthTest: false, depthWrite: false,
      uniforms: Object.fromEntries(Object.entries(u).map(([k, value]) => [k, { value }])),
    });
    this.hole = raw(HOLE_FRAG, { cam: new THREE.Vector3(), star: new THREE.Vector3(0, 0, 1), bas: new THREE.Matrix3(), tn: new THREE.Vector2(1, 1), K: 1, time: 0, seed: 0, glow: 1, cap: 2, gas: 1, starOn: 0, alt: 0, steps: 150 });
    this.copy = raw(COPY_FRAG, { t: this.target.texture });
    for (const k of Object.keys(MODELS) as ModelName[]) { this.m[k] = new Blocks(MODELS[k], this.light); if (['ship', 'flame', 'ties', 'pig', 'cockpit'].includes(k)) this.near.add(this.m[k].mesh); else if (k !== 'gate') this.world.add(this.m[k].mesh); }
    [this.trail, this.path, this.built, this.ghost] = [0, 1, 2, 3].map(() => { const b = new Blocks([], this.light); this.world.add(b.mesh); return b; });
    for (const s of [this.flat, this.world, this.near]) s.matrixWorldAutoUpdate = true;
  }

  /** Is this point behind the dark circle, seen from the ship? */
  private hidden(sim: Sim, p: V3) {
    const d = add(p, sim.p, -1), L = len(d), n = mul(d, 1 / L), t = -dot(sim.p, n);
    return t > 0 && t < L && len(add(sim.p, n, t)) < 2.35;
  }
  private put(b: Blocks, p: V3, size: number, yaw = 0) {
    const c = Math.cos(yaw) * size, s = Math.sin(yaw) * size;
    b.mesh.matrix.set(c, 0, s, p[0], 0, size, 0, p[1], -s, 0, c, p[2], 0, 0, 0, 1); b.mesh.matrixWorldNeedsUpdate = true;
  }
  /** Where a world point lands on screen, -1 to 1, or behind the viewer. */
  project(sim: Sim, p: V3) {
    const b = basis(sim.yaw, sim.pitch), d = add(p, sim.p, -1), z = dot(d, b.f);
    return { x: dot(d, b.r) / (Math.abs(z) * this.tan[0]), y: dot(d, b.u) / (Math.abs(z) * this.tan[1]), behind: z < 0 };
  }

  render(sim: Sim, o: Look, dt: number) {
    const W = this.canvas.clientWidth, H = this.canvas.clientHeight; if (!W || !H) return;
    const dpr = Math.min(devicePixelRatio || 1, 2), size = this.gl.getSize(new THREE.Vector2());
    if (size.x !== W || size.y !== H || this.gl.getPixelRatio() !== dpr) { this.gl.setPixelRatio(dpr); this.gl.setSize(W, H, false); }
    const m = Math.min(W, H), k = 0.68 * (H / W > 1.4 ? 0.92 : 1); this.tan = [k * W / m, k * H / m];
    for (const cam of [this.eye, this.cabin]) { const n = 0.02; cam.projectionMatrix.makePerspective(-this.tan[0] * n, this.tan[0] * n, this.tan[1] * n, -this.tan[1] * n, n, 200, THREE.WebGLCoordinateSystem); cam.projectionMatrixInverse.copy(cam.projectionMatrix).invert(); }

    const b = basis(sim.yaw, sim.pitch), back = mul(b.f, -1), u = this.hole.uniforms;
    u.cam.value.set(...sim.p); u.bas.value.set(b.r[0], b.u[0], back[0], b.r[1], b.u[1], back[1], b.r[2], b.u[2], back[2]);
    u.tn.value.set(...this.tan); u.K.value = engineGrip(sim.r); u.time.value = sim.diskTime; u.seed.value = sim.time % 60;
    u.glow.value = o.glow * 1.8; u.cap.value = 1.2 + 2.8 * o.glow; u.gas.value = sim.disk ? 1 : 0; u.starOn.value = sim.star ? 1 : 0; u.alt.value = sim.altSky ? 1 : 0;
    if (sim.star) u.star.value.set(...sim.star);
    this.target.setSize(Math.max(64, Math.round(W * this.quality)), Math.max(64, Math.round(H * this.quality)));
    this.screen.material = this.hole; this.gl.setRenderTarget(this.target); this.gl.render(this.flat, this.still);
    this.gl.setRenderTarget(null); this.screen.material = this.copy; this.gl.clear(); this.gl.render(this.flat, this.still);

    // the world
    this.eye.matrixAutoUpdate = false;
    this.eye.matrix.set(b.r[0], b.u[0], back[0], sim.p[0], b.r[1], b.u[1], back[1], sim.p[1], b.r[2], b.u[2], back[2], sim.p[2], 0, 0, 0, 1);
    this.eye.matrixWorldNeedsUpdate = true;
    const toHole = nrm([dot(mul(sim.p, -1), b.r), dot(mul(sim.p, -1), b.u), -dot(mul(sim.p, -1), b.f)]);
    this.light.value.set(...nrm(add(toHole, [0.25, 0.55, 0.5])));
    this.flyMagpie(sim, o, b, dt);
    const out = !sim.inside;
    for (const t of THINGS) {
      const p = t.id === 'magpie' ? this.magpie : t.p, mesh = this.m[t.id].mesh;
      mesh.visible = o.ship && out && !sim.altSky && !this.hidden(sim, p);
      if (mesh.visible) this.put(this.m[t.id], p, t.size, t.id === 'magpie' ? this.magpieYaw : Math.atan2(sim.p[0] - p[0], sim.p[2] - p[2]));
    }
    while (this.gates.length < sim.gates.length) { const g = new Blocks(MODELS.gate, this.light); this.gates.push(g); this.world.add(g.mesh); }
    const next = sim.gates.findIndex(g => !g.passed);
    this.gates.forEach((g, i) => {
      const q = sim.gates[i]; g.mesh.visible = !!q && !q.passed && out && !this.hidden(sim, q.p); if (!g.mesh.visible) return;
      const l = i === next ? 1 + 0.12 * Math.sin(sim.time * 2.5) : 0.3; g.tint(l, l, l); this.put(g, q.p, 0.95, Math.atan2(sim.p[0] - q.p[0], sim.p[2] - q.p[2]));
    });
    const pr = sim.probe, probe = this.m.probe; probe.mesh.visible = !!pr && out && !this.hidden(sim, pr.p);
    if (pr) { const g = clamp(1 - infall(pr.r), 0, 1), l = Math.pow(g, 0.45) * 1.25; probe.tint(Math.min(1.1, l * 1.3), l * g ** 0.5 * 1.2, l * g ** 0.8 * 1.3); this.put(probe, pr.p, 0.17, pr.t * g * 2); }
    this.dots(this.trail, sim, out && sim.ray ? sim.ray.points.slice(2, Math.floor(sim.ray.shown)) : [], [1, 0.95, 0.35]);
    this.dots(this.path, sim, out && o.path ? o.path.filter((_, i) => i % 2 === 0) : [], [0.43, 0.9, 0.9]);
    this.built.set(out ? sim.blocks.filter(q => (q.r ?? 9) > 1.01 && !this.hidden(sim, q.p)).flatMap(q => { const r = q.r ?? len(q.p), f = sim.falling ? clamp((r - 1) * 1.2, 0.04, 1) : 1; return PLACE[q.kind].boxes(...q.p).map(x => { const y = [...x]; y[6] *= Math.min(1, f * 1.4); y[7] *= f; y[8] *= f; return y; }); }) : []);
    this.ghost.set(out && o.ghost ? PLACE[o.ghost.kind].boxes(...o.ghost.p).map(x => { const y = [...x]; for (let i = 3; i < 6; i++) y[i] *= 0.9; y[9] = 0.6; return y; }) : []);
    this.gl.render(this.world, this.eye);
    if (o.ship) this.ship(sim, o, toHole, W, H);
    this.adapt(dt * 1000);
  }

  private dots(b: Blocks, sim: Sim, points: V3[], color: V3) {
    const a: Box[] = [];
    for (const p of points) {
      const r = len(p), d = dist(p, sim.p); if (d < 0.5 || this.hidden(sim, p)) continue;
      const s = clamp(0.018 * r, 0.022, 0.12) * clamp(d / 3, 0.1, 1), e = clamp((r - 1) * 1.4, 0.15, 1); a.push([...p, s, s, s, color[0], color[1] * e, color[2] * e, 1]);
    }
    b.set(a);
  }

  private flyMagpie(sim: Sim, o: Look, b: ReturnType<typeof basis>, dt: number) {
    const t = sim.time;
    if (o.follow) {
      const to = add(add(add(sim.p, b.f, 3.2), b.u, 1 + 0.25 * Math.sin(t * 1.3)), b.r, 1.3 * Math.sin(t * 0.6)), s = 1 - Math.exp(-dt * 1.2);
      this.magpie = [mix(this.magpie[0], to[0], s), mix(this.magpie[1], to[1], s), mix(this.magpie[2], to[2], s)]; this.magpieYaw = sim.yaw + Math.cos(t * 0.6) * 0.7;
    } else { this.magpie = add(THINGS[4].p, [Math.cos(t * 0.5) * 1.4, Math.sin(t * 0.9) * 0.3, Math.sin(t * 0.5) * 1.4]); this.magpieYaw = Math.PI - t * 0.5; }
  }

  private ship(sim: Sim, o: Look, toHole: V3, W: number, H: number) {
    const m = this.m, tall = H > W; this.gl.clearDepth();
    m.cockpit.mesh.visible = o.first; m.ship.mesh.visible = !o.first && !o.pig && sim.dead !== 'cooked'; m.pig.mesh.visible = !o.first && o.pig && sim.dead !== 'cooked';
    m.ties.mesh.visible = m.ship.mesh.visible && o.ties; m.flame.mesh.visible = (m.ship.mesh.visible || m.pig.mesh.visible) && sim.thrust > 0.05;
    if (o.first) m.cockpit.mesh.matrix.makeScale(this.tan[0] * 0.98, this.tan[1] * 1.02, 1).setPosition(0, -0.06 * this.tan[1], 0);
    else {
      const s = tall ? 0.27 : 0.25, pull = clamp(1 + sim.tide * 0.14, 1, 7), y = -(tall ? 0.33 : 0.4) * 4.4 * Math.min(1, this.tan[1]) + Math.sin(sim.time * 1.4) * 0.03 * o.move;
      const at = new THREE.Matrix4().compose(new THREE.Vector3(0, y, -4.4), new THREE.Quaternion().setFromEuler(new THREE.Euler(sim.turnY * 0.3 + 0.24, -sim.turnX * 0.45, -sim.turnX * 0.55, 'YXZ')), new THREE.Vector3(s, s, s));
      const f = 0.8 + 0.2 * Math.sin(sim.time * 14) * o.move; m.flame.tint(f, f, f);
      for (const x of [m.ship, m.pig, m.ties, m.flame]) { x.mesh.matrix.copy(at); x.stretch(toHole, pull); }
    }
    for (const x of [m.cockpit, m.ship, m.pig, m.ties, m.flame]) x.mesh.matrixWorldNeedsUpdate = true;
    this.gl.render(this.near, this.cabin);
  }

  private adapt(ms: number) {
    if (!this.auto || ms > 400) return;
    this.frameMs = mix(this.frameMs, ms, 0.06);
    if (++this.count < 40) return;
    if (this.frameMs > 30 && this.quality > 0.3) { this.quality = Math.max(0.3, this.quality * 0.86); this.count = 0; }
    else if (this.frameMs < 18.5 && this.quality < 1.25) { this.quality = Math.min(1.25, this.quality * 1.06); this.count = 0; }
  }
}
