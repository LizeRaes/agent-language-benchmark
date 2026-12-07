import { mkdirSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { readFileSync } from "node:fs";
import { readZip } from "./zip_store.ts";

export class ArchiveExtractor {
  extract(archivePath: string, destinationDir: string): void {
    const items = readZip(readFileSync(archivePath));
    for (const item of items) {
      const target = join(destinationDir, item.name);
      if (item.name.endsWith("/")) {
        mkdirSync(target, { recursive: true });
        continue;
      }
      mkdirSync(dirname(target), { recursive: true });
      writeFileSync(target, item.data);
    }
  }
}
