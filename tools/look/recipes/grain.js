/* Grain ribbon. Baked with work-grain/bake-grain.mjs (own engine), NOT with bake.mjs: the shared engine does not know
   "ribbon" and "grain" below and stops with an error. */
LOOKS.add('grain', {
  title: 'Korrellint',
  pictures: {
    // the profile choice and film details: the band sweeps up at the right
    hero: { recipe: { seed: 7, palette: { drift: 26, warm: 0.12 },
      ribbon: { y: 0.965, slope: -0.05, rise: 0.475, bend: 4.4, wave: [0.05, 0.8, 0.02], wave2: [0.014, 2.3, 0.4], above: 0.09, below: 0.18, left: 0.42, from: 0.36, to: 0.85, thin: 0.6, top: 0.93, fold: { amount: 0.76, gap: 0.3, amp: 0.07, freq: 0.9, phase: 0.45, up: 1.7, down: 0.9 } },
      grain: { amount: { dark: 0.16, light: 0.24 }, dark: { dark: 0.3, light: 0.6 }, hue: { dark: 26, light: 34 } }, calm: [] } },
    // Start: the same band as one long wave along the bottom, with the tint of the column in the picture
    start: { recipe: { seed: 9, palette: { drift: 26, warm: 0.12 },
      ribbon: { y: 0.97, slope: 0, rise: 0.15, bend: 3.8, wave: [0.035, 0.85, 0.1], wave2: [0.007, 2.6, 0.3], above: 0.06, below: 0.13, left: 0.48, from: 0.6, to: 0.9, thin: 0.8, top: 0.95, fold: { amount: 0.7, gap: 0.17, amp: 0.03, freq: 0.9, phase: 0.4, up: 1.6, down: 1 } },
      grain: { amount: { dark: 0.16, light: 0.24 }, dark: { dark: 0.3, light: 0.6 }, hue: { dark: 26, light: 34 } }, calm: [{ rect: [1700, 640, 220, 190], amount: 0.3, feather: 70 }], panels: [{ rect: [148, 0, 448, 1080], color: 'panel', amount: 1 }] } },
    // lists, settings and the player's panel: only the bottom 420 px, above it stays the flat page colour
    low: { panel: true, recipe: { seed: 5, view: [0, 660, 1920, 420], palette: { drift: 26, warm: 0.12 },
      ribbon: { y: 0.97, slope: -0.01, rise: 0.128, bend: 9, wave: [0.014, 0.9, 0.55], wave2: [0.005, 2.3, 0.4], above: 0.042, below: 0.11, left: 0.46, from: 0.78, to: 0.95, thin: 0.8, top: 0.9, fold: { amount: 0.6, gap: 0.13, amp: 0.02, freq: 0.9, phase: 0.4, up: 1.4, down: 1 } },
      grain: { amount: { dark: 0.16, light: 0.24 }, dark: { dark: 0.3, light: 0.6 }, hue: { dark: 26, light: 34 } }, calm: [] } },
  },
  screens: { profiles: 'hero', details: 'hero', home: 'start', live: 'low', films: 'low', settings: 'low', player: 'low' },
  vars: () => ({}),
  fade: 220,
});
