---
layout: default
title: Changelog
nav_order: 5
---

# Changelog

This site documents **Orion Users 0.0.9**.

## Unreleased

- Show the Orion logo on the e-mail confirmation pages, drop the Entrar button that opened the local playground, and tell the user to return to the web interface and close the tab
- After native-client login, show a completion page that calls VS Code and tells the user the tab can be closed
- Show the Orion logo on the native-client authorize page and post the login form to the current path so reverse-proxy prefixes keep working
- Document version 0.0.9 on the docs site and run the Netlify Jekyll build with Bundler on Ruby 3.4

## 0.0.9

- Limit failed login and 2FA attempts per account and IP, returning HTTP 429 with `Retry-After`
- Require a password or TOTP code to change 2FA settings, and bind `/users/login/2fa` to a challenge issued after the password step
- URL-encode e-mail confirmation links and show friendly HTML success and error pages
- Issue 15-minute access tokens with rotating refresh tokens, optional HttpOnly cookies, and logout revocation
- Replace password recovery with a uniform response and a one-time reset link that invalidates sessions
- Restrict CORS to an explicit origin list, hide OpenAPI in production, limit the dashboard to admins, and return generic JSON errors
- Add Authorization Code + PKCE browser login for native clients, with short-lived access tokens and refresh tokens

## 0.0.8

- Require a confirmed e-mail before issuing a JWT
- Return HTTP 403 (`Email not validated`) when the password is correct but the e-mail is still pending
- Stop issuing a session from `/users/createAuthenticate` until the e-mail is confirmed
- Add `POST /users/resendValidationEmail` with a uniform HTTP 204 response
- Include the `emailValid` claim in the JWT
- Upgrade JaCoCo to 0.8.14 so coverage reports work on Java 25

## 0.0.7

- Switch to Postgres
- Modify to support hexagonal architecture
- Create Dockerfile and docker-compose

## 0.0.6

- LoginResponseDTO as a standard response object from all endpoints
- Users Admin Console Vue App (Experimental)
- Playground Vue App (Experimental)

## 0.0.5

- Port to Kotlin
- webauthn (Experimental)

## 0.0.4

- Clean Architecture
- Updated to Quarkus 3
- Updated to Java 20 Temurin

## 0.0.3

- Creates Two Factor QrCode
- Validates Two Factor Code Login

## 0.0.2

- Creates a user
- Sends an e-mail validation
- Validates an e-mail
- Generates a sign JWT token (authentication)
- Creates a user and Generates a sign JWT token (createsAuthenticates)
- Recovers password
- Updates e-mail
- Updates password

## 0.0.1

- Initial version
