/** All sound is made on the spot; there are no audio files. */
import { mix } from './vec';
const PAD = [110, 130.8, 164.8, 196, 220, 261.6, 329.6];
export class Audio {
  private ac: AudioContext | null = null; private hum: { gain: GainNode; filter: BiquadFilterNode; osc: OscillatorNode[] } | null = null;
  private nextNote = 0; engine = 0.5; music = 0.4;
  /** Browsers allow sound only after a tap. */
  wake() {
    if (this.ac) { if (this.ac.state === 'suspended') void this.ac.resume(); return; }
    try {
      const ac = new AudioContext(), gain = ac.createGain(), filter = ac.createBiquadFilter(); gain.gain.value = 0; filter.type = 'lowpass'; filter.frequency.value = 260;
      const osc = [55, 82.4, 110.3].map(f => { const o = ac.createOscillator(); o.type = 'triangle'; o.frequency.value = f; o.connect(filter); o.start(); return o; });
      filter.connect(gain); gain.connect(ac.destination); this.ac = ac; this.hum = { gain, filter, osc };
    } catch { this.ac = null; }
  }
  note(f: number, long = 0.12, wait = 0, type: OscillatorType = 'square', loud = 0.035, vol = Math.max(this.engine, 0.25)) {
    const ac = this.ac; if (!ac || (this.engine === 0 && this.music === 0)) return;
    const o = ac.createOscillator(), g = ac.createGain(), t = ac.currentTime + wait; o.type = type; o.frequency.value = f;
    g.gain.setValueAtTime(0, t); g.gain.linearRampToValueAtTime(loud * vol * 1.8, t + Math.min(0.4, long * 0.2)); g.gain.exponentialRampToValueAtTime(0.0001, t + long);
    o.connect(g); g.connect(ac.destination); o.start(t); o.stop(t + long + 0.02);
  }
  tune(...f: number[]) { f.forEach((x, i) => this.note(x, 0.16, i * 0.085)); }
  /** Engine hum drops in pitch as time slows; music thins out with it. */
  update(playing: boolean, rate: number, thrust: number) {
    const ac = this.ac, h = this.hum; if (!ac || !h) return;
    h.gain.gain.setTargetAtTime(playing ? 0.17 * this.engine : 0, ac.currentTime, 0.3); h.filter.frequency.setTargetAtTime(220 + 320 * Math.abs(thrust), ac.currentTime, 0.1);
    h.osc.forEach((o, i) => o.frequency.setTargetAtTime([55, 82.4, 110.3][i] * mix(0.55, 1, rate), ac.currentTime, 0.2));
    if (this.music > 0 && ac.currentTime > this.nextNote) {
      const f = PAD[Math.floor(Math.random() * PAD.length)] * mix(0.5, 1, rate); this.note(f, 4.5, 0, 'sine', 0.05, this.music); if (Math.random() < 0.4) this.note(f * 1.5, 4, 0.5, 'sine', 0.025, this.music);
      this.nextNote = ac.currentTime + mix(3.4, 1.7, rate) + Math.random();
    }
  }
}
