# Backend Assignment: Account Balance Replay

## Overview

You are given a file containing an event stream from a banking system. Each event
describes something that happened to one customer account. Your program reads the
file and prints the closing balance of every account.

Time budget: **4 hours.** If you run out of time, submit what you have and say in
your README what you would do next. We would rather see a small, well-understood
program than a large, half-trusted one.

## Language and packaging

- **Java 17.**
- Third-party dependencies are allowed, via Maven or Gradle.
- Ship a bash wrapper called `run.sh` at the root of your repository, taking a
  single argument — the path to the input file:

  ```
  ./run.sh /my/path/test_data.json
  ```

- `run.sh` must work from a clean checkout on a machine that has only JDK 17 and
  Maven or Gradle installed. It may build first if it needs to.
- Results go to **stdout**. Anything else (logs, diagnostics, warnings) goes to
  **stderr**.

## Input format

One JSON object per line. Every event carries:

| Field       | Type   | Meaning                                                |
|-------------|--------|--------------------------------------------------------|
| `eventId`   | string | Unique identifier for this event                        |
| `accountId` | string | The account the event applies to                        |
| `seq`       | number | The event's position in that account's history          |
| `timestamp` | string | ISO-8601 instant, UTC                                   |
| `type`      | string | One of the five types below                             |

`seq` is 1 for an account's `AccountOpened` event and increases by 1 for each
subsequent event on that account. An account's history is defined by `seq` order.

### Event types

```json
{"eventId":"e1","accountId":"a1","seq":1,"timestamp":"2026-01-04T09:15:00Z","type":"AccountOpened","firstName":"Ada","surname":"Lovelace"}
{"eventId":"e2","accountId":"a1","seq":2,"timestamp":"2026-01-05T11:02:00Z","type":"Credited","amount":"1500.00"}
{"eventId":"e3","accountId":"a1","seq":3,"timestamp":"2026-01-09T08:44:00Z","type":"Debited","amount":"249.99"}
{"eventId":"e4","accountId":"a1","seq":4,"timestamp":"2026-02-01T00:00:00Z","type":"InterestAccrued","rate":0.004375}
{"eventId":"e5","accountId":"a1","seq":5,"timestamp":"2026-02-03T16:20:00Z","type":"Reversed","targetEventId":"e3"}
```

- **`AccountOpened`** — opens the account with a balance of zero.
- **`Credited`** — adds `amount`.
- **`Debited`** — subtracts `amount`.
- **`InterestAccrued`** — adds `balance × rate`, where `balance` is the balance
  immediately before this event, **rounded to the nearest penny with ties going to
  the even penny** (so 1.005 → 1.00, and 1.015 → 1.02).
- **`Reversed`** — removes the effect of `targetEventId`, an earlier event on the
  same account. Reversing an `InterestAccrued` removes the penny amount that was
  actually posted.

`amount` is a decimal string and is never negative. `rate` is a JSON number with up
to six decimal places.

## Output format

One line per account, space-separated:

```
<surname> <firstname> <balance>
```

For example:

```
Ashworth Grace 12043.18
Lovelace Ada 1500.00
Nakamura Kenji -87.40
```

Rules:

- Print a line for every account that has an `AccountOpened` event.
- `<balance>` has **exactly two decimal places**, a `.` separator, no thousands
  separators and no currency symbol. Negatives are prefixed with `-`. Zero is `0.00`.
- Sort by `surname`, then `firstName`, then `accountId`. Compare strings by Unicode
  code point — Java's `String.compareTo`, i.e. case-sensitive and locale-independent.
- UTF-8, Unix line endings, one trailing newline. Nothing but result lines on stdout.

## Submitting

Push your work to a repository on your own GitHub account and send us the link. If
you would rather keep it private, that is fine — add us as a collaborator and say so
in your email.

The repository should contain:

1. Source code and build file.
2. `run.sh`.
3. `README.md` — the assumptions you made and the reasoning behind any decisions you
   had to make along the way. Keep it short; we read all of it.
4. Your tests.
5. `AI-NOTES.md` — see below.

## On using AI

**Use it.** We use it daily and we are not testing whether you can work without it.
We do want to know how you work with it, so include a short `AI-NOTES.md` covering:

- roughly what you asked it to do,
- anything it got wrong, misunderstood, or over-complicated,
- anything it suggested that you rejected, and why.

"It got nothing wrong" is a fine answer if it is true._
