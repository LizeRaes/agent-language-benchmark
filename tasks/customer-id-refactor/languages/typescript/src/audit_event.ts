export class AuditEvent {
    customerId: string;
  action: string;
  constructor(customerId: string, action: string) {
    this.customerId = customerId;
    this.action = action;
  }
}
