## Requirements

- A machine with JDK 17
- Maven/Maven wrapper installed

## Running the app

Java 17 and Maven are the only requirements. Maven wrapper is committed, so `./mvnw` works from a clean checkout.

```bash
./run.sh src/test/resources/test_data.json 2>/dev/null   # 498 result lines only (No account opened acc-0232, acc-0327).
./run.sh src/test/resources/test_data.json 1>/dev/null   # warnings only
```
Tests:

```bash
./mvnw clean test
```

## Important
All events are applied regardless of timestamp, including the 2027 dated ones as the README.md implies all events have already been recorded. A real ledger can store future financial debits but would most likely need an effective date alongside the recorded one.
