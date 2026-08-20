## Functional requirements

**Reading**

| ID | Requirement |
|---|---|
| FR-1 | One JSON object per line, five event types dispatched on `type` |
| FR-2 | An account's history is defined by `seq` order |

**Arithmetic**

| ID | Requirement |
|---|---|
| FR-3 | `AccountOpened` opens the account at zero |
| FR-4 | `Credited` adds `amount`, `Debited` subtracts it |
| FR-5 | `InterestAccrued` adds `balance × rate`, where balance is the value immediately before that event, rounded to the nearest penny with ties to the even penny |
| FR-6 | `Reversed` removes the effect of `targetEventId`. For an `InterestAccrued` that is the penny amount actually posted, not a recomputed one |

**Output**

| ID | Requirement |
|---|---|
| FR-7 | Print a line for every account that has an `AccountOpened` event |
| FR-8 | Format `<surname> <firstname> <balance>`, space-separated |
| FR-9 | Balance exactly two decimals, `.` separator, no thousands separator, no currency symbol, `-` prefix for negatives, zero renders `0.00` |
| FR-10 | Sort by surname, then firstName, then accountId, using `String.compareTo` |
| FR-11 | UTF-8, Unix line endings, one trailing newline, nothing but result lines on stdout |

**Packaging**

| ID | Requirement |
|---|---|
| FR-12 | Java 17, `./run.sh <file>` works from a clean checkout |
| FR-13 | Everything that is not a result line goes to stderr |