/** Touch, mouse, keyboard and gamepad, all turned into one Control. */
import type { Control } from './sim';
import { clamp } from './vec';
export type Press = 'light' | 'probe' | 'camera' | 'menu' | 'place' | 'hint';
export class Input {
  private keys = new Set<string>(); private go = 0; private rew = false; private was = new Set<number>();
  private stick: { id: number; x: number; y: number; dx: number; dy: number } | null = null;
  constructor(canvas: HTMLCanvasElement, playing: () => boolean, private press: (p: Press) => void, private touched: () => void) {
    const $ = (id: string) => document.getElementById(id)!, knob = $('stick');
    canvas.addEventListener('pointerdown', e => {
      if (!playing() || this.stick) return;
      try { canvas.setPointerCapture(e.pointerId); } catch { /* pointer already gone */ }
      this.stick = { id: e.pointerId, x: e.clientX, y: e.clientY, dx: 0, dy: 0 }; $('steer').hidden = true; touched();
      knob.style.left = `${e.clientX}px`; knob.style.top = `${e.clientY}px`; knob.hidden = false; (knob.firstElementChild as HTMLElement).style.transform = '';
    });
    canvas.addEventListener('pointermove', e => {
      const s = this.stick; if (!s || e.pointerId !== s.id) return;
      s.dx = clamp((e.clientX - s.x) / 52, -1, 1); s.dy = clamp((e.clientY - s.y) / 52, -1, 1); (knob.firstElementChild as HTMLElement).style.transform = `translate(${s.dx * 40}px,${s.dy * 40}px)`;
    });
    for (const t of ['pointerup', 'pointercancel'] as const) canvas.addEventListener(t, e => { if (e.pointerId === this.stick?.id) { this.stick = null; knob.hidden = true; } });
    addEventListener('keydown', e => {
      if (!playing() || e.target instanceof HTMLInputElement) { if (e.code === 'Escape') press('menu'); return; }
      const k = ({ KeyF: 'light', KeyE: 'probe', KeyC: 'camera', Escape: 'menu', KeyB: 'place', KeyH: 'hint' } as Record<string, Press>)[e.code];
      if (k && !e.repeat) press(k);
      this.keys.add(e.code); if (/^(Arrow|Space)/.test(e.code)) e.preventDefault();
    });
    addEventListener('keyup', e => this.keys.delete(e.code));
    addEventListener('blur', () => this.reset());
  }
  hold(el: HTMLElement, set: (on: boolean) => void) {
    el.addEventListener('pointerdown', e => { e.preventDefault(); try { el.setPointerCapture(e.pointerId); } catch { /* ignore */ } this.touched(); set(true); el.classList.add('on'); });
    for (const t of ['pointerup', 'pointercancel', 'lostpointercapture']) el.addEventListener(t, () => { set(false); el.classList.remove('on'); });
    el.addEventListener('contextmenu', e => e.preventDefault());
  }
  thrust = (v: number) => (on: boolean) => { this.go = on ? v : 0; };
  rewind = (on: boolean) => { this.rew = on; };
  reset() { this.keys.clear(); this.go = 0; this.rew = false; this.stick = null; document.getElementById('stick')!.hidden = true; }
  read(): Control {
    const k = (...c: string[]) => c.some(x => this.keys.has(x)) ? 1 : 0;
    const c: Control = { x: (this.stick?.dx ?? 0) + k('ArrowRight', 'KeyD') - k('ArrowLeft', 'KeyA'), y: -(this.stick?.dy ?? 0) + k('ArrowUp') - k('ArrowDown'), go: this.go || k('KeyW', 'Space') - k('KeyS'), rewind: this.rew || !!k('KeyR') };
    const pad = navigator.getGamepads?.().find(p => p?.connected);
    if (pad) {
      const dead = (v: number) => Math.abs(v) < 0.15 ? 0 : v, b = (i: number) => pad.buttons[i]?.value ?? 0;
      c.x += dead(pad.axes[0] ?? 0); c.y -= dead(pad.axes[1] ?? 0); c.go ||= b(7) - b(6); c.rewind ||= b(4) > 0.5;
      for (const [i, p] of [[2, 'light'], [0, 'probe'], [3, 'camera'], [9, 'menu'], [1, 'place']] as const) { if (b(i) > 0.5) { if (!this.was.has(i)) { this.was.add(i); this.press(p); } } else this.was.delete(i); }
    }
    return c;
  }
}
