export class Invoice {
    customerId: string;
  totalCents: number;
  constructor(customerId: string, totalCents: number) {
    this.customerId = customerId;
    this.totalCents = totalCents;
  }
}
