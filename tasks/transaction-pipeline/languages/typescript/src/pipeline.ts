export type Transaction = {
  accountId: string;
  amountCents: number;
  type: string;
};

export type AccountSummary = {
  accountId: string;
  netCents: number;
  postedCount: number;
  rejectedCount: number;
};

export class TransactionPipeline {
  summarize(_transactions: Transaction[]): AccountSummary[] {
    throw new Error("implement summarize");
  }
}
