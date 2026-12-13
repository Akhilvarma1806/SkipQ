# SkipQ

Virtual queue application. Customers join a queue via link or QR code, get a token, and track their position while staff call, complete, or skip tokens.

**Live demo:** https://skip-q-psi.vercel.app

> Note: The free backend may take a minute or two to wake on first use.

## Tech Stack
- **Backend (`backend/`)**: Java 25, Spring Boot 4.2, Maven, Spring Data JPA, Spring Security (OAuth2 Resource Server, HS256 JWT, BCrypt), Flyway, PostgreSQL, Lombok (port `8083`)
- **Frontend (`frontend/`)**: React 19, Vite, `react-router-dom`, `qrcode.react`
- **CI**: GitHub Actions (`.github/workflows/ci.yml`)

## Working Features
- PostgreSQL connection with Flyway migrations (`V1__init.sql` creating `users`, `service_counter`, and `token`; `V2__unique_service_name.sql` enforcing case-insensitive unique service names; `V3__service_active.sql` adding `active` for soft deletes)
- JPA entities (`User`, `ServiceCounter`, `Token`) and Spring Data JPA repositories
- Stateless Spring Security with HS256 JWT authentication and role-based rules (`STAFF` required for staff actions, `/api/auth/register` and `/api/auth/login` are public, all other routes require authentication)
- User registration (`POST /api/auth/register`) with input validation, duplicate email rejection, BCrypt hashing, and automatic `CUSTOMER` role assignment
- User login (`POST /api/auth/login`) issuing a 1-hour HS256 JWT containing user ID and role
- Service listing (`GET /api/services`), queue joining (`POST /api/tokens` with row locking, user ID from JWT, and duplicate active-token rejection), and owner-only token status with wait estimate (`GET /api/tokens/{id}`)
- Staff queue and service management (`POST /api/services`, `PUT /api/services/{id}`, `DELETE /api/services/{id}` soft delete, `GET /api/services/{id}/queue`, `POST /api/services/{id}/call-next` using `FOR UPDATE SKIP LOCKED`, and `PATCH /api/tokens/{id}` for `SERVING -> COMPLETED | SKIPPED`)
- Mobile-friendly customer React UI (`/`, `/register`, `/login`, `/join/:serviceId`, `/token/:id`) with Vite `/api` proxy to `http://localhost:8083`, `sessionStorage` Bearer JWT, `401` return-to-page redirect, `409` duplicate-queue message, and 5-second token polling
- Staff dashboard UI (`/staff`, restricted to `STAFF`, with automatic staff redirect on login, service selector, Add/Edit/Delete service controls, Call Next / Complete / Skip actions, 5-second queue polling, and a `/join/:serviceId` QR code via `qrcode.react`)
- GitHub Actions CI pipeline for backend verification and frontend build

## Planned Features
- Live deployment (config ready in `backend/Dockerfile`, `frontend/vercel.json`, and `.github/workflows/ci.yml`; not deployed yet)

## API Endpoints
| Method | Path | Access | Description |
| --- | --- | --- | --- |
| `POST` | `/api/auth/register` | Public | Register a new `CUSTOMER` (`name`, `email`, `password`) |
| `POST` | `/api/auth/login` | Public | Authenticate (`email`, `password`) and return a 1-hour Bearer JWT |
| `GET` | `/api/services` | Authenticated | List active service counters |
| `POST` | `/api/services` | `STAFF` | Create a new service counter (`name`, `avgMinutes` `1-240`; `409` on duplicate name) |
| `PUT` | `/api/services/{id}` | `STAFF` | Update an active service's `name` and `avgMinutes` (`1-240`; `409` on duplicate name) |
| `DELETE` | `/api/services/{id}` | `STAFF` | Soft-delete a service (`409` if it has `WAITING` or `SERVING` tokens) |
| `POST` | `/api/tokens` | Authenticated | Join a service queue (`serviceId`), issuing a `WAITING` token |
| `GET` | `/api/tokens/{id}` | Owner only | View token number, status, people ahead, and estimated wait |
| `GET` | `/api/services/{id}/queue` | `STAFF` | View current `SERVING` tokens and `WAITING` count for a service |
| `POST` | `/api/services/{id}/call-next` | `STAFF` | Call the lowest-numbered `WAITING` token (`409` if one is already `SERVING`) |
| `PATCH` | `/api/tokens/{id}` | `STAFF` | Transition a `SERVING` token to `COMPLETED` or `SKIPPED` (`409` otherwise) |

## Local Setup

### Required Environment Variables
- `DB_PASSWORD` — PostgreSQL password
- `JWT_SECRET` — Secret key for HS256 JWT signing/verification (minimum 32 bytes / 256 bits)

### Optional Environment Variables (with local defaults)
- `DB_URL` — JDBC URL (defaults to `jdbc:postgresql://localhost:5432/skipq`)
- `DB_USER` — PostgreSQL username (defaults to `postgres`)
- `PORT` — HTTP server port (defaults to `8083`)

### Steps
1. **Database**: Start PostgreSQL on `localhost:5432` and create a database named `skipq`. Flyway automatically applies migrations (`V1__init.sql`, `V2__unique_service_name.sql`, `V3__service_active.sql`) on startup.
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
- **`deploy` job**: Runs only after both `backend` and `frontend` pass on pushes to `main`, calling the `RENDER_DEPLOY_HOOK` GitHub Actions secret via `curl`.

## Deployment Configuration
- **Backend (`backend/Dockerfile`, `backend/.dockerignore`)**: Multi-stage Java 25 build (`eclipse-temurin:25-jdk` → `eclipse-temurin:25-jre`) running as a non-root user.
- **Frontend (`frontend/vercel.json`)**: Rewrites `/api/:path*` to the backend URL placeholder (`https://your-backend.onrender.com/api/:path*`) and all other routes to `/index.html`. Replace the placeholder URL before deploying to Vercel.

## Testing with Postman
1. Start PostgreSQL and the backend on `http://localhost:8083`.
2. Import `postman/SkipQ.postman_collection.json` into Postman.
3. Run the requests in order (or via **Collection Runner**) against a fresh database:
   - `baseUrl` defaults to `http://localhost:8083`.
   - Dummy test users (`alice.test@example.com` and `bob.test@example.com`) are preconfigured in collection variables; staff actions (`4. Staff Actions`) expect a `STAFF` account matching `staffEmail`/`staffPassword`.
   - The login requests automatically save the returned JWTs into `authToken`, `user1Token`, `user2Token`, and `staffToken`, and `List Services` / `Join Queue` save `serviceId` and `user1TokenId` for downstream checks (`200`, `201`, `400`, `401`, `403`, `404`, `409`).
