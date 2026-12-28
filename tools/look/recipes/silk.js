/* Silk: one heavy cloth that hangs in from the right edge, lit from above. Drawn by looks/silk.engine.js.
   Bake with: node work-silk/bake-silk.mjs --theme all --accent all  (bake.mjs cannot draw these recipes and says so). */
(function () {
const palette = { kind: 'analogous', spread: { dark: 30, light: 22 }, turn: 8, chroma: { dark: 1, light: 0.72 } };
// The same cloth in every picture: two or three wide folds, soft light, no thin lines. Only its place and size differ.
const cloth = { seed: 55, bend: 0.5, scale: 0.75, drift: 0.2, skew: -0.35, small: 0.4, range: [0.34, 0.66], depth: 0.18, relief: 0.6, light: 0.6, gloss: 22, sheen: { dark: 0.24, light: 0.3 } };
LOOKS.add('silk', {
  title: 'Zijde',
  pictures: {
    // Start: hangs from the top right corner around the clock; page colour left of x 1128, last faint trace at y 274 on the far right
    stage: { recipe: { seed: 7, store: 0.5, palette, ribbons: [
      { ...cloth, x: 1.55, y: -0.045, angle: 9, half: 0.23, swell: 0.2, wave: { amp: 0.035, freq: 0.55, phase: 0.1 }, wave2: { amp: 0.006, freq: 1.2, phase: 0.1 }, soft: 0.7, folds: 2.6, strength: { dark: 0.7, light: 0.6 } } ],
      panels: [{ rect: [148, 0, 448, 1080], color: 'panel', amount: 1 }] } },
    // film details and profiles: the show piece, from the right edge down to the bottom, right of and below all text
    show: { recipe: { seed: 7, store: 0.5, palette, ribbons: [
      { ...cloth, x: 1.63, y: 0.95, angle: -30, half: 0.42, swell: 0.2, wave: { amp: 0.1, freq: 0.55, phase: 0.72 }, wave2: { amp: 0.012, freq: 1.2, phase: 0.1 }, soft: 0.5, folds: 2.95, strength: { dark: 1, light: 0.75 } } ] } },
    // lists and the player's panel: only the bottom right corner of it
    quiet: { recipe: { seed: 7, store: 0.5, palette, ribbons: [
      { ...cloth, seed: 61, x: 1.72, y: 1.13, angle: -26, half: 0.3, swell: 0.2, wave: { amp: 0.07, freq: 0.6, phase: 0.72 }, wave2: { amp: 0.006, freq: 1.2, phase: 0.1 }, soft: 0.6, folds: 2.6, strength: { dark: 1, light: 0.75 } } ] } },
  },
  screens: { profiles: 'show', home: 'stage', live: 'quiet', films: 'quiet', settings: 'quiet', details: 'show', player: 'quiet' },
  fade: 0, // a cut: two full pages are never blended, and nothing lies over the video
});
})();
