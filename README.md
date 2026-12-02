<div align="center">
# FinTrack — Backend API

**RESTful API for a personal finance management application.**
Secure authentication, income and expense tracking, category management, advanced filtering, Excel export, data export and account deletion, and email notifications.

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
- [Account, Privacy and Data](#account-privacy-and-data)
- [Authentication](#authentication)
- [Frontend](#frontend)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [License](#license)
- [Author](#author)
---

## Overview

FinTrack Backend is a Spring Boot REST API that powers the FinTrack personal finance manager. It handles user authentication, transaction management, category management, filtering, spreadsheet export, user data export, account deletion, and scheduled email reminders. The service is stateless and secured with JWT.

## Features

- **JWT authentication** — Stateless, token-based security with Spring Security
- **Account security** — Registration with activation, login rate limiting, password reset, and tokens that are invalidated after a password change
- **Income management** — Full CRUD for income records
- **Expense management** — Full CRUD for expense records
- **Category management** — Income and expense categories with duplicate-name validation
- **Advanced filtering** — Filter by type, date range, keyword, and sort order, with stable pagination and totals
- **Excel export** — Download transactions as an `.xlsx` file
- **Personal data export** — Download all of your data as a ZIP (JSON and CSV)
- **Account deletion** — Delete your account and all its data after confirming your password
- **Automatic cleanup** — Accounts that are never activated are removed after 30 days
- **Terms consent** — Accepted terms and their version are stored at sign-up
- **Email delivery** — Transactional emails and daily reminders through Brevo
- **Profile support** — User profile data with photo URL storage and optional Cloudinary cleanup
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
| Image storage | Cloudinary (optional, for profile photo deletion) |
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
- A [Cloudinary](https://cloudinary.com/) account (optional, only needed to delete profile photos together with the account)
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
 
# Cleanup of accounts that were never activated
app.cleanup.unactivated-days=30
````

| Setting | Description |
| --- | --- |
| `server.port` | Port the API listens on (default `8080`) |
| `spring.datasource.*` | Database connection details |
| `jwt.secret` | Secret key used to sign JWT tokens |
| `brevo.api.key` | API key used for sending email through Brevo |
| `app.cleanup.unactivated-days` | Days before an unactivated account is deleted automatically (default `30`) |
| `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | Optional. When set, the profile photo is deleted from Cloudinary together with the account. Without them the photo is left in place. |

## Database Migrations

The schema lives in `src/main/resources/db/migration` and is applied by Flyway when the application starts.
To change the schema, add a new file such as `V4__add_budget_table.sql`. Never edit a migration that has already been applied.
Hibernate runs with `ddl-auto=validate`, so the application refuses to start if the entities and the schema differ.

Migration `V3` adds the terms consent fields (accepted time and terms version).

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
| Profile | `/profile` | Data export and account deletion |
| Warmup | `/warmup` | Public endpoint that wakes the server and database |

All endpoints except the public authentication routes and `/warmup` require a valid JWT.

## Account, Privacy and Data

| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/profile/export` | Downloads the signed-in user's data as a ZIP (`fintrack-data.json`, `incomes.csv`, `expenses.csv`). Limited to 5 per hour. |
| `POST` | `/profile/delete` | Deletes the account and all its data after the password is confirmed (`{"password": "..."}`). Returns `204`. |
| `GET` | `/warmup` | Public. Wakes the server and the database; changes no data. |

- **Deletion** runs in one transaction. Tokens of a deleted account stop working at once, and wrong passwords are rate limited (5 per 15 minutes).
- **Export** never includes the password hash or any token, and reads rows in batches, so large accounts stay light on memory.
- **Unactivated accounts** are deleted automatically after 30 days (`app.cleanup.unactivated-days`).
- **Consent**: sign-up can send `acceptedTerms` and `termsVersion`; the time and version are stored (migration `V3`).
- **Profile photo**: set `CLOUDINARY_API_KEY` and `CLOUDINARY_API_SECRET` to delete the photo from Cloudinary together with the account. Without them the photo is left in place.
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
- [x] Add personal data export and account deletion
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
 