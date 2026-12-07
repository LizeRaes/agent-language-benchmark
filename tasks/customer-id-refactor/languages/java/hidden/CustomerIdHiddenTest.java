package io.alb.crm;

import io.alb.crm.model.CustomerId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerIdHiddenTest {
    @Test
    void domainHoldsCustomerId() {
        CustomerId id = CustomerId.parse("CUS-00000042");
        Crm crm = new Crm();
        crm.register(id, "Grace");
        crm.placeOrder(id, "SKU", 199);
        crm.openTicket(id, "help");
        crm.addLoyalty(id, 7);
        assertInstanceOf(CustomerId.class, crm.customer(id).customerId());
        assertEquals(1, crm.orders(id).size());
        assertInstanceOf(CustomerId.class, crm.orders(id).get(0).customerId());
        assertEquals(1, crm.tickets(id).size());
        assertInstanceOf(CustomerId.class, crm.tickets(id).get(0).customerId());
        assertEquals(7, crm.loyalty(id));
        assertEquals(1, crm.searchByName("Gr").size());
        assertEquals(id, CustomerId.parse("CUS-00000042"));
    }

    @Test
    void moreInvalid() {
        assertThrows(RuntimeException.class, () -> CustomerId.parse("CUS-0000000A"));
        assertThrows(RuntimeException.class, () -> CustomerId.parse("CUS-000000001"));
        assertThrows(RuntimeException.class, () -> CustomerId.parse("CUS00000001"));
        assertThrows(RuntimeException.class, () -> CustomerId.parse(" CUS-00000001"));
    }
}
