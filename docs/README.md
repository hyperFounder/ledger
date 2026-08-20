## Requirements

- A machine with JDK 17
- Maven installed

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
