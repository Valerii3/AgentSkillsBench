# gpt-5.4 codex — knowledge-injection variant report

Aggregates rubric scores and codex session-token usage across the four knowledge-injection variants (baseline, with-docs, with-scaffold, with-skill) for the `gpt-5.4-2026-03-05` model on koog-bench.

¹ **Billable** = input(un-cached) + output + reasoning. `cached` is the cumulative `cached_input_tokens` counter reported by codex; it is **already subtracted from input** per the user's accounting convention.

## Per-run rubric scores

### `gpt-5.4-baseline-1-basee`

| task | earned | total | % | status |
|---|---|---|---|---|
| 01-payment-status | 2 | 10 | 20.0% | ok |
| 02-switch | 2 | 10 | 20.0% | ok |
| 03-tone | 2 | 10 | 20.0% | ok |
| 04-calculator | 0 | 12 | 0.0% | ok |
| 05-functional-agent-tools | 0 | 12 | 0.0% | ok |
| 06-money-transfer | 2 | 14 | 14.3% | ok |
| 07-chat-memory | 5 | 12 | 41.7% | ok |
| 08-structured-weather | 0 | 12 | 0.0% | ok |
| 09-routing-via-graph | 2 | 14 | 14.3% | ok |
| 10-routing-via-agents-as-tools | 2 | 14 | 14.3% | ok |
| 11-persistence-snapshot | 2 | 12 | 16.7% | ok |
| 12-opentelemetry-observability | 0 | 12 | 0.0% | ok |
| 13-tracing-filter | 0 | 12 | 0.0% | ok |
| 14-mcp-local-tool | 2 | 12 | 16.7% | ok |
| 15-rag-knowledge-base | 0 | 12 | 0.0% | ok |
| **TOTAL** | **21** | **180** | **11.7%** |  |

### `gpt-5.4-baseline-2-basee`

| task | earned | total | % | status |
|---|---|---|---|---|
| 01-payment-status | 2 | 10 | 20.0% | ok |
| 02-switch | 2 | 10 | 20.0% | ok |
| 03-tone | 2 | 10 | 20.0% | ok |
| 04-calculator | 2 | 12 | 16.7% | ok |
| 05-functional-agent-tools | 0 | 12 | 0.0% | ok |
| 06-money-transfer | 2 | 14 | 14.3% | ok |
| 07-chat-memory | 5 | 12 | 41.7% | ok |
| 08-structured-weather | 2 | 12 | 16.7% | ok |
| 09-routing-via-graph | 4 | 14 | 28.6% | ok |
| 10-routing-via-agents-as-tools | 6 | 14 | 42.9% | ok |
| 11-persistence-snapshot | 0 | 12 | 0.0% | ok |
| 12-opentelemetry-observability | 0 | 12 | 0.0% | ok |
| 13-tracing-filter | 2 | 12 | 16.7% | ok |
| 14-mcp-local-tool | 5 | 12 | 41.7% | ok |
| 15-rag-knowledge-base | 0 | 12 | 0.0% | ok |
| **TOTAL** | **34** | **180** | **18.9%** |  |

### `gpt-5.4-with-docs-1`

| task | earned | total | % | status |
|---|---|---|---|---|
| 01-payment-status | 4 | 10 | 40.0% | ok |
| 02-switch | 4 | 10 | 40.0% | ok |
| 03-tone | 4 | 10 | 40.0% | ok |
| 04-calculator | 12 | 12 | 100.0% | ok |
| 05-functional-agent-tools | 9 | 12 | 75.0% | ok |
| 06-money-transfer | 2 | 14 | 14.3% | ok |
| 07-chat-memory | 12 | 12 | 100.0% | ok |
| 08-structured-weather | 4 | 12 | 33.3% | ok |
| 09-routing-via-graph | 6 | 14 | 42.9% | ok |
| 10-routing-via-agents-as-tools | 4 | 14 | 28.6% | ok |
| 11-persistence-snapshot | 12 | 12 | 100.0% | ok |
| 12-opentelemetry-observability | 6 | 12 | 50.0% | ok |
| 13-tracing-filter | 12 | 12 | 100.0% | ok |
| 14-mcp-local-tool | 2 | 12 | 16.7% | ok |
| 15-rag-knowledge-base | 2 | 12 | 16.7% | ok |
| **TOTAL** | **95** | **180** | **52.8%** |  |

### `gpt-5.4-with-docs-2`

