# KILLUA API

Consent-first API foundation for the KILLUA device dashboard.

## Required environment
Set `DATABASE_URL`, `JWT_SECRET` (32+ characters), `CORS_ORIGIN`, and optionally `PORT`. Never commit real credentials.

## Database
Run `schema.sql` against a PostgreSQL database before starting the service.

## Local run
```sh
cd server
cp .env.example .env
npm install
npm start
```

Health check: `GET /health`.

## Current scope
Includes account registration/login, short-lived pairing codes, owner approval, explicit device-consent gate for sessions, session termination, device list, and authenticated heartbeat WebSocket. It does not remotely view screens, activate sensors, or run commands. Those require a separately reviewed Android client with a visible consent screen and persistent foreground notification.
