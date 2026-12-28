// Color maths and the color lists of the three looks. The app has the same maths in LookColors.kt.
import { readFileSync } from 'node:fs';
import { ROOT } from './files.mjs';

export const clamp = (x, a = 0, b = 1) => Math.min(b, Math.max(a, x));
export const mix = (a, b, t) => a + (b - a) * t;
export const smooth = (a, b, x) => { const t = clamp((x - a) / (b - a)); return t * t * (3 - 2 * t); };

const toLinear = c => c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
const toGamma = c => c <= 0.0031308 ? c * 12.92 : 1.055 * c ** (1 / 2.4) - 0.055;
export function labOf(hex) {
  const [r, g, b] = [1, 3, 5].map(i => toLinear(parseInt(hex.slice(i, i + 2), 16) / 255));
  const l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
  const m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
  const s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
  return [0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s, 1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s, 0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s];
}
function linearOf([L, a, b]) {
  const l = (L + 0.3963377774 * a + 0.2158037573 * b) ** 3, m = (L - 0.1055613458 * a - 0.0638541728 * b) ** 3, s = (L - 0.0894841775 * a - 1.291485548 * b) ** 3;
  return [4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s, -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s];
}
/** 0..255, not rounded. */
export const rgbOf = lab => linearOf(lab).map(c => toGamma(clamp(c)) * 255);
export const lchOf = ([L, a, b]) => [L, Math.hypot(a, b), (Math.atan2(b, a) * 180 / Math.PI + 360) % 360];
export const labOfLch = ([L, C, h]) => [L, C * Math.cos(h * Math.PI / 180), C * Math.sin(h * Math.PI / 180)];
/** Less chroma until the color exists in sRGB; lightness and hue stay. */
export function fit([L, C, h]) {
  const fits = c => linearOf(labOfLch([L, c, h])).every(v => v >= -0.0005 && v <= 1.0005);
  if (fits(C)) return [L, C, h];
  let low = 0, high = C;
  for (let i = 0; i < 24; i++) { const m = (low + high) / 2; if (fits(m)) low = m; else high = m; }
  return [L, low, h];
}

/** The page, panel, raised and focusFill tokens of both themes, read from the app itself. */
export const TOKENS = (() => {
  const source = readFileSync(ROOT + 'app/src/main/java/tv/own/owntv/ui/theme/StageTokens.kt', 'utf8'), out = {};
  for (const [name, theme] of [['Dark', 'dark'], ['Light', 'light']]) {
    const body = source.slice(source.indexOf('val ' + name + ' = StagePalette('));
    out[theme] = Object.fromEntries(['page', 'panel', 'raised', 'focusFill'].map(k => [k, '#' + body.match(new RegExp('\\b' + k + ' = Color\\(0xFF([0-9A-F]{6})\\)', 'i'))[1].toLowerCase()]));
  }
  return out;
})();

/*
 * The color list of each look: [lightness, share of the chroma, turn]. Row 0 is always the page. What a turn means is
 * up to the look: a share of the way to a neighbor (silk, grain) or 180 for the second color (ribbed).
 */
const LISTS = {
  silk: {
    dark: [[0], [0.23, 0.55, -1], [0.36, 0.85, -0.6], [0.52, 1, 0], [0.45, 0.95, 0.6], [0.26, 0.7, 1]],
    light: [[0], [0.93, 0.4, -1], [0.88, 0.75, -0.6], [0.82, 1, 0], [0.87, 0.8, 0.6], [0.93, 0.45, 1]],
  },
  grain: {
    dark: [[0], [0.199, 0.45, 0.9], [0.2885, 0.8, 0.8], [0.4314, 1.05, 0.4], [0.6307, 1.1, 0], [0.82, 0.85, -0.35]],
    light: [[0], [0.945, 0.25, -0.5], [0.9153, 0.5, -0.3], [0.8791, 0.72, -0.1], [0.8395, 0.86, 0.1], [0.8, 0.95, 0.3]],
  },
  ribbed: {
    dark: [[0], [0.25, 0.62, 0], [0.43, 0.95, 0], [0.65, 0.34, 0], [0.47, 0.8, 180], [0.165, 0.2, 180]],
    light: [[0], [0.925, 0.4, 0], [0.85, 0.85, 0], [0.985, 0.08, 0], [0.88, 0.55, 180], [0.952, 0.1, 180]],
  },
};
/** The chroma of the accent is held between these two. */
const CHROMA = {
  silk: { dark: [0.135, 1], light: [0.09, 0.115] },
  grain: { dark: [0.13, 0.17], light: [0.085, 0.115] },
  ribbed: { dark: [0.135, 1], light: [0.09, 0.115] },
};

