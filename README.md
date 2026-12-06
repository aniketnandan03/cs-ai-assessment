# Course Registration & Waitlist Service

A thread-safe Spring Boot REST service managing user registrations with configurable enrollment and waitlist capacity limits, an application-scoped status lookup cache, and automatic FIFO waitlist promotion.

---

## Prerequisites

* **Java:** JDK 17 or higher
* **Build Tool:** Apache Maven 3.8+ (or included `./mvnw` / `mvnw.cmd` wrapper)

---

## Configuration

Capacity limits are externalized in `src/main/resources/application.yml` and default to **10** enrolled seats and **15** waitlist slots:

```yaml
registration:
  enroll:
    max-count: 10
  waitlist:
    max-count: 15
```

You can override these limits at startup via command-line arguments or environment variables:

```bash
mvn spring-boot:run -Dspring-boot.run.arguments="--registration.enroll.max-count=10 --registration.waitlist.max-count=15"
```

---

## Build, Test & Run

### 1. Run Unit & Concurrency Tests
Execute the automated test suite (verifying capacity bounds, FIFO promotion, duplicate guards, and concurrent access):

```bash
mvn clean test
```

### 2. Start the Application
Run directly via the Spring Boot Maven plugin:

```bash
mvn spring-boot:run
```

Alternatively, package as an executable JAR and run:

```bash
mvn clean package
java -jar target/*.jar
```

The service starts on `http://localhost:8080`.

---

## API Usage (`curl` Examples)

### 1. Register a User
Assigns the user to `ENROLLED` (if slots < 10), `WAITLISTED` (if enrolled is full and waitlist < 15), or rejects if both are full.

```bash
curl -X POST http://localhost:8080/api/registrations \
  -H "Content-Type: application/json" \
  -d '{"userId": "u101"}'
```

### 2. Remove an Enrolled User (Triggers FIFO Promotion)
Removes the user from the enrolled set and automatically promotes the first user from the waitlist into `ENROLLED`.

```bash
curl -X DELETE http://localhost:8080/api/registrations/enrolled/u101
```

### 3. Remove a Waitlisted User
Removes the user directly from the waitlist without affecting active enrollments.

```bash
curl -X DELETE http://localhost:8080/api/registrations/waitlist/u111
```

---

## Architecture & Trade-offs

* **Concurrency Control:** All compound state transitions across the `HashSet<String>` (enrolled), `ArrayBlockingQueue<String>` (waitlist), and application-scoped `Map<String, String>` (`userId -> RegistrationStatus`) are serialized using a single `ReentrantLock` to prevent overbooking or cache drift under concurrent requests.
* **Volatile In-Memory State:** Because all collections reside in JVM heap memory, state resets upon application restart and is scoped to a single service instance (multi-replica deployments would require distributed locking and persistent storage).
* **Waitlist Removal Complexity:** Removing a specific user from the middle of `ArrayBlockingQueue` runs in $O(n)$ time; with the default waitlist cap of `15`, traversal overhead is negligible.# cs-ai-assessment
