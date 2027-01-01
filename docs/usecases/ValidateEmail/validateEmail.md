---
layout: default
title: Validate Email
parent: Use Cases
nav_order: 4
---

## Validate Email

This use case is responsible for validating a user's email address using a validation code sent to the user's email. The endpoint verifies the code and marks the email as validated in the system.

### Normal flow

* A client sends the validation code and e-mail as query parameters.
* The service validates the input data and verifies if the user exists in the system.
* The service checks if the validation code matches the code sent to the user's email.
* If the validation code is correct and the user exists, the service marks the email as validated (`emailValid` set to `true`).
* The service returns a friendly HTML page in Portuguese confirming the e-mail, with the Orion logo. Registration comes from the web interface, so the page tells the user to return there and that the tab can be closed.
* Query parameters in the confirmation link are URL-encoded, including e-mails that contain `+`.
* An optional `returnUrl` is accepted for compatibility with existing confirmation links and is ignored by the page.

## HTTPS endpoints

* /users/validateEmail
  * Method: GET
  * Consumes: text/plain
  * Produces: text/html

### Request Example

```shell
curl -X GET \
  'http://localhost:8080/users/validateEmail?code=d32c2a8e-ea4b-4260-b4d7-b3e62d8488e1&email=orion%40test.com' \
  --header 'Accept: text/html'
```

### Response Example

When the email is successfully validated, the response is an HTML page (HTTP 200, `text/html`) with the Orion logo and a confirmation message. Invalid or expired links return HTTP 400 with a friendly HTML error page, not a raw violation payload.

## Exceptions

RESTful Web Service layer will return a HTTP 400 (Bad Request) if:
- The email format is invalid
- The email parameter is missing
- The code parameter is missing
- The validation code is incorrect or expired
- The user does not exist in the system
- The email has already been validated

In the use case layer, exceptions related with arguments will be `IllegalArgumentException`. However, in the RESTful Web Service layer these will be transformed to Bad Request (HTTP 400).
