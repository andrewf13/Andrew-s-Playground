# Never Dig Straight Down: a black hole flight game

Working title. Status: plan only, nothing built yet.

**The pitch:** you fly a small, blocky research ship around a black hole whose light, gravity and time behave like the real thing. Explore it, run experiments, fall in, rewind, and find the secrets.

**Audience:** a curious 12-year-old who likes Minecraft-style games. Exploring comes first, and the learning comes from doing things.

## Design rules

1. **Show it, then name it.** The player sees time slow down before anyone says "time dilation".
2. **Never fake it silently.** Every fact is tagged *Known*, *Predicted* or *Made up for the game*. Wormholes, for example, are not known to exist.
3. **The player is in control.** No surprise deaths, jump scares, forced timers or lost progress. Rewind always works.
4. **No surprises unless asked for.** Each mission says what will happen, roughly how long it takes and what "done" looks like. Leaving is always allowed.
5. **Plain words, exact numbers.** Instructions are literal and short. A "More" button goes as deep as the player wants.
6. **Private by design.** No accounts, chat, ads, purchases or tracking. Saves stay on the device.

## The core loop

Pick a mission or fly freely -> notice something strange -> test it with a ship tool -> log the discovery -> earn a ship part or block -> reach somewhere new.

### Flying

- **Third person** by default, so you can watch the ship stretch and glow. **First person** cockpit on one key. Switch at any time.
- Keyboard and mouse, gamepad, and touch. Every control can be remapped.
- **Assisted flight** (point and go) by default. **Real orbit mode** is an unlock, not a requirement.
- Always on screen: distance from the horizon, and two clocks, **Ship** and **Home**.

### Ship tools

| Tool | What it does | What it teaches |
| --- | --- | --- |
| Probe | Drop a blinking beacon and watch it slow, redden and fade | Redshift, time dilation |
| Light gun | Fire light rays and see them bend, orbit or vanish | Lensing, photon sphere |
| Two clocks | Hover low, return, compare | Time dilation |
| Stretch meter | Compares gravity at the ship's nose and tail | Tides, spaghettification |
| Rewind | Scrub time back, even from inside the horizon | Fearless experimenting |

## Missions

| # | Mission | You do | You discover |
| --- | --- | --- | --- |
| 0 | Flight School | Fly through rings in calm space | Controls, both cameras |
| 1 | The Furnace | Fuse elements in a giant star until it makes iron | Iron fusion releases no energy; the core collapses |
| 2 | Bent Light | Find one star that appears in two places | Gravitational lensing |
| 3 | It's Not Lag | Hover near the horizon, then go home | Time runs slower down here |
| 4 | The Glowing Disk | Surf the hot gas ring | Why one side is brighter; safe orbits end at 3 horizon radii |
| 5 | Light Goes in Circles | Balance a light ray at 1.5 horizon radii | The photon sphere |
| 6 | Spaghetti Lab | Drop test blocks into a small and a giant hole | Small holes shred you sooner |
| 7 | Never Dig Straight Down | Cross the horizon of a giant black hole | No wall, no bump, and no way back |
| 8 | The Unknown | Choose an ending: singularity, wormhole or white hole | What science does not know yet |

**Sandbox** opens after Flight School. Change the black hole's mass, turn the disk on and off, place blocks, planets and stars, and see what happens.

## Numbers the game uses

Calculated for a non-spinning black hole; to become automated tests.

