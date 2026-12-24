export type V3 = [number, number, number];
export const clamp = (x: number, a: number, b: number) => Math.min(b, Math.max(a, x));
export const mix = (a: number, b: number, t: number) => a + (b - a) * t;
export const smooth = (a: number, b: number, x: number) => { const t = clamp((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t); };
export const add = (a: V3, b: V3, s = 1): V3 => [a[0] + b[0] * s, a[1] + b[1] * s, a[2] + b[2] * s];
export const mul = (a: V3, s: number): V3 => [a[0] * s, a[1] * s, a[2] * s];
export const dot = (a: V3, b: V3) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
export const len = (a: V3) => Math.hypot(a[0], a[1], a[2]);
export const nrm = (a: V3): V3 => mul(a, 1 / (len(a) || 1));
export const cross = (a: V3, b: V3): V3 => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
export const dist = (a: V3, b: V3) => len(add(a, b, -1));
export const angle = (a: V3, b: V3) => Math.acos(clamp(dot(nrm(a), nrm(b)), -1, 1)) * 180 / Math.PI;
export interface Basis { f: V3; r: V3; u: V3 }
export const basis = (yaw: number, pitch: number): Basis => {
  const c = Math.cos(pitch);
  const f: V3 = [-Math.sin(yaw) * c, Math.sin(pitch), -Math.cos(yaw) * c];
  const r: V3 = [Math.cos(yaw), 0, -Math.sin(yaw)];
  return { f, r, u: cross(r, f) };
};
