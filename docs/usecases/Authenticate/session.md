---
layout: default
title: Session and Logout
parent: Use Cases
nav_order: 2
---

## Session, cookies and logout

Until this change, `/users/login` issued a JWT with a **3600 second** lifetime (`smallrye.jwt.new-token.lifespan=3600`) and there was no logout or revocation. A leaked token stayed valid until `exp`.

The current flow:

* The access token lasts **900 seconds** (15 minutes).
* Login also returns a rotating `refreshToken` that lasts 7 days.
* `POST /users/refresh` exchanges a refresh token for a new access token and a new refresh token. The previous refresh token is revoked.
* `POST /users/logout` revokes the refresh session and denylists the current access-token `jti`.
* Browser clients can send `session=cookie` on login. The service then sets `orion_access` and `orion_refresh` as `HttpOnly; SameSite=Lax` cookies (`Secure` in production) and a readable `orion_csrf` cookie. Mutating requests authenticated only by cookie must send `X-CSRF-Token` with the same value.

API clients such as the VS Code extension can keep sending the access token in `Authorization: Bearer` and store the refresh token outside the browser.

### HTTPS endpoints

* `/users/refresh`
  * Method: POST
  * Parameters: `refreshToken` (or the `orion_refresh` cookie)
* `/users/logout`
  * Method: POST
  * Parameters: optional `refreshToken`; the access token is read from `Authorization` or `orion_access`

### Request examples

```shell
curl -X POST 'http://localhost:8080/users/login' \
  --header 'Content-Type: application/x-www-form-urlencoded' \
  --data-urlencode 'email=orion@services.dev' \
  --data-urlencode 'password=Password@123' \
  --data-urlencode 'session=cookie' \
  -c cookies.txt

curl -X POST 'http://localhost:8080/users/refresh' \
  --header 'Content-Type: application/x-www-form-urlencoded' \
  --header 'X-Session-Mode: cookie' \
  -b cookies.txt -c cookies.txt

curl -X POST 'http://localhost:8080/users/logout' \
  -b cookies.txt \
  --header "X-CSRF-Token: $(awk '$6==\"orion_csrf\" {print $7}' cookies.txt)"
```
