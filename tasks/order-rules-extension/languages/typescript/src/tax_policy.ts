export class TaxPolicy {
  tax(taxable: number, _shipTo: { region: string }, _payment: { kind: string }): number {
    return Math.trunc(taxable * 8 / 100);
  }
}
