/* Silk: a wide ribbon of cloth, lit from above. The cloth itself is drawn by looks/silk.engine.js.
   Bake with: node work-silk/bake-silk.mjs --theme all --accent all  (bake.mjs cannot draw these recipes and says so). */
(function () {
const palette = { kind: 'analogous', spread: { dark: 30, light: 22 }, turn: 8, chroma: { dark: 1, light: 0.72 } };
LOOKS.add('silk', {
  title: 'Zijde',
  pictures: {
    // Start: the ribbon comes in at the top right and runs on under the column (its tint is baked in)
    stage: { recipe: { seed: 7, palette, ribbons: [
      { x: 1.2, y: 0.105, angle: -10, half: 0.27, swell: 0.3, wave: { amp: 0.075, freq: 0.5, phase: 0.02 }, wave2: { amp: 0.014, freq: 1.3, phase: 0.3 }, soft: 0.8, folds: 3.2, drift: 0.3, bend: 0.75, scale: 0.9, range: [0.14, 0.76], depth: 0.22, from: [-1.25, 0.15], relief: 0.6, skew: -0.6, seed: 10, small: 1.1, sheen: 0.34, strength: { dark: 1, light: 0.72 } } ],
      calm: [{ rect: [620, 290, 1300, 60], amount: 0.35, feather: 90 }],
      panels: [{ rect: [148, 0, 448, 1080], color: 'panel', amount: 0.66 }] } },
    // film details and profiles: the show piece, along the bottom and up at the right
    show: { recipe: { seed: 7, palette, ribbons: [
      { x: 0.9, y: 0.915, angle: -14, half: 0.33, swell: 0.3, wave: { amp: 0.105, freq: 0.5, phase: 0.43 }, wave2: { amp: 0.02, freq: 1.2, phase: 0.1 }, soft: 0.75, folds: 3.6, drift: 0.25, bend: 0.8, scale: 0.9, range: [0.1, 0.76], depth: 0.24, relief: 0.6, skew: -0.6, small: 1.1, sheen: 0.34, seed: 13, strength: { dark: 1, light: 0.78 } } ],
      calm: [{ rect: [1140, 650, 360, 100], amount: 0.55, feather: 150 }, { rect: [620, 985, 420, 55], amount: 0.6, feather: 170 }] } },
    // lists and the player's panel: the same cloth, dark and pulled back to the edges
    quiet: { recipe: { seed: 7, store: 0.5, palette, ribbons: [
      { x: 1.2, y: 0, angle: -10, half: 0.22, swell: 0.3, strength: { dark: 0.44, light: 0.42 }, wave: { amp: 0.05, freq: 0.5, phase: 0.02 }, wave2: { amp: 0.014, freq: 1.3, phase: 0.3 }, soft: 0.8, folds: 3.2, drift: 0.3, bend: 0.75, scale: 0.9, range: [0.12, 0.7], from: [-0.9, 0.4], relief: 0.6, skew: -0.6, seed: 10, small: 1.1 },
      { x: 1.5, y: 0.97, angle: -13, half: 0.17, swell: 0.3, strength: { dark: 0.6, light: 0.5 }, wave: { amp: 0.04, freq: 0.55, phase: 0.45 }, wave2: { amp: 0.01, freq: 1.3, phase: 0.1 }, soft: 0.85, folds: 2.8, drift: 0.25, bend: 0.8, range: [0.14, 0.72], from: [-0.55, 0.35], relief: 0.6, skew: -0.6, seed: 13, small: 1 } ] } },
  },
  screens: { profiles: 'show', home: 'stage', live: 'quiet', films: 'quiet', settings: 'quiet', details: 'show', player: 'quiet' },
  vars: ({ t, grad, theme }) => ({}),
  fade: 240,
});
})();
