import type { Loyalty } from "./loyalty.ts";
export class Customer {
    id: string;
  loyalty: Loyalty;
  constructor(id: string, loyalty: Loyalty) {
    this.id = id;
    this.loyalty = loyalty;
  }
}
