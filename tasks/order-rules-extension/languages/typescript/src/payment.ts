import type { PaymentKind } from "./payment_kind.ts";
export class Payment {
    kind: PaymentKind;
  constructor(kind: PaymentKind) {
    this.kind = kind;
  }
}
