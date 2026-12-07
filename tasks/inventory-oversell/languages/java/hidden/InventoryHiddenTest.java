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
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryHiddenTest {
    @Test
    void twoSkusStayIndependent() throws Exception {
        Inventory inventory = new Inventory();
        inventory.stock("a", 4);
        inventory.stock("b", 6);
        int workers = 40;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger a = new AtomicInteger();
        AtomicInteger b = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < workers; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                if (inventory.reserve("a", 1)) {
                    a.incrementAndGet();
                }
                if (inventory.reserve("b", 1)) {
                    b.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> future : futures) {
            future.get();
        }
        pool.shutdown();
        assertEquals(4, a.get());
        assertEquals(6, b.get());
        assertEquals(0, inventory.available("a"));
        assertEquals(0, inventory.available("b"));
        assertTrue(inventory.available("missing") == 0);
    }
}
