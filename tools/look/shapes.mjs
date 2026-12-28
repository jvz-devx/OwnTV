// What every pixel of a picture is, before there is any color. One function per look: (recipe, theme) gives
// (x, y) => [first plane, second plane, third plane], x and y in pixels of a 1920 x 1080 screen.
//   silk, ribbed: [lightness (OKLab), place in the color list 0..1, how much is left of the chroma of that place 0..1]
//   grain:        [place in the color list without grain, how much of the grain is left there 0..1]
import { clamp, mix, smooth, labOf, lchOf, fit, fullChroma, stopsOf, curveOf, listOf, labOfLch, TOKENS } from './color.mjs';

/** A name this tool does not know stops it: the recipe would look different in the app. */
export function known(what, given, names) {
  for (const k of Object.keys(given || {})) if (!names.includes(k)) throw new Error(what + ': unknown "' + k + '"');
}
const TAU = Math.PI * 2, ASPECT = 1920 / 1080, rad = d => (d || 0) * Math.PI / 180;

/** Three random numbers 0..1 for a grid point (the PCG 3D hash). */
export function random(x, y, z) {
  let a = Math.imul(x, 1664525) + 1013904223 >>> 0, b = Math.imul(y, 1664525) + 1013904223 >>> 0, c = Math.imul(z, 1664525) + 1013904223 >>> 0;
  a = a + Math.imul(b, c) >>> 0; b = b + Math.imul(c, a) >>> 0; c = c + Math.imul(a, b) >>> 0;
  a = (a ^ a >>> 16) >>> 0; b = (b ^ b >>> 16) >>> 0; c = (c ^ c >>> 16) >>> 0;
  a = a + Math.imul(b, c) >>> 0; b = b + Math.imul(c, a) >>> 0; c = c + Math.imul(a, b) >>> 0;
  return [a / 4294967296, b / 4294967296, c / 4294967296];
}
/** Smooth noise, about -1..1. */
function noiseOf(seed) {
  const known = new Map();
  const slope = (i, j, k) => {
    const key = ((i + 4096) * 8192 + j + 4096) * 512 + k; let v = known.get(key);
    if (!v) { const a = random(i + 32768, j + 32768, seed * 97 + k)[0] * TAU; known.set(key, v = [Math.cos(a), Math.sin(a)]); }
    return v;
  };
  return (x, y, k) => {
    const i = Math.floor(x), j = Math.floor(y), u = x - i, v = y - j, su = u * u * u * (u * (u * 6 - 15) + 10), sv = v * v * v * (v * (v * 6 - 15) + 10);
    const at = (a, b) => { const g = slope(i + a, j + b, k); return g[0] * (u - a) + g[1] * (v - b); };
    return 1.55 * mix(mix(at(0, 0), at(1, 0), su), mix(at(0, 1), at(1, 1), su), sv);
  };
}
/** How much is left where text lies: 1 is everything. */
function calmOf(areas = []) {
  return (x, y) => areas.reduce((left, a) => {
    const [ax, ay, w, h] = a.rect, qx = Math.abs(x - ax - w / 2) - w / 2, qy = Math.abs(y - ay - h / 2) - h / 2;
    const d = Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) + Math.min(Math.max(qx, qy), 0);
    return left * (1 - (a.amount ?? 0.9) * (1 - smooth(0, Math.max(a.feather ?? 160, 0.01), d)));
  }, 1);
}
/** The share of the chroma that is left. A dark color can hold less, so the measure is what fits at this lightness. */
const shareOf = (lab, on, light) => clamp(Math.hypot(lab[1], lab[2]) / Math.max(1e-4, Math.hypot(on[1], on[2]) * fullChroma(lab[0], on[0], light)));
/** The lightness in the picture does not depend on the hue, so any accent does as the example. Teal is the default one. */
const EXAMPLE = { dark: '#52dbc8', light: '#006b5e' };
function example(look, palette, theme) {
  const main = lchOf(labOf(EXAMPLE[theme])), list = listOf(look, palette, theme), stops = stopsOf(look, theme, list, main), colors = curveOf(stops.map(labOfLch), list.positions, 1024);
  return { main, sheen: stops[3][2], page: labOf(TOKENS[theme].page), at: t => { const x = clamp(t) * 1023, i = Math.floor(x), a = colors[i], b = colors[Math.min(i + 1, 1023)]; return a.map((v, c) => mix(v, b[c], x - i)); } };
}

