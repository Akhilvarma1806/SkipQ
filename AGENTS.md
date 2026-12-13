# SkipQ

## About
Virtual queue app. Customers join a queue (by link or QR code),
get a token and see their position. Staff call, complete or skip tokens.

## Stack
- backend/: Java 25, Spring Boot 4.2, Maven, Spring Data JPA,
  Spring Security, Flyway, PostgreSQL. Package: com.akhil.skipq
- frontend/: React with Vite, react-router-dom, qrcode.react
- Backend port: 8083
- CI/CD: GitHub Actions (not set up yet)

## Rules
- Make one small change at a time. Show the plan first.
- Explain the code you add.
- Never write passwords or secrets into files. Use environment variables.
- Database changes go in new Flyway files. Never edit V1__init.sql.
- Don't change files outside the current task.
- After each completed feature, update README.md (features, APIs,
  setup steps) and Progress in AGENTS.md. Only document what already
  works. Never include real passwords or secrets.

## Progress
- [x] Frontend and backend created and pushed to GitHub
- [x] PostgreSQL connected, V1__init.sql applied
- [x] Temporary SecurityConfig
- [x] Entities and repositories
- [x] Register, login and JWT
- [x] CI pipeline
- [x] Join queue and token status
- [ ] Staff dashboard (backend staff APIs done; UI pending)
- [ ] Polling and QR code (5s token polling done; QR code pending)
- [ ] Deployment