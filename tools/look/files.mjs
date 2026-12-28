// Where things are, and reading the recipes.
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';

export const HERE = fileURLToPath(new URL('.', import.meta.url));
export const ROOT = fileURLToPath(new URL('../../', import.meta.url));
export const ASSETS = ROOT + 'app/src/main/assets/look/';
export const KOTLIN = ROOT + 'app/src/main/java/tv/own/owntv/ui/look/LookRecipes.kt';
export const LOOKS = ['silk', 'grain', 'ribbed'], THEMES = ['dark', 'light'];

/** A value may be {dark: .., light: ..} anywhere in a recipe: one recipe, two themes. */
export function byTheme(v, theme) {
  if (Array.isArray(v)) return v.map(x => byTheme(x, theme));
  if (!v || typeof v !== 'object') return v;
  const keys = Object.keys(v);
  if (keys.length && keys.every(k => THEMES.includes(k))) return byTheme(v[theme], theme);
  return Object.fromEntries(Object.entries(v).map(([k, x]) => [k, byTheme(x, theme)]));
}

/** recipes/<look>.js calls LOOKS.add(name, look); this gives the look. */
export function readLook(name) {
  let look;
  vm.runInNewContext(readFileSync(HERE + 'recipes/' + name + '.js', 'utf8'), { LOOKS: { add: (n, l) => { if (n === name) look = l; } } });
  if (!look) throw new Error('recipes/' + name + '.js does not call LOOKS.add(' + name + ')');
  return look;
}