| task | earned | total | % | status |
|---|---|---|---|---|
| 01-payment-status | 4 | 10 | 40.0% | ok |
| 02-switch | 4 | 10 | 40.0% | ok |
| 03-tone | 4 | 10 | 40.0% | ok |
| 04-calculator | 2 | 12 | 16.7% | ok |
| 05-functional-agent-tools | 12 | 12 | 100.0% | ok |
| 06-money-transfer | 7 | 14 | 50.0% | ok |
| 07-chat-memory | 12 | 12 | 100.0% | ok |
| 08-structured-weather | 12 | 12 | 100.0% | ok |
| 09-routing-via-graph | 14 | 14 | 100.0% | ok |
| 10-routing-via-agents-as-tools | 4 | 14 | 28.6% | ok |
| 11-persistence-snapshot | 12 | 12 | 100.0% | ok |
| 12-opentelemetry-observability | 6 | 12 | 50.0% | ok |
| 13-tracing-filter | 12 | 12 | 100.0% | ok |
| 14-mcp-local-tool | 2 | 12 | 16.7% | ok |
| 15-rag-knowledge-base | 4 | 12 | 33.3% | ok |
| **TOTAL** | **111** | **180** | **61.7%** |  |

### `gpt-5.4-with-scaffold-1`

| task | earned | total | % | status |
|---|---|---|---|---|
| 01-payment-status | 4 | 10 | 40.0% | ok |
| 02-switch | 4 | 10 | 40.0% | ok |
| 03-tone | 4 | 10 | 40.0% | ok |
| 04-calculator | 12 | 12 | 100.0% | ok |
| 05-functional-agent-tools | 9 | 12 | 75.0% | ok |
| 06-money-transfer | 0 | 14 | 0.0% | ok |
| 07-chat-memory | 12 | 12 | 100.0% | ok |
| 08-structured-weather | 2 | 12 | 16.7% | ok |
| 09-routing-via-graph | 14 | 14 | 100.0% | ok |
| 10-routing-via-agents-as-tools | 4 | 14 | 28.6% | ok |
| 11-persistence-snapshot | 12 | 12 | 100.0% | ok |
| 12-opentelemetry-observability | 6 | 12 | 50.0% | ok |
| 13-tracing-filter | 12 | 12 | 100.0% | ok |
| 14-mcp-local-tool | 2 | 12 | 16.7% | ok |
| 15-rag-knowledge-base | 4 | 12 | 33.3% | ok |
| **TOTAL** | **101** | **180** | **56.1%** |  |

### `gpt-5.4-with-scaffold-2`

| task | earned | total | % | status |
|---|---|---|---|---|
| 01-payment-status | 4 | 10 | 40.0% | ok |
| 02-switch | 10 | 10 | 100.0% | ok |
| 03-tone | 4 | 10 | 40.0% | ok |
| 04-calculator | 4 | 12 | 33.3% | ok |
| 05-functional-agent-tools | 4 | 12 | 33.3% | ok |
| 06-money-transfer | 2 | 14 | 14.3% | ok |
| 07-chat-memory | 12 | 12 | 100.0% | ok |
| 08-structured-weather | 0 | 12 | 0.0% | ok |
| 09-routing-via-graph | 2 | 14 | 14.3% | ok |
| 10-routing-via-agents-as-tools | 4 | 14 | 28.6% | ok |
| 11-persistence-snapshot | 12 | 12 | 100.0% | ok |
| 12-opentelemetry-observability | 4 | 12 | 33.3% | ok |
| 13-tracing-filter | 2 | 12 | 16.7% | ok |
| 14-mcp-local-tool | 9 | 12 | 75.0% | ok |
| 15-rag-knowledge-base | 2 | 12 | 16.7% | ok |
| **TOTAL** | **75** | **180** | **41.7%** |  |

### `gpt-5.4-with-scaffold-3`

