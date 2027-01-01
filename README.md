
# Orion users

[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=orion-services_users&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=orion-services_users)

Orion users is a small identity service intended for those who want to start a
prototype or project without the need to implement basic features like
managing and authenticating users.

Unlike feature-rich identity services like [keycloak](https://www.keycloak.org),
Orion Users is intended to provide a small and generic set of features that
developers can extends and customize freely.

Orion Users is written in [Java/Quarkus](https://quarkus.io) through [reactive
programming](https://quarkus.io/guides/getting-started-reactive) and prepared to
run with [native compilation](https://quarkus.io/guides/building-native-image),
in other words, it is a code developed to run in cloud services with high
availability, low memory consumption (high density in clusters) and low
throughput.

This project uses Quarkus, the Supersonic Subatomic Java Framework.

If you want to learn more about Quarkus, please visit its website: https://quarkus.io/ .

## Running the application in dev mode

You can run your application in dev mode that enables live coding using:
```shell script
./mvnw compile quarkus:dev
```

> **_NOTE:_**  Quarkus now ships with a Dev UI, which is available in dev mode only at http://localhost:8080/q/dev/.

For comprehensive instructions on running the service in development, production with containers (JVM and native compilation), configuration, and troubleshooting, see the [Running the Service Documentation](docs/running/Running.md).

## Playground

The project includes a Vue 3 playground application that provides a user interface for testing and experimenting with all features of the Orion Users service.

**Access the playground**: After starting the application, navigate to `http://localhost:8080/test`

The playground includes:
- User registration and login
- Social authentication (Google)
- Two-factor authentication (2FA)
- WebAuthn (biometric/security key authentication)
- Password recovery
- User profile management

For detailed information about the playground, including how to run it in development and production modes, social login configuration, and user guide, see the [Playground Documentation](docs/playground/Playground.md).

## Admin dashboard

The project includes a Vue 3 admin application built with Vuetify that provides an administrative interface for managing users in the Orion Users service.

**Access the admin UI**: After starting the application, navigate to `http://localhost:8080/dashboard`

**Authentication**: The admin UI requires authentication with a JWT token that includes the `admin` role. Only users with admin privileges can access this interface.

The admin dashboard includes:
- User authentication with admin role verification
- User listing with filters and search functionality
- User detail view with complete user information
- User creation (create new users)
- User editing (update email and password)
- User deletion (delete users with confirmation)

For detailed information about the admin UI, including development setup and features, see the [Admin README](src/main/resources/META-INF/resources/admin/README.md).

## Packaging and running the application

The application can be packaged using:
```shell script
./mvnw package
```
It produces the `quarkus-run.jar` file in the `target/quarkus-app/` directory.
Be aware that it's not an _über-jar_ as the dependencies are copied into the `target/quarkus-app/lib/` directory.

The application is now runnable using `java -jar target/quarkus-app/quarkus-run.jar`.

If you want to build an _über-jar_, execute the following command:
```shell script
./mvnw package -Dquarkus.package.type=uber-jar
```

The application, packaged as an _über-jar_, is now runnable using `java -jar target/*-runner.jar`.

## Creating a native executable

You can create a native executable using:
```shell script
./mvnw package -Pnative
```

Or, if you don't have GraalVM installed, you can run the native executable build in a container using:
```shell script
./mvnw package -Pnative -Dquarkus.native.container-build=true
```

You can then execute your native executable with: `./target/users-0.0.6-runner`

For detailed instructions on building and running containers (JVM and native), see the [Running the Service Documentation](docs/running/Running.md).

If you want to learn more about building native executables, please consult https://quarkus.io/guides/maven-tooling.

## API Endpoints

The service provides the following endpoints:

### User Management

- `POST /users/create` - Create a new user. Returns user data in JSON format.
- `POST /users/createAuthenticate` - Create a new user and send the validation e-mail. Returns LoginResponseDTO with the created user, `emailValid: false` and a null token until the e-mail is confirmed.
- `PUT /users/update` - Update user information (name, email and/or password). Requires JWT authentication (role: user). Returns LoginResponseDTO with updated token and user. Admins can update any user.
- `POST /users/delete` - Delete a user. Requires JWT authentication (role: admin).
- `GET /users/list` - List all users. Requires JWT authentication (role: admin).
- `GET /users/by-email` - Get user by email. Requires JWT authentication (role: admin).

### Authentication

- `POST /users/login` - Authenticate a user with email and password. Returns LoginResponseDTO. If user has 2FA enabled and `require2FAForBasicLogin` is true, returns `requires2FA: true` indicating that 2FA code is required. If the password is correct but the e-mail is not confirmed, returns HTTP 403 (`Email not validated`) and no token. Failed attempts are rate-limited per account and IP (HTTP 429 with `Retry-After`).
- `POST /users/login/2fa` - Authenticate with the `challengeToken` from `/users/login` and a 2FA code. Returns LoginResponseDTO with JWT token. Requires a confirmed e-mail. Failed codes are rate-limited more strictly than password attempts.
- `POST /users/authenticate` - **(Deprecated)** Authenticate a user. Returns JWT token as plain text. Use `/users/login` instead. Requires a confirmed e-mail.
- `POST /users/refresh` - Rotate the refresh token and issue a new access token.
- `POST /users/logout` - Revoke the refresh session and the current access token.
- `GET /oauth/authorize` and `POST /oauth/token` - Browser login for native clients using Authorization Code + PKCE. See [native client login](docs/usecases/Authenticate/native.md).

### Email Validation

- `GET /users/validateEmail` - Validate user email with validation code sent via email. Query parameters: `email`, `code` and optional `returnUrl`. Returns a friendly HTML page with the Orion logo. Confirmation links URL-encode the e-mail.
- `POST /users/resendValidationEmail` - Resend the validation e-mail for a pending account. Always returns HTTP 204 for a well-formed address, whether or not the account exists or is already confirmed. Malformed e-mail returns HTTP 400.

### Password Recovery

- `POST /users/recoverPassword` - Start password recovery. Always returns HTTP 204 for a well-formed e-mail. If the account exists, sends a one-time reset link. The current password stays valid until the user sets a new one. Requests are rate-limited per e-mail and IP.
- `GET /users/resetPassword` - Show the password reset form for a one-time token.
- `POST /users/resetPassword` - Set a new password from a one-time token and invalidate active sessions.

### Social Authentication

- `POST /users/login/google` - Authenticate with Google OAuth2. Accepts Google ID token or access token. Returns LoginResponseDTO. If user has 2FA enabled and `require2FAForSocialLogin` is true, returns `requires2FA: true`.
- `POST /users/login/google/2fa` - Complete social authentication with 2FA code. Returns LoginResponseDTO with JWT token.

### Two-Factor Authentication (2FA)

- `POST /users/google/2FAuth/qrCode` - Generate QR code for 2FA setup. Requires email and password. Returns PNG image.
- `POST /users/google/2FAuth/validate` - Validate 2FA TOTP code (standalone validation). Returns LoginResponseDTO with JWT token.
- `POST /users/2fa/settings` - Update 2FA settings for the authenticated user. Requires JWT authentication (role: user) and the current password or a valid TOTP code. Identity comes from the JWT. Parameters: `password` or `totpCode`, `require2FAForBasicLogin` (optional), `require2FAForSocialLogin` (optional).

### WebAuthn (Biometric/Security Key Authentication)

- `POST /users/webauthn/register/start` - Start WebAuthn registration process. Returns PublicKeyCredentialCreationOptions as JSON.
- `POST /users/webauthn/register/finish` - Finish WebAuthn registration. Saves credential for the user.
- `POST /users/webauthn/authenticate/start` - Start WebAuthn authentication process. Returns PublicKeyCredentialRequestOptions as JSON.
- `POST /users/webauthn/authenticate/finish` - Finish WebAuthn authentication. Returns LoginResponseDTO with JWT token.

`GET /users/list`, `GET /users/by-email` and `POST /users/delete` require the `admin` role.

CORS accepts only the origins listed in `users.cors.origins`. OpenAPI and Swagger UI are disabled in production. The `/dashboard` console requires an administrator token. Validation and unexpected errors return generic JSON without internal parameter names.

For complete API documentation, see the [documentation site](https://users.orion-services.dev).

## Update User Endpoint

The `/users/update` endpoint allows updating user name, email and/or password in a single request:

- **Method**: PUT
- **Authentication**: Required (JWT token in Authorization header with role: user)
- **Parameters**:
  - `email` (required): Current user email
  - `name` (optional): New name
  - `newEmail` (optional): New email address
  - `password` (optional): Current password (required if updating password)
  - `newPassword` (optional): New password
- **Response**: LoginResponseDTO containing AuthenticationDTO with new JWT token and updated user information
- **Note**: At least one of `name`, `newEmail` or `newPassword` must be provided. Admins can update any user; regular users can only update their own account.

Example:
```bash
curl -X PUT 'http://localhost:8080/users/update' \
  --header 'Authorization: Bearer <token>' \
  --header 'Content-Type: application/x-www-form-urlencoded' \
  --data-urlencode 'email=user@example.com' \
  --data-urlencode 'name=New Name' \
  --data-urlencode 'newEmail=newuser@example.com'
```

## Related Guides

- RESTEasy Reactive ([guide](https://quarkus.io/guides/resteasy-reactive)): A JAX-RS implementation utilizing build time processing and Vert.x. This extension is not compatible with the quarkus-resteasy extension, or any of the extensions that depend on it.
