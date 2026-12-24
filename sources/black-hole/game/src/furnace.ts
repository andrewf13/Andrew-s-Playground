/** The star's core: tap a group of matching blocks to smelt it into the next element. */
export const ELEMENTS = [
  { s: 'H', n: 'Hydrogen', c: '#6ee7e4', gives: 34, lasts: 'about 7 million years' },
  { s: 'He', n: 'Helium', c: '#ffe08a', gives: 22, lasts: 'about 700,000 years' },
  { s: 'C', n: 'Carbon', c: '#b7b0cc', gives: 17, lasts: 'about 600 years' },
  { s: 'Ne', n: 'Neon', c: '#ff9ad0', gives: 14, lasts: 'about 1 year' },
  { s: 'O', n: 'Oxygen', c: '#8ab8ff', gives: 12, lasts: 'about 6 months' },
  { s: 'Si', n: 'Silicon', c: '#c9b08a', gives: 10, lasts: 'about 1 day' },
  { s: 'Fe', n: 'Iron', c: '#ff8a5c', gives: 0, lasts: '' },
] as const;
export const IRON = ELEMENTS.length - 1;
export const SIZE = 6;
const NEED = 4; // groups smelted before the star moves on to the next fuel

export class Furnace {
  cells: number[] = []; stage = 0; smelted = 0; energy = 70; done = false;
  constructor(private random: () => number = Math.random) { this.cells = Array.from({ length: SIZE * SIZE }, () => this.fresh()); this.unstick(); }
  private fresh() {
    const x = this.random();
    if (x < 0.24 && this.stage + 1 < IRON) return this.stage + 1;
    return x > 0.82 && this.stage > 0 ? this.stage - 1 : this.stage;
  }
  group(i: number): number[] {
    const e = this.cells[i], seen = new Set([i]), todo = [i];
    while (todo.length) {
      const k = todo.pop()!, x = k % SIZE;
      for (const n of [x > 0 ? k - 1 : -1, x < SIZE - 1 ? k + 1 : -1, k - SIZE, k + SIZE])
        if (n >= 0 && n < SIZE * SIZE && !seen.has(n) && this.cells[n] === e) { seen.add(n); todo.push(n); }
    }
    return [...seen];
  }
  tap(i: number): 'iron' | 'alone' | 'smelted' | 'stage' | 'done' {
    if (this.done) return 'done';
    const e = this.cells[i];
    if (e === IRON) return 'iron';
    const all = this.group(i);
    if (all.length < 2) return 'alone';
    // smelt at most nine at a time, nearest first, so the board never empties in one tap
    const near = all.sort((a, b) => this.far(a, i) - this.far(b, i)).slice(0, 9);
    for (const k of near) this.cells[k] = -1;
    this.cells[i] = e + 1;
    this.settle();
    this.energy = Math.min(100, this.energy + ELEMENTS[e].gives);
    let result: ReturnType<Furnace['tap']> = 'smelted';
    if (e === this.stage && ++this.smelted >= NEED) {
      this.smelted = 0;
      if (this.stage === IRON - 1) { this.done = true; result = 'done'; } else { this.stage++; result = 'stage'; this.cells = this.cells.map(c => c < this.stage - 1 ? this.fresh() : c); }
    }
    this.unstick();
    return result;
  }
  /** Gravity never stops, but the star never dies early: it only gets low. */
  tick(dt: number) { if (!this.done) this.energy = Math.max(12, this.energy - dt * (2.2 + this.stage * 0.5)); }
  private far(a: number, b: number) { return Math.abs(a % SIZE - b % SIZE) + Math.abs(Math.floor(a / SIZE) - Math.floor(b / SIZE)); }
  private settle() {
    for (let x = 0; x < SIZE; x++) {
      const col = Array.from({ length: SIZE }, (_, y) => this.cells[y * SIZE + x]).filter(c => c >= 0);
      while (col.length < SIZE) col.unshift(this.fresh());
      col.forEach((c, y) => { this.cells[y * SIZE + x] = c; });
    }
  }
  /** Guarantees a legal move with the current fuel. */
  private unstick() {
    if (this.cells.some((c, i) => c === this.stage && this.group(i).length > 1)) return;
    const row = Math.floor(this.random() * SIZE) * SIZE;
    for (let x = 0; x < 3; x++) this.cells[row + x] = this.stage;
  }
}