/** The list of a look with the numbers of its recipe worked in: what LookRecipes.kt gets. */
export function listOf(look, palette, theme) {
  const page = labOf(TOKENS[theme].page)[0], k = palette.strength ?? 1, chroma = (palette.chroma ?? 1) * Math.min(1, 0.35 + 0.65 * k);
  const rows = LISTS[look][theme].map(([L, share, turn], i) => i ? { L: mix(page, L, k), chroma: share * chroma, turn } : { L: page, chroma: 0, turn: 0 });
  return {
    rows, positions: palette.positions || [0, 0.2, 0.4, 0.6, 0.8, 1], chroma: CHROMA[look][theme],
    spread: palette.drift ?? palette.spread ?? 0, turn: palette.turn || 0, warm: palette.warm || 0,
  };
}

/** How much of the chroma of a list color, of lightness on, fits when light and shade make it lightness L.
    In the light theme all of it does. */
export const fullChroma = (L, on, light) => light ? 1 : clamp(L / Math.max(on, 0.01), 0, 1.15);

const deg = h => (h % 360 + 360) % 360;
/** Yellow and orange turn to mud when they get dark: lean them towards red on the way down. */
const deepen = (h, L, theme) => theme === 'dark' ? h - clamp(1 - Math.abs(deg(h) - 80) / 40) * 26 * clamp((0.75 - L) / 0.5) : h;

/** The six stops as [L, C, h]. main and second are [L, C, h]; second null is what the look does by itself. */
export function stopsOf(look, theme, list, main, second = null, strength = 1) {
  const page = labOf(TOKENS[theme].page), [, c1, h1] = main, dark = theme === 'dark';
  const base = c1 < 0.03 ? c1 : clamp(c1, ...list.chroma);
  // The dark end leans to the nearest hue that stays clean when it is dark: indigo or red.
  const far = d => ((d - h1 + 540) % 360) - 180, near = Math.abs(far(265)) < Math.abs(far(30)) ? far(265) : far(30);
  const dir = Math.sign(near) || 1, lean = Math.min(1, Math.max(0.45, Math.abs(near) * 0.6 / 30));
  const warm = clamp(1 - Math.abs(h1 - 75) / 40);
  return list.rows.map((row, i) => {
    if (!i) return lchOf(page);
    let L = page[0] + (row.L - page[0]) * strength, C = base * row.chroma, h;
    const own = second && (look === 'ribbed' ? row.turn === 180 : i <= 2);
    if (own) h = deepen(second[2], row.L, theme);
    else if (look === 'silk') h = deepen(h1 + dir * lean * (list.turn - row.turn * list.spread), row.L, theme);
    else if (look === 'grain') h = h1 + list.spread * row.turn * mix(1, dark ? -1.7 : -0.6, warm);
    else h = deepen(h1 + row.turn, row.L, theme);
    if (look === 'ribbed' && row.turn === 180) {
      // A dark yellow is olive: it leans to the gold of the warn token and gets a little lighter.
      const y = clamp(1 - Math.abs(deg(h) - 100) / 55);
      h += ((dark ? 67 : 63) - deg(h)) * y * 0.9; if (row.L > 0.3) L += (dark ? 0.07 : 0.01) * y;
    }
    let lch = fit([L, C, h]);
    if (look === 'grain' && dark && i >= 4) { const w = labOf(TOKENS.dark.focusFill), t = list.warm * (i === 5 ? 1 : 0.15); lch = lchOf(labOfLch(lch).map((v, k) => mix(v, w[k], t))); }
    return lch;
  });
}

/** A smooth line through the stops that never overshoots, as n colors [L, a, b]. */
export function curveOf(labs, positions, n = 256) {
  const N = labs.length, out = Array.from({ length: n }, () => [0, 0, 0]);
  for (let c = 0; c < labs[0].length; c++) {
    const d = [], m = new Array(N).fill(0);
    for (let i = 0; i < N - 1; i++) d.push((labs[i + 1][c] - labs[i][c]) / (positions[i + 1] - positions[i]));
    for (let i = 1; i < N - 1; i++) m[i] = d[i - 1] * d[i] <= 0 ? 0 : 2 / (1 / d[i - 1] + 1 / d[i]);
    for (let j = 0, i = 0; j < n; j++) {
      const p = j / (n - 1); while (i < N - 2 && p > positions[i + 1]) i++;
      const w = positions[i + 1] - positions[i], t = clamp((p - positions[i]) / w), t2 = t * t, t3 = t2 * t;
      out[j][c] = (2 * t3 - 3 * t2 + 1) * labs[i][c] + (t3 - 2 * t2 + t) * w * m[i] + (-2 * t3 + 3 * t2) * labs[i + 1][c] + (t3 - t2) * w * m[i + 1];
    }
  }
  return out;
}
