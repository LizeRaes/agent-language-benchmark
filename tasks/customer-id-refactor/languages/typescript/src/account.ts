export class Account {
    customerId: string;
  status: string;
  constructor(customerId: string, status: string) {
    this.customerId = customerId;
    this.status = status;
  }
}
