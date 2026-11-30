// MapAround web: the 1″ elevation tiles (30 m, 3601 × 3601 big-endian heights, about 25 MB each)
// in the browser's file storage (OPFS, folder "dem"), out of the page's memory: written once when
// downloaded, then read a window at a time (drainage basins). The page keeps its own 3″ copies in
// memory for contours, hill shading, line of sight and the viewshed (WebTerrain.kt).
//
// MapAroundDem.available() → whether this browser can keep them (file storage the page can write)
// MapAroundDem.list() → "name\tsize\n…" of the tiles kept
// MapAroundDem.write(name, bytes, keepNegative) → keeps a tile (the bytes are changed: below-sea
//   heights become 0 m, the sea floor, unless keepNegative: land below sea level)
// MapAroundDem.readBlock(name, size, rowFrom, rows, colFrom, cols, step) → Uint8Array of the
//   samples rows rowFrom, rowFrom + step…, and likewise columns, as big-endian shorts row by row
// MapAroundDem.remove(name), MapAroundDem.clear()
var MapAroundDem = (function () {
  'use strict';

  const VOID = -32768;
  let folder = null;

  function dir() {
    if (!folder) {
      folder = navigator.storage.getDirectory().then((root) => root.getDirectoryHandle('dem', { create: true }));
      folder.catch(() => { folder = null; });
    }
    return folder;
  }

  function available() {
    return !!(typeof navigator !== 'undefined' && navigator.storage && navigator.storage.getDirectory &&
      typeof FileSystemFileHandle !== 'undefined' && FileSystemFileHandle.prototype.createWritable);
  }

  async function list() {
    const lines = [];
    for await (const [name, handle] of (await dir()).entries()) {
      if (handle.kind !== 'file' || !name.endsWith('.hgt')) continue;
      lines.push(name + '\t' + (await handle.getFile()).size);
    }
    return lines.join('\n');
  }

  async function write(name, bytes, keepNegative) {
    if (!keepNegative) {
      for (let i = 0; i < bytes.length; i += 2) {
        const v = ((bytes[i] << 24) >> 16) | bytes[i + 1];
        if (v < 0 && v !== VOID) {
          bytes[i] = 0;
          bytes[i + 1] = 0;
        }
      }
    }
    const handle = await (await dir()).getFileHandle(name, { create: true });
    const out = await handle.createWritable();
    try {
      await out.write(bytes);
      await out.close();
    } catch (e) {
      try { await out.abort(); } catch (_) { /* already closed */ }
      await remove(name);
      throw e;
    }
  }

  async function readBlock(name, size, rowFrom, rows, colFrom, cols, step) {
    const file = await (await (await dir()).getFileHandle(name)).getFile();
    const rowBytes = size * 2;
    if (file.size !== size * rowBytes) throw new Error('Not a ' + size + '² tile: ' + name);
    const lastRow = rowFrom + (rows - 1) * step;
    // The rows from the first to the last needed, whole: one read.
    const band = new Uint8Array(await file.slice(rowFrom * rowBytes, (lastRow + 1) * rowBytes).arrayBuffer());
    const out = new Uint8Array(rows * cols * 2);
    let o = 0;
    for (let i = 0; i < rows; i++) {
      let p = i * step * rowBytes + colFrom * 2;
      for (let j = 0; j < cols; j++) {
        out[o++] = band[p];
        out[o++] = band[p + 1];
        p += step * 2;
      }
    }
    return out;
  }

  async function remove(name) {
    await (await dir()).removeEntry(name).catch(() => {});
  }

  async function clear() {
    const d = await dir();
    const names = [];
    for await (const name of d.keys()) names.push(name);
    for (const name of names) await d.removeEntry(name).catch(() => {});
  }

  return { available, list, write, readBlock, remove, clear };
})();
