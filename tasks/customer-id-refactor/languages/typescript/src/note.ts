export class Note {
    customerId: string;
  body: string;
  constructor(customerId: string, body: string) {
    this.customerId = customerId;
    this.body = body;
  }
}
