// The pattern file: two or three smooth planes with no color in them, packed. LookPainter.kt reads it.
//
//   "OWLK", version 1, number of planes, width and height of the picture (u16, big endian),
//   the size of what is in the zlib stream (u32),
//   then per plane its columns and rows (u16) and how many times two it is smaller across and down (u8, u8),
//   then the planes behind each other in one zlib stream.
// A plane is rows of: predictor (0 above, 1 left, 2 left + above - above left), then per value the difference with the
// prediction as one byte, or 128 and the value itself in two bytes when it does not fit. Values are 0..4080: a place in
// a table of 256, times 16.
import { deflateSync, inflateSync } from 'node:zlib';

const HEAD = 14;
export const ONE = 16, TOP = 255 * ONE;
/* Lightness is stored around the page, which has a place of its own with nothing after the point: it stays exact. */
export const LIGHTNESS = { dark: { page: 20, step: 0.0032 }, light: { page: 232, step: 0.0019 } };

/** Samples value(x, y) every 2^sx, 2^sy pixels. The last sample lies on or past the edge. */
export function samples(width, height, sx, sy, value) {
  const w = ((width - 1 + (1 << sx) - 1) >> sx) + 1, h = ((height - 1 + (1 << sy) - 1) >> sy) + 1, data = new Int32Array(w * h);
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) data[y * w + x] = Math.min(TOP, Math.max(0, Math.round(value(x << sx, y << sy) * ONE)));
  return { w, h, sx, sy, data };
}
function pack({ w, h, data }) {
  const out = [];
  for (let y = 0; y < h; y++) {
    let best = null;
    for (let kind = 0; kind < 3; kind++) {
      const row = [kind]; let cost = 0;
      for (let x = 0; x < w; x++) {
        const at = y * w + x, left = x ? data[at - 1] : y ? data[at - w] : 0, above = y ? data[at - w] : left, corner = x && y ? data[at - w - 1] : above;
        const d = data[at] - (kind === 0 ? above : kind === 1 ? left : left + above - corner);
        cost += Math.abs(d);
        if (d >= -127 && d <= 127) row.push(d & 255); else row.push(128, data[at] >> 8, data[at] & 255);
      }
      if (!best || cost < best.cost) best = { cost, row };
    }
    for (const b of best.row) out.push(b);
  }
  return Buffer.from(out);
}
export function encode(width, height, planes) {
  const raw = Buffer.concat(planes.map(pack)), head = Buffer.alloc(HEAD + planes.length * 6); head.write('OWLK'); head[4] = 1; head[5] = planes.length; head.writeUInt16BE(width, 6); head.writeUInt16BE(height, 8); head.writeUInt32BE(raw.length, 10);
  planes.forEach((p, i) => { const at = HEAD + i * 6; head.writeUInt16BE(p.w, at); head.writeUInt16BE(p.h, at + 2); head[at + 4] = p.sx; head[at + 5] = p.sy; });
  return Buffer.concat([head, deflateSync(raw, { level: 9, memLevel: 9 })]);
}
export function decode(file) {
  const planes = Array.from({ length: file[5] }, (_, i) => { const at = HEAD + i * 6; return { w: file.readUInt16BE(at), h: file.readUInt16BE(at + 2), sx: file[at + 4], sy: file[at + 5] }; });
  const raw = inflateSync(file.subarray(HEAD + planes.length * 6)); let i = 0;
  for (const p of planes) {
    const { w, h } = p, data = p.data = new Int32Array(w * h);
    for (let y = 0; y < h; y++) {
      const kind = raw[i++];
      for (let x = 0; x < w; x++) {
        const at = y * w + x, left = x ? data[at - 1] : y ? data[at - w] : 0, above = y ? data[at - w] : left, corner = x && y ? data[at - w - 1] : above, b = raw[i++];
        if (b === 128) { data[at] = raw[i] << 8 | raw[i + 1]; i += 2; } else data[at] = (kind === 0 ? above : kind === 1 ? left : left + above - corner) + (b << 24 >> 24);
      }
    }
  }
  return { width: file.readUInt16BE(6), height: file.readUInt16BE(8), planes };
}
/** The value of a plane at a pixel of the picture, times 16. */
export function valueAt({ w, h, sx, sy, data }, x, y) {
  const i = x >> sx, j = y >> sy, u = (x - (i << sx)) / (1 << sx), v = (y - (j << sy)) / (1 << sy), i2 = Math.min(i + 1, w - 1), j2 = Math.min(j + 1, h - 1);
  return (data[j * w + i] * (1 - u) + data[j * w + i2] * u) * (1 - v) + (data[j2 * w + i] * (1 - u) + data[j2 * w + i2] * u) * v;
}
