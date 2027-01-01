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

/**
 * Friendly HTML pages for the e-mail confirmation flow.
 */
object EmailValidationPages {
    fun success(resendHintEmail: String?): Response =
        html(
            Response.Status.OK,
            page(
                title = "E-mail validado",
                heading = "E-mail validado",
                body =
                    "Seu endereço de e-mail foi confirmado. " +
                        "Volte à interface web para entrar. Você pode fechar esta aba.",
                footer = resendHintEmail?.let { "Conta: ${escape(it)}" },
            ),
        )

    fun error(): Response =
        html(
            Response.Status.BAD_REQUEST,
            page(
                title = "Não foi possível validar o e-mail",
                heading = "Não foi possível validar o e-mail",
                body =
                    "O link de confirmação é inválido ou expirou. " +
                        "Peça um novo e-mail de confirmação e tente de novo.",
                footer = null,
            ),
        )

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
        footer: String?,
    ): String {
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
              <link rel="icon" href="$LOGO_URL">
            </head>
            <body style="margin:0;padding:0;background-color:#f4f7fa;font-family:Arial,Helvetica,sans-serif;color:#172b4d;">
              <table role="presentation" width="100%" style="width:100%;min-height:100vh;background-color:#f4f7fa;">
                <tr>
                  <td align="center" style="padding:32px 16px;">
                    <table role="presentation" width="100%" style="max-width:600px;background:#ffffff;border-radius:12px;
                           box-shadow:0 4px 16px rgba(0,43,80,0.10);">
                      <tr>
                        <td align="center" style="padding:36px 32px 12px;">
                          <img src="$LOGO_URL" alt="Orion Services" width="120" height="120"
                               style="display:block;width:120px;max-width:46%;height:auto;border:0;margin:0 auto 16px;">
                          <h1 style="margin:0;font-size:26px;color:#002b50;">${escape(heading)}</h1>
                        </td>
                      </tr>
                      <tr>
                        <td align="center" style="padding:0 32px 36px;">
                          <p style="margin:0;font-size:16px;line-height:1.6;color:#44546f;">${escape(body)}</p>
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

    private const val LOGO_URL = "https://orion-services.dev/assets/img/icon1.png"

    private fun escape(value: String): String =
        value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
