# Payment Orchestration System

A premium, highly resilient **synchronous Payment Orchestration System** built on **Spring Boot 4.0 (blocking Web MVC)**. The system dynamically routes payments (CARD, UPI) to different downstream payment gateways based on database configuration, guarantees absolute idempotency using a dual-layer strategy (Redis primary + Postgres/H2 fallback), and employs resilient exponential-backoff retries for transient gateway failures.

---

## 🏗️ System Architecture & Flow

The system processes client requests synchronously through a clean, thread-safe MVC architecture:

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant Controller as PaymentResource
    participant Redis as Redis Cache
    participant Service as PaymentServiceImpl
    participant DB as H2/PostgreSQL Database
    participant Route as RoutingEngine
    participant Gateway as PaymentConnector (ProviderA/B)

    Client->>Controller: POST /api/v1/payments (Idempotency-Key)
    activate Controller
    
    Controller->>Redis: Atomic setIfAbsent(idempotencyKey, PROCESSING)
    activate Redis
    
    alt Redis is Online & Lock Acquired (New Key)
        Redis-->>Controller: true (Lock Acquired)
        Controller->>Service: processPayment(request)
        activate Service
    else Redis is Offline (Fallback to Database)
        Controller->>DB: Query by merchantTransactionId
        activate DB
        DB-->>Controller: Transaction Details / Null
        deactivate DB
        alt No existing transaction
            Controller->>Service: processPayment(request)
        else Transaction is INITIATED/PROCESSING
            Controller-->>Client: 409 Conflict (Concurrent Request)
        else Transaction completed
            Controller-->>Client: 200 OK (X-Idempotent-Replay-DB)
        end
    else Redis is Online & Key Already Exists (Cached hit)
        Redis-->>Controller: cached JSON
        deactivate Redis
        Controller-->>Client: 200 OK (X-Idempotent-Replay)
    end

    Service->>DB: Save transaction (INITIATED status)
    activate DB
    DB-->>Service: Saved Transaction
    deactivate DB

    Service->>Route: getRoute(paymentMethod)
    activate Route
    Route-->>Service: PaymentConnector (ProviderA / ProviderB)
    deactivate Route

    Service->>DB: Save transaction (PROCESSING status)
    
    Note over Service, Gateway: Core Retry Loop (Max 4 attempts with Exponential Backoff)
    loop Up to 4 Attempts
        Service->>Gateway: execute(transaction)
        activate Gateway
        alt Attempt Successful
            Gateway-->>Service: ProviderResponseDto (SUCCESS)
        else Attempt Failed (Transient Error)
            Gateway-->>Service: Exception (e.g., Timeout)
            Note over Service: Thread.sleep(backoffMs)
        end
        deactivate Gateway
    end

    alt Successful Response
        Service->>DB: Save transaction (SUCCESS status)
        Service-->>Controller: PaymentResponseDto
        Controller->>Redis: Write-back Response (6-hour TTL)
        Controller-->>Client: 201 Created
    else Permanent Failure (All Retries Exhausted)
        Service->>DB: Save transaction (FAILED status)
        Service-->>Controller: PaymentResponseDto (FAILED)
        Controller-->>Client: 201 Created (Status: FAILED)
    end
    deactivate Service
    deactivate Controller
