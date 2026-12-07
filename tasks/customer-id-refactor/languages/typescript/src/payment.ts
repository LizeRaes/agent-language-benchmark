export class Payment {
    customerId: string;
  cents: number;
  method: string;
  constructor(customerId: string, cents: number, method: string) {
    this.customerId = customerId;
    this.cents = cents;
    this.method = method;
  }
}