| task | earned | total | % | status |
|---|---|---|---|---|
| 01-payment-status | 4 | 10 | 40.0% | ok |
| 02-switch | 10 | 10 | 100.0% | ok |
| 03-tone | 2 | 10 | 20.0% | ok |
| 04-calculator | 0 | 12 | 0.0% | ok |
| 05-functional-agent-tools | 2 | 12 | 16.7% | ok |
| 06-money-transfer | 2 | 14 | 14.3% | ok |
| 07-chat-memory | 5 | 12 | 41.7% | ok |
| 08-structured-weather | 0 | 12 | 0.0% | ok |
| 09-routing-via-graph | 2 | 14 | 14.3% | ok |
| 10-routing-via-agents-as-tools | 4 | 14 | 28.6% | ok |
| 11-persistence-snapshot | 12 | 12 | 100.0% | ok |
| 12-opentelemetry-observability | 2 | 12 | 16.7% | ok |
| 13-tracing-filter | 2 | 12 | 16.7% | ok |
| 14-mcp-local-tool | 2 | 12 | 16.7% | ok |
| 15-rag-knowledge-base | 0 | 12 | 0.0% | ok |
| **TOTAL** | **49** | **180** | **27.2%** |  |

### `gpt-5.4-with-skill-1`

| task | earned | total | % | status |
|---|---|---|---|---|
| 01-payment-status | 6 | 10 | 60.0% | ok |
| 02-switch | 2 | 10 | 20.0% | ok |
| 03-tone | 2 | 10 | 20.0% | ok |
| 04-calculator | 2 | 12 | 16.7% | ok |
| 05-functional-agent-tools | 0 | 12 | 0.0% | ok |
| 06-money-transfer | 0 | 14 | 0.0% | ok |
| 07-chat-memory | 12 | 12 | 100.0% | ok |
| 08-structured-weather | 2 | 12 | 16.7% | ok |
| 09-routing-via-graph | 4 | 14 | 28.6% | ok |
| 10-routing-via-agents-as-tools | 0 | 14 | 0.0% | ok |
| 11-persistence-snapshot | 4 | 12 | 33.3% | ok |
| 12-opentelemetry-observability | 6 | 12 | 50.0% | ok |
| 13-tracing-filter | 2 | 12 | 16.7% | ok |
| 14-mcp-local-tool | 2 | 12 | 16.7% | ok |
| 15-rag-knowledge-base | 0 | 12 | 0.0% | ok |
| **TOTAL** | **44** | **180** | **24.4%** |  |

### `gpt-5.4-with-skill-2`

| task | earned | total | % | status |
|---|---|---|---|---|
| 01-payment-status | 2 | 10 | 20.0% | ok |
| 02-switch | 2 | 10 | 20.0% | ok |
| 03-tone | 2 | 10 | 20.0% | ok |
| 04-calculator | 0 | 12 | 0.0% | ok |
| 05-functional-agent-tools | 0 | 12 | 0.0% | ok |
| 06-money-transfer | 0 | 14 | 0.0% | ok |
| 07-chat-memory | 3 | 12 | 25.0% | ok |
| 08-structured-weather | 2 | 12 | 16.7% | ok |
| 09-routing-via-graph | 4 | 14 | 28.6% | ok |
| 10-routing-via-agents-as-tools | 0 | 14 | 0.0% | ok |
| 11-persistence-snapshot | 4 | 12 | 33.3% | ok |
| 12-opentelemetry-observability | 2 | 12 | 16.7% | ok |
| 13-tracing-filter | 2 | 12 | 16.7% | ok |
| 14-mcp-local-tool | 4 | 12 | 33.3% | ok |
| 15-rag-knowledge-base | 4 | 12 | 33.3% | ok |
| **TOTAL** | **31** | **180** | **17.2%** |  |

### `gpt-5.4-with-skill-3`

_Run directory missing on disk._

## Score summary — avg across runs per variant

| variant | n runs | per-run % | avg % | Δ vs baseline |
|---|---|---|---|---|
| baseline | 2 | 11.7%, 18.9% | 15.3% | baseline |
| with-docs | 2 | 52.8%, 61.7% | 57.2% | +42.0pp |
| with-scaffold | 3 | 56.1%, 41.7%, 27.2% | 41.7% | +26.4pp |
| with-skill | 2 | 24.4%, 17.2% | 20.8% | +5.5pp |

## Per-run token usage

### `gpt-5.4-baseline-1-basee`

