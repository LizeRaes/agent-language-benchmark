export class LineItem {
    sku: string;
  qty: number;
  unitCents: number;
  constructor(sku: string, qty: number, unitCents: number) {
    this.sku = sku;
    this.qty = qty;
    this.unitCents = unitCents;
  
    if (qty < 1) throw new Error("qty");
  }
}
