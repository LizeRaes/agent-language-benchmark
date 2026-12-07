package io.alb.shop;

public final class LineItem {
    private final String sku;
    private final int qty;
    private final long unitCents;

    public LineItem(String sku, int qty, long unitCents) {
        if (qty < 1) {
            throw new IllegalArgumentException("qty");
        }
        this.sku = sku;
        this.qty = qty;
        this.unitCents = unitCents;
    }

    public String sku() {
        return sku;
    }

    public int qty() {
        return qty;
    }

    public long unitCents() {
        return unitCents;
    }
}
