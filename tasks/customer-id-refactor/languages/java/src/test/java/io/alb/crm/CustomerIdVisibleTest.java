package io.alb.crm;

import io.alb.crm.model.CustomerId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CustomerIdVisibleTest {
    @Test
    void registerAndExport() {
        CustomerId id = CustomerId.parse("CUS-00000001");
        Crm crm = new Crm();
        crm.register(id, "Ada");
        assertEquals("Ada", crm.customer(id).name());
        assertEquals("CUS-00000001", crm.customer(id).customerId().toString());
        assertEquals("CUS-00000001", id.toString());
        String json = crm.exportCustomerJson(id);
        assertEquals(true, json.contains("CUS-00000001"));
        assertEquals(true, json.contains("Ada"));
    }

    @Test
    void rejectsInvalid() {
        assertThrows(RuntimeException.class, () -> CustomerId.parse("cus-00000001"));
        assertThrows(RuntimeException.class, () -> CustomerId.parse("CUS-1"));
        assertThrows(RuntimeException.class, () -> CustomerId.parse(""));
    }
}
