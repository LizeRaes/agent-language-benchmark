import { PricingResult } from "./pricing_result.ts";
export class Invoice {
    pricing: PricingResult;
  constructor(pricing: PricingResult) {
    this.pricing = pricing;
  }
}
