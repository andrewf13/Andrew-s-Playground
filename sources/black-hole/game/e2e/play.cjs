// Plays the built single-file game through its real screens. node e2e/play.cjs [part]
const { chromium } = require('playwright'), path = require('path'), assert = require('assert');
const file = 'file://' + path.resolve(__dirname, '../dist-single/index.html');
const PARTS = {
  async first(p) { // first launch, feel, briefing, a mission's end
    await p.click('[data-do=play]'); await p.click('[data-do=preset][data-v="2"]'); await p.click('[data-do=feelDone]');
    assert.equal(await p.locator('.mine li').count(), 9);
    await p.click('[data-do=brief][data-v=school]'); await p.click('[data-do=start]');
    await p.evaluate(() => { game.sim.seen.turned = 9; }); await p.waitForFunction(() => game.run.index === 1);
    for (let i = 0; i < 3; i++) { await p.evaluate(i => { game.sim.p = [...game.sim.gates[i].p]; }, i); await p.waitForFunction(i => game.sim.gates[i].passed, i); }
    await p.click('#hint', { timeout: 2000 }).catch(() => {}); await p.click('#t-cam'); await p.waitForFunction(() => game.run.index === 3);
    await p.waitForTimeout(3000); const b = await p.locator('#t-rewind').boundingBox(); await p.mouse.move(b.x + 20, b.y + 20); await p.mouse.down(); await p.waitForSelector('text=Mission done', { timeout: 25000 }); await p.mouse.up();
    await p.reload(); assert.deepEqual(await p.evaluate(() => [game.save.done, game.save.feel.preset]), [['school'], 2]);
  },
  async furnace(p) {
    await p.evaluate(() => game.ACT.start('furnace')); let taps = 0;
    while (!await p.evaluate(() => game.furnace.done)) { const i = await p.evaluate(() => { const f = game.furnace; return f.cells.findIndex((c, k) => c === f.stage && f.group(k).length > 1); }); await p.locator('#core button').nth(i).click(); assert(++taps < 60); }
    await p.click('[data-do=ironTry]'); assert(await p.evaluate(() => game.save.secrets.includes('iron'))); assert.match(await p.textContent('#fm'), /does not smelt/);
    await p.click('[data-do=collapse]'); await p.waitForSelector('text=Mission done', { timeout: 9000 }); assert.deepEqual(await p.evaluate(() => game.save.facts), ['iron', 'birth']); return `${taps} taps`;
  },
  async lab(p) {
    await p.evaluate(() => game.ACT.start('spaghetti')); await p.focus('#lh'); await p.keyboard.press('End');
    await p.click('[data-v=small]'); assert.match(await p.textContent('#lm'), /spaghetti/); await p.click('[data-v=giant]'); await p.waitForSelector('text=Mission done');
  },
  async sandbox(p) {
    await p.evaluate(() => game.ACT.sandbox('')); await p.click('[data-v=gold]'); await p.click('#placeB'); await p.click('#bar [data-v=sign]'); await p.evaluate(() => { game.sim.yaw += .5; }); await p.click('#placeB');
    await p.fill('#signT', '<b>Beware</b> of the hole'); await p.keyboard.press('Enter'); await p.waitForFunction(() => game.sim.blocks.length === 2);
    await p.evaluate(() => { const s = game.sim.blocks[1]; game.sim.p = s.p.map(x => x * 1.05); game.sim.r = Math.hypot(...game.sim.p); }); await p.waitForSelector('#card:has-text("<b>Beware</b> of the hole")', { timeout: 20000 });
    await p.click('#menuB'); await p.focus('#mass'); await p.keyboard.press('Home'); assert.match(await p.textContent('#hf'), /8\.9 mm/); assert(await p.evaluate(() => game.save.secrets.includes('marble')));
    await p.click('[data-do=letGo]'); await p.waitForTimeout(800); await p.click('#menuB'); await p.click('[data-do=putBack]'); await p.reload(); await p.evaluate(() => game.ACT.sandbox('')); assert.equal(await p.evaluate(() => game.sim.blocks.length), 2);
  },
  async digging(p) { // cross, reach the centre, rewind, finish
    await p.evaluate(() => { game.ACT.start('dig'); game.sim.face([0, 0, 0]); }); await p.keyboard.down('w'); await p.waitForFunction(() => game.sim.inside, null, { timeout: 40000 }); await p.waitForSelector('[data-do=undo]', { timeout: 25000 }); await p.keyboard.up('w');
    await p.click('[data-do=undo]'); await p.waitForSelector('text=Mission done', { timeout: 30000 }); return JSON.stringify(await p.evaluate(() => game.save.facts));
  },
  ...Object.fromEntries(['singularity', 'wormhole', 'white'].map(e => [e, async p => {
    await p.evaluate(() => game.ACT.start('unknown')); await p.waitForSelector('text=Pick an ending', { timeout: 30000 }); await p.click(`[data-v=${e}]`);
    if (e === 'singularity') await p.click('[data-do=finish]', { timeout: 30000 }); await p.waitForSelector('text=You did the lot', { timeout: 30000 });
    assert.deepEqual(await p.evaluate(() => game.save.endings), [e]);
  }])),
};
(async () => {
  const pick = process.argv[2], names = pick ? [pick] : Object.keys(PARTS), b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] }); let bad = 0;
  for (const n of names) {
    const c = await b.newContext({ viewport: { width: 400, height: 760 } }), p = await c.newPage(), errs = []; p.setDefaultTimeout(12000);
    p.on('pageerror', e => errs.push(e.message)); p.on('request', r => { if (!/^(file|data|blob):/.test(r.url())) errs.push('network: ' + r.url()); });
    await p.addInitScript(() => addEventListener('DOMContentLoaded', () => { const t = setInterval(() => { if (window.game) { game.view.auto = false; game.view.quality = .16; clearInterval(t); } }, 20); }));
    await p.goto(file); await p.waitForFunction(() => window.game);
    try { const r = await PARTS[n](p); assert.deepEqual(errs, []); console.log('ok  ', n, r ?? ''); } catch (e) { bad++; console.log('FAIL', n, e.message.split('\n').slice(0, 4).join(' | '), errs, await p.evaluate(() => [game.where, game.run?.index, game.sim.r, game.sim.dead, JSON.stringify(game.sim.blocks), document.getElementById('screen').innerText.slice(0, 80), document.getElementById('card').innerText])); }
    await c.close();
  }
  await b.close(); process.exit(bad ? 1 : 0);
})();