```

---

## ⚡ Architectural Design Principles

### 1. The Synchronous MVC Model (Blocking Thread-per-Request)
To maximize code simplicity, readability, and trace stability, the system uses standard blocking **Spring Boot Web MVC** instead of reactive WebFlux:
* **Familiar Control Flow**: Leverages standard, synchronous try-catch blocks and transaction managers.
* **Direct Exceptions**: Runtime and database unique constraint violations bubble up directly to a centralized exception advisor without complex reactive scheduler boundaries.
* **Elimination of Webflux Overheads**: Eliminates complex reactive operators (`Mono`, `Flux`, `.flatMap()`), making the codebase extremely developer-friendly and maintainable.

### 2. Dual-Layer Idempotency Caching
Clients prevent double-charging by passing an `Idempotency-Key` header:
* **Primary (Redis)**: An atomic `setIfAbsent` operation locks the key to `PROCESSING` with a **6-hour TTL**. Once completed, the response payload is written back to the cache.
* **Secondary (Database Fallback)**: If the Redis server experiences an outage, the system dynamically intercepts the connection exception and queries the transaction table by `merchantTransactionId`. If the transaction exists in a processing state, it returns `409 Conflict`; if completed, it replays the saved response (`X-Idempotent-Replay-DB: true`).

---

## 🔌 API Contract Details

All API requests and responses strictly adhere to a standardized **PascalCase** naming convention for properties. Redundant boolean helper properties are excluded from JSON payloads, and any property containing a `null` value is dynamically ignored (omitted) in the serialized output for optimal bandwidth and cleaner payloads.

### 1. Initiate Payment
Creates and orchestrates a new card or UPI payment.

* **Method**: `POST`
* **Path**: `/api/v1/payments`
* **Headers**:
  * `Idempotency-Key`: `String` (Required, non-blank unique key)
  * `Content-Type`: `application/json`

* **Request Body**:
```json
{
  "MerchantTransactionId": "order-123456",
  "Amount": 150.00,
  "Currency": "INR",
  "PaymentMethod": "CARD",
  "PaymentMethodDetails": "4111111111111234"
}
```

* **Request Validations**:
  * `MerchantTransactionId`: Cannot be blank.
  * `Amount`: Must be a positive decimal greater than zero.
  * `Currency`: Cannot be blank (e.g., "INR", "USD").
  * `PaymentMethod`: Enum, must be either `CARD` or `UPI`.
  * `PaymentMethodDetails`: Cannot be blank. Sensitive details (e.g. Card Numbers or UPI VPA) are automatically masked in database logs (e.g., `**** **** **** 1234` or `u***@oksbi`).

* **Response Body (`201 Created` - Success)**:
```json
{
  "Id": "e12bcda3-e1ed-4b3c-8281-ed072d155e89",
  "MerchantTransactionId": "order-123456",
  "Amount": 150.00,
  "Currency": "INR",
  "PaymentMethod": "CARD",
  "Status": "SUCCESS",
  "Provider": "PROVIDER_A",
  "RetryCount": 0,
  "ProviderTransactionId": "TXN-A-4aa941d7-fa09-428f-8946-86f919007063"
}
```
*(Note: Since `FailureReason` is `null` on a successful payment, it is dynamically omitted from the response.)*

#### HTTP Status Codes Map
| Status Code | Description | Headers Returned |
|---|---|---|
| **201 Created** | Payment processed successfully (either `SUCCESS` or permanently `FAILED`). | |
| **200 OK** | Idempotency hit (response replayed from cache). | `X-Idempotent-Replay: true` (Redis)<br>`X-Idempotent-Replay-DB: true` (DB Fallback) |
| **400 Bad Request** | Request validation failed or payload is malformed. | |
| **409 Conflict** | Concurrent duplicate request detected, or unique `MerchantTransactionId` violated. | |
| **404 Not Found** | Requested resource/transaction not found. | |
| **500 Internal Error**| Unexpected server-side failure. | |

---

### 2. Fetch Payment
Fetches details of an existing payment transaction.

* **Method**: `GET`
* **Path**: `/api/v1/payments/{paymentId}`
* **Path Variable**: `{paymentId}`: `UUID` (e.g., `e12bcda3-e1ed-4b3c-8281-ed072d155e89`)

* **Response Body (`200 OK`)**:
```json
{
  "Id": "e12bcda3-e1ed-4b3c-8281-ed072d155e89",
  "MerchantTransactionId": "order-123456",
  "Amount": 150.00,
  "Currency": "INR",
  "PaymentMethod": "CARD",
  "Status": "SUCCESS",
  "Provider": "PROVIDER_A",
  "RetryCount": 0,
  "ProviderTransactionId": "TXN-A-4aa941d7-fa09-428f-8946-86f919007063"
}
```

---

### 3. Fetch Payments by Method
Retrieves all transaction history matching a specific payment method (e.g. CARD or UPI).

* **Method**: `GET`
* **Path**: `/api/v1/payments/method/{paymentMethod}`
* **Path Variable**: `{paymentMethod}`: `CARD` or `UPI`

* **Response Body (`200 OK`)**:
```json
[
  {
    "Id": "e12bcda3-e1ed-4b3c-8281-ed072d155e89",
    "MerchantTransactionId": "order-123456",
    "Amount": 150.00,
    "Currency": "INR",
    "PaymentMethod": "CARD",
    "Status": "SUCCESS",
    "Provider": "PROVIDER_A",
    "RetryCount": 0
  }
]
```

---

## 🛠️ Local Development & Setup

This project uses the **Maven Wrapper (`mvnw` / `mvnw.cmd`)**, guaranteeing that the correct Maven version is used for builds without requiring any pre-installed Maven globally.

### Prerequisites
* **Java SDK**: Java 21 installed.
* **Docker**: Installed and running (if utilizing a local Redis/Postgres infrastructure).

---

### Option A: Quick Start via Utility Scripts 🚀

We provide platform-specific utility scripts in the root directory to automate building, running the application, and controlling background Docker containers:

#### **Windows Environment (`.bat` Scripts)**
1. **Start Docker Infrastructure**: 
   Double-click or run **`run-docker.bat`**. This spins up Postgres, pgAdmin, Redis, and Redis Commander, printing local console endpoints.
2. **Launch Application**: 
   Double-click or run **`run-app.bat`**. This runs `.\mvnw.cmd spring-boot:run` to compile, seed routing configurations, and listen on port `8080`.
3. **Stop Docker Infrastructure**: 
   Double-click or run **`stop-docker.bat`** to gracefully stop and clean up running containers.

#### **Unix / Linux / macOS Environment (`.sh` Scripts)**
1. **Start Docker Infrastructure**: 
   Run `chmod +x *.sh` once, then run **`./run-docker.sh`**.
2. **Launch Application**: 
   Run **`./run-app.sh`**.
3. **Stop Docker Infrastructure**: 
   Run **`./stop-docker.sh`** to shut down containers.

* **pgAdmin Console URL**: [http://localhost:8082](http://localhost:8082) (Credentials: `admin@user.com` / `admin_password`)
* **Redis Commander URL**: [http://localhost:8081](http://localhost:8081)

---

### Option B: Manual Setup Steps

1. **Clone & Compile the Project**:
   ```bash
   # On Windows
   .\mvnw.cmd clean compile

   # On Linux/macOS
   ./mvnw clean compile
   ```

2. **Boot the Docker Container Services**:
   ```bash
   docker-compose up -d
   ```

3. **Run the Application**:
   ```bash
   # On Windows
   .\mvnw.cmd spring-boot:run

   # On Linux/macOS
   ./mvnw spring-boot:run
   ```
   The application will start, seed default dynamic routing configurations, and listen on port **`8080`**.

4. **Verify the Running Server**:
   You can query the database state or send a mock payment:
   ```powershell
   curl -X POST http://localhost:8080/api/v1/payments `
     -H "Idempotency-Key: test-key-100" `
     -H "Content-Type: application/json" `
     -d '{"MerchantTransactionId":"txn-100","Amount":99.99,"Currency":"USD","PaymentMethod":"CARD","PaymentMethodDetails":"4111111111111234"}'
   ```


---

## 🧪 Running Automated Tests

We leverage a fully mocked in-memory test environment. It registers a thread-safe `ConcurrentHashMap` stub to mock Redis operations and boots an H2 database, making the entire integration test suite runnable **without Docker, Postgres, or Redis installed**.

Execute the full suite of unit and component integration tests:
```powershell
# On Windows
.\mvnw.cmd test

# On Linux/macOS
./mvnw test
```

Expected output:
```text
[INFO] Results:
[INFO] 
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] ------------------------------------------------------------------------
[INFO] BUILD SUCCESS
[INFO] ------------------------------------------------------------------------
```
