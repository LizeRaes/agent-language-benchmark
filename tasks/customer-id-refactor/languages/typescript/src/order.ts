export class Order {
    customerId: string;
  sku: string;
  cents: number;
  constructor(customerId: string, sku: string, cents: number) {
    this.customerId = customerId;
    this.sku = sku;
    this.cents = cents;
  }
}
