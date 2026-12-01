# StreamHub

A full-stack video streaming platform — **Spring Boot 3.5 (Java 21)** backend, **React 19 + TypeScript + Vite 7** frontend, **MySQL 8 + Redis 7**, and **FFmpeg**-powered adaptive HLS transcoding.

---

## Features

| Area | Details |
|---|---|
| **Auth** | Email/password login, OTP email verification, Google & GitHub OAuth2, JWT access tokens, `HttpOnly` refresh-token cookies, role-based access (`USER` / `ADMIN`) |
| **Video** | Upload → FFmpeg multi-resolution HLS transcode (1080p / 720p / 480p / 240p) → adaptive `master.m3u8` playback with video.js, auto-generated thumbnails, HTTP range streaming |
| **Social** | Comments with one-level replies, categories, feedback, public user channels, view counts (deduplicated per user/IP for 24 hours) |
| **Admin** | Dashboard stats, user & video management, role assignment, comment moderation (hide/unhide), category management, feedback inbox |
| **Infra** | Docker Compose (MySQL, Redis, backend, nginx), Redis caching with keyset pagination, brute-force rate limiting, JWT blacklist |

---

## Tech stack

| Layer | Technology |
|---|---|
| **Backend** | Java 21, Spring Boot 3.5.7, Spring Security, Spring Data JPA, Spring Mail, JJWT, Lombok, ModelMapper |
| **Frontend** | React 19, TypeScript 5.9, Vite 7, Tailwind CSS 4, Zustand, Axios, video.js, React Router 7, react-toastify |
| **Data** | MySQL 8 (JPA/Hibernate), Redis 7 (cache, OTP, rate limiting, JWT blacklist) |
| **Media** | FFmpeg + ffprobe (HLS renditions, thumbnails) |
| **Serving** | Nginx (SPA + reverse proxy), Docker Compose |

---

## Architecture

```
Browser
  │
  ▼
Nginx (React SPA + reverse proxy, :80 / :1304)
  ├── /api/*      ──► Spring Boot :2911 ──► MySQL 8
  │                                    ├──► Redis 7
  │                                    └──► FFmpeg (HLS + thumbnails)
  ├── /oauth2/*   ──► Spring Security OAuth2 (Google / GitHub)
  └── /login/oauth2/* ──► OAuth2 callback
```

---

## Repository layout

```
StreamHub/
├── BACKEND/              Spring Boot API, FFmpeg pipeline, Maven wrapper
│   ├── src/main/java/com/neha/StreamHub/
│   │   ├── controllers/  REST endpoints
│   │   ├── services/     business logic (+ impl/)
│   │   ├── security/     JWT, OAuth2, cookies
│   │   ├── cache/        Redis caches + JWT blacklist
│   │   ├── redis/        Redis config + key generators
│   │   ├── entities/     JPA entities
│   │   ├── repositories/ Spring Data JPA
│   │   ├── dtos/         request/response DTOs
│   │   ├── specifications/ video filtering
│   │   ├── helper/       pagination + user helpers
│   │   └── exception/    global error handling
│   ├── src/main/resources/  application.yml, dev/qa/prod profiles
│   ├── Dockerfile
│   └── .env.example      local-dev environment template
├── FRONTEND/             React + TypeScript SPA
│   ├── src/
│   │   ├── config/       axios client + env helpers
│   │   ├── auth/         Zustand user/admin stores
│   │   ├── service/      typed API wrappers
│   │   ├── models/       TypeScript interfaces
│   │   ├── components/   Video, auth guards, layout, UI primitives
│   │   └── pages/        public / users / admin
│   ├── nginx.conf
│   ├── Dockerfile
│   └── README.md         frontend-specific notes
├── DOCUMENTATION/        Word/PDF report + screenshots
├── docker-compose.yml    MySQL + Redis + backend + frontend
├── .env.example          Docker Compose environment template
├── DEPLOY.md             production deployment guide
└── README.md             this file
```

---