| Fact | Value |
| --- | --- |
| Earth squashed into a black hole | radius about 9 mm, roughly a marble |
| Horizon radius, 10 Suns | about 30 km |
| Horizon radius, 4.3 million Suns (like the Milky Way's) | about 12.7 million km |
| Head-to-toe stretch at the horizon, 2 m person, 10 Suns | about 21 million g |
| Same, 4.3 million Suns | about 0.0001 g: you would not feel it |
| Hovering at 1.01 horizon radii for 1 hour | about 10 hours pass far away |
| Hovering at 1.5 horizon radii for 1 hour | about 1.7 hours pass far away |
| Horizon to singularity, 4.3 million Suns, falling from far away | about 28 seconds on your own clock |

NASA quotes 12.8 seconds for its own simulated plunge. The time depends on the path taken, so the game computes it for the player's path and never hard-codes it.

Hovering at 1.5 horizon radii of that hole would press you down at about 280,000 g. The ship manages it only because its engine is made up, and the game says so.

## Easter eggs

All original art, sounds and wording: affectionate jokes, no copied assets. Never startling, never needed to finish. Found eggs go on a trophy shelf.

- A sign floating just above the horizon: **NEVER DIG STRAIGHT DOWN**.
- Try to use the ship's bed near the hole: *"You may not rest now, there are black holes nearby."*
- The star's core is a furnace. Put iron in: *"This does not smelt."* That is also the real reason big stars die.
- When Home time races ahead: *"It's not lag. It's general relativity."*
- Punch the lone cube-shaped tree on an asteroid. You get wood. In space. Nobody explains it.
- Reach depth -59 with a probe and it finds something shiny and blue.
- A speedrun clock that shows two different finish times, and asks which one counts.
- A pearl you can throw to teleport, tagged *Made up for the game*.
- Hover at exactly 6.7 horizon radii. The ship knows what you did.
- The classic up, up, down, down code turns the ship into a flying pig-shaped block.
- An egg-maker in the sandbox: hide a sign with your own message for someone to find.

Memes go stale fast, so they live in one data file that can be changed without touching the game. The final list should be picked by a 12-year-old.

## Comfort settings

Offered on first launch with a live preview, one tap to change later, always remembered.

- **Calm / Normal / Epic** presets for motion, glow, particles and sound.
- Separate sliders for music, engine, effects and voice. Sound starts quiet.
- No strobing in any preset. Camera shake and motion blur off by default.
- Reduced motion, steady horizon line and field of view control.
- Clean screen mode that hides everything except the clocks.
- Read-aloud, captions, larger text and an easy-reading font.
- Pause anywhere. **Quiet Orbit**: a safe drifting spot with no tasks.
- Hints only when asked for: nudge, then clue, then answer.

## Technology

| Part | Choice | Why |
| --- | --- | --- |
| 3D | three.js, WebGL 2 | Runs widely; the Playground's other 3D scenes already use three.js |
| Language and build | TypeScript, Vite | Static files, so hosting is simple |
| Black hole | One GLSL shader tracing bent light per pixel | Real lensing, disk and photon ring |
| Physics | Separate module, no graphics code | Testable and portable |
| Missions, facts, jokes | JSON files | Editable and portable |
| Hosting | Vercel as a static site, linked from the Playground | No server, no database |

**Decisions worth knowing**

- **Coordinates:** the physics uses "raindrop" (Gullstrand-Painleve) coordinates, which stay well behaved at the horizon, so falling through is seamless.
- **Speed is the biggest risk.** Tracing light for every pixel is heavy. Mitigations: lower internal resolution, fewer steps far from the hole, precomputed light paths, and automatic quality levels. Prove this first.
- **No spin in version 1.** Rotating black holes look different and are much harder. A later upgrade.
- **Third-person cheat:** the ship is drawn normally on top of the bent-light scene, since correct lensing of a nearby ship costs too much. Noted in the game.

### Unreal Engine 5 later

Unreal Engine 5 has no built-in web export, so this would be a separate downloadable edition, not a replacement for the web game.

- **Carries over:** mission, fact and joke data; the shader maths (GLSL to HLSL); physics formulas; test values that prove the C++ version matches; ship models as glTF.
- **Gets rebuilt:** controls, menus, camera, effects and sound.

## Build order

Each stage ends with something playable, and with a real play session before the next.

1. **Prove it.** Black hole, disk, stars, free flight, both cameras. *Pass: smooth on the player's actual device in Calm.*
2. **First playable.** Two clocks, rewind, comfort settings, Flight School, "It's Not Lag", three eggs.
3. **Fall in.** Horizon crossing, probe, stretch meter, Spaghetti Lab, "Never Dig Straight Down".
4. **Full story.** Remaining missions, discovery log, trophy shelf, sound.
5. **Sandbox.** Black hole editor, block building, egg-maker.
6. **Polish and release.** Gamepad, touch, speed, fact check, Playground listing.
7. **Unreal edition**, if the web game earns it.

**How we know it works:** the player chooses to come back, can explain one idea in their own words, and never has to stop because something was too much.

## Sources

- [NASA: Beyond the Brink](https://svs.gsfc.nasa.gov/14576), a simulated plunge into a 4.3-million-Sun black hole
- [Bruneton: real-time black hole rendering](https://ebruneton.github.io/black_hole_shader/paper.pdf), the precomputed approach
- [Unity: accessibility basics](https://unity.com/blog/video-game-accessibility-basics)
- [Xbox Accessibility Guidelines](https://learn.microsoft.com/gaming/accessibility/guidelines)
- [three.js: renderers](https://github.com/mrdoob/three.js/blob/dev/docs/llms-full.txt)
