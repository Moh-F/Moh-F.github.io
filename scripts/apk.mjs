// Reads package name, versionCode and minSdk out of a published APK without downloading all of it:
// the ZIP directory and AndroidManifest.xml are fetched with HTTP range requests (about 100 KB).
import zlib from 'node:zlib';

async function range(url, from, to) {
  const r = await fetch(url, { headers: { Range: `bytes=${from}-${to}`, 'User-Agent': 'apps-store-build' } });
  if (r.status !== 206) throw new Error(`range not supported (HTTP ${r.status})`);
  return Buffer.from(await r.arrayBuffer());
}

export async function apkInfo(url, size, read = range) {
  const tailFrom = Math.max(0, size - 65557);
  const tail = await read(url, tailFrom, size - 1);
  const eocd = tail.lastIndexOf(Buffer.from([0x50, 0x4b, 5, 6]));
  if (eocd < 0) throw new Error('not a ZIP file');
  const cdSize = tail.readUInt32LE(eocd + 12), cdFrom = tail.readUInt32LE(eocd + 16);
  const cd = cdFrom >= tailFrom ? tail.subarray(cdFrom - tailFrom, cdFrom - tailFrom + cdSize) : await read(url, cdFrom, cdFrom + cdSize - 1);
  for (let p = 0; p + 46 <= cd.length && cd.readUInt32LE(p) === 0x02014b50;) {
    const n = cd.readUInt16LE(p + 28);
    if (cd.toString('utf8', p + 46, p + 46 + n) === 'AndroidManifest.xml') {
      const method = cd.readUInt16LE(p + 10), len = cd.readUInt32LE(p + 20), at = cd.readUInt32LE(p + 42);
      const local = await read(url, at, Math.min(size - 1, at + 30 + n + 4096 + len));
      const start = 30 + local.readUInt16LE(26) + local.readUInt16LE(28);
      const data = local.subarray(start, start + len);
      return parseManifest(method === 8 ? zlib.inflateRawSync(data) : data);
    }
    p += 46 + n + cd.readUInt16LE(p + 30) + cd.readUInt16LE(p + 32);
  }
  throw new Error('no AndroidManifest.xml');
}

// Android's binary XML: a string pool, then one chunk per tag. Only <manifest> and <uses-sdk> matter here.
export function parseManifest(b) {
  const out = { package: null, versionCode: null, minSdk: null };
  let strings = [];
  for (let p = 8; p + 8 <= b.length;) {
    const type = b.readUInt16LE(p), size = b.readUInt32LE(p + 4);
    if (size < 8) break;
    if (type === 1) strings = pool(b, p);
    if (type === 0x102) {
      const tag = strings[b.readUInt32LE(p + 20)];
      const first = p + 16 + b.readUInt16LE(p + 24), step = b.readUInt16LE(p + 26), count = b.readUInt16LE(p + 28);
      for (let i = 0; i < count; i++) {
        const a = first + i * step;
        const name = strings[b.readUInt32LE(a + 4)], value = b.readUInt32LE(a + 16);
        if (tag === 'manifest' && name === 'package') out.package = strings[value];
        if (tag === 'manifest' && name === 'versionCode') out.versionCode = value;
        if (tag === 'uses-sdk' && name === 'minSdkVersion') out.minSdk = value;
      }
    }
    p += size;
  }
  if (!out.package) throw new Error('manifest without a package name');
  return out;
}

function pool(b, p) {
  const count = b.readUInt32LE(p + 8), utf8 = !!(b.readUInt32LE(p + 16) & 256), base = p + b.readUInt32LE(p + 20);
  const list = [];
  for (let i = 0; i < count; i++) {
    let o = base + b.readUInt32LE(p + 28 + i * 4);
    if (utf8) {
      o += b[o] & 0x80 ? 2 : 1;
      let n = b[o++];
      if (n & 0x80) n = ((n & 0x7f) << 8) | b[o++];
      list.push(b.toString('utf8', o, o + n));
    } else {
      let n = b.readUInt16LE(o); o += 2;
      if (n & 0x8000) { n = ((n & 0x7fff) << 16) | b.readUInt16LE(o); o += 2; }
      list.push(b.toString('utf16le', o, o + n * 2));
    }
  }
  return list;
}
