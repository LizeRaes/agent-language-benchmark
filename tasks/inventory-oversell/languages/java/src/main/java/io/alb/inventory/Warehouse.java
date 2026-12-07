package io.alb.inventory;

public final class Warehouse {
    private final Inventory inventory = new Inventory();

    public Inventory inventory() {
        return inventory;
    }
}