## Prerequisites

**Docker route (recommended)**

- Docker Desktop / Docker Engine with **Compose v2**

**Local route**

- **JDK 21**
- **Maven 3.9+** (or the included `mvnw` / `mvnw.cmd`)
- **Node.js 18+** (Node 20+ recommended)
- **MySQL 8** and **Redis 7** running locally
- **FFmpeg** on `PATH`, including `ffprobe`

```bash
ffmpeg -version && ffprobe -version
```

---

## Quick start — Docker Compose

```bash
cp .env.example .env
```

Edit `.env` and set at least:

- `JWT_SECRET` — 64+ random characters (`openssl rand -base64 48`)
- `ADMIN_EMAIL` / `ADMIN_PASSWORD` — strong admin credentials
- OAuth and SMTP values if you want those features enabled
- `OTP_LOG_ENABLED=true` if you want to test registration without SMTP (the OTP is printed in the backend logs)

Then start everything:

```bash
docker compose up -d --build
docker compose ps
docker compose logs -f backend
```

| Service | URL |
|---|---|
| Frontend (nginx) | http://localhost · http://localhost:1304 |
| Backend API | http://localhost:2911/api/v1 |
| Health check | http://localhost:2911/api/v1/health |
| Swagger UI (dev/qa only) | http://localhost:2911/swagger-ui.html |
| MySQL (host) | localhost:3307 |
| Redis (host) | localhost:6379 |

The default Compose profile is **dev**. For a production deployment, read **[DEPLOY.md](DEPLOY.md)** first.

---

## Local development

### 1. Start MySQL + Redis

Use Docker for just the infrastructure:

```bash
docker compose up -d mysql redis
```

Then point the backend at the **host** ports:

- MySQL: `jdbc:mysql://localhost:3307/streamhubdb`
- Redis: password `streamhub_redis_pass`

Or use your own local MySQL (3306) and Redis (6379, no password) with the defaults in `BACKEND/.env.example`.

### 2. Backend

```bash
cd BACKEND
cp .env.example .env      # reference values — edit as needed
./mvnw spring-boot:run    # Windows: mvnw.cmd spring-boot:run
```

> Spring Boot does **not** auto-read `.env` files. Export the variables in your shell or IDE run configuration, or use Docker Compose. On Git Bash: `set -a; source .env; set +a`.

Runs on **http://localhost:2911** with the `dev` profile. Hibernate `ddl-auto: update` creates the schema on first boot. Roles and the default admin are seeded automatically.

### 3. Frontend

```bash
cd FRONTEND
cp .env.example .env      # VITE_API_BASE_URL=http://localhost:2911/api/v1
npm install
npm run dev
```

Runs on **http://localhost:1304**. Vite is configured to proxy `/api`, `/oauth2`, and `/login/oauth2` when `VITE_API_BASE_URL` is relative; with the example absolute URL, requests go straight to the backend (CORS handles it).

---

## Environment variables

### Root `.env` (Docker Compose)

| Variable | Default | Notes |
|---|---|---|
| `DB_NAME` / `DB_PASSWORD` | `streamhubdb` / `root` | MySQL database |
| `REDIS_PASSWORD` | `streamhub_redis_pass` | Redis auth |
| `JWT_SECRET` | *placeholder* | **64+ random chars** — required in production |
| `JWT_ACCESS_TTL_SECONDS` | `300` | Access token lifetime (5 min) |
| `JWT_REFRESH_TTL_SECONDS` | `86400` | Refresh token lifetime |
| `ADMIN_EMAIL` / `ADMIN_PASSWORD` | `admin@gmail.com` / — | Blank password → random password generated and logged |
| `ADMIN_SEED_ENABLED` | `true` | `false` disables default admin creation |
| `SPRING_PROFILES_ACTIVE` | `dev` | Use `prod` for production |
| `DDL_AUTO` | `validate` | First production deploy: `update`, then back to `validate` |
| `FRONT_END_URL` | `http://localhost` | CORS origin — exact match, no trailing slash |
| `GOOGLE_*` / `GITHUB_*` | — | OAuth2 credentials |
| `MAIL_*` | — | SMTP settings for OTP emails |
| `OTP_LOG_ENABLED` | `false` | Dev only: logs the real OTP instead of sending email |
| `RATE_LIMIT_*` | see `.env.example` | Brute-force protection |

