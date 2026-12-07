export type Transaction = {
  type: string;
  amountCents: number;
  counterparty?: string | null;
};

export class AccountLedger {
  createAccount(_accountId: string): void {
    throw new Error("implement createAccount");
  }

  deposit(_accountId: string, _amountCents: number): void {
    throw new Error("implement deposit");
  }

  withdraw(_accountId: string, _amountCents: number): void {
    throw new Error("implement withdraw");
  }

  transfer(_fromAccountId: string, _toAccountId: string, _amountCents: number): void {
    throw new Error("implement transfer");
  }

  getBalance(_accountId: string): number {
    throw new Error("implement getBalance");
  }

  getTransactions(_accountId: string): Transaction[] {
    throw new Error("implement getTransactions");
  }
}