const RIBBON = { x: 0.9, y: 0.5, angle: 0, half: 0.3, wave: { amp: 0.12, freq: 0.5, phase: 0 }, swell: 0.15, wave2: { amp: 0.03, freq: 1.3, phase: 0.2 }, soft: 0.7, folds: 3, drift: 0.25, bend: 0.5, scale: 1, range: [0, 1], depth: 0.2, strength: 1, from: [-9, -8], to: [8, 9], relief: 0.5, light: 0.8, sheen: 0.3, gloss: 40, small: 0.8, seed: 1, floor: 0.1, skew: 0.5 };

/** The line in the middle of a ribbon at a place along it: how far aside it lies, how much steeper that makes it, and its half width. */
function lineOf(r, u) {
  const a = TAU * (r.wave.freq * u + r.wave.phase), b = TAU * (r.wave2.freq * u + r.wave2.phase), slope = r.wave.amp * TAU * r.wave.freq * Math.cos(a) + r.wave2.amp * TAU * r.wave2.freq * Math.cos(b);
  return { middle: r.wave.amp * Math.sin(a) + r.wave2.amp * Math.sin(b), tilt: Math.sqrt(1 + slope * slope), w: r.half * (1 + r.swell * Math.sin(TAU * (0.55 * u + r.wave.phase * 0.7 + 0.1))) };
}
/** Where on the screen a place of the first ribbon lies: u along it, v across it, -1..1 inside. The other way around of what silk does. */
export function silkPlace(recipe) {
  const r = { ...RIBBON, ...recipe.ribbons[0] }, c = Math.cos(rad(r.angle)), s = Math.sin(rad(r.angle));
  return (u, v) => { const l = lineOf(r, u), aside = l.middle + v * l.tilt * l.w; return [(r.x + c * u - s * aside) * 1080, (r.y + s * u + c * aside) * 1080]; };
}

