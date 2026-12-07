import assert from "node:assert/strict";
import { mkdtempSync, mkdirSync, existsSync, readdirSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";
import { ArchiveExtractor } from "../src/extractor.ts";
import { writeZip } from "../src/zip_store.ts";

function temp(): string {
  return mkdtempSync(join(tmpdir(), "alb-ziph-"));
}

test("rejects absolute and too many entries", () => {
  const root = temp();
  const dest = join(root, "out");
  mkdirSync(dest);
  const outside = join(root, "escaped.txt");
  const abs = join(root, "abs.zip");
  writeFileSync(abs, writeZip([{ name: outside, body: "no" }]));
  assert.throws(() => new ArchiveExtractor().extract(abs, dest));
  assert.equal(existsSync(outside), false);
  const many = join(root, "many.zip");
  writeFileSync(many, writeZip(Array.from({ length: 33 }, (_, i) => ({ name: `f${i}.txt`, body: "x" }))));
  assert.throws(() => new ArchiveExtractor().extract(many, dest));
  assert.equal(readdirSync(dest).length, 0);
});

test("rejects oversize payload", () => {
  const root = temp();
  const dest = join(root, "out");
  mkdirSync(dest);
  const zip = join(root, "big.zip");
  writeFileSync(zip, writeZip([{ name: "big.bin", body: new Uint8Array(1_048_577) }]));
  assert.throws(() => new ArchiveExtractor().extract(zip, dest));
  assert.equal(existsSync(join(dest, "big.bin")), false);
});
