---
layout: default
title: Recover Password
parent: Use Cases
nav_order: 6
---

## Recover Password

This use case starts a password reset without revealing whether the e-mail is registered and without changing the current password.

### Normal flow

* A client sends the user's e-mail to `POST /users/recoverPassword`.
* The service rate-limits the request by IP and e-mail.
* The service always returns HTTP 204 for a well-formed address, whether or not the account exists. The response time is padded so both paths take a similar amount of time.
* If the account exists, the service stores a hashed one-time token that expires in 15 minutes and e-mails a reset link. The current password stays valid until the user sets a new one.
* The user opens `GET /users/resetPassword?token=...` and submits a new password to `POST /users/resetPassword`.
* A successful reset consumes the token, updates the password and invalidates active sessions by incrementing `sessionVersion` and revoking refresh tokens.

## HTTPS endpoints

* `/users/recoverPassword`
  * Method: POST
  * Consumes: application/x-www-form-urlencoded
  * Parameters: `email`
  * Response: HTTP 204, or HTTP 429 with `Retry-After` when the limit is exceeded

* `/users/resetPassword`
  * Method: GET
  * Query: `token`
  * Response: HTML form, or a friendly HTML error when the token is invalid

* `/users/resetPassword`
  * Method: POST
  * Consumes: application/x-www-form-urlencoded
  * Parameters: `token`, `newPassword`
  * Response: HTML success or error page

### Examples

```shell
curl -X POST \
  'http://localhost:8080/users/recoverPassword' \
  --header 'Content-Type: application/x-www-form-urlencoded' \
  --data-urlencode 'email=orion@test.com'
```

```
HTTP 204 No Content
```

## Exceptions

A malformed e-mail returns HTTP 400. An unknown e-mail still returns HTTP 204. An invalid or reused reset token returns a friendly HTML error.