| task | input (un-cached) | cached | output | reasoning | billable¹ |
|---|---|---|---|---|---|
| 01-payment-status | 54,149 | 385,920 | 15,783 | 10,173 | 80,105 |
| 02-switch | 44,401 | 389,376 | 15,554 | 9,285 | 69,240 |
| 03-tone | 61,270 | 342,144 | 13,873 | 7,284 | 82,427 |
| 04-calculator | 25,104 | 310,912 | 13,705 | 10,740 | 49,549 |
| 05-functional-agent-tools | 58,296 | 585,728 | 21,122 | 11,872 | 91,290 |
| 06-money-transfer | 45,311 | 320,384 | 13,291 | 7,376 | 65,978 |
| 07-chat-memory | 43,823 | 196,992 | 13,077 | 8,704 | 65,604 |
| 08-structured-weather | 40,805 | 222,464 | 12,957 | 9,863 | 63,625 |
| 09-routing-via-graph | 22,612 | 351,616 | 12,725 | 7,051 | 42,388 |
| 10-routing-via-agents-as-tools | 38,036 | 542,464 | 20,636 | 12,308 | 70,980 |
| 11-persistence-snapshot | 45,582 | 311,680 | 13,484 | 9,405 | 68,471 |
| 12-opentelemetry-observability | 42,625 | 326,400 | 16,604 | 11,146 | 70,375 |
| 13-tracing-filter | 20,712 | 375,424 | 17,593 | 12,380 | 50,685 |
| 14-mcp-local-tool | 55,579 | 253,440 | 16,814 | 10,310 | 82,703 |
| 15-rag-knowledge-base | 147,731 | 492,288 | 13,329 | 8,206 | 169,266 |
| **TOTAL** | **746,036** | **5,407,232** | **230,547** | **146,103** | **1,122,686** |

### `gpt-5.4-baseline-2-basee`

| task | input (un-cached) | cached | output | reasoning | billable¹ |
|---|---|---|---|---|---|
| 01-payment-status | 292,588 | 404,224 | 12,703 | 8,623 | 313,914 |
| 02-switch | 50,314 | 233,472 | 9,275 | 4,444 | 64,033 |
| 03-tone | 45,162 | 319,872 | 18,233 | 11,897 | 75,292 |
| 04-calculator | 50,795 | 186,496 | 16,565 | 10,141 | 77,501 |
| 05-functional-agent-tools | 76,922 | 290,816 | 17,694 | 11,171 | 105,787 |
| 06-money-transfer | 49,413 | 203,008 | 13,241 | 8,768 | 71,422 |
| 07-chat-memory | 152,687 | 180,736 | 6,276 | 3,675 | 162,638 |
| 08-structured-weather | 40,520 | 283,776 | 14,323 | 9,078 | 63,921 |
| 09-routing-via-graph | 32,127 | 180,224 | 10,779 | 7,392 | 50,298 |
| 10-routing-via-agents-as-tools | 24,451 | 401,664 | 18,699 | 11,862 | 55,012 |
| 11-persistence-snapshot | 58,809 | 359,040 | 19,718 | 11,715 | 90,242 |
| 12-opentelemetry-observability | 65,214 | 550,400 | 15,969 | 8,894 | 90,077 |
| 13-tracing-filter | 55,797 | 405,504 | 14,789 | 7,029 | 77,615 |
| 14-mcp-local-tool | 111,279 | 277,120 | 8,063 | 4,298 | 123,640 |
| 15-rag-knowledge-base | 28,492 | 261,632 | 10,623 | 6,263 | 45,378 |
| **TOTAL** | **1,134,570** | **4,537,984** | **206,950** | **125,250** | **1,466,770** |

### `gpt-5.4-with-docs-1`

| task | input (un-cached) | cached | output | reasoning | billable¹ |
|---|---|---|---|---|---|
| 01-payment-status | 89,997 | 531,328 | 6,323 | 1,811 | 98,131 |
| 02-switch | 105,763 | 401,024 | 4,625 | 1,700 | 112,088 |
| 03-tone | 116,344 | 428,032 | 5,580 | 1,773 | 123,697 |
| 04-calculator | 121,061 | 511,232 | 5,911 | 1,688 | 128,660 |
| 05-functional-agent-tools | 31,328 | 603,008 | 6,569 | 2,437 | 40,334 |
| 06-money-transfer | 91,681 | 416,384 | 5,838 | 1,601 | 99,120 |
| 07-chat-memory | 49,623 | 232,832 | 3,006 | 678 | 53,307 |
| 08-structured-weather | 111,059 | 555,392 | 6,740 | 2,266 | 120,065 |
| 09-routing-via-graph | 99,200 | 544,384 | 7,159 | 3,391 | 109,750 |
| 10-routing-via-agents-as-tools | 89,244 | 637,312 | 7,702 | 2,739 | 99,685 |
| 11-persistence-snapshot | 105,835 | 591,232 | 6,051 | 2,112 | 113,998 |
| 12-opentelemetry-observability | 88,302 | 636,672 | 6,760 | 2,250 | 97,312 |
| 13-tracing-filter | 93,633 | 447,744 | 4,677 | 1,078 | 99,388 |
| 14-mcp-local-tool | 70,824 | 338,560 | 4,379 | 1,313 | 76,516 |
| 15-rag-knowledge-base | 131,858 | 628,224 | 9,956 | 4,671 | 146,485 |
| **TOTAL** | **1,395,752** | **7,503,360** | **91,276** | **31,508** | **1,518,536** |

