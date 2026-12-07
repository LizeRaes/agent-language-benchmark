| Potential problem | Recommended solution |
| --- | --- |
| Different task difficulty | Match exact equivalent benchmark tasks across languages. |
| Agent version changes | Record and filter agent and model versions. |
| Different underlying models | Separate agent effectiveness from model effectiveness where the experimental design permits it. |
| Failed runs excluded from costs | Include their consumption in cost-per-success metrics. |
| Different repository sizes | Record starting LOC, file count, and complexity. |
| Different language verbosity | Don't interpret absolute lines changed as an independent quality measure. |
| Different tokenizers | Track monetary cost alongside tokens and token categories. |
| Runtime measurement noise | Use controlled environments, warm-up, and repeated measurements. |
| Too few independent tasks | Report uncertainty and prioritize broader task coverage. |
| Different implementation quality | Use equivalent acceptance tests and correctness requirements. |
| Agent modifies tests to pass | Use protected, independently executed acceptance tests. |
| Benchmark overfitting | Validate recommendations on held-out benchmark tasks. |
