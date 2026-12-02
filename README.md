<div align="center">

# FinTrack — Backend API

**RESTful API for a personal finance management application.**
Secure authentication, income and expense tracking, category management, advanced filtering, Excel export, and email notifications.

![Java](https://img.shields.io/badge/Java-21-007396?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.0.0-6DB33F?logo=springboot&logoColor=white)
![Spring Security](https://img.shields.io/badge/Spring_Security-JWT-6DB33F?logo=springsecurity&logoColor=white)
![Maven](https://img.shields.io/badge/Build-Maven-C71A36?logo=apachemaven&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-green)

</div>

---

## Table of Contents

- [Overview](#overview)
- [Features](#features)
- [Tech Stack](#tech-stack)
- [Architecture](#architecture)
- [Project Structure](#project-structure)
- [Getting Started](#getting-started)
- [Configuration](#configuration)
- [Database Migrations](#database-migrations)
- [Testing](#testing)
- [API Overview](#api-overview)
- [Authentication](#authentication)
- [Frontend](#frontend)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [License](#license)
- [Author](#author)

---

## Overview

FinTrack Backend is a Spring Boot REST API that powers the FinTrack personal finance manager. It handles user authentication, transaction management, category management, filtering, spreadsheet export, and scheduled email reminders. The service is stateless and secured with JWT.

## Features

- **JWT authentication** — Stateless, token-based security with Spring Security
- **Account security** — Registration with activation, login rate limiting, password reset, and tokens that are invalidated after a password change
- **Income management** — Full CRUD for income records
- **Expense management** — Full CRUD for expense records
- **Category management** — Income and expense categories with duplicate-name validation
- **Advanced filtering** — Filter by type, date range, keyword, and sort order, with stable pagination and totals
- **Excel export** — Download transactions as an `.xlsx` file
- **Email delivery** — Transactional emails and daily reminders through Brevo
- **Profile support** — User profile data with photo URL storage
- **Versioned schema** — PostgreSQL with Flyway migrations
- **Integration tested** — Tests run against a real PostgreSQL database via Testcontainers

## Tech Stack

| Area | Technology |
| --- | --- |
| Language | Java 21 |
| Framework | Spring Boot 4.0.0 |
| Security | Spring Security, JWT |
| Persistence | Spring Data JPA (Hibernate) |
| Database | PostgreSQL, Flyway migrations |
| Email | Brevo |
| Testing | Testcontainers, PostgreSQL 17 |
| Utilities | Lombok |
| Build tool | Maven |

## Architecture

The project follows a layered architecture with a clear separation of concerns:

````text
Client (React)
      │
      ▼
 Controller   → Handles HTTP requests and responses
      │
      ▼
  Service     → Business logic
      │
      ▼
 Repository   → Data access (Spring Data JPA)
      │
      ▼
  Database    → PostgreSQL
````

DTOs are used to separate API contracts from JPA entities.

## Project Structure

````text
FinTrack/
├── src/
│   ├── main/
│   │   ├── java/.../
│   │   │   ├── controller/    # REST controllers
│   │   │   ├── service/       # Business logic
│   │   │   ├── repository/    # Spring Data JPA repositories
│   │   │   ├── entity/        # JPA entities
│   │   │   ├── dto/           # Request and response objects
│   │   │   ├── security/      # JWT filter and security configuration
│   │   │   └── ...
│   │   └── resources/
│   │       ├── db/migration/  # Flyway migrations
│   │       └── application.properties
│   └── test/                  # Integration tests (Testcontainers)
├── pom.xml
└── README.md
````

## Getting Started

### Prerequisites

- Java 21 (JDK)
- Maven 3.9+ (or use the included Maven Wrapper, `./mvnw`)
- Docker (runs the local PostgreSQL database)
- A [Brevo](https://www.brevo.com/) account for email delivery

### Installation

````bash
# 1. Clone the repository
git clone https://github.com/Adib-Mahfuj/FinTrack.git

# 2. Move into the project directory
cd FinTrack

# 3. Start the local PostgreSQL database
docker compose up -d

# 4. Configure the application (see the next section)
cp src/main/resources/application-local.properties.example src/main/resources/application-local.properties

# 5. Run the application with the local profile (Flyway creates the schema on first start)
SPRING_PROFILES_ACTIVE=local mvn spring-boot:run
````

The API will be available at `http://localhost:8080`.

### Build a production JAR

````bash
mvn clean package
java -jar target/*.jar
````

## Configuration

Configure the application in `src/main/resources/application.properties`, or use environment variables. Do not commit real secrets.

````properties
server.port=8080

# Database (PostgreSQL)
spring.datasource.url=${POSTGRES_URL}
spring.datasource.username=${POSTGRES_USERNAME}
spring.datasource.password=${POSTGRES_PASSWORD}

# Schema is managed by Flyway (src/main/resources/db/migration)
spring.flyway.enabled=true
spring.jpa.hibernate.ddl-auto=validate

# JWT
jwt.secret=your_long_random_secret

# Brevo (email)
brevo.api.key=your_brevo_api_key
````

| Setting | Description |
| --- | --- |
| `server.port` | Port the API listens on (default `8080`) |
| `spring.datasource.*` | Database connection details |
| `jwt.secret` | Secret key used to sign JWT tokens |
| `brevo.api.key` | API key used for sending email through Brevo |

## Database Migrations

The schema lives in `src/main/resources/db/migration` and is applied by Flyway when the application starts.
To change the schema, add a new file such as `V2__add_budget_table.sql`. Never edit a migration that has already been applied.
Hibernate runs with `ddl-auto=validate`, so the application refuses to start if the entities and the schema differ.

## Testing

The integration tests run against a real PostgreSQL 17 database started by [Testcontainers](https://testcontainers.com/). Flyway applies the same migrations as in production. No local database, environment variables or secrets are needed.

### Prerequisites

- Java 21 (JDK)
- Docker, running (Docker Desktop on Windows or macOS, Docker Engine on Linux)

### Run the tests

````bash
./mvnw test
````

On Windows use `mvnw.cmd test`. The first run downloads the `postgres:17` image, so it takes longer than later runs.

### What is covered

- **Authentication:** registration, activation, login, login rate limiting, password reset, and tokens that stop working after a password change
- **Ownership:** a user cannot read, change, delete or use another user's incomes, expenses and categories
- **Pagination:** stable paging, sorting, keyword search, totals, size limits, date range limits and database indexes, checked on PostgreSQL

### Continuous integration

GitHub Actions runners (`ubuntu-latest`) include Docker, so the tests run there without extra setup:

````yaml
- uses: actions/setup-java@v4
  with:
    distribution: temurin
    java-version: 21
- run: ./mvnw --batch-mode test
````

## API Overview

| Module | Base Path | Description |
| --- | --- | --- |
| Authentication | — | Registration, login, and account access |
| Categories | — | Create, read, and update categories |
| Income | `/incomes` | Manage income records |
| Expense | `/expenses` | Manage expense records |
| Filter | `/filter` | Filter and sort transactions |

All endpoints except the public authentication routes require a valid JWT.

## Authentication

Protected requests must include the token in the `Authorization` header:

````http
Authorization: Bearer <your_jwt_token>
````

## Frontend

The React client lives in a separate repository:
[Adib-Mahfuj/FinTrack-Frontend](https://github.com/Adib-Mahfuj/FinTrack-Frontend)

## Roadmap

- [ ] Deploy the API (live URL will be added here)
- [ ] Add a global exception handler
- [ ] Add category deletion
- [x] Add unit and integration tests
- [ ] Add API documentation with OpenAPI / Swagger

## Contributing

Contributions, issues, and feature requests are welcome.

1. Fork the repository
2. Create a feature branch: `git checkout -b feature/your-feature`
3. Make sure the tests pass: `./mvnw test`
4. Commit your changes: `git commit -m "feat: add your feature"`
5. Push the branch: `git push origin feature/your-feature`
6. Open a Pull Request

## License

Distributed under the MIT License. See [`LICENSE`](LICENSE) for details.

## Author

**Adib Mahfuj**
Junior Full-Stack Developer (React & Spring Boot)

- GitHub: [@Adib-Mahfuj](https://github.com/Adib-Mahfuj)
- LinkedIn: [Adib Mahfuj](https://www.linkedin.com/in/adib-mahfuj-669493398)
- Email: adibmahfuj.dev@gmail.com
````
````

Duita jinish ektu check kore nio:
1. Roadmap-e "unit tests" o chilo, kintu tomar testing section-e shudhu integration tests er kotha ache. Unit test na thakle item ta "Add integration tests" bole `[x]` rakhte paro.
2. Features-e je account security bullet add korsi, seta tomar tests er list theke neya, tai real feature er sathe milay dekho.