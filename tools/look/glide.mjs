// What a picture needs to change its shape into another one of the same look: its net and its far picture.
//
// The net is a table of places on the screen. The same entry is the same piece of the band or the cloth in every picture of
// the look: the crest of the glow at a place across, or a place along and across the cloth. Halfway between two pictures
// every piece is halfway between its two places. The app moves the places, the graphics chip draws what lies there.
//
// The far picture is the pattern once more, coarser, and with what lies outside the screen: a piece that comes in from
// below has to be there already. Ribbed glass needs neither: its ribs stay where they are.
import { clamp, labOf, TOKENS } from './color.mjs';
import { SHAPES, glowCrest, silkPlace } from './shapes.mjs';
import { LIGHTNESS, samples } from './pattern.mjs';

export const FAR_STEP = 8;
/* How far the net may lie from the screen, in pixels. What is further is held at this edge: nobody sees it. */
export const NET_ROOM = 1000;
const WIDTH = 1920, HEIGHT = 1080;
/* Across the glow: above the crest, from the crest to the second fold, and below that, each in its own measure. */
const ABOVE = [4.2, 3, 2.2, 1.6, 1.1, 0.7, 0.35], BETWEEN = [0, 0.25, 0.5, 0.75], BELOW = [0, 0.5, 1, 1.6, 2.4, 3.6];
const ALONG = { from: -1.9, to: 0.7, count: 53 }, OVER = 21;

/** { columns, rows, at: [x, y] per entry }, row by row, in whole pixels of the screen. */
export function netOf(look, recipe) {
  const at = []; let columns, rows;
  const put = ([x, y]) => at.push([x, y].map((v, i) => Math.round(clamp(v, -NET_ROOM, [WIDTH, HEIGHT][i] + NET_ROOM))));
  if (look === 'grain') {
    columns = WIDTH / 40 + 1; const crest = glowCrest(recipe), line = Array.from({ length: columns }, (_, i) => crest(i * 40));
    const levels = [...ABOVE.map(v => l => l.y - v * l.up), ...BETWEEN.map(v => l => l.y + v * l.fold), ...BELOW.map(v => l => l.y + l.fold + v * l.down)]; rows = levels.length;
    for (const level of levels) line.forEach((l, i) => put([i * 40, level(l)]));
  } else if (look === 'silk') {
    columns = ALONG.count; rows = OVER; const place = silkPlace(recipe);
    for (let j = 0; j < rows; j++) for (let i = 0; i < columns; i++) put(place(ALONG.from + (ALONG.to - ALONG.from) * i / (columns - 1), -1 + 2 * j / (rows - 1)));
  } else return null;
  return { columns, rows, at };
}

/** The part of the picture that can come on the screen on the way to one of the others: [left, top, width, height]. */
export function farArea(net, others) {
  let box = [0, 0, WIDTH, HEIGHT]; const seen = ([x, y]) => x > -80 && x < WIDTH + 80 && y > -80 && y < HEIGHT + 80;
  net.at.forEach((here, i) => {
    for (const other of others) for (let s = 0; s <= 1; s += 0.125) if (seen(here.map((v, k) => v + (other.at[i][k] - v) * s))) {
      box = [Math.min(box[0], here[0] - 40), Math.min(box[1], here[1] - 40), Math.max(box[2], here[0] + 40), Math.max(box[3], here[1] + 40)]; break;
    }
  });
  const left = Math.floor(box[0] / 16) * 16, top = Math.floor(box[1] / 16) * 16;
  return [left, top, Math.ceil((box[2] - left) / 16) * 16, Math.ceil((box[3] - top) / 16) * 16];
}

/** The planes of the far picture: the same values as the pattern has, for the middle of every eighth pixel. */
export function farPlanes(look, recipe, theme, [left, top, width, height]) {
  // The areas that are kept calm for text end at the edge of the screen. Here they go on, or something would light up below them.
  const calm = (recipe.calm || []).map(a => { const [x, y, w, h] = a.rect; return { ...a, rect: [x - (x <= 0 ? 3000 : 0), y - (y <= 0 ? 3000 : 0), w + (x <= 0 ? 3000 : 0), h + (y <= 0 ? 3000 : 0) + (y + h >= HEIGHT ? 3000 : 0)] }; });
  const value = SHAPES[look]({ ...recipe, calm }, theme), page = labOf(TOKENS[theme].page)[0], light = LIGHTNESS[theme], seen = new Map();
  const at = (x, y) => { const k = y * 8192 + x; let v = seen.get(k); if (!v) seen.set(k, v = value(left + (x + 0.5) * FAR_STEP - 0.5, top + (y + 0.5) * FAR_STEP - 0.5)); return v; };
  return (look === 'grain' ? [0, 1] : [0, 1, 2]).map(i => samples(width / FAR_STEP, height / FAR_STEP, 0, 0, (x, y) => i === 0 && look !== 'grain' ? (at(x, y)[0] - page) / light.step + light.page : at(x, y)[i] * 255));
}
