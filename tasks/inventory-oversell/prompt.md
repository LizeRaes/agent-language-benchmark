This repository already implements an in-memory inventory reservation service. Under concurrent reservations for the same SKU it can oversell.

Keep the public API. Fix the race so available units are never negative and concurrent reservations cannot grant more stock than exists. Do not add tests.
