/* Grain ribbon. Baked with work-grain/bake-grain.mjs (own engine), NOT with bake.mjs: the shared engine does not know
   "ribbon" and "grain" below and stops with an error. */
LOOKS.add('grain', {
  title: 'Korrellint',
  pictures: {
    // the profile choice, and lower on the page for film details: the band sweeps up at the right. Above y 180 stays the flat page colour
    hero: { recipe: { seed: 7, view: [0,180,1920,900], palette: { drift: 26, warm: 0.3 },
      ribbon: { y: 0.965, slope: -0.05, rise: 0.475, bend: 4.4, wave: [0.05, 0.8, 0.02], wave2: [0.014, 2.3, 0.4], above: 0.09, below: { dark: 0.18, light: 0.15 }, left: 0.4, from: 0.5, to: 1.04, thin: 0.6, top: 0.95, fold: { amount: { dark: 0.7, light: 0.5 }, gap: 0.3, amp: 0.07, freq: 0.9, phase: 0.45, up: 1.7, down: 0.9 } },
      grain: { amount: { dark: 0.16, light: 0.22 }, dark: { dark: 0.3, light: 0.6 }, hue: { dark: 26, light: 34 } }, calm: [{ rect: [0, 0, 1920, 180], amount: 1, feather: 200 }] } },
    // Start: one long low wave along the bottom, bright only below y 960, so every row above it stays readable. The tint of the column is in the picture
    start: { recipe: { seed: 9, view: [0,840,1920,240], palette: { drift: 26, warm: 0.3 },
      ribbon: { y: 1.028, slope: 0, rise: 0.09, bend: 4, wave: [0.012, 0.85, 0.1], wave2: [0.004, 2.6, 0.3], above: 0.052, below: { dark: 0.1, light: 0.045 }, left: 0.66, from: 0.5, to: 0.95, thin: 0.9, top: 0.97, fold: { amount: { dark: 0.6, light: 0.2 }, gap: 0.1, amp: 0.02, freq: 0.9, phase: 0.4, up: 1.4, down: 1 } },
      grain: { amount: { dark: 0.16, light: 0.22 }, dark: { dark: 0.3, light: 0.6 }, hue: { dark: 26, light: 34 } }, calm: [], panels: [{ rect: [148, 0, 448, 1080], color: 'panel', amount: 1 }] } },
    // lists, settings and the player's panel: only the part right of the column, where the band comes up out of the page colour
    low: { panel: true, recipe: { seed: 5, view: [596,740,1324,340], palette: { drift: 26, warm: 0.3 },
      ribbon: { y: 0.97, slope: -0.01, rise: 0.128, bend: 9, wave: [0.014, 0.9, 0.55], wave2: [0.005, 2.3, 0.4], above: 0.042, below: { dark: 0.11, light: 0.07 }, left: 0.46, from: 0.78, to: 0.98, thin: 0.8, top: 0.9, fold: { amount: { dark: 0.6, light: 0.35 }, gap: 0.13, amp: 0.02, freq: 0.9, phase: 0.4, up: 1.4, down: 1 } },
      grain: { amount: { dark: 0.16, light: 0.22 }, dark: { dark: 0.3, light: 0.6 }, hue: { dark: 26, light: 34 } }, calm: [{ rect: [0, 600, 596, 600], amount: 1, feather: 460 }] } },
  },
  screens: { profiles: 'hero', details: 'hero', home: 'start', live: 'low', films: 'low', settings: 'low', player: 'low' },
  vars: () => ({}),
  fade: 220, // between pages; to and from the player it is a cut, see grain.css
});
