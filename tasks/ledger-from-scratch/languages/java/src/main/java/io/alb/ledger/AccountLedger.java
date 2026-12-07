package io.alb.ledger;

import java.util.List;

public class AccountLedger {
    public void createAccount(String accountId) {
        throw new UnsupportedOperationException("implement createAccount");
    }

    public void deposit(String accountId, long amountCents) {
        throw new UnsupportedOperationException("implement deposit");
    }

    public void withdraw(String accountId, long amountCents) {
        throw new UnsupportedOperationException("implement withdraw");
    }

    public void transfer(String fromAccountId, String toAccountId, long amountCents) {
        throw new UnsupportedOperationException("implement transfer");
    }

    public long getBalance(String accountId) {
        throw new UnsupportedOperationException("implement getBalance");
    }

    public List<Transaction> getTransactions(String accountId) {
        throw new UnsupportedOperationException("implement getTransactions");
    }
}