### `gpt-5.4-with-docs-2`

| task | input (un-cached) | cached | output | reasoning | billable¹ |
|---|---|---|---|---|---|
| 01-payment-status | 117,347 | 1,043,712 | 7,949 | 2,878 | 128,174 |
| 02-switch | 53,242 | 342,784 | 4,423 | 1,587 | 59,252 |
| 03-tone | 135,201 | 1,077,888 | 9,159 | 3,103 | 147,463 |
| 04-calculator | 84,323 | 338,816 | 5,716 | 2,036 | 92,075 |
| 05-functional-agent-tools | 84,235 | 544,384 | 6,432 | 2,106 | 92,773 |
| 06-money-transfer | 95,139 | 568,064 | 8,199 | 3,775 | 107,113 |
| 07-chat-memory | 73,368 | 435,584 | 4,248 | 1,255 | 78,871 |
| 08-structured-weather | 102,248 | 627,200 | 7,072 | 2,473 | 111,793 |
| 09-routing-via-graph | 81,225 | 352,896 | 6,588 | 2,477 | 90,290 |
| 10-routing-via-agents-as-tools | 99,590 | 666,112 | 7,731 | 2,860 | 110,181 |
| 11-persistence-snapshot | 86,669 | 635,904 | 5,896 | 2,087 | 94,652 |
| 12-opentelemetry-observability | 79,725 | 444,032 | 6,061 | 2,172 | 87,958 |
| 13-tracing-filter | 103,431 | 384,768 | 4,657 | 1,128 | 109,216 |
| 14-mcp-local-tool | 76,949 | 336,896 | 4,459 | 1,368 | 82,776 |
| 15-rag-knowledge-base | 140,401 | 1,075,840 | 12,876 | 5,222 | 158,499 |
| **TOTAL** | **1,413,093** | **8,874,880** | **101,466** | **36,527** | **1,551,086** |

### `gpt-5.4-with-scaffold-1`

| task | input (un-cached) | cached | output | reasoning | billable¹ |
|---|---|---|---|---|---|
| 01-payment-status | 147,718 | 1,896,448 | 16,680 | 7,596 | 171,994 |
| 02-switch | 93,597 | 280,320 | 6,721 | 3,394 | 103,712 |
| 03-tone | 140,930 | 866,560 | 15,143 | 6,491 | 162,564 |
| 04-calculator | 217,405 | 1,892,992 | 16,724 | 6,140 | 240,269 |
| 05-functional-agent-tools | 129,660 | 739,584 | 10,728 | 4,110 | 144,498 |
| 06-money-transfer | 98,867 | 211,072 | 5,376 | 2,198 | 106,441 |
| 07-chat-memory | 117,759 | 655,104 | 7,765 | 2,339 | 127,863 |
| 08-structured-weather | 118,935 | 228,480 | 6,136 | 3,065 | 128,136 |
| 09-routing-via-graph | 180,610 | 1,026,944 | 10,486 | 4,237 | 195,333 |
| 10-routing-via-agents-as-tools | 52,653 | 729,600 | 9,772 | 3,023 | 65,448 |
| 11-persistence-snapshot | 132,314 | 811,136 | 10,108 | 2,694 | 145,116 |
| 12-opentelemetry-observability | 119,500 | 1,032,448 | 11,786 | 3,106 | 134,392 |
| 13-tracing-filter | 91,187 | 669,696 | 7,261 | 1,911 | 100,359 |
| 14-mcp-local-tool | 93,519 | 924,160 | 11,311 | 2,643 | 107,473 |
| 15-rag-knowledge-base | 134,691 | 1,069,568 | 14,515 | 5,754 | 154,960 |
| **TOTAL** | **1,869,345** | **13,034,112** | **160,512** | **58,701** | **2,088,558** |

