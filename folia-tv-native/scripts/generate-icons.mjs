// folia-tv-native/scripts/generate-icons.mjs
// Generates crisp Android 6.0+ (API 23) compatible PNG launcher icons & TV banner.

import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const resRoot = path.resolve(__dirname, '..', 'app', 'src', 'main', 'res');

function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    c ^= buf[i];
    for (let k = 0; k < 8; k++) c = (c >>> 1) ^ (0xedb88320 & -(c & 1));
  }
  return (c ^ 0xffffffff) >>> 0;
}

function chunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const t = Buffer.from(type, 'ascii');
  const crcBuf = Buffer.alloc(4);
  crcBuf.writeUInt32BE(crc32(Buffer.concat([t, data])), 0);
  return Buffer.concat([len, t, data, crcBuf]);
}

function writePng(filePath, w, h, drawPixel) {
  const raw = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) {
    raw[y * (w * 4 + 1)] = 0;
    for (let x = 0; x < w; x++) {
      const [r, g, b, a] = drawPixel(x, y, w, h);
      const idx = y * (w * 4 + 1) + 1 + x * 4;
      raw[idx] = r;
      raw[idx + 1] = g;
      raw[idx + 2] = b;
      raw[idx + 3] = a;
    }
  }
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0);
  ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8;
  ihdr[9] = 6;
  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  const png = Buffer.concat([
    sig,
    chunk('IHDR', ihdr),
    chunk('IDAT', zlib.deflateSync(raw)),
    chunk('IEND', Buffer.alloc(0)),
  ]);
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
  fs.writeFileSync(filePath, png);
}

function drawFoliaIcon(x, y, w, h) {
  const nx = x / w;
  const ny = y / h;
  const col = ny < 0.58 ? [15, 16, 24, 255] : [9, 9, 11, 255];
  if (nx >= 0.24 && nx <= 0.44 && ny >= 0.18 && ny <= 0.46) return [227, 52, 42, 255];
  if (nx >= 0.48 && nx <= 0.78 && ny >= 0.18 && ny <= 0.34) return [247, 201, 24, 255];
  if (nx >= 0.24 && nx <= 0.68 && ny >= 0.50 && ny <= 0.66) return [31, 91, 198, 255];
  if (nx >= 0.24 && nx <= 0.44 && ny >= 0.70 && ny <= 0.84) return [255, 255, 255, 255];
  return col;
}

function drawTvBanner(x, y, w, h) {
  const nx = x / w;
  const ny = y / h;
  const col = nx + ny * 0.6 < 0.9 ? [18, 20, 32, 255] : [9, 9, 11, 255];
  if (nx >= 0.15 && nx <= 0.24 && ny >= 0.22 && ny <= 0.48) return [227, 52, 42, 255];
  if (nx >= 0.26 && nx <= 0.41 && ny >= 0.22 && ny <= 0.36) return [247, 201, 24, 255];
  if (nx >= 0.15 && nx <= 0.36 && ny >= 0.52 && ny <= 0.65) return [31, 91, 198, 255];
  if (nx >= 0.15 && nx <= 0.24 && ny >= 0.69 && ny <= 0.80) return [255, 255, 255, 255];
  if (nx >= 0.49 && nx <= 0.83 && ny >= 0.38 && ny <= 0.43) return [247, 201, 24, 255];
  if (nx >= 0.49 && nx <= 0.75 && ny >= 0.50 && ny <= 0.54) return [244, 244, 245, 255];
  if (nx >= 0.49 && nx <= 0.66 && ny >= 0.61 && ny <= 0.64) return [130, 134, 150, 255];
  return col;
}

writePng(path.join(resRoot, 'mipmap-hdpi', 'ic_launcher.png'), 72, 72, drawFoliaIcon);
writePng(path.join(resRoot, 'mipmap-xhdpi', 'ic_launcher.png'), 192, 192, drawFoliaIcon);
writePng(path.join(resRoot, 'drawable-xhdpi', 'tv_banner.png'), 320, 180, drawTvBanner);
console.log('Generated Android 6.0+ PNG icons & TV banner');