function silk(recipe, theme) {
  const color = example('silk', recipe.palette, theme), noise = noiseOf(recipe.seed || 1), calm = calmOf(recipe.calm), page = color.page[0], light = theme === 'light';
  const sheen = light ? labOf(TOKENS.light.raised) : labOfLch(fit([0.84, color.main[1] * 0.8, color.sheen]));
  const ribbons = recipe.ribbons.map(r => { known('silk ribbon', r, Object.keys(RIBBON)); return { ...RIBBON, ...r }; });
  /* along the ribbon, across it (-1..1 inside) and its half width */
  const at = (r, x, y) => {
    const c = Math.cos(rad(r.angle)), s = Math.sin(rad(r.angle)), dx = x - r.x, dy = y - r.y, u = c * dx + s * dy, v = -s * dx + c * dy, { middle, tilt, w } = lineOf(r, u);
    return [u, (v - middle) / tilt / w, w];
  };
  /* one fold: a round top and a narrow valley, leaning to one side */
  const fold = (a, k) => { const s = 0.5 + 0.5 * Math.sin(a + k * Math.cos(a)); return s * s * (3 - 2 * s) * 0.45 + s * 0.55; };
  const cloth = (r, [u, v]) => {
    const k = r.seed * 16, x = u * r.scale, y = v * 0.42 * r.scale;
    const n1 = noise(x * 0.95 + 3.7, y * 0.9 + 3.7, 100 + k), n2 = noise(x * 1.7 + 8.3, y * 1.5 + 8.3, 101 + k), n3 = noise(x * 0.7 + 21, y * 1.1 + 21, 102 + k), n4 = noise(x * 1.15 + 33, y * 2.2 + 33, 103 + k);
    const big = fold(TAU * (r.folds * 0.5 * v + r.drift * u + r.bend * (n1 + 0.33 * n2)), r.skew);
    const middle = fold(TAU * (r.folds * 1.12 * v - r.drift * 1.3 * u + r.bend * 1.5 * (n3 + 0.25 * n1) + 0.31), -r.skew * 0.7);
    return big * (0.72 + 0.28 * n3) * 0.72 + middle * smooth(-0.35, 0.75, n4) * r.small * 0.34 + 0.16 * n1;
  };
  const norm = v => { const n = Math.hypot(...v); return v.map(x => x / n); }, dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
  const lamp = norm([-0.32, -0.74, 0.62]), half = norm([lamp[0], lamp[1], lamp[2] + 1]), e = 1.5 / 1080;
  return (px, py) => {
    const x = (px + 0.5) / 1080, y = (py + 0.5) / 1080, quiet = calm(px + 0.5, py + 0.5);
    let lab = [page, 0, 0], place = null, weight = 0;
    for (const r of ribbons) {
      const here = at(r, x, y), edge = smooth(0, 1, 1 - smooth(1 - r.soft, 1, Math.abs(here[1])));
      const cover = edge * smooth(...r.from, here[0]) * (1 - smooth(...r.to, here[0]));
      const h = cloth(r, here), t = clamp(mix(...r.range, clamp(here[1] * 0.5 + 0.5)) + r.depth * (h - 0.5));
      const k = cover * r.strength * quiet, w = k + 1e-4;
      place = place === null ? t : mix(place, t, w / (w + weight * (1 - k))); weight = weight * (1 - k) + w;
      if (k <= 0) continue;
      const hx = cloth(r, at(r, x + e, y)), hy = cloth(r, at(r, x, y + e)), n = norm([-(hx - h) / e * r.relief * here[2], -(hy - h) / e * r.relief * here[2], 1]);
      const diffuse = clamp(dot(n, lamp)) / lamp[2], facing = Math.max(dot(n, half), 0);
      const spec = (facing ** r.gloss + 0.35 * facing ** (r.gloss * 0.22)) * smooth(0.28, 0.85, h);
      const lit = mix(1, diffuse, r.light) * mix(0.72, 1.12, smooth(0.1, 0.85, h));
      const list = color.at(t), most = Math.hypot(list[1], list[2]) / Math.max(list[0], 0.01);
      let on = list[0], chroma;
      if (light) { on += 0.05 * (clamp(lit, 0, 1.5) - 1); chroma = 1 + 0.18 * (1 - clamp(lit, 0.3, 1.3)); }
      else { on = page + Math.max(on - page, 0) * lit + r.floor * spec * 0.5; chroma = mix(1, clamp(0.55 + 0.45 * lit, 0, 1.15), 0.8); }
      const m = clamp(r.sheen * spec * mix(0.35, 1, smooth(0, 0.5, k)), 0, 0.9), top = [on, list[1] * chroma, list[2] * chroma].map((v, i) => mix(v, sheen[i], m));
      lab = [mix(lab[0], top[0], k), mix(lab[1], top[1], k ** 0.72), mix(lab[2], top[2], k ** 0.72)];
      /* a dark color can hold less chroma: keep the share it had, or it clips to brown */
      if (!light) { const less = Math.min(1, most * lab[0] / Math.max(Math.hypot(lab[1], lab[2]), 1e-4)); lab[1] *= less; lab[2] *= less; }
    }
    return [lab[0], place, shareOf(lab, color.at(place), light)];
  };
}

const FOLD = { amount: 0.6, gap: 0.12, amp: 0.05, freq: 1.3, phase: 0, up: 1.2, down: 0.8 };
const GRAIN = { amount: 0.12, dark: 0.3, full: 0.35, calm: 0.5, hue: 24 };
export const grainOf = recipe => ({ ...GRAIN, ...recipe.grain });

/** The line of the glow: bent, a place on the screen with its soft irregularity, and at, the crest there with how far it reaches. */
function bandOf(recipe) {
  const r = recipe.ribbon, f = { ...FOLD, ...r.fold }, noise = noiseOf(recipe.seed ?? 1), warp = r.warp || [0.03, 0.9];
  /* the crest: a height, one big wave, a smaller faster one, and a rise at the right */
  const crest = x => r.y + (r.slope || 0) * (x - 0.5) + r.wave[0] * Math.sin(TAU * (r.wave[1] * x + r.wave[2])) + r.wave2[0] * Math.sin(TAU * (r.wave2[1] * x + r.wave2[2])) - (r.rise || 0) * clamp(x, 0, 1.5) ** (r.bend || 3);
  const bent = (px, py) => {
    const x = (px + 0.5) / 1080, y = (py + 0.5) / 1080, wx = x * warp[1], wy = y * warp[1];
    return [(x + warp[0] * noise(wx + 3.1, wy + 3.1, 40)) / ASPECT, y + warp[0] * noise(wx + 17.7, wy + 17.7, 50)];
  };
  const at = x => {
    const e = 0.004, slope = (crest(x + e) - crest(x - e)) / (2 * e * ASPECT), wide = mix(r.thin ?? 0.7, 1, smooth(0, r.thinTo ?? 0.8, x));
    return { top: crest(x), bend: Math.sqrt(1 + slope * slope), up: r.above * wide, down: r.below * wide, fold: f.gap + f.amp * Math.sin(TAU * (f.freq * x + f.phase)) };
  };
  return { r, f, bent, at };
}
/** The height of the crest at a place across the screen, and how far it goes up, to the second fold and below that, in pixels. */
export function glowCrest(recipe) {
  const { f, bent, at } = bandOf(recipe);
  return px => {
    let y = 1080, line; for (let i = 0; i < 12; i++) { const [x, by] = bent(px, y); line = at(x); y += (line.top - by) * 1080; }
    return { y, up: line.up * line.bend * 1080, fold: line.fold * 1080, down: line.down * f.down * line.bend * 1080 };
  };
}

