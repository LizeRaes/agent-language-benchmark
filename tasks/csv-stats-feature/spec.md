# CSV column statistics

Input: a list of numeric values parsed from one CSV column.

Existing methods:

- `count`
- `min`
- `max`
- `mean`

Add:

- `median` — for even-sized lists, the average of the two central values after sorting
- `sampleStdev` — sample standard deviation, divisor `n - 1`. A single value is an error.

Empty input is an error for every method.
