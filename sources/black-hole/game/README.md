# Never Dig Straight Down: the game

```bash
npm install
npm run dev            # play while editing
npm test               # physics, missions (played by a robot pilot), furnace, saving
npm run build          # static site in dist/, ready for Vercel
npm run build:single   # one offline HTML file in dist-single/
```

After `build:single`, `node e2e/play.cjs` plays the real build through its screens, and `node e2e/shot.cjs` takes screenshots. Both need Playwright with Chromium.

| Want to change | Edit |
| --- | --- |
| Missions, goals, hints | `src/content/missions.json` |
| Facts | `src/content/facts.json` |
| Jokes and secrets | `src/content/secrets.json` |
| Physics | `src/physics.ts` (run the tests) |
| Block models | `src/render/models.ts` |
| Screens and wording | `src/ui/screens.ts` |

On Vercel, set the project's root directory to `sources/black-hole/game`. It needs no other settings.
