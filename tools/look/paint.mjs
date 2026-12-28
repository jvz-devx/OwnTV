// Colors a pattern file: the same way as LookPainter.kt, only slower. For check.mjs.
import { clamp, mix, smooth, labOf, labOfLch, rgbOf, fullChroma, stopsOf, curveOf, TOKENS } from './color.mjs';
import { LIGHTNESS, valueAt, ONE } from './pattern.mjs';
import { random, grainTile, grainGain } from './shapes.mjs';

/** The noise of the grain is stored from minus to plus this. */
export const GRAIN_TOP = 1.6;

/** The colors [L, a, b] of all 256 x 256 pairs of the first two planes, and the bare color of each value of the first. */
export function tableOf(look, theme, list, main, second, strength) {
  const light = theme === 'light', page = labOf(TOKENS[theme].page), stops = stopsOf(look, theme, list, main, second, strength), colors = curveOf(stops.map(labOfLch), list.positions);
  const full = new Float32Array(65536 * 3), bare = new Float32Array(65536 * 3);
  const put = (table, a, b, lab) => table.set(lab, (a << 8 | b) * 3);
  if (look === 'grain') {
    for (let b = 0; b < 256; b++) for (let a = 0; a < 256; a++) {
      const turn = (b - 128) / 127 * GRAIN_TOP * list.grain.hue * Math.PI / 180 * smooth(0, 0.05, a / 255), c = Math.cos(turn), s = Math.sin(turn), [L, x, y] = colors[a];
      put(full, a, b, [L, c * x - s * y, s * x + c * y]);
    }
    return { full };
  }
  const plain = curveOf(list.rows.map(r => [r.L]), list.positions), scale = LIGHTNESS[theme];
  for (let b = 0; b < 256; b++) {
    const [L, x, y] = colors[b], from = plain[b][0] - page[0];
    for (let a = 0; a < 256; a++) {
      const d = (a - scale.page) * scale.step, share = Math.abs(from) < 1e-3 ? 0 : clamp(d / from);
      const out = mix(page[0], L, share) + (d - share * from) * strength, fits = fullChroma(out, L, light);
      put(full, a, b, [out, x * fits, y * fits]); put(bare, a, b, [out, page[1], page[2]]);
    }
  }
  return { full, bare };
}

export function paint(look, theme, picture, list, main, second = null, strength = 1, tint = null) {
  const { width: w, height: h, planes } = picture, { full, bare } = tableOf(look, theme, list, main, second, strength), panel = labOf(TOKENS[theme].panel), page = labOf(TOKENS[theme].page);
  const over = lab => look === 'grain' ? [0, 1, 2].map(c => lab[c] + (panel[c] - page[c]) * tint.amount) : [0, 1, 2].map(c => mix(lab[c], panel[c], tint.amount));
  const colored = (table, change) => { const out = new Float32Array(65536 * 3); for (let i = 0; i < 65536; i++) { const lab = [table[i * 3], table[i * 3 + 1], table[i * 3 + 2]]; out.set(rgbOf(change ? over(lab) : lab), i * 3); } return out; };
  const plain = [colored(full, false), bare && colored(bare, false)], tinted = tint && [colored(full, true), bare && colored(bare, true)];
  const rgb = Buffer.alloc(w * h * 3), tile = look === 'grain' && grainTile();
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    let a = valueAt(planes[0], x, y) / ONE, b = valueAt(planes[1], x, y) / ONE; const r = random(x, y, 5), r2 = random(x, y, 6);
    if (tile) { const i = (y & 255) << 8 | x & 255; a = Math.max(0, a + grainGain(list.grain, a / 255) * b / 255 * tile[0][i] * 255); b = 128 + 127 * clamp(tile[1][i] / GRAIN_TOP, -1, 1); }
    const i = (Math.min(255, Math.floor(a + r[0])) << 8 | Math.min(255, Math.floor(b + r[1]))) * 3, [all, none] = tint && x >= tint.from && x < tint.to ? tinted : plain, share = none ? valueAt(planes[2], x, y) / ONE / 255 : 1;
    for (let c = 0; c < 3; c++) { const v = none ? mix(none[i + c], all[i + c], share) : all[i + c]; rgb[(y * w + x) * 3 + c] = Math.floor(v + (Math.abs(v - Math.round(v)) < 0.01 ? 0.5 : r2[c])); }
  }
  return rgb;
}
