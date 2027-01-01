/*
 * Copyright 2026 Orion Services.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.orion.users.frameworks.rest

import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import java.net.URI

/**
 * Friendly HTML pages for the e-mail confirmation flow.
 */
object EmailValidationPages {
    fun success(
        returnUrl: String?,
        resendHintEmail: String?,
    ): Response =
        html(
            Response.Status.OK,
            page(
                title = "E-mail validado",
                heading = "E-mail validado",
                body =
                    "Seu endereço de e-mail foi confirmado. " +
                        "Você já pode entrar na aplicação.",
                primaryHref = returnUrl,
                primaryLabel = if (returnUrl != null) "Entrar" else null,
                secondaryHref = null,
                secondaryLabel = null,
                footer = resendHintEmail?.let { "Conta: ${escape(it)}" },
            ),
        )

    fun error(
        returnUrl: String?,
        resendUrl: String?,
    ): Response =
        html(
            Response.Status.BAD_REQUEST,
            page(
                title = "Não foi possível validar o e-mail",
                heading = "Não foi possível validar o e-mail",
                body =
                    "O link de confirmação é inválido ou expirou. " +
                        "Peça um novo e-mail de confirmação e tente de novo.",
                primaryHref = resendUrl,
                primaryLabel = if (resendUrl != null) "Pedir novo link" else null,
                secondaryHref = returnUrl,
                secondaryLabel = if (returnUrl != null) "Voltar" else null,
                footer = null,
            ),
        )

    fun resolveReturnUrl(
        requested: String?,
        defaultUrl: String,
        allowlist: String,
    ): String? {
        val allowed =
            allowlist
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        val candidate = requested?.trim().orEmpty().ifBlank { defaultUrl.trim() }
        if (candidate.isBlank()) {
            return null
        }
        if (!isSafeHttpUrl(candidate)) {
            return allowed.firstOrNull { isSafeHttpUrl(it) }
        }
        if (allowed.isEmpty()) {
            return if (candidate == defaultUrl.trim() && isSafeHttpUrl(candidate)) candidate else null
        }
        return if (allowed.any { matchesAllowlist(candidate, it) }) candidate else allowed.first()
    }

    private fun matchesAllowlist(
        candidate: String,
        allowed: String,
    ): Boolean {
        if (candidate == allowed) {
            return true
        }
        return try {
            val candidateUri = URI(candidate)
            val allowedUri = URI(allowed)
            candidateUri.scheme == allowedUri.scheme &&
                candidateUri.host == allowedUri.host &&
                candidateUri.port == allowedUri.port
        } catch (_: Exception) {
            false
        }
    }

    private fun isSafeHttpUrl(value: String): Boolean =
        try {
            val uri = URI(value)
            (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }

    private fun html(
        status: Response.Status,
        body: String,
    ): Response =
        Response
            .status(status)
            .entity(body)
            .type("${MediaType.TEXT_HTML};charset=UTF-8")
            .build()

    private fun page(
        title: String,
        heading: String,
        body: String,
        primaryHref: String?,
        primaryLabel: String?,
        secondaryHref: String?,
        secondaryLabel: String?,
        footer: String?,
    ): String {
        val primary =
            if (!primaryHref.isNullOrBlank() && !primaryLabel.isNullOrBlank()) {
                """
                <p style="margin:24px 0 0;">
                  <a href="${escape(primaryHref)}"
                     style="display:inline-block;background-color:#002b50;color:#ffffff;
                            padding:14px 26px;border-radius:7px;text-decoration:none;
                            font-size:16px;font-weight:bold;">
                    ${escape(primaryLabel)}
                  </a>
                </p>
                """.trimIndent()
            } else {
                ""
            }
        val secondary =
            if (!secondaryHref.isNullOrBlank() && !secondaryLabel.isNullOrBlank()) {
                """
                <p style="margin:16px 0 0;">
                  <a href="${escape(secondaryHref)}" style="color:#005ea8;">${escape(secondaryLabel)}</a>
                </p>
                """.trimIndent()
            } else {
                ""
            }
        val footerHtml =
            if (!footer.isNullOrBlank()) {
                """<p style="margin:24px 0 0;font-size:13px;color:#7a869a;">$footer</p>"""
            } else {
                ""
            }
        return """
            <!DOCTYPE html>
            <html lang="pt-BR">
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <title>${escape(title)}</title>
            </head>
            <body style="margin:0;padding:0;background-color:#f4f7fa;font-family:Arial,Helvetica,sans-serif;color:#172b4d;">
              <table role="presentation" width="100%" style="width:100%;min-height:100vh;background-color:#f4f7fa;">
                <tr>
                  <td align="center" style="padding:32px 16px;">
                    <table role="presentation" width="100%" style="max-width:600px;background:#ffffff;border-radius:12px;
                           box-shadow:0 4px 16px rgba(0,43,80,0.10);">
                      <tr>
                        <td align="center" style="padding:36px 32px 12px;">
                          <h1 style="margin:0;font-size:26px;color:#002b50;">${escape(heading)}</h1>
                        </td>
                      </tr>
                      <tr>
                        <td align="center" style="padding:0 32px 36px;">
                          <p style="margin:0;font-size:16px;line-height:1.6;color:#44546f;">${escape(body)}</p>
                          $primary
                          $secondary
                          $footerHtml
                        </td>
                      </tr>
                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>
            """.trimIndent()
    }

    private fun escape(value: String): String =
        value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