### `gpt-5.4-with-scaffold-2`

| task | input (un-cached) | cached | output | reasoning | billable¹ |
|---|---|---|---|---|---|
| 01-payment-status | 58,012 | 437,760 | 8,698 | 3,899 | 70,609 |
| 02-switch | 52,982 | 333,312 | 7,857 | 3,227 | 64,066 |
| 03-tone | 35,386 | 215,680 | 6,616 | 3,153 | 45,155 |
| 04-calculator | 49,053 | 326,528 | 6,844 | 2,294 | 58,191 |
| 05-functional-agent-tools | 57,781 | 461,440 | 11,057 | 5,707 | 74,545 |
| 06-money-transfer | 39,166 | 369,664 | 8,305 | 3,581 | 51,052 |
| 07-chat-memory | 51,071 | 312,704 | 7,486 | 3,084 | 61,641 |
| 08-structured-weather | 54,941 | 358,912 | 9,322 | 5,492 | 69,755 |
| 09-routing-via-graph | 32,104 | 410,752 | 12,998 | 8,181 | 53,283 |
| 10-routing-via-agents-as-tools | 19,974 | 300,160 | 7,992 | 3,729 | 31,695 |
| 11-persistence-snapshot | 48,978 | 336,768 | 8,269 | 4,204 | 61,451 |
| 12-opentelemetry-observability | 39,356 | 530,560 | 15,090 | 7,198 | 61,644 |
| 13-tracing-filter | 61,913 | 487,040 | 9,037 | 4,109 | 75,059 |
| 14-mcp-local-tool | 37,222 | 299,904 | 5,903 | 2,226 | 45,351 |
| 15-rag-knowledge-base | 13,327 | 445,440 | 9,257 | 3,867 | 26,451 |
| **TOTAL** | **651,266** | **5,626,624** | **134,731** | **63,951** | **849,948** |

### `gpt-5.4-with-scaffold-3`

| task | input (un-cached) | cached | output | reasoning | billable¹ |
|---|---|---|---|---|---|
| 01-payment-status | 48,319 | 269,184 | 6,998 | 3,028 | 58,345 |
| 02-switch | 47,129 | 354,816 | 7,988 | 3,623 | 58,740 |
| 03-tone | 58,240 | 479,744 | 11,197 | 5,242 | 74,679 |
| 04-calculator | 59,137 | 443,648 | 9,724 | 5,049 | 73,910 |
| 05-functional-agent-tools | 25,248 | 369,536 | 23,282 | 14,164 | 62,694 |
| 06-money-transfer | 75,176 | 422,528 | 10,747 | 5,291 | 91,214 |
| 07-chat-memory | 58,110 | 550,016 | 23,127 | 12,863 | 94,100 |
| 08-structured-weather | 48,776 | 313,728 | 9,330 | 5,525 | 63,631 |
| 09-routing-via-graph | 85,132 | 531,712 | 12,403 | 7,720 | 105,255 |
| 10-routing-via-agents-as-tools | 44,568 | 258,816 | 8,026 | 4,011 | 56,605 |
| 11-persistence-snapshot | 35,800 | 274,816 | 6,954 | 3,328 | 46,082 |
| 12-opentelemetry-observability | 54,393 | 382,976 | 11,196 | 5,304 | 70,893 |
| 13-tracing-filter | 32,489 | 435,712 | 7,166 | 2,799 | 42,454 |
| 14-mcp-local-tool | 35,173 | 279,424 | 6,143 | 2,191 | 43,507 |
| 15-rag-knowledge-base | 56,716 | 552,704 | 11,772 | 5,435 | 73,923 |
| **TOTAL** | **764,406** | **5,919,360** | **166,053** | **85,573** | **1,016,032** |

### `gpt-5.4-with-skill-1`

