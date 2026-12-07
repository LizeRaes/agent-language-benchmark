package io.alb.inventory;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryVisibleTest {
    @Test
    void sequentialReserve() {
        Inventory inventory = new Inventory();
        inventory.stock("sku", 5);
        assertTrue(inventory.reserve("sku", 3));
        assertEquals(2, inventory.available("sku"));
        assertEquals(3, inventory.reserved("sku"));
        assertFalse(inventory.reserve("sku", 3));
        assertEquals(2, inventory.available("sku"));
    }

    @Test
    void concurrentReservesDoNotOversell() throws Exception {
        Inventory inventory = new Inventory();
        inventory.stock("widget", 8);
        int workers = 32;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < workers; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                if (inventory.reserve("widget", 1)) {
                    ok.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> future : futures) {
            future.get();
        }
        pool.shutdown();
        assertEquals(8, ok.get());
        assertEquals(0, inventory.available("widget"));
        assertEquals(8, inventory.reserved("widget"));
    }
}
