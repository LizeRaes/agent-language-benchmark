from .models import AccountSummary, Transaction


class TransactionPipeline:
    def summarize(self, transactions: list[Transaction]) -> list[AccountSummary]:
        raise NotImplementedError("implement summarize")
