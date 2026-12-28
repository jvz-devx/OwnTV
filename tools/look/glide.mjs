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
const LEVELS = [...ABOVE.map(v => l => l.y - v * l.up), ...BETWEEN.map(v => l => l.y + v * l.fold), ...BELOW.map(v => l => l.y + l.fold + v * l.down)];
const ALONG = { from: -1.9, to: 0.7, count: 53 }, OVER = 21;

/** { columns, rows, at: [x, y] per entry }, row by row, in whole pixels of the screen. */
export function netOf(look, recipe) {
  const at = []; let columns, rows;
  const put = ([x, y]) => at.push([x, y].map((v, i) => Math.round(clamp(v, -NET_ROOM, [WIDTH, HEIGHT][i] + NET_ROOM))));
  if (look === 'grain') {
    columns = WIDTH / 40 + 1; const crest = glowCrest(recipe), line = Array.from({ length: columns }, (_, i) => crest(i * 40));
    rows = LEVELS.length;
    for (const level of LEVELS) line.forEach((l, i) => put([i * 40, level(l)]));
  } else if (look === 'silk') {
    columns = ALONG.count; rows = OVER; const place = silkPlace(recipe);
    for (let j = 0; j < rows; j++) for (let i = 0; i < columns; i++) put(place(ALONG.from + (ALONG.to - ALONG.from) * i / (columns - 1), -1 + 2 * j / (rows - 1)));
  } else return null;
  return { columns, rows, at };
}

/* Each look once more, large, over the whole screen: only the introduction has it, for a moment. The same cloth or band as that
   of [OPEN.from], but in other places. */
export const OPEN = { silk: { id: 'open', from: 'show' }, grain: { id: 'open', from: 'hero' } };
const OPEN_CLOTH = { x: 1.92, y: 0, angle: -25, half: 0.8, swell: 0.12, wave: { amp: 0.13, freq: 0.5, phase: 0.62 } }, OPEN_STRETCH = 1.35;

/** The net of the large picture, and for every entry the place in the picture it is made from. */
export function openNetOf(look, recipe) {
  const net = netOf(look, recipe), at = [], reads = [], held = ([x, y]) => [x, y].map((v, i) => Math.round(clamp(v, -NET_ROOM, [WIDTH, HEIGHT][i] + NET_ROOM)));
  if (look === 'silk') {
    const small = silkPlace(recipe), large = silkPlace({ ...recipe, ribbons: [{ ...recipe.ribbons[0], ...OPEN_CLOTH }] });
    for (let j = 0; j < net.rows; j++) for (let i = 0; i < net.columns; i++) {
      const u = ALONG.from + (ALONG.to - ALONG.from) * i / (net.columns - 1), v = -1 + 2 * j / (net.rows - 1); at.push(large(u * OPEN_STRETCH, v)); reads.push(small(u, v));
    }
  } else {
    /* From the left foot of the screen to over its top right corner. It is made from the right half of the band, where that is widest. */
    const crest = glowCrest(recipe), line = Array.from({ length: net.columns }, (_, i) => crest(i * 40));
    const large = line.map((l, i) => { const x = i / 48; return { y: 900 - 640 * x ** 1.5 - 60 * Math.sin(x * 5.4), up: l.up * 2.1, fold: l.fold * 1.7, down: l.down * 2.4 }; });
    for (const level of LEVELS) line.forEach((_, i) => { at.push([i * 40, level(large[i])]); reads.push([960 + i * 20, level(crest(960 + i * 20))]); });
  }
  return { columns: net.columns, rows: net.rows, at: at.map(held), reads };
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

/** The planes of the far picture: the same values as the pattern has, for the middle of every eighth pixel. [open]: those of the large one. */
export function farPlanes(look, recipe, theme, [left, top, width, height], open = null) {
  // The areas that are kept calm for text end at the edge of the screen. Here they go on, or something would light up below them.
  const calm = (recipe.calm || []).map(a => { const [x, y, w, h] = a.rect; return { ...a, rect: [x - (x <= 0 ? 3000 : 0), y - (y <= 0 ? 3000 : 0), w + (x <= 0 ? 3000 : 0), h + (y <= 0 ? 3000 : 0) + (y + h >= HEIGHT ? 3000 : 0)] }; });
  const value = SHAPES[look]({ ...recipe, calm }, theme), page = labOf(TOKENS[theme].page)[0], light = LIGHTNESS[theme], seen = new Map();
  const reads = open && readsOf(open, left, top, width / FAR_STEP, height / FAR_STEP), none = look === 'grain' ? [0, 0] : [page, 0, 0];
  const at = (x, y) => { const k = y * 8192 + x; let v = seen.get(k); if (!v) { const p = reads ? reads(x, y) : [left + (x + 0.5) * FAR_STEP, top + (y + 0.5) * FAR_STEP]; seen.set(k, v = p ? value(p[0] - 0.5, p[1] - 0.5) : none); } return v; };
  return (look === 'grain' ? [0, 1] : [0, 1, 2]).map(i => samples(width / FAR_STEP, height / FAR_STEP, 0, 0, (x, y) => i === 0 && look !== 'grain' ? (at(x, y)[0] - page) / light.step + light.page : at(x, y)[i] * 255));
}

/** Which place of the picture it is made from the middle of every value of the large one has; null beside the net. */
function readsOf({ columns, rows, at, reads }, left, top, width, height) {
  const found = new Array(width * height).fill(null);
  const triangle = corners => {
    const [a, b, c] = corners.map(i => [(at[i][0] - left) / FAR_STEP - 0.5, (at[i][1] - top) / FAR_STEP - 0.5]), [p, q, r] = corners.map(i => reads[i]);
    const area = (b[0] - a[0]) * (c[1] - a[1]) - (c[0] - a[0]) * (b[1] - a[1]); if (!area) return;
    const from = i => Math.max(0, Math.ceil(Math.min(a[i], b[i], c[i]) - 1e-6)), to = (i, size) => Math.min(size - 1, Math.floor(Math.max(a[i], b[i], c[i]) + 1e-6));
    for (let y = from(1); y <= to(1, height); y++) for (let x = from(0); x <= to(0, width); x++) {
      const s = ((b[0] - x) * (c[1] - y) - (c[0] - x) * (b[1] - y)) / area, t = ((c[0] - x) * (a[1] - y) - (a[0] - x) * (c[1] - y)) / area, u = 1 - s - t;
      if (s >= -1e-6 && t >= -1e-6 && u >= -1e-6) found[y * width + x] = [0, 1].map(i => s * p[i] + t * q[i] + u * r[i]);
    }
  };
  for (let j = 0; j < rows - 1; j++) for (let i = 0; i < columns - 1; i++) { const k = j * columns + i; triangle([k, k + columns, k + 1]); triangle([k + 1, k + columns, k + columns + 1]); }
  return (x, y) => found[y * width + x];
}