function grain(recipe) {
  const { r, f, bent, at } = bandOf(recipe), g = grainOf(recipe), calm = calmOf(recipe.calm);
  known('grain ribbon', r, ['y', 'slope', 'rise', 'bend', 'wave', 'wave2', 'above', 'below', 'left', 'from', 'to', 'thin', 'thinTo', 'top', 'gain', 'warp', 'fold']); known('grain fold', r.fold, Object.keys(FOLD)); known('grain', recipe.grain, Object.keys(GRAIN));
  const side = (d, up, down) => d < 0 ? Math.exp(-((-d / up) ** 1.55)) : Math.exp(-((d / down) ** 1.35));
  return (px, py) => {
    const [x, y] = bent(px, py), { top, bend, up, down, fold } = at(x);
    const a = side((y - top) / bend, up, down), b = f.amount * side((y - top - fold) / bend, up * f.up, down * f.down);
    const t = 1 - (1 - a) * (1 - b) - 0.55 * b * a * (1 - a), along = mix(r.left ?? 0.4, 1, smooth(r.from ?? 0.3, r.to ?? 0.9, x)), quiet = calm(px + 0.5, py + 0.5);
    return [clamp(t * along * (r.gain ?? 1)) * (r.top ?? 1) * quiet, mix(1, g.calm, 1 - quiet)];
  };
}
/** How far the grain moves a pixel in the color list, for a place 0..1 in it. */
export function grainGain(g, place) {
  return g.amount * mix(g.dark, 1, smooth(0, g.full, place)) * smooth(0, 0.05, place);
}

const GLASS = { rib: 96, squeeze: 3.2, slant: 1.1, edge: 0.07, edgePx: 3, shadow: 0.05, floor: 0.22, jitter: 0 };

