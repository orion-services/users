---
layout: default
title: Home
nav_order: 1
---

# Orion Users Documentation

[![Netlify Status](https://api.netlify.com/api/v1/badges/f305c108-5bfb-4aae-85f3-31d216ce2214/deploy-status)](https://app.netlify.com/sites/users-orion-services/deploys)
[![Discord](https://img.shields.io/discord/713516488601894922?style=flat&label=Discord&color=%23D8FCD3&link=https%3A%2F%2Fdiscord.com%2Finvite%2FXpyGTZPApN)](https://discord.com/invite/XpyGTZPApN)

**Current version: 0.0.9.** These pages describe that release. The [changelog](changelog.html) lists what shipped in 0.0.9.

Orion Users is a lightweight identity service intended for developers who want to start a prototype or project without the overhead of implementing basic features like user management and authentication from scratch.

Unlike heavy, feature-rich identity services like [Keycloak](https://www.keycloak.org), Orion Users is designed to provide a small, generic set of foundational features that developers can easily extend and customize.

## Technology Stack

Orion Users is written in **[Kotlin](https://kotlinlang.org/)** and **[Quarkus](https://quarkus.io)** using [reactive programming](https://quarkus.io/guides/getting-started-reactive). It is fully prepared to run with [native compilation](https://quarkus.io/guides/building-native-image).

This means it is fundamentally engineered for cloud environments, offering:
- **High availability**
- **Extremely low memory consumption** (allowing for high density in clusters)
- **Low latency and high throughput**

Furthermore, the service includes native support for **Docker** and **Docker Compose**, streamlining deployment both locally and in production environments.

## Embedded User Interfaces

To make testing and administration effortless from day one, Orion Users comes with two pre-installed Vue 3 applications:

- **[Playground](playground/Playground.md):** An interactive UI (`/test`) for experimenting with all authentication features, including Social Login (Google), 2FA, WebAuthn, and more.
- **[Admin Dashboard](admin/AdminDashboard.md):** A powerful administrative interface (`/dashboard`) that allows authorized admins to view, create, edit, and delete user accounts easily.

## What 0.0.9 includes

- Confirmed e-mail is required before a token is issued. Login returns HTTP 403 (`Email not validated`) while confirmation is pending.
- Confirmation links are URL-encoded. The confirmation page shows the Orion logo, tells the person to return to the web interface, and says the browser tab can be closed.
- Access tokens last 15 minutes. Refresh tokens rotate, logout revokes the session, and browser clients can use HttpOnly cookies.
- Password recovery sends a one-time reset link and answers the same way whether or not the account exists.
- Failed login and 2FA attempts are limited and return HTTP 429.
- Changing 2FA settings requires the password or a TOTP code. `/users/login/2fa` requires the challenge issued after the password step.
- Native clients, currently the VS Code extension, sign in through `/oauth/authorize`. After login the page calls VS Code and says the tab can be closed.
- CORS uses an explicit origin list, OpenAPI is hidden in production, and the dashboard is limited to administrators.
