# System design: Never Dig Straight Down

Follows the approved [PLAN.md](PLAN.md). Screens are in [mockups.html](mockups.html). A working slice is in [concept.html](concept.html).

## What exists now

| File | What it is |
| --- | --- |
| `game.html` | The full game, built into one file. No internet needed. |
| `game/` | Source of the full game: TypeScript, Vite and three.js. See its [README](game/README.md). |
| `concept.html` | The first playable concept, kept for comparison. |
| `mockups.html` | Mock-ups of the full game's screens. One file. |
| `src/` | Editable sources. `python3 src/build.py` rebuilds the concept and mock-ups. |

The concept proves the riskiest parts: the black hole drawing, falling through the horizon, rewind, touch controls and the tone of the jokes. It uses plain WebGL 2 with no libraries. The full game uses TypeScript, Vite and three.js; the shader and physics moved across nearly unchanged.

## Shape of the system

Everything runs in the browser. There is no server, database or login.

```mermaid
flowchart LR
  Input[Input: touch, keys, gamepad] --> Sim
  Content[Content files: missions, facts, secrets] --> Missions
  Sim[Simulation, fixed 60 steps a second] --> Physics[Physics core, no graphics]
  Sim --> History[Rewind history]
  Sim --> Missions[Mission runner]
  Sim --> View[Renderer]
  Sim --> Audio
  Missions --> UI[Screens and panels]
  View --> Hole[Black hole pass]
  View --> Blocks[Block pass]
  Save[(Device storage)] <--> Missions
```

Two rules keep it portable and testable:

1. **The physics core imports nothing.** Numbers in, numbers out.
2. **State flows one way.** Input changes the simulation. Renderer, sound and screens only read it.

| Module | Owns | Must not know about |
| --- | --- | --- |
| `physics` | Clock rates, tides, light paths, falling | Graphics, screens, missions |
| `sim` | Ship, probes, history, one `step(dt)` | How anything is drawn |
| `missions` | Goals, triggers, unlocks | Physics formulas |
| `render` | Shader, blocks, cameras, quality | Mission rules |
| `ui` | Screens, panels, comfort settings | Physics formulas |
| `audio` | Sounds, reacting to state | Everything else |
| `save` | Versioned device storage | Everything else |

## Physics core

Lengths are in horizon radii (`r = 1` at the horizon) and the speed of light is 1. Mass only matters when converting to seconds, kilometres or g. One set of formulas then covers every size of hole.

| Function | Formula |
| --- | --- |
| Hover clock rate | `sqrt(1 - 1/r)` |
| Inward speed of the falling frame | `beta = sqrt(1/r)` |
| Stretch across 2 m | `1.14e-4 g x (4.3e6 / mass in Suns)^2 / r^3` |
| Falling time, horizon to centre | `(2/3) x horizon radius / c`: 28.2 s at 4.3 million Suns |
| Height during the fall | `r = (1 - t/T)^(2/3)` |
| Light bending | `acceleration = -1.5 h^2 x / r^5`, with `h` constant along the ray |

### Drawing the black hole

For every pixel, follow light backwards from the eye until it hits the disk, escapes to the sky, or ends at the horizon.

1. Turn the pixel into a direction as the ship sees it.
2. Convert it to the frame of someone falling from rest. A hovering ship moves outward at `beta` relative to that frame.
3. Start the ray with `velocity = direction + beta x outward`. In raindrop coordinates this single line is valid on both sides of the horizon, so there is no special case for crossing it.
4. Step along the ray. Disk hits add colour, shifted by gas speed and gravity.

The disk is made of rings of blocks. Each ring turns at its true orbital speed, which gives the blocky look and correct physics together.

### Where the concept bends the truth

These get a "Made up for the game" note in the full version.

- The hover engine is impossible. It fades out between 1.08 and 1.0 so that crossing feels smooth.
- The ship and nearby objects are drawn on top, not bent by gravity.
- The ship's Go and Back speeds are chosen for fun. The two clocks account for gravity, not for the ship's own speed.
- Clocks run 60 times fast outside the horizon and at real speed inside. On the Small hole the inside fall is slowed enormously.
- Very dim or bright light is limited so that the screen stays readable.
- The view inside assumes a fall from far away.

