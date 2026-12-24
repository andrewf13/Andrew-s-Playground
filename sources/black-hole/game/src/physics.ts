/**
 * Physics of a non-spinning black hole. No graphics, no game state.
 * Lengths are in horizon radii (the horizon is r = 1) and the speed of light is 1.
 * Mass matters only when converting to km, seconds or g.
 */
import { type V3, add, clamp, cross, dot, len, mul, nrm, smooth } from './vec';

export const GIANT = 4.3e6;               // Suns, like the Milky Way's black hole
const KM_PER_SUN = 2.95334;               // horizon radius of one Sun, km
const C_KM = 299792.458;
/** Critical aim distance: light passing closer than this (from far away) is captured. */
export const CAPTURE = Math.sqrt(27) / 2;
export const PHOTON_SPHERE = 1.5;
export const LAST_ORBIT = 3;

export const horizonKm = (suns: number) => KM_PER_SUN * suns;
/** Seconds on your own clock from horizon to centre, having fallen from rest far away. */
export const fallSeconds = (suns: number) => (2 / 3) * horizonKm(suns) / C_KM;
/** Height at a given fraction (0 to 1) of that fall. */
export const fallHeight = (fraction: number) => Math.pow(Math.max(0, 1 - fraction), 2 / 3);
/** Difference in gravity across 2 metres, in g. */
export const tide = (r: number, suns: number) => {
  const rs = horizonKm(suns) * 1000;
  return (C_KM * 1000) ** 2 * 2 / (rs * rs * r ** 3) / 9.80665;
};
/** Seconds that pass for someone hovering at r while one second passes far away. */
export const hoverRate = (r: number) => Math.sqrt(Math.max(0, 1 - 1 / r));
/** Inward speed of the frame that fell from rest far away. */
export const infall = (r: number) => Math.sqrt(1 / Math.max(r, 0.004));
/** Orbital angular speed of the gas. */
export const orbitRate = (r: number) => Math.sqrt(0.5 / r ** 3);

/** Game rule, not physics: the made-up hover engine fades out just above the horizon. */
export const engineGrip = (r: number) => smooth(1, 1.08, r);
export const shipRate = (r: number) => {
  const w = engineGrip(r) * infall(r);
  return Math.sqrt(Math.max(0.02, 1 - w * w));
};

export interface LightPath { points: V3[]; out: 'swallowed' | 'escaped'; bend: number; loops: number }

/** Exact path of a light ray fired from a hovering ship at `from`, in direction `dir`. */
export function traceLight(from: V3, dir: V3, step = 0.02): LightPath {
  const r = len(from), e = mul(from, 1 / r), nr = dot(dir, e);
  let x: V3 = [...from], v = add(add(dir, e, -nr), e, nr * Math.sqrt(1 - 1 / r));
  const h = cross(x, v), h2 = dot(h, h), start = nrm(v), limit = Math.max(26, r), points: V3[] = [[...x]];
  let swept = 0, out: LightPath['out'] = 'escaped';
  for (let i = 0; i < 52 / step; i++) {
    const r0 = len(x), dt = step * r0;
    const half = add(v, x, -0.75 * h2 / r0 ** 5 * dt), next = add(x, half, dt), r1 = len(next);
    v = add(half, next, -0.75 * h2 / r1 ** 5 * dt);
    swept += Math.acos(clamp(dot(x, next) / (r0 * r1), -1, 1));
    x = next;
    if (i % 2 === 0) points.push(x);
    if (r1 < 1.01) { out = 'swallowed'; break; }
    if (r1 > limit && dot(x, v) > 0) break;
  }
  return { points, out, bend: Math.acos(clamp(dot(start, nrm(v)), -1, 1)) * 180 / Math.PI, loops: swept / (2 * Math.PI) };
}
