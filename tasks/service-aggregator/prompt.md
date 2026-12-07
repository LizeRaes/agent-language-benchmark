Implement a concurrent service aggregator in this workspace.

The public API is defined in spec.md. Visible unit tests are already present. Do not change the required type and method names.

Call each backend service concurrently, cap how many run at once, apply a timeout to the whole gather, surface individual failures, and cancel work that will not finish in time.
