---
layout: default
title: Create and authenticate
parent: Use Cases
nav_order: 2
---

## Create and Authenticate

### Normal flow

* A client sends a name, e-mail and password.
* The service receives and validates the data. The name must be not empty,
  the e-mail must be unique and the format must be valid and,
  the password must be bigger than eight characters.
* The service encrypts the password and generates an identifier (hash) for the
  new user.
* The service creates the new user in the data repository and sends the
  validation e-mail.
* The service returns the created user with `emailValid: false` and a null
  token. A usable session is issued only after the e-mail is confirmed and
  the client logs in.

## HTTPS endpoints

* /users/createAuthenticate
  * Method: POST
  * Consumes: application/x-www-form-urlencoded
  * Produces: application/json
  * Examples:

  * Example of request:

    ```shell
       curl -X 'POST' \
            'http://localhost:8080/users/createAuthenticate' \
            -H 'accept: application/json' \
            -H 'Content-Type: application/x-www-form-urlencoded' \
            -d 'name=Orion&email=orion%40test.com&password=12345678'
    ```

  * Example of response: created user without a session token.

    ```json
       {
            "authentication": {
                "user": {
                    "hash": "7eba8ef2-426b-446a-9f05-4ab67e71383d",
                    "name": "Orion",
                    "email": "orion@test.com",
                    "emailValid": false
                },
                "token": null
            },
            "requires2FA": false,
            "message": "Email not validated"
        }
    ```

## Exceptions

In the use case layer, exceptions related with arguments will be
IllegalArgumentException. However, in the RESTful Web Service layer will be
transformed to Bad Request (HTTP 400).
