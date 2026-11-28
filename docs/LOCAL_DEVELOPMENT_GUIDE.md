# CampusCore local development

This workflow runs PostgreSQL in Docker and all six Spring Boot applications and the Vite frontend as local processes. The backend Docker deployment remains available through the `docker-deploy` Compose profile.

## Java 21

The repository's six Maven projects target Java 21 and use Spring Boot 3.4.0 with Spring Cloud 2024.0.0. On this Apple Silicon Homebrew setup, select:

`/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home`

In a terminal, select Java 21 for the current shell (this does not change the system default):

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
java -version
mvn -version
```

Both commands should report Java 21. In IntelliJ IDEA, set **Project Structure → Project SDK** to JDK 21 and language level 21. Under **Settings → Build, Execution, Deployment → Build Tools → Maven**, set both **Importer JDK** and **Runner JRE** to JDK 21. Import each service's `pom.xml` as a Maven project; there is no root Maven reactor project.

## PostgreSQL only in Docker

The Compose service `postgres` publishes `127.0.0.1:5432:5432`. It keeps the named `postgres_data` volume, the read-only initialization script, and its health check. The application services and reverse proxy are in the `docker-deploy` profile.

Start only PostgreSQL:

```sh
docker compose up -d postgres
docker compose ps
docker compose exec postgres sh -c 'pg_isready -U "$POSTGRES_USER" -d studentdb'
```

Do not use `docker compose down -v`, delete the named volume, or edit/re-run initialization scripts against an existing data directory. The Postgres image runs initialization scripts only when creating a new database data directory. This guide does not reset or migrate existing data.

Verify from macOS (psql prompts for the password if it is not otherwise configured):

```sh
psql -h localhost -p 5432 -U your_existing_postgres_role -d postgres -c '\l'
```

Confirm these databases are present: `studentdb`, `facultydb`, `Attendencedb`, and `Resultdb`. If the current cluster uses a different existing database role/password, use those values; do not recreate the volume to make the sample defaults work. The database password passed to each Spring service must match the role that owns or can access its database.

## Local environment values

Copy `backend.local.env.example` to the ignored `backend.local.env` and fill it with the existing local database credentials, one shared local `JWT_SECRET`, and the existing Faculty `MFA_ENCRYPTION_KEY`. Do not commit either local file. Do not rotate the MFA key if the database already contains encrypted faculty TOTP seeds. The example is a template and is not automatically loaded by IntelliJ.

Set these values in each IntelliJ run configuration's **Environment variables** field (or your approved local environment-file plugin):

- All six applications: `SPRING_PROFILES_ACTIVE=dev` and `EUREKA_URL=http://localhost:8761/eureka/`. Student, Faculty, Attendance, Results, and Gateway also use the same `JWT_SECRET`; Eureka does not need a JWT secret.
- Student: `STUDENT_DATABASE_URL=jdbc:postgresql://localhost:5432/studentdb`, `STUDENT_DATABASE_USERNAME`, `STUDENT_DATABASE_PASSWORD`.
- Faculty: `FACULTY_DATABASE_URL=jdbc:postgresql://localhost:5432/facultydb`, `FACULTY_DATABASE_USERNAME`, `FACULTY_DATABASE_PASSWORD`, and the existing `MFA_ENCRYPTION_KEY`.
- Attendance: `ATTENDANCE_DATABASE_URL=jdbc:postgresql://localhost:5432/Attendencedb`, `ATTENDANCE_DATABASE_USERNAME`, `ATTENDANCE_DATABASE_PASSWORD`.
- Results: `RESULT_DATABASE_URL=jdbc:postgresql://localhost:5432/Resultdb`, `RESULT_DATABASE_USERNAME`, `RESULT_DATABASE_PASSWORD`.
- Gateway: `FRONTEND_ORIGIN=http://localhost:5173`.

The four DB URLs above are also the development defaults. Credentials are supplied through the existing service-specific environment variables; never put real passwords in tracked configuration or shared run configuration files. Development profile defaults provide only a local-only JWT fallback, but explicitly supplying the shared local `JWT_SECRET` to those five JWT services keeps issued and validated tokens aligned.

The local profile binds services to `127.0.0.1` and advertises `localhost` through Eureka. Eureka itself does not register as a client. The production profiles and their secret validation are unchanged.

## IntelliJ run configurations and startup order

Create six **Spring Boot** run configurations (or Application configurations with the same main class and module classpath). Set the JRE to **Project SDK (21)**, the active profile to `dev`, and the service-specific variables above. Keep configurations containing secrets local/private; do not share them in source control.

