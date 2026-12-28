// Makes the uncolored patterns of the app from the recipes: node tools/look/make.mjs
import { mkdirSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { ASSETS, KOTLIN, LOOKS, THEMES, byTheme, readLook } from './files.mjs';
import { TOKENS, labOf, listOf } from './color.mjs';
import { SHAPES, grainOf, grainTile, known } from './shapes.mjs';
import { LIGHTNESS, encode, samples } from './pattern.mjs';
import { GRAIN_TOP } from './paint.mjs';

/* How many times two each plane is smaller, across and down. A rib has a hard edge across and none down, the folds of
   silk are fine in both, and grain is made in the app, so what is left of it here is smooth. */
const SMALLER = { silk: [[1, 1], [2, 2], [1, 1]], grain: [[2, 2], [3, 3]], ribbed: [[0, 2], [0, 2], [0, 2]] };
const num = v => { const s = String(+(+v).toFixed(5)); return (s.includes('.') ? s : s + '.0').replace(/\.0$/, '') + 'f'; };

mkdirSync(ASSETS, { recursive: true });
for (const f of readdirSync(ASSETS)) rmSync(ASSETS + f);
let total = 0; const out = [];
const save = (name, bytes) => { writeFileSync(ASSETS + name, bytes); total += bytes.length; console.log(name.padEnd(28) + (bytes.length / 1024).toFixed(0).padStart(6) + ' kB'); };

for (const look of LOOKS) {
  const def = readLook(look), lists = {}, pictures = [], ids = Object.entries(def.pictures);
  for (const theme of THEMES) {
    const all = ids.map(([, p]) => JSON.stringify(byTheme(p.recipe.palette, theme)));
    if (new Set(all).size > 1) throw new Error(look + ': the pictures of a look share one palette');
    lists[theme] = listOf(look, JSON.parse(all[0]), theme);
  }
  for (const [id, p] of ids) {
    known(look + '-' + id, p.recipe, ['seed', 'store', 'view', 'palette', 'calm', 'calmShine', 'panels', ...{ silk: ['ribbons'], grain: ['ribbon', 'grain'], ribbed: ['shape', 'surface'] }[look]]);
    known(look + ' palette', p.recipe.palette, ['kind', 'spread', 'turn', 'chroma', 'strength', 'positions', 'drift', 'warm']);
    const files = {}, bytes = {}; let grain = null; const r = byTheme(p.recipe, 'dark'), view = r.view || [0, 0, 1920, 1080], size = [0, 1].map(i => Math.round(view[2 + i] * (r.store || 1)));
    for (const theme of THEMES) {
      const recipe = byTheme(p.recipe, theme), value = SHAPES[look](recipe, theme), page = labOf(TOKENS[theme].page)[0], light = LIGHTNESS[theme], zoom = 1 / (r.store || 1), seen = new Map();
      const at = (x, y) => { const k = y * 8192 + x; let v = seen.get(k); if (!v) seen.set(k, v = value(view[0] + (x + 0.5) * zoom - 0.5, view[1] + (y + 0.5) * zoom - 0.5)); return v; };
      const planes = SMALLER[look].map(([sx, sy], i) => samples(...size, sx, sy, (x, y) => i === 0 && look !== 'grain' ? (at(x, y)[0] - page) / light.step + light.page : at(x, y)[i] * 255));
      bytes[theme] = encode(...size, planes); files[theme] = look + '-' + id + '-' + theme + '.look';
    }
    if (bytes.dark.equals(bytes.light)) { files.dark = files.light = look + '-' + id + '.look'; save(files.dark, bytes.dark); } else for (const theme of THEMES) save(files[theme], bytes[theme]);
    if (look === 'grain') { grain = THEMES.map(t => grainOf(byTheme(p.recipe, t))); }
    const tint = (r.panels || [])[0];
    if ((r.panels || []).length > 1 || tint && (tint.color !== 'panel' || tint.rect.join() !== '148,0,448,1080')) throw new Error(look + '-' + id + ': only the column can have its panel in the picture');
    pictures.push(`    val ${look}${id[0].toUpperCase() + id.slice(1)} = LookPicture(
        dark = "${files.dark}", light = "${files.light}",
        left = ${view[0]}, top = ${view[1]}, width = ${view[2]}, height = ${view[3]}, column = ${num(tint ? tint.amount : 0)},${grain ? grain.map((g, i) => `
        ${['darkGrain', 'lightGrain'][i]} = LookGrain(amount = ${num(g.amount)}, dark = ${num(g.dark)}, full = ${num(g.full)}, hue = ${num(g.hue)}),`).join('') : ''}
    )`);
  }
  for (const theme of THEMES) {
    const l = lists[theme];
    out.push(`    val ${look}${theme === 'dark' ? 'Dark' : 'Light'} = LookList(
        rows = listOf(
${l.rows.map(r => `            LookRow(light = ${num(r.L)}, chroma = ${num(r.chroma)}, turn = ${num(r.turn)}),`).join('\n')}
        ),
        places = floatArrayOf(${l.positions.map(num).join(', ')}),
        leastChroma = ${num(l.chroma[0])}, mostChroma = ${num(l.chroma[1])}, spread = ${num(l.spread)}, turn = ${num(l.turn)}, warm = ${num(l.warm)},
    )`);
  }
  out.push(...pictures);
}
const tile = grainTile(), noise = Buffer.alloc(131072);
for (let i = 0; i < 65536; i++) { const at = v => Math.round(Math.max(-1, Math.min(1, v / GRAIN_TOP)) * 127) + 128; noise[i] = at(tile[0][i]); noise[65536 + i] = at(tile[1][i]); }
save('grain.tile', noise);
writeFileSync(KOTLIN, `package tv.own.owntv.ui.look

/** The numbers of the looks. Made by tools/look/make.mjs from its recipes: do not edit by hand. */
internal object LookRecipes {
${out.join('\n\n')}
}
`);
console.log('together'.padEnd(28) + (total / 1024).toFixed(0).padStart(6) + ' kB');
