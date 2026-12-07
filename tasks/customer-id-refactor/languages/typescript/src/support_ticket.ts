export class SupportTicket {
    customerId: string;
  subject: string;
  constructor(customerId: string, subject: string) {
    this.customerId = customerId;
    this.subject = subject;
  }
}