| Order | Maven module | Main class | Port |
|---:|---|---|---:|
| 1 | `EurekaServer` | `com.klef.soa.sdp.EurekaServerApplication` | 8761 |
| 2 | `FacultyService` | `com.klef.soa.faculty.FacultyServiceApplication` | 8085 |
| 3 | `Studentinformation` | `com.klef.soa.sdp.StudentinformationApplication` | 8082 |
| 4 | `Attendenceservice` | `com.klef.soa.sdp.AttendenceserviceApplication` | 8083 |
| 5 | `Resultservice` | `com.klef.soa.sdp.ResultserviceApplication` | 8084 |
| 6 | `ApiGateway` | `com.klef.soa.sdp.ApiGatewayApplication` | 8080 |

Start Postgres and wait for `pg_isready`, then start Eureka and wait for `http://localhost:8761/actuator/health` to return `UP`. Start the data services and confirm their health endpoints and Eureka registrations before starting the Gateway. Feign calls use Eureka service IDs, so allow the registry to settle before trying cross-service operations. Run the frontend after the Gateway is healthy.

## Frontend

```sh
cd FRONTEND
npm ci
npm run dev
```

Vite binds to `127.0.0.1:5173` and requires that port to be free. The API client uses `/api`; Vite proxies `/api` to `VITE_API_GATEWAY_URL`, which defaults to `http://localhost:8080`. To override it locally, set `VITE_API_GATEWAY_URL` in `FRONTEND/.env.local`. Do not place backend secrets in any `VITE_*` variable: Vite embeds those values in browser assets. With the `dev` profile, Gateway CORS allows only the two loopback origins `http://127.0.0.1:5173` and `http://localhost:5173`. Outside local development, set `FRONTEND_ORIGIN` to the single intended frontend origin.

## Local checks

With Java 21 selected, run each backend test suite from its module directory:

```sh
(cd Studentinformation && ./mvnw test)
(cd FacultyService && mvn test)
(cd Attendenceservice && ./mvnw test)
(cd Resultservice && ./mvnw test)
(cd ApiGateway && ./mvnw test)
(cd EurekaServer && ./mvnw test)
```

FacultyService has no Maven wrapper, so it uses the installed Maven. From `FRONTEND`, run `npm test -- --reporter=dot` and `npm run build`.

Runtime probes, after starting services:

```sh
curl -fsS http://localhost:8761/actuator/health
curl -fsS http://localhost:8085/actuator/health
curl -fsS http://localhost:8082/actuator/health
curl -fsS http://localhost:8083/actuator/health
curl -fsS http://localhost:8084/actuator/health
curl -fsS http://localhost:8080/actuator/health
curl -fsS http://localhost:8761/eureka/apps
```

Open the Eureka dashboard at `http://localhost:8761`. Health endpoints intentionally return status without component details. API/UI authentication and CRUD checks should use the existing login flows and authorized test accounts; do not weaken service or gateway authorization for smoke tests.

## Switch to the Docker application stack

Default Compose startup is limited to PostgreSQL. To run the full Docker application deployment (including its Nginx frontend proxy), opt in explicitly:

```sh
docker compose --profile docker-deploy up -d --build
docker compose --profile docker-deploy ps
```

For direct Spring Boot development, use only `docker compose up -d postgres` and start the six Java applications from IntelliJ. Stop the local database with `docker compose stop postgres`; do not remove volumes. When using the Docker application profile, its services use container DNS names and production profile settings, so do not reuse local IntelliJ host overrides for those containers.

## Common issues

- **Java version mismatch:** re-check IntelliJ Project SDK, Maven Importer JDK, Maven Runner JRE, and `JAVA_HOME`; Maven output must say Java 21.
- **Postgres connection refused:** ensure Docker Desktop is running, `docker compose up -d postgres` completed, the port is free, and `pg_isready -h localhost -p 5432` succeeds.
- **Password authentication failed/database missing:** inspect the existing Compose `.env` and database roles locally without sharing secrets; use matching values. A changed `POSTGRES_USER` or password does not rewrite credentials inside an initialized data volume.
- **Service not in Eureka:** verify Eureka health, the local `dev` profile, `EUREKA_URL`, and the service's port. In local mode the registered hostname should be `localhost`.
- **Gateway reports no instance:** wait for the service registration lease to appear, then confirm its exact service ID in Eureka. Gateway routes and Feign clients depend on Eureka.
- **401 or 403:** verify that all services and Gateway use the same local `JWT_SECRET`, that the token is current, and that the account has the required role. Do not bypass JWT filters.
- **Faculty MFA decryption/verification failure:** ensure the exact existing `MFA_ENCRYPTION_KEY` is configured. Do not rotate it without a data migration and account recovery plan.
- **Browser CORS failure:** use `http://localhost:5173` and keep Gateway `FRONTEND_ORIGIN` set to that exact origin.
- **Vite reports port in use:** stop the other process on 5173; strict port mode prevents silently switching origins.
