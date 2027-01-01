---
layout: default
title: Native client login
parent: Use Cases
nav_order: 3
---

## Browser login for native clients

Native clients such as the Bella VS Code extension should not collect the user's password. They open the system browser, the user signs in on Orion Users, and the client receives a short-lived access token plus a refresh token.

The flow is Authorization Code with PKCE (`S256`).

### Steps

1. The client creates a `code_verifier` (43 to 128 characters) and `code_challenge = BASE64URL(SHA256(code_verifier))`.
2. The client opens:

```
GET /oauth/authorize
  ?response_type=code
  &client_id=bella-vscode
  &redirect_uri=vscode://orion-services.bella-vscode/callback
  &code_challenge=<challenge>
  &code_challenge_method=S256
  &state=<random>
```

3. The user signs in on the HTML page, including 2FA when the account requires it. The form posts back to the same authorize path, so a reverse-proxy prefix such as `/orion-users` keeps working. The page tells the user that the tab can be closed after VS Code is called. Password managers and the browser session stay in the browser.
4. Orion Users shows a completion page, calls the registered URI with `code` and the original `state`, and tells the user that the tab can be closed.
5. The client exchanges the code:

```shell
curl -X POST 'http://localhost:8080/oauth/token' \
  --header 'Content-Type: application/x-www-form-urlencoded' \
  --data-urlencode 'grant_type=authorization_code' \
  --data-urlencode 'client_id=bella-vscode' \
  --data-urlencode 'redirect_uri=vscode://orion-services.bella-vscode/callback' \
  --data-urlencode 'code=<code>' \
  --data-urlencode 'code_verifier=<verifier>'
```

The JSON body contains `access_token`, `refresh_token`, `token_type=Bearer` and `expires_in` (900 seconds). Refresh with `grant_type=refresh_token`.

### Allowlists

* `users.oauth.client-ids` defaults to `bella-vscode`
* `users.oauth.redirect-uris` defaults to `vscode://orion-services.bella-vscode`, `http://127.0.0.1` and `http://localhost`

The authorization code is single-use and expires in 60 seconds. A wrong `code_verifier` is rejected.