### `BACKEND/.env` (local dev)

Same values plus `DB_URL`, `DB_USERNAME`, `REDIS_HOST`, `REDIS_PORT`, `VIDEO_STORAGE_PATH`, and `HLS_STORAGE_PATH`. See **[BACKEND/.env.example](BACKEND/.env.example)**.

### `FRONTEND/.env`

| Variable | Example | Notes |
|---|---|---|
| `VITE_API_BASE_URL` | `http://localhost:2911/api/v1` | Primary API base. Docker uses `/api/v1` (relative — nginx proxies it) |
| `VITE_BACKEND_URL` | `http://localhost:2911` | Optional override; derived from `VITE_API_BASE_URL` when unset |

> Only `VITE_`-prefixed variables are exposed to the browser. Never put a secret in `FRONTEND/.env`.

---

## Admin account

- Seeded on startup when `ADMIN_SEED_ENABLED=true`.
- Login at **`/admin-login`**.
- Password policy: **8+ characters**, at least **1 letter**, **1 digit**, and **1 special character**.
- If `ADMIN_PASSWORD` is blank, the app generates a random password and prints it in the backend logs.

---

## API overview

Base path: **`/api/v1`**. Protected endpoints expect `Authorization: Bearer <accessToken>`; the refresh token lives in an `HttpOnly` cookie.

```
Auth
  POST   /auth/register                 POST   /auth/verify-otp
  POST   /auth/resend-otp               POST   /auth/cancel-registration
  POST   /auth/login                    POST   /auth/refresh
  POST   /auth/logout                   GET    /auth/me
  POST   /auth/admin/login              POST   /auth/admin/refresh
  POST   /auth/admin/logout

Videos
  GET    /videos                        GET    /videos/{id}
  POST   /videos                        PUT    /videos/{id}
  DELETE /videos/{id}                   GET    /videos/my-videos
  GET    /videos/user/{userId}          POST   /videos/{id}/view
  GET    /videos/{id}/master.m3u8       GET    /videos/{id}/thumbnail.jpg
  GET    /videos/{id}/{res}/playlist.m3u8
  GET    /videos/{id}/{res}/{segment}.ts
  GET    /videos/stream/{id}            GET    /videos/stream/range/{id}

Comments & categories
  GET    /videos/{id}/comments          POST   /videos/{id}/comments
  DELETE /comments/{id}                 GET    /categories
  PATCH  /admin/comments/{id}/hide      PATCH  /admin/comments/{id}/unhide

Feedback
  POST   /feedback                      GET    /admin/feedbacks
  DELETE /admin/feedbacks/{id}

Users
  GET    /users                         GET    /users/{id}
  GET    /users/email/{email}           PUT    /users/{id}
  DELETE /users/{id}

Admin
  GET    /admin/dashboard               GET    /admin/users
  GET    /admin/videos                  DELETE /admin/videos/{id}
  GET    /admin/comments                DELETE /admin/comments/{id}
  POST   /admin/users/{id}/assign-admin
  DELETE /admin/users/{id}/remove-admin
  POST   /admin/categories              PUT    /admin/categories/{id}
  DELETE /admin/categories/{id}         GET    /admin/categories/stats

Health & dev tools
  GET    /health                        GET    /dev/mail-test?email=...
```

Swagger UI is available only in the **dev** and **qa** profiles.

---

## Video pipeline

1. Upload is validated (extension, size, content type).
2. `ffprobe` reads the source dimensions and duration.
3. FFmpeg produces HLS renditions for the configured resolutions (default `1080p,720p,480p,240p`).
4. A `master.m3u8` playlist and `thumbnail.jpg` are generated.
5. video.js plays the adaptive stream; a view is recorded once per user/IP in a 24-hour window.

