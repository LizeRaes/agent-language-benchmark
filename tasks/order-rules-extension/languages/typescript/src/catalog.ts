export class Catalog {
  prices = new Map<string, number>();
  put(sku: string, unitCents: number) { this.prices.set(sku, unitCents); }
}
