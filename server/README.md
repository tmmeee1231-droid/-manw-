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

## Per-device password foundation

The schema also creates `device_credentials`: one credential record per device,
with a password hash, failed-attempt counter, optional lockout timestamp, and
password-change timestamp. The foreign key removes the credential when its
device is deleted.

This is storage preparation only. Password setup and verification are not active
until the Android client can establish the device's identity and the API adds
consent-checked enrollment and rate-limited verification endpoints. Do not send
plaintext passwords to the dashboard, put them in frontend files, or store them
in browser storage.

Important: this schema belongs to the standalone PostgreSQL backend configured
with `DATABASE_URL`. It is not a migration for the separate Supabase schema
currently in use. Do not paste it into Supabase SQL Editor as-is.