Uploaded files and HLS output are stored in the Docker volumes `backend-videos` and `backend-hls`.

---

## Documentation

| File | Contents |
|---|---|
| [`DOCUMENTATION/WORD/FINAL DOCUMENTATION.docx`](DOCUMENTATION/WORD/FINAL%20DOCUMENTATION.docx) | Full project report (Word) |
| [`DOCUMENTATION/PDF/FINAL DOCUMENTATION-StreamHub.pdf`](DOCUMENTATION/PDF/FINAL%20DOCUMENTATION-StreamHub.pdf) | Full project report (PDF) |
| [`DOCUMENTATION/WORD/FIRST PAGE.docx`](DOCUMENTATION/WORD/FIRST%20PAGE.docx) / [`PDF`](DOCUMENTATION/PDF/FIRST%20PAGE.pdf) | Report first page |
| `DOCUMENTATION/IMAGES/` | Input, output, testing, and verification screenshots |
| [`DEPLOY.md`](DEPLOY.md) | Production deployment guide |
| [`FRONTEND/README.md`](FRONTEND/README.md) | Frontend-specific notes |

---

## Build & checks

```bash
# Backend — compile + package (tests skipped)
cd BACKEND && ./mvnw -DskipTests package

# Frontend — type-check + production build
cd FRONTEND && npm run build

# Frontend — lint
cd FRONTEND && npm run lint
```

Both the backend package and the frontend production build complete successfully as of the last check.

---

## Security notes

- **Never commit `.env`.** It is gitignored at the root and in both subprojects.
- Change `JWT_SECRET`, `ADMIN_PASSWORD`, MySQL, and Redis passwords before any real deployment.
- Production requires **HTTPS** with `JWT_COOKIE_SECURE=true`; otherwise the refresh cookie will not be stored.
- OTPs are always random — there is no fixed/universal code. `OTP_LOG_ENABLED` is for development only.
- Rate limits: 5 failed logins per 15 minutes, 5 OTP attempts, 3 OTP resends per hour.
- CORS accepts only the exact origin in `FRONT_END_URL`; wildcards are rejected.
- Swagger and dev tools are disabled in the `prod` profile.
- If a real `.env` was ever shared or uploaded anywhere, rotate the OAuth, SMTP, JWT, and admin credentials.

---

## Troubleshooting

| Problem | Likely cause | Fix |
|---|---|---|
| App fails to start | `JWT_SECRET` missing/short in prod | Set a 64+ character secret |
| App fails to start | `ADMIN_PASSWORD` policy failure | 8+ chars with letter, digit, symbol — or leave blank |
| `Schema-validation failed` | Empty database in prod profile | Set `DDL_AUTO=update` for the first deploy, then `validate` |
| Login immediately logs out | `JWT_COOKIE_SECURE=true` over HTTP | Use HTTPS or set `JWT_COOKIE_SECURE=false` locally |
| CORS error in browser | `FRONT_END_URL` mismatch | Use the exact origin, no trailing slash |
| OAuth `redirect_uri_mismatch` | Provider callback URL outdated | Set `.../login/oauth2/code/google` or `/github` |
| OTP email not received | SMTP/Gmail app password issue | Check `MAIL_*`; use a Gmail App Password |
| Video upload 504 | Reverse-proxy timeout | `nginx.conf` already uses 600s — rebuild the frontend image |
| Backend cannot reach MySQL | Port confusion | Docker exposes MySQL on **3307**; containers use `mysql:3306` |
| Redis auth errors | Password mismatch | Use `REDIS_PASSWORD` consistently, or leave blank for a local no-auth Redis |
| Upload fails with FFmpeg error | FFmpeg/ffprobe missing | Install FFmpeg and ensure both binaries are on `PATH` |

---

## License

No license file is currently included. Add one before distributing the project publicly.
