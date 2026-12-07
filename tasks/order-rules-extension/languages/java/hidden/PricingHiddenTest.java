package io.alb.shop;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PricingHiddenTest {
    private final PricingEngine engine = new PricingEngine();

    @Test
    void giftCardExemptsTaxAndGold() {
        Order order = new Order(
                new Customer("c", Loyalty.GOLD),
                List.of(new LineItem("a", 1, 10_000)),
                new Address("US-CA"),
                new Payment(PaymentKind.GIFT_CARD),
                "SAVE10"
        );
        PricingResult result = engine.price(order);
        assertEquals(0, result.discount);
        assertEquals(0, result.tax);
        assertEquals(10_000, result.total);
    }

    @Test
    void newYorkTax() {
        Order order = new Order(
                new Customer("c", Loyalty.STANDARD),
                List.of(new LineItem("a", 1, 10_000)),
                new Address("US-NY"),
                new Payment(PaymentKind.CARD),
                null
        );
        PricingResult result = engine.price(order);
        assertEquals(875, result.tax);
        assertEquals(10_875, result.total);
    }
}
