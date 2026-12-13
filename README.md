# SkipQ

Virtual queue application. Customers join a queue via link or QR code, get a token, and track their position while staff call, complete, or skip tokens.

## Tech Stack
- **Backend (`backend/`)**: Java 25, Spring Boot 4.2, Maven, Spring Data JPA, Spring Security (OAuth2 Resource Server, HS256 JWT, BCrypt), Flyway, PostgreSQL, Lombok (port `8083`)
- **Frontend (`frontend/`)**: React 19, Vite, `react-router-dom`, `qrcode.react`
- **CI**: GitHub Actions (`.github/workflows/ci.yml`)

## Working Features
- PostgreSQL connection with Flyway migration (`V1__init.sql`) creating `users`, `service_counter`, and `token` tables (seeded with `General Consultation` and `Billing` counters)
- JPA entities (`User`, `ServiceCounter`, `Token`) and Spring Data JPA repositories
- Stateless Spring Security with HS256 JWT authentication and role-based rules (`/api/staff/**` requires `STAFF`, `/api/auth/register` and `/api/auth/login` are public, all other routes require authentication)
- User registration (`POST /api/auth/register`) with input validation, duplicate email rejection, BCrypt hashing, and automatic `CUSTOMER` role assignment
- User login (`POST /api/auth/login`) issuing a 1-hour HS256 JWT containing user ID and role
- GitHub Actions CI pipeline for backend verification and frontend build

## Planned Features
- Join queue and token status
- Staff dashboard
- Polling and QR code
- Deployment

## API Endpoints
| Method | Path | Access | Description |
| --- | --- | --- | --- |
| `POST` | `/api/auth/register` | Public | Register a new `CUSTOMER` (`name`, `email`, `password`) |
| `POST` | `/api/auth/login` | Public | Authenticate (`email`, `password`) and return a 1-hour Bearer JWT |

## Local Setup

### Required Environment Variables
- `DB_PASSWORD` — PostgreSQL password for the `postgres` user
- `JWT_SECRET` — Secret key for HS256 JWT signing/verification (minimum 32 bytes / 256 bits)

### Steps
1. **Database**: Start PostgreSQL on `localhost:5432` and create a database named `skipq`. Flyway automatically applies `backend/src/main/resources/db/migration/V1__init.sql` on startup.
2. **Backend**: Export `DB_PASSWORD` and `JWT_SECRET`, then run from `backend/`:
   ```bash
   ./mvnw spring-boot:run
   ```
   The API starts on `http://localhost:8083`.
3. **Frontend**: Run from `frontend/`:
   ```bash
   npm install
   npm run dev
   ```

## CI Pipeline
Defined in `.github/workflows/ci.yml` and triggered on pushes to `main` and pull requests:
- **`backend` job**: Spins up a `postgres:18` service container (`skipq` database), injects test `DB_PASSWORD` and `JWT_SECRET` environment variables, sets up Temurin Java 25 with Maven cache, and runs `./mvnw -B verify` in `backend/`.
- **`frontend` job**: Sets up Node.js (`lts/*`) and runs `npm ci && npm run build` in `frontend/`.

## Testing with Postman
1. Start PostgreSQL and the backend on `http://localhost:8083`.
2. Import `postman/SkipQ.postman_collection.json` into Postman.
3. Run the requests in order (or via **Collection Runner**) against a fresh database:
   - `baseUrl` defaults to `http://localhost:8083`.
   - Dummy test users (`alice.test@example.com` and `bob.test@example.com`) are preconfigured in collection variables.
   - The login requests automatically save the returned JWTs into `authToken`, `user1Token`, and `user2Token`, and `List Services` / `Join Queue` save `serviceId` and `user1TokenId` for downstream checks (`200`, `201`, `400`, `401`, `403`, `404`, `409`).
