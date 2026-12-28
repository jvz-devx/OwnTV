// Colors the patterns of the app and compares them with the pictures of the prototype.
//   node tools/look/check.mjs <folder> [folder for pictures]
// <folder> has <look>/<id>-<theme>-<accent>.png for the accents teal, blue, violet, green and amber. The second folder
// gets the prototype and ours above each other. What counts is the mean over a few pixels: grain never falls the same way.
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { ASSETS, LOOKS, THEMES, byTheme, readLook } from './files.mjs';
import { labOf, lchOf, listOf } from './color.mjs';
import { grainOf } from './shapes.mjs';
import { decode } from './pattern.mjs';
import { paint } from './paint.mjs';
import { readPng, writePng } from './png.mjs';

const [from, to] = process.argv.slice(2);
if (!from) throw new Error('give the folder with the pictures of the prototype');
if (to) mkdirSync(to, { recursive: true });
/* AccentColor.roles in the core library. */
const ACCENTS = { teal: ['#52dbc8', '#006b5e'], blue: ['#6fb0ff', '#1565c0'], violet: ['#cbbeff', '#5b45c9'], green: ['#6fdb94', '#1b6b3f'], amber: ['#ffb95c', '#8a5100'] };

function means(px, n, w, h, r) {
  const out = new Float32Array(w * h * 3), sum = new Float64Array((w + 1) * (h + 1));
  for (let c = 0; c < 3; c++) {
    for (let y = 0; y < h; y++) for (let x = 0, line = 0; x < w; x++) { line += px[(y * w + x) * n + c]; sum[(y + 1) * (w + 1) + x + 1] = sum[y * (w + 1) + x + 1] + line; }
    for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
      const x0 = Math.max(0, x - r), x1 = Math.min(w, x + r + 1), y0 = Math.max(0, y - r) * (w + 1), y1 = Math.min(h, y + r + 1) * (w + 1);
      out[(y * w + x) * 3 + c] = (sum[y1 + x1] - sum[y0 + x1] - sum[y1 + x0] + sum[y0 + x0]) / ((x1 - x0) * ((y1 - y0) / (w + 1)));
    }
  }
  return out;
}

for (const look of LOOKS) for (const [id, p] of Object.entries(readLook(look).pictures)) for (const [t, theme] of THEMES.entries()) for (const [accent, tones] of Object.entries(ACCENTS)) {
  const file = from + '/' + look + '/' + id + '-' + theme + '-' + accent + '.png'; if (!existsSync(file)) continue;
  const recipe = byTheme(p.recipe, theme), list = listOf(look, recipe.palette, theme), panel = (recipe.panels || [])[0]; if (look === 'grain') list.grain = grainOf(recipe);
  const own = ASSETS + look + '-' + id + '-' + theme + '.look', picture = decode(readFileSync(existsSync(own) ? own : ASSETS + look + '-' + id + '.look'));
  const theirs = readPng(readFileSync(file)), { width: w, height: h } = picture;
  const store = recipe.store || 1, tint = panel ? { from: panel.rect[0] * store, to: (panel.rect[0] + panel.rect[2]) * store, amount: panel.amount } : null;
  const ours = paint(look, theme, picture, list, lchOf(labOf(tones[t])), null, 1, tint);
  const r = look === 'grain' ? 4 : 1, a = means(ours, 3, w, h, r), b = means(theirs.px, theirs.n, w, h, r), off = new Float32Array(w * h);
  for (let i = 0; i < w * h; i++) off[i] = Math.max(...[0, 1, 2].map(c => Math.abs(a[i * 3 + c] - b[i * 3 + c])));
  const mean = off.reduce((s, v) => s + v, 0) / off.length; off.sort();
  console.log((look + '-' + id).padEnd(14), theme.padEnd(6), accent.padEnd(7), 'mean', mean.toFixed(2), ' 99% under', off[Math.floor(off.length * 0.99)].toFixed(1), ' of 255');
  if (to) {
    const both = Buffer.alloc(w * h * 6); for (let i = 0; i < w * h; i++) for (let c = 0; c < 3; c++) both[i * 3 + c] = theirs.px[i * theirs.n + c]; ours.copy(both, w * h * 3);
    writeFileSync(to + '/' + look + '-' + id + '-' + theme + '-' + accent + '.png', writePng(w, h * 2, both));
  }
}
