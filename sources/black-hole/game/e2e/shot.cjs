// Screenshot any state: node e2e/shot.cjs out.png width height "js run in the page" [quality] [wait ms]
const { chromium } = require('playwright'), path = require('path');
const [, , out, w, h, js, q = '.6', wait = '1500'] = process.argv;
(async () => {
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
  const p = await b.newPage({ viewport: { width: +w, height: +h }, hasTouch: +w < 1100, isMobile: +w < 1100, deviceScaleFactor: 1 });
  p.on('pageerror', e => console.log('PAGE ERROR', out, e.message)); p.on('console', m => m.type() === 'error' && console.log('CONSOLE', out, m.text()));
  await p.goto('file://' + path.resolve(__dirname, '../dist-single/index.html'));
  await p.evaluate(q => { game.view.auto = false; game.view.quality = q; }, +q);
  await p.evaluate(js); await p.waitForTimeout(+wait); await p.screenshot({ path: out });
  const wide = await p.evaluate(() => document.documentElement.scrollWidth - innerWidth); if (wide > 0) console.log('SIDEWAYS SCROLL', out, wide);
  await b.close();
})();
