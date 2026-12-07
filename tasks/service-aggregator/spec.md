# Concurrent service aggregator

Given a list of service ids, fetch a payload from each id through a provided blocking/async backend. Return one result per id, **in the same order as the input**.

## API

- `gather(ids, options) -> results`
  - `options.timeoutMs` — budget for the whole gather. After this, unfinished ids must be marked cancelled and `gather` must return without waiting for them.
  - `options.maxConcurrency` — maximum number of in-flight backend fetches at any moment.
- Each result has:
  - `id`
  - `ok` — true only when the backend returned a value before timeout
  - `value` — payload when `ok`
  - `error` — message when the backend failed
  - `cancelled` — true when this id did not complete before the timeout

## Behaviour

- Empty `ids` returns an empty list.
- A backend failure for one id does not fail the gather. That result is `ok=false` with `error` set; other ids still run.
- Duplicate ids are fetched separately (once per list entry).
- `maxConcurrency` must never be exceeded, including during failures and cancellation.
- Outstanding work should be cancelled when the timeout fires. If the runtime cannot interrupt a running fetch, still return cancelled results on time and do not wait for those fetches.
- Do not retry.

## Language mapping

- Java: `io.alb.aggregator.ServiceAggregator`, `io.alb.aggregator.Backend`, `io.alb.aggregator.GatherOptions`, `io.alb.aggregator.GatherResult`
  - `Backend.fetch(String serviceId)` may block and should honour thread interruption.
- Python: `aggregator.service_aggregator.ServiceAggregator`, `aggregator.backend.Backend`
  - Methods: `gather(ids, timeout_ms, max_concurrency)` returning a list of `GatherResult`.
- TypeScript: `src/aggregator.ts` exporting `ServiceAggregator`, `Backend`, `GatherOptions`, `GatherResult`
  - `Backend.fetch(serviceId, signal?)` returns a `Promise<string>` and should abort when `signal` fires.
  - `gather` is async.

Use language-idiomatic errors for invalid options (`timeoutMs <= 0` or `maxConcurrency <= 0`).