function ribbed(recipe, theme) {
  const color = example('ribbed', recipe.palette, theme), noise = noiseOf(recipe.seed ?? 1), calm = calmOf(recipe.calm), g = { ...GLASS, ...recipe.surface }, light = theme === 'light', page = color.page;
  const s = recipe.shape, warp = s.warp || { amount: 0, scale: 1 }, base = s.base || [0, 0.35], range = s.range || [0, 1], edge = g.edge * (light ? 0.6 : 1), shadow = g.shadow * (light ? 0.7 : 1);
  known('ribbed shape', s, ['type', 'base', 'warp', 'points', 'range', 'curve', 'center', 'angle', 'len']); known('ribbed surface', recipe.surface, ['type', 'grain', ...Object.keys(GLASS)]);
  if (s.type !== 'mesh' && s.type !== 'linear' || g.type !== 'ribbed') throw new Error('ribbed: only the shapes mesh and linear with surface ribbed are known here');
  /* the left side of rib k, in ribs. Whole ribs at the edges of the menu and the screen; the others differ in width. */
  const side = k => { const at = k * g.rib; return [0, 148, 1920].some(e => Math.abs(at - e) < 0.5) ? k : k + g.jitter * (random(k + 64, 7, 11)[0] - 0.5); };
  const turn = (a, b, x, y) => [a * x + b * y, -b * x + a * y]; // the matrices of the shader, column by column
  const fbm = (x, y, k) => { const p = turn(0.8, -0.6, x, y), q = turn(0.6, -0.8, x, y); return noise(x, y, k) * 0.62 + noise(p[0] * 2.03 + 11.3, p[1] * 2.03 + 11.3, k + 1) * 0.27 + noise(q[0] * 4.1 + 5.7, q[1] * 4.1 + 5.7, k + 2) * 0.11; };
  return (px, py) => {
    const X = px + 0.5, Y = py + 0.5, at = X / g.rib; let k = Math.floor(at); if (at < side(k)) k--; else if (at >= side(k + 1)) k++;
    const from = side(k), wide = side(k + 1) - from, u = (at - from) / wide, bend = (u - 0.5) * (0.7 + 1.2 * (u - 0.5) ** 2); // a lens: stronger to its sides
    let x = (from + 0.5 * wide + bend * g.squeeze * wide) * g.rib / 1080, y = (Y + bend * g.rib * wide * g.slant) / 1080;
    if (warp.amount > 0) { const a = x * warp.scale, b = y * warp.scale; x += warp.amount * fbm(a + 3.1, b + 3.1, 40); y += warp.amount * fbm(a + 17.7, b + 17.7, 50); }
    let sum = base[1], value = base[0] * base[1];
    if (s.type === 'linear') { const c = Math.cos(rad(s.angle)), d = Math.sin(rad(s.angle)), span = (Math.abs(c) * ASPECT + Math.abs(d)) * (s.len ?? 1); sum = 1; value = smooth(0, 1, ((x - s.center[0] * ASPECT) * c + (y - s.center[1]) * d) / span + 0.5); }
    else for (const p of s.points) { const dx = x - p.x * ASPECT, dy = y - p.y, r = p.r ?? 0.45, w = (p.weight ?? 1) * Math.exp(-(dx * dx + dy * dy) / (2 * r * r) * 1.4); sum += w; value += w * (p.at ?? 0.6); }
    const place = mix(...range, clamp(value / sum) ** (s.curve ?? 1)), quiet = calm(X, Y), on = color.at(place);
    const lab = [mix(page[0], on[0], quiet), on[1] * quiet ** 0.6, on[2] * quiet ** 0.6];
    const bright = clamp(Math.hypot(lab[0] - page[0], lab[1] - page[1], lab[2] - page[2]) / 0.3), keep = mix(g.floor * mix(recipe.calmShine ?? 0.5, 1, quiet), 1, bright);
    let lift = (edge * Math.exp(-u * wide * g.rib / g.edgePx) - shadow * smooth(0.45, 1, u)) * keep;
    if (!light && lift > 0) lift *= 1 - 0.9 * smooth(0.4, 0.62, lab[0]); // on the pale rim the edge adds nothing, so the focus stays the brightest
    lab[0] += lift;
    if (!light) { lab[1] *= 1 + 0.5 * lift; lab[2] *= 1 + 0.5 * lift; }
    return [lab[0], place, shareOf(lab, on, light)];
  };
}

export const SHAPES = { silk, grain, ribbed };

/** The noise of the grain: a square of 256 pixels that fits on itself. [moves the place in the list, turns the hue]. */
export function grainTile() {
  const wrapped = (scale, k) => {
    const cells = Math.round(256 * scale), wrap = i => (i % cells + cells) % cells, ease = t => t * t * t * (t * (t * 6 - 15) + 10);
    const slope = (i, j) => { const a = random(wrap(i), wrap(j), k)[0] * TAU; return [Math.cos(a), Math.sin(a)]; };
    return (px, py) => {
      const x = px * cells / 256, y = py * cells / 256, i = Math.floor(x), j = Math.floor(y), u = x - i, v = y - j;
      const at = (a, b) => { const g = slope(i + a, j + b); return g[0] * (u - a) + g[1] * (v - b); };
      return 1.55 * mix(mix(at(0, 0), at(1, 0), ease(u)), mix(at(0, 1), at(1, 1), ease(u)), ease(v));
    };
  };
  const soft = wrapped(0.62, 90), turn = wrapped(0.5, 95), place = new Float32Array(65536), hue = new Float32Array(65536);
  for (let y = 0; y < 256; y++) for (let x = 0; x < 256; x++) {
    const a = random(x, y, 1), b = random(x, y, 4);
    place[y << 8 | x] = (a[0] + a[1] - 1) * 0.72 + soft(x, y) * 0.62; hue[y << 8 | x] = (b[0] + b[1] - 1) * 0.8 + turn(x, y) * 0.7;
  }
  return [place, hue];
}
