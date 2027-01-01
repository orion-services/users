---
layout: default
title: Resend Validation Email
parent: Use Cases
nav_order: 5
---

## Resend Validation Email

This use case resends the e-mail confirmation link for an account whose e-mail is still pending. The response does not reveal whether the account exists or is already confirmed.

### Normal flow

* A client sends the user's e-mail.
* The service validates the e-mail format.
* If the account exists and `emailValid` is `false`, the service generates a new validation code, invalidating the previous link, and sends a new confirmation e-mail.
* If the account does not exist, or the e-mail is already confirmed, the service does not send a message.
* The service returns HTTP 204 (No Content) in all of those cases.

## HTTPS endpoints

* /users/resendValidationEmail
  * Method: POST
  * Consumes: application/x-www-form-urlencoded
  * Produces: text/plain

### Request Example

```shell
curl -X POST \
  'http://localhost:8080/users/resendValidationEmail' \
  --header 'Content-Type: application/x-www-form-urlencoded' \
  --data-urlencode 'email=orion@test.com'
```

### Response Example

```
HTTP 204 No Content
```

## Exceptions

RESTful Web Service layer will return HTTP 400 (Bad Request) if the e-mail is missing or the format is invalid.

A well-formed e-mail always returns HTTP 204, including when the account does not exist or is already confirmed. The validation e-mail is sent only for a pending account.
