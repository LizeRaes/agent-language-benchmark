export class PricingResult {
    subtotal: number;
  discount: number;
  tax: number;
  total: number;
  constructor(subtotal: number, discount: number, tax: number, total: number) {
    this.subtotal = subtotal;
    this.discount = discount;
    this.tax = tax;
    this.total = total;
  }
}
