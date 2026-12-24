import { describe, expect, it } from 'vitest';
import { CAPTURE, GIANT, fallHeight, fallSeconds, horizonKm, hoverRate, tide, traceLight } from '../src/physics';
import type { V3 } from '../src/vec';

/** Aim from far away so that the ray would pass the centre at distance b in flat space. */
const shot = (b: number, r = 2000) => {
  const s = b / r * Math.sqrt(1 - 1 / r);
  return traceLight([0, 0, r], [s, 0, -Math.sqrt(1 - s * s)] as V3);
};
describe('physics against known answers', () => {
  it('captures light inside the critical distance and only there', () => {
    expect(shot(CAPTURE - 0.02).out).toBe('swallowed');
    expect(shot(CAPTURE + 0.02).out).toBe('escaped');
  });
  it('bends light by about 2/b far out', () => {
    // second-order formula: 4M/b (1 + 15 pi M / 16 b), M = 1/2
    const b = 40, expected = (2 / b) * (1 + 15 * Math.PI / (32 * b)) * 180 / Math.PI;
    expect(Math.abs(shot(b).bend / expected - 1)).toBeLessThan(0.03);
  });
  it('slows clocks', () => {
    expect(1 / hoverRate(1.5)).toBeCloseTo(1.732, 3);
    expect(1 / hoverRate(1.01)).toBeCloseTo(10.05, 2);
  });
  it('matches published sizes', () => {
    expect(horizonKm(GIANT) / 1e6).toBeCloseTo(12.7, 1);
    expect(horizonKm(3.003e-6) * 1e6).toBeCloseTo(8.87, 1); // Earth, mm
    expect(fallSeconds(GIANT)).toBeCloseTo(28.2, 1);
  });
  it('stretches less at a bigger hole', () => {
    expect(tide(1, 5000)).toBeCloseTo(84, 0);
    expect(tide(1, GIANT)).toBeCloseTo(1.14e-4, 6);
  });
  it('falls from edge to centre', () => { expect(fallHeight(0)).toBe(1); expect(fallHeight(1)).toBe(0); });
});
