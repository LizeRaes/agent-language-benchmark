package io.alb.ledger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountLedgerHiddenTest {

    @Test
    void rejectsDuplicateAndBlankAccounts() {
        AccountLedger ledger = new AccountLedger();
        ledger.createAccount("a");
        assertThrows(RuntimeException.class, () -> ledger.createAccount("a"));
        assertThrows(RuntimeException.class, () -> ledger.createAccount(" "));
    }

    @Test
    void rejectsNonPositiveAmounts() {
        AccountLedger ledger = new AccountLedger();
        ledger.createAccount("a");
        assertThrows(RuntimeException.class, () -> ledger.deposit("a", 0));
        assertThrows(RuntimeException.class, () -> ledger.deposit("a", -1));
        assertThrows(RuntimeException.class, () -> ledger.withdraw("a", 0));
    }

    @Test
    void failedTransferDoesNotCreditDestination() {
        AccountLedger ledger = new AccountLedger();
        ledger.createAccount("a");
        ledger.createAccount("b");
        ledger.deposit("a", 10);
        assertThrows(RuntimeException.class, () -> ledger.transfer("a", "b", 11));
        assertEquals(10, ledger.getBalance("a"));
        assertEquals(0, ledger.getBalance("b"));
    }

    @Test
    void transferHistoryUsesExpectedTypes() {
        AccountLedger ledger = new AccountLedger();
        ledger.createAccount("a");
        ledger.createAccount("b");
        ledger.deposit("a", 100);
        ledger.transfer("a", "b", 40);
        assertEquals("TRANSFER_OUT", ledger.getTransactions("a").get(1).type);
        assertEquals("TRANSFER_IN", ledger.getTransactions("b").get(0).type);
        assertEquals("b", ledger.getTransactions("a").get(1).counterparty);
        assertTrue(ledger.getTransactions("a").get(0).type.equals("DEPOSIT"));
    }

    @Test
    void unknownAccountIsAnError() {
        AccountLedger ledger = new AccountLedger();
        assertThrows(RuntimeException.class, () -> ledger.getBalance("missing"));
    }
}
