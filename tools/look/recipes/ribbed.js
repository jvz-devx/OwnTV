/* Ribbed glass: a light under the foot of the screen, seen through ribbed glass. Accent, a dim pale rim, a thin line of its
   opposite, then dark again. The same ribs stand on the same place on every page.
   Baked with work-ribbed/bake-ribbed.mjs, not with bake.mjs: this look has its own copy of the engine (it stops on 'jitter'
   in the shared one, so it can not be baked wrong by accident). */
(() => {
  const palette = { kind: 'complementary', positions: [0, 0.26, 0.5, 0.6, 0.67, 0.8], strength: 1, chroma: { dark: 1, light: 0.65 } };
  const glass = { type: 'ribbed', rib: 76.8, jitter: 0.34, squeeze: 4.4, slant: 2.6, edge: 0.13, edgePx: 2.2, shadow: 0.09, floor: 0.16, grain: 0.004 };
  LOOKS.add('ribbed', {
    title: 'Geribbeld glas',
    pictures: {
      // profile choice and film details
      wide: { recipe: { seed: 8, palette, surface: glass, shape: { type: 'mesh', base: [0, 0.3], warp: { amount: 0.08, scale: 0.8 }, points: [
        { x: 1.02, y: 1.16, r: 0.4, at: 1, weight: 2.6 }, { x: 0.17, y: 0.78, r: 0.25, at: 0.5, weight: 1.3 }, { x: -0.04, y: 0.95, r: 0.3, at: 0.2, weight: 0.8 },
        { x: 0.52, y: 0.42, r: 0.42, at: 0, weight: 2.4 }, { x: 1.02, y: 0.2, r: 0.35, at: 0.16, weight: 0.8 }] } } },
      // the menu: narrow, shallow ribs, dark at the logo, deeper colour towards the foot
      strip: { recipe: { seed: 5, view: [0, 0, 148, 1080], palette, surface: { ...glass, rib: 18.5, jitter: 0.2, squeeze: 2.4, slant: 1, edge: 0.09, edgePx: 1.6, shadow: 0.055, floor: 0.5 }, shape: { type: 'linear', center: [0.04, 0.62], angle: 84, len: 0.95, range: [0, { dark: 0.36, light: 0.19 }] } } },
      // the bottom right corner of the list pages and of the player panel; it ends in the bare page colour at the left and the top
      foot: { recipe: { seed: 8, view: [1360, 840, 560, 240], palette, surface: { ...glass, slant: 1.5 }, shape: { type: 'mesh', base: [0, 0.3], warp: { amount: 0.04, scale: 0.8 }, points: [
        { x: 1.03, y: 1.12, r: 0.13, at: 1, weight: 3 }, { x: 0.9, y: 1.1, r: 0.12, at: 0.4, weight: 0.8 }, { x: 0.45, y: 0.85, r: 0.35, at: 0, weight: 1.6 }] },
        // bare page at the edges of the picture, and quiet under the last line of a list or a film title (to y 980), up to the edge of the screen
        calmShine: 0, calm: [{ rect: [0, 700, 1920, 144], amount: 1, feather: 110 }, { rect: [0, 700, 1920, 250], amount: 0.75, feather: 80 }, { rect: [0, 700, 1440, 400], amount: 1, feather: 220 }] } },
    },
    screens: { profiles: 'wide', details: 'wide' },
    vars: ({ theme, t, grad }) => {
      const dark = theme === 'dark';
      // a panel keeps the lightness of its token and takes a breath of the accent
      const tint = (hex, C) => grad.tone(t.accent, { L: grad.hexLab(hex)[0], C });
      return {
        '--nav-bg': 'var(--pic-strip) 0 0 / 148px 1080px no-repeat',
        '--nav-text': t.body,
        // dim text is just under 4.5 in the light theme of today; the muted token passes
        '--dim': dark ? t.dim : t.muted,
        '--dialog-bg': dark ? tint(t.panel, 0.016) : t.raised,
        '--column-bg': dark ? tint(t.panel, 0.016) : t.panel,
        '--card-bg': dark ? tint(t.panel, 0.016) : t.panel,
        '--control-bg': dark ? tint(t.raised, 0.022) : t.raised,
      };
    },
    fade: 0, // a cut, as today: a fade of whole pages would also draw the page over the film
  });
})();
