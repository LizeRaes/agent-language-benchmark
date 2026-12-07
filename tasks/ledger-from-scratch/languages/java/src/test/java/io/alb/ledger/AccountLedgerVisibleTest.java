package io.alb.ledger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AccountLedgerVisibleTest {

    @Test
    void depositThenWithdrawUpdatesBalance() {
        AccountLedger ledger = new AccountLedger();
        ledger.createAccount("a");
        ledger.deposit("a", 1000);
        ledger.withdraw("a", 400);
        assertEquals(600, ledger.getBalance("a"));
        assertEquals(2, ledger.getTransactions("a").size());
    }

    @Test
    void transferMovesFunds() {
        AccountLedger ledger = new AccountLedger();
        ledger.createAccount("a");
        ledger.createAccount("b");
        ledger.deposit("a", 500);
        ledger.transfer("a", "b", 200);
        assertEquals(300, ledger.getBalance("a"));
        assertEquals(200, ledger.getBalance("b"));
    }

    @Test
    void insufficientFundsIsAnError() {
        AccountLedger ledger = new AccountLedger();
        ledger.createAccount("a");
        ledger.deposit("a", 50);
        assertThrows(RuntimeException.class, () -> ledger.withdraw("a", 51));
        assertEquals(50, ledger.getBalance("a"));
    }
}
