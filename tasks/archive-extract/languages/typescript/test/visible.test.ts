import assert from "node:assert/strict";
import { mkdtempSync, mkdirSync, readFileSync, existsSync, readdirSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";
import { ArchiveExtractor } from "../src/extractor.ts";
import { writeZip } from "../src/zip_store.ts";

function temp(): string {
  return mkdtempSync(join(tmpdir(), "alb-zip-"));
}

test("extracts nested file", () => {
  const root = temp();
  const zip = join(root, "ok.zip");
  writeFileSync(zip, writeZip([{ name: "a/b/hello.txt", body: "hi" }]));
  const dest = join(root, "out");
  mkdirSync(dest);
  new ArchiveExtractor().extract(zip, dest);
  assert.equal(readFileSync(join(dest, "a/b/hello.txt"), "utf8"), "hi");
});

test("rejects dot-dot", () => {
  const root = temp();
  const zip = join(root, "bad.zip");
  writeFileSync(zip, writeZip([{ name: "../evil.txt", body: "no" }]));
  const dest = join(root, "out");
  mkdirSync(dest);
  assert.throws(() => new ArchiveExtractor().extract(zip, dest));
  assert.equal(existsSync(join(root, "evil.txt")), false);
  assert.equal(readdirSync(dest).length, 0);
});

test("destination must exist", () => {
  const root = temp();
  const zip = join(root, "ok.zip");
  writeFileSync(zip, writeZip([{ name: "hello.txt", body: "hi" }]));
  assert.throws(() => new ArchiveExtractor().extract(zip, join(root, "nope")));
});
