import json
import os
import time

from shop.address import Address
from shop.customer import Customer
from shop.line_item import LineItem
from shop.loyalty import GOLD
from shop.order import Order
from shop.payment import Payment
from shop.payment_kind import CARD
from shop.shop import Shop


def env_int(key, default):
    raw = os.environ.get(key)
    try:
        return int(raw) if raw else default
    except ValueError:
        return default


warmup = env_int("ALB_PERF_WARMUP", 5)
iters = max(1, env_int("ALB_PERF_ITERS", 20))
workload = max(1000, env_int("ALB_PERF_WORKLOAD", 10_000))
shop = Shop()
order = Order(Customer("c", GOLD), [LineItem("a", 10, 500)], Address("US-CA"), Payment(CARD), "SAVE10")
for _ in range(warmup):
    shop.price(order)
samples = []
start = time.perf_counter()
for _ in range(iters):
    s = time.perf_counter()
    for _n in range(workload):
        shop.price(order)
    samples.append((time.perf_counter() - s) * 1000)
execution_ms = (time.perf_counter() - start) * 1000
samples.sort()
n = len(samples)
print(json.dumps({
    "runtime": os.environ.get("ALB_PERF_RUNTIME") or "default",
    "track": os.environ.get("ALB_PERF_TRACK") or "out_of_the_box",
    "p50_ms": samples[int(0.50 * (n - 1))],
    "p95_ms": samples[int(0.95 * (n - 1))],
    "p99_ms": samples[int(0.99 * (n - 1))],
    "throughput_ops": iters * workload * 1000.0 / execution_ms if execution_ms else iters * workload,
    "execution_ms": execution_ms,
}))