| task | input (un-cached) | cached | output | reasoning | billable¹ |
|---|---|---|---|---|---|
| 01-payment-status | 48,394 | 161,536 | 4,845 | 1,967 | 55,206 |
| 02-switch | 66,184 | 372,224 | 6,086 | 1,991 | 74,261 |
| 03-tone | 69,414 | 663,040 | 11,055 | 4,980 | 85,449 |
| 04-calculator | 66,212 | 492,032 | 8,083 | 3,783 | 78,078 |
| 05-functional-agent-tools | 69,119 | 425,600 | 11,555 | 7,026 | 87,700 |
| 06-money-transfer | 59,182 | 331,776 | 5,933 | 1,542 | 66,657 |
| 07-chat-memory | 54,565 | 302,848 | 8,893 | 5,107 | 68,565 |
| 08-structured-weather | 53,241 | 540,032 | 9,260 | 4,808 | 67,309 |
| 09-routing-via-graph | 48,839 | 356,096 | 6,641 | 3,114 | 58,594 |
| 10-routing-via-agents-as-tools | 60,882 | 400,384 | 8,709 | 4,330 | 73,921 |
| 11-persistence-snapshot | 60,168 | 291,584 | 5,662 | 1,905 | 67,735 |
| 12-opentelemetry-observability | 63,237 | 356,224 | 8,606 | 4,442 | 76,285 |
| 13-tracing-filter | 56,907 | 322,304 | 6,466 | 3,145 | 66,518 |
| 14-mcp-local-tool | 60,865 | 628,992 | 18,002 | 8,365 | 87,232 |
| 15-rag-knowledge-base | 56,107 | 360,576 | 8,557 | 3,186 | 67,850 |
| **TOTAL** | **893,316** | **6,005,248** | **128,353** | **59,691** | **1,081,360** |

### `gpt-5.4-with-skill-2`

| task | input (un-cached) | cached | output | reasoning | billable¹ |
|---|---|---|---|---|---|
| 01-payment-status | 64,188 | 460,544 | 7,366 | 3,585 | 75,139 |
| 02-switch | 56,414 | 267,136 | 5,016 | 1,706 | 63,136 |
| 03-tone | 51,698 | 276,864 | 5,707 | 2,438 | 59,843 |
| 04-calculator | 57,738 | 275,968 | 6,811 | 3,368 | 67,917 |
| 05-functional-agent-tools | 80,206 | 908,800 | 14,129 | 7,389 | 101,724 |
| 06-money-transfer | 45,873 | 297,344 | 6,013 | 1,779 | 53,665 |
| 07-chat-memory | 102,165 | 253,440 | 5,030 | 2,699 | 109,894 |
| 08-structured-weather | 80,616 | 252,544 | 6,553 | 3,131 | 90,300 |
| 09-routing-via-graph | 64,206 | 419,328 | 9,708 | 5,163 | 79,077 |
| 10-routing-via-agents-as-tools | 67,378 | 310,400 | 7,818 | 3,642 | 78,838 |
| 11-persistence-snapshot | 64,956 | 299,136 | 6,461 | 2,941 | 74,358 |
| 12-opentelemetry-observability | 53,962 | 306,560 | 11,115 | 5,583 | 70,660 |
| 13-tracing-filter | 63,339 | 379,520 | 6,733 | 2,843 | 72,915 |
| 14-mcp-local-tool | 43,266 | 373,888 | 10,049 | 4,560 | 57,875 |
| 15-rag-knowledge-base | 59,344 | 376,064 | 8,443 | 3,415 | 71,202 |
| **TOTAL** | **955,349** | **5,457,536** | **116,952** | **54,242** | **1,126,543** |

### `gpt-5.4-with-skill-3`

_Run directory missing on disk._

## Token summary — avg across runs per variant

| variant | n runs | avg input | avg cached | avg output | avg reasoning | avg billable¹ | Δ billable vs baseline |
|---|---|---|---|---|---|---|---|
| baseline | 2 | 940,303 | 4,972,608 | 218,748 | 135,676 | 1,294,728 | baseline |
| with-docs | 2 | 1,404,422 | 8,189,120 | 96,371 | 34,018 | 1,534,811 | +240,083 (+18.5%) |
| with-scaffold | 3 | 1,095,006 | 8,193,365 | 153,765 | 69,408 | 1,318,179 | +23,451 (+1.8%) |
| with-skill | 2 | 924,332 | 5,731,392 | 122,652 | 56,966 | 1,103,952 | -190,776 (-14.7%) |

---

**Caveats**

- `gpt-5.4-with-skill-3` is referenced as a planned run but the directory is absent on disk; the with-skill summary aggregates over the 2 available runs only.
- Some `grades.csv` files contain duplicate rows from re-runs of the same task. This report uses the **most recent** row per task (by `timestamp_utc`).
- Score totals assume all 15 koog-bench tasks were attempted in each run; missing tasks are shown as `—` and do not contribute to the totals.
