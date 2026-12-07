export class Inventory {
  private units = new Map<string, number>();
  private reservedUnits = new Map<string, number>();

  stock(sku: string, qty: number): void {
    if (qty < 1) throw new Error("qty");
    this.units.set(sku, this.available(sku) + qty);
  }

  available(sku: string): number {
    return this.units.get(sku) ?? 0;
  }

  async reserve(sku: string, qty: number): Promise<boolean> {
    if (qty < 1) throw new Error("qty");
    const available = this.available(sku);
    await Promise.resolve();
    if (available >= qty) {
      this.units.set(sku, available - qty);
      this.reservedUnits.set(sku, this.reserved(sku) + qty);
      return true;
    }
    return false;
  }

  reserved(sku: string): number {
    return this.reservedUnits.get(sku) ?? 0;
  }
}
