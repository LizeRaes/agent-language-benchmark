package io.alb.shop;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PricingVisibleTest {
    private final Shop shop = new Shop();

    @Test
    void californiaCard() {
        PricingResult result = shop.price(order(Loyalty.STANDARD, PaymentKind.CARD, "US-CA", null, new LineItem("a", 1, 10_000)));
        assertEquals(10_000, result.subtotal);
        assertEquals(0, result.discount);
        assertEquals(725, result.tax);
        assertEquals(10_725, result.total);
    }

    @Test
    void goldWithoutGiftCard() {
        PricingResult result = shop.price(order(Loyalty.GOLD, PaymentKind.CARD, "US-TX", null, new LineItem("a", 1, 10_000)));
        assertEquals(1_000, result.discount);
        assertEquals(0, result.tax);
        assertEquals(9_000, result.total);
    }

    @Test
    void volumeAndCoupon() {
        PricingResult result = shop.price(order(Loyalty.STANDARD, PaymentKind.CARD, "US-TX", "SAVE10", new LineItem("a", 10, 600)));
        assertEquals(6_000, result.subtotal);
        assertEquals(300 + 1_000, result.discount);
        assertEquals(4_700, result.total);
    }

    private static Order order(Loyalty loyalty, PaymentKind kind, String region, String coupon, LineItem... lines) {
        return new Order(
                new Customer("c1", loyalty),
                List.of(lines),
                new Address(region),
                new Payment(kind),
                coupon
        );
    }
}
