/* Ribbed glass: a light at the foot of the screen, seen through ribbed glass. Accent, a thin pale edge, then its opposite.
   The glass is the frame of the app: the menu strip, the profile choice, the left side of film details, the player panel.
   Baked with work-ribbed/bake-ribbed.mjs, not with bake.mjs: its engine copy keeps a dark yellow opposite from turning olive.
   The three pictures share one recipe style; only the points differ. */
(() => {
  const palette = { kind: 'complementary', positions: [0, 0.24, 0.5, 0.61, 0.74, 1], strength: { dark: 1, light: 0.8 }, chroma: { dark: 1, light: 0.8 } };
  const glass = (rib, squeeze = 4, slant = 2) => ({ type: 'ribbed', rib, squeeze, slant, edge: 0.08, edgePx: 2.5, shadow: 0.05, floor: 0.3, grain: 0.004 });
  LOOKS.add('ribbed', {
    title: 'Geribbeld glas',
    pictures: {
      wide: { recipe: { seed: 8, palette, surface: glass(120), shape: { type: 'mesh', base: [0, 0.3], warp: { amount: 0.1, scale: 0.8 }, points: [
        { x: 1.03, y: 1.14, r: 0.46, at: 0.95, weight: 1.8 }, { x: 0.66, y: 1.14, r: 0.28, at: 0.4 }, { x: 0.02, y: 1.1, r: 0.34, at: 0.62, weight: 1.3 },
        { x: 0.48, y: 0.42, r: 0.42, at: 0, weight: 2.4 }, { x: 0, y: 0.4, r: 0.3, at: 0.28, weight: 0.8 }, { x: 1.02, y: 0.2, r: 0.35, at: 0.3, weight: 0.8 }] } } },
      strip: { recipe: { seed: 5, view: [0, 0, 148, 1080], palette, surface: glass(49.34, 5.5, 3), shape: { type: 'mesh', base: [0, 0.2], warp: { amount: 0.05, scale: 1.6 }, points: [
        { x: 0.224, y: 1.05, r: 0.09, at: 1, weight: 34 }, { x: 0.15, y: 0.85, r: 0.2, at: 0.48, weight: 4 }, { x: 0.15, y: 0.5, r: 0.18, at: 0.26, weight: 2.5 }, { x: 0.15, y: 0, r: 0.26, at: 0.56, weight: 4 },
        { x: -0.03, y: 0.2, r: 0.28, at: 0, weight: 2.5 }, { x: -0.03, y: 0.75, r: 0.26, at: 0, weight: 2.3 }] } } },
      bar: { panel: true, recipe: { seed: 4, view: [0, 744, 1920, 336], palette, surface: glass(120), shape: { type: 'mesh', base: [0, 0.3], warp: { amount: 0.04, scale: 1 }, points: [
        { x: 0.98, y: 1.19, r: 0.16, at: 0.95, weight: 2.2 }, { x: 0.86, y: 1.12, r: 0.2, at: 0.36 }, { x: 0, y: 1.02, r: 0.3, at: 0.4, weight: 1.2 }, { x: 0.45, y: 0.8, r: 0.35, at: 0.02, weight: 1.6 }] },
        calm: [{ rect: [1744, 770, 124, 104], amount: { dark: 0.25, light: 0.6 }, feather: 70 }] } },
    },
    screens: { profiles: 'wide', player: 'bar' },
    vars: ({ theme, t, grad }) => {
      const dark = theme === 'dark';
      // a panel keeps the lightness of its token and takes a breath of the accent
      const tint = (hex, C) => grad.tone(t.accent, { L: grad.hexLab(hex)[0], C });
      return {
        '--nav-bg': 'var(--pic-strip) 0 0 / 148px 1080px no-repeat',
        '--nav-text': t.body,
        '--window': t.page,
        // dim text is just under 4.5 in the light theme of today; the muted token passes
        '--dim': dark ? t.dim : t.muted,
        '--dialog-bg': dark ? tint(t.panel, 0.016) : t.raised,
        '--column-bg': dark ? tint(t.panel, 0.016) : t.panel,
        '--card-bg': dark ? tint(t.panel, 0.016) : t.panel,
        '--control-bg': dark ? tint(t.raised, 0.022) : t.raised,
      };
    },
    fade: 240,
  });
})();