## Frame and performance

| Item | Target |
| --- | --- |
| Simulation | Fixed 60 steps a second |
| Drawing | 60 frames a second on computers, 30 or better on phones |
| Main lever | The black hole is drawn at 30% to 125% of screen size, adjusted automatically. Panels and ship stay sharp. |
| Second lever, not built yet | Fewer steps per ray: 150 now, about 90 on low |
| Third lever, if needed | Precomputed light paths, following Bruneton |
| Download | About 0.7 MB for the full game, 0.2 MB compressed |

Phone speed has not been measured on a real device yet. That is the first thing to check.

## Rewind

A snapshot is saved 15 times a second and the newest 6,000 are kept, about 6.5 minutes. It holds only what cannot be recalculated: position, direction, both clocks and fall time. Rewind plays them backwards. Discoveries and secrets are never rewound, so nothing earned is lost.

## Missions as data

Adding a mission means adding a file, not code.

```json
{
  "id": "lag",
  "title": "It's Not Lag",
  "brief": { "do": "...", "happens": "...", "minutes": 4, "done": "..." },
  "start": { "p": [0, 2, 7] },
  "steps": [
    { "title": "Go low", "text": "Hover under 2.0 until Home is 10 minutes ahead.",
      "until": { "below": 2, "gain": 10 }, "fact": "clock", "hints": ["nudge", "clue", "answer"] },
    { "title": "Come home", "text": "Fly back above 6.0.", "until": { "above": 6 } }
  ]
}
```

Facts carry `text`, `more` and `kind` (`known`, `predicted` or `made-up`). A fact without a kind fails the tests. Missions are never locked: later ones say "Skip to". Secrets sit in their own file so jokes can be swapped when they stop being funny.

## Screens

```mermaid
stateDiagram-v2
  [*] --> Title
  Title --> Feel: first launch
  Title --> Shaft
  Feel --> Shaft
  Shaft --> Briefing
  Briefing --> Flying
  Shaft --> Sandbox
  Flying --> Paused
  Paused --> Flying
  Flying --> Ending: centre or cooked
  Ending --> Flying: rewind
  Flying --> Shaft: done or leave
```

## Controls

| Action | Touch | Keyboard | Gamepad (not yet tried on a real one) |
| --- | --- | --- | --- |
| Steer | Drag anywhere | Arrows, A and D, mouse drag | Left stick |
| Go, Back | Hold buttons | W, S | Triggers |
| Light, Probe | Tap | F, E | X, A |
| Camera | Tap | C | Y |
| Rewind | Hold | R | Left bumper |
| Hint | Tap | H | |
| Place a block | Tap | B | B |
| Menu | Tap | Escape | Start |

## Saving and privacy

Settings, discoveries, secrets, missions and sandbox worlds live in the browser's own storage under a version number. Older saves are upgraded, never wiped. Nothing is sent anywhere. The game still runs if storage is blocked. Exporting a sandbox world as a file is a later addition.

## Testing

| Check | How |
| --- | --- |
| Physics | Known answers: light captured below 2.598 and escaping above it, clock rates, tides, fall time |
| Whole story | A robot pilot flies the mission sequence without drawing |
| Looks | Screenshots at fixed places: far, disk edge, 1.5, inside |
| Touch | Two-finger test: steer and Go together |
| Comfort | No flashing above 3 times a second in any setting |
| Real thing | A play session at the end of every stage |

## Hosting

Vite builds static files, Vercel serves them, and each branch gets a preview link. The Playground page links to it. An offline copy stays available as a single file.

## Unreal Engine 5 later

| Moves across | Rebuilt |
| --- | --- |
| Physics formulas, rewritten in C++ and checked against the same known answers | Renderer setup, using the ray shader as a post-process material |
| Mission, fact and secret files | Screens and panels |
| Block models | Input, sound and effects |

## Next stage

All nine missions, the sandbox, discoveries and secrets are built. What is left:

1. Play it on the real tablet, computer and phone. Note the speed, where it gets confusing and what got a laugh.
2. Tune mission difficulty from that session.
3. Put it on Vercel and link it from the Playground.
4. Later: spinning black holes, sharing sandbox worlds, two black holes at once, Unreal.
