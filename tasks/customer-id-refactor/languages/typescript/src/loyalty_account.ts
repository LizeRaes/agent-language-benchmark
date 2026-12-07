export class LoyaltyAccount {
    customerId: string;
  points: number;
  constructor(customerId: string, points: number) {
    this.customerId = customerId;
    this.points = points;
  }
}
