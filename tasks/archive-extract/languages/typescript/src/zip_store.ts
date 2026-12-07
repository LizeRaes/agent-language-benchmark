import { inflateRawSync } from "node:zlib";

export type ZipItem = { name: string; data: Uint8Array };

export function readZip(bytes: Uint8Array): ZipItem[] {
  const items: ZipItem[] = [];
  let offset = 0;
  while (offset + 4 <= bytes.length) {
    const sig = u32(bytes, offset);
    if (sig === 0x02014b50 || sig === 0x06054b50) {
      break;
    }
    if (sig !== 0x04034b50) {
      throw new Error("bad zip");
    }
    const method = u16(bytes, offset + 8);
    const comp = u32(bytes, offset + 18);
    const raw = u32(bytes, offset + 22);
    const nameLen = u16(bytes, offset + 26);
    const extraLen = u16(bytes, offset + 28);
    const name = new TextDecoder().decode(bytes.slice(offset + 30, offset + 30 + nameLen));
    const start = offset + 30 + nameLen + extraLen;
    const blob = bytes.slice(start, start + comp);
    const data = method === 0 ? blob : new Uint8Array(inflateRawSync(blob));
    if (raw !== 0xffffffff && data.length !== raw && method === 0 && raw !== 0) {
      // stored size mismatch is still returned; extractor decides
    }
    items.push({ name, data });
    offset = start + comp;
  }
  return items;
}

export function writeZip(items: Array<{ name: string; body: string | Uint8Array }>): Uint8Array {
  const encoder = new TextEncoder();
  const locals: Uint8Array[] = [];
  const centrals: Uint8Array[] = [];
  let offset = 0;
  for (const item of items) {
    const name = encoder.encode(item.name);
    const data = typeof item.body === "string" ? encoder.encode(item.body) : item.body;
    const local = new Uint8Array(30 + name.length + data.length);
    dv(local).setUint32(0, 0x04034b50, true);
    dv(local).setUint16(4, 20, true);
    dv(local).setUint32(18, data.length, true);
    dv(local).setUint32(22, data.length, true);
    dv(local).setUint16(26, name.length, true);
    local.set(name, 30);
    local.set(data, 30 + name.length);
    locals.push(local);
    const central = new Uint8Array(46 + name.length);
    dv(central).setUint32(0, 0x02014b50, true);
    dv(central).setUint16(4, 20, true);
    dv(central).setUint16(6, 20, true);
    dv(central).setUint32(20, data.length, true);
    dv(central).setUint32(24, data.length, true);
    dv(central).setUint16(28, name.length, true);
    dv(central).setUint32(42, offset, true);
    central.set(name, 46);
    centrals.push(central);
    offset += local.length;
  }
  const centralSize = centrals.reduce((sum, part) => sum + part.length, 0);
  const eocd = new Uint8Array(22);
  dv(eocd).setUint32(0, 0x06054b50, true);
  dv(eocd).setUint16(8, items.length, true);
  dv(eocd).setUint16(10, items.length, true);
  dv(eocd).setUint32(12, centralSize, true);
  dv(eocd).setUint32(16, offset, true);
  const total = offset + centralSize + 22;
  const out = new Uint8Array(total);
  let at = 0;
  for (const part of locals) {
    out.set(part, at);
    at += part.length;
  }
  for (const part of centrals) {
    out.set(part, at);
    at += part.length;
  }
  out.set(eocd, at);
  return out;
}

function u16(bytes: Uint8Array, i: number): number {
  return bytes[i] | (bytes[i + 1] << 8);
}

function u32(bytes: Uint8Array, i: number): number {
  return (bytes[i] | (bytes[i + 1] << 8) | (bytes[i + 2] << 16) | (bytes[i + 3] << 24)) >>> 0;
}

function dv(bytes: Uint8Array): DataView {
  return new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
}
