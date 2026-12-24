import type { Placed } from './sim';

export interface Feel { preset: number; engine: number; music: number; glow: number; move: number; read: boolean }
export const PRESETS: { name: string; feel: Omit<Feel, 'preset' | 'read'> }[] = [
  { name: 'Calm', feel: { engine: 30, music: 30, glow: 20, move: 25 } },
  { name: 'Normal', feel: { engine: 55, music: 40, glow: 50, move: 60 } },
  { name: 'Epic', feel: { engine: 80, music: 55, glow: 90, move: 100 } },
];
export interface World { blocks: Placed[]; suns: number; disk: boolean }
export interface Save { version: 1; feel: Feel | null; done: string[]; facts: string[]; secrets: string[]; endings: string[]; world: World }
export const blank = (): Save => ({ version: 1, feel: null, done: [], facts: [], secrets: [], endings: [], world: { blocks: [], suns: 4.3e6, disk: true } });
const KEY = 'never-dig';
type Store = Pick<Storage, 'getItem' | 'setItem'>;
const strings = (x: unknown): string[] => Array.isArray(x) ? x.filter(v => typeof v === 'string') : [];

export function load(store: Store): Save {
  const s = blank();
  try {
    const d = JSON.parse(store.getItem(KEY) ?? 'null');
    if (d && typeof d === 'object') {
      for (const k of ['done', 'facts', 'secrets', 'endings'] as const) s[k] = strings(d[k]);
      if (d.feel && typeof d.feel === 'object') s.feel = { preset: 1, ...PRESETS[1].feel, read: false, ...d.feel };
      if (d.world && Array.isArray(d.world.blocks)) s.world = { ...s.world, ...d.world };
    } else {
      // secrets found in the concept version still count
      const old = JSON.parse(store.getItem('nds1') ?? 'null');
      if (old) s.secrets = strings(old.eggs);
    }
  } catch { /* storage blocked or damaged: start fresh */ }
  return s;
}
export function store(s: Save, to: Store) { try { to.setItem(KEY, JSON.stringify(s)); } catch { /* the game works without saving */ } }
