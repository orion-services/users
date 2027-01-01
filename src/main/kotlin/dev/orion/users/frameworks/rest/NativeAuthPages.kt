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
 * Browser login pages used by native clients.
 */
object NativeAuthPages {
    fun loginForm(
        clientId: String,
        redirectUri: String,
        codeChallenge: String,
        state: String?,
        error: String? = null,
        challengeToken: String? = null,
    ): Response {
        val errorHtml =
            if (error.isNullOrBlank()) {
                ""
            } else {
                """<p style="color:#b42318;text-align:center;">${escape(error)}</p>"""
            }
        val secondFactor =
            if (challengeToken.isNullOrBlank()) {
                """
                <label style="display:block;margin:12px 0 6px;">E-mail</label>
                <input type="email" name="email" required style="width:100%;padding:12px;box-sizing:border-box;">
                <label style="display:block;margin:12px 0 6px;">Senha</label>
                <input type="password" name="password" required style="width:100%;padding:12px;box-sizing:border-box;">
                """.trimIndent()
            } else {
                """
                <input type="hidden" name="challengeToken" value="${escape(challengeToken)}">
                <label style="display:block;margin:12px 0 6px;">Código 2FA</label>
                <input type="text" name="code" inputmode="numeric" required style="width:100%;padding:12px;box-sizing:border-box;">
                """.trimIndent()
            }
        val html =
            """
            <!DOCTYPE html>
            <html lang="pt-BR">
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <title>Entrar no Orion Users</title>
              <link rel="icon" href="$LOGO_URL">
            </head>
            <body style="margin:0;background:#f4f7fa;font-family:Arial,Helvetica,sans-serif;color:#172b4d;">
              <table role="presentation" width="100%" style="min-height:100vh;">
                <tr>
                  <td align="center" style="padding:32px 16px;">
                    <table role="presentation" width="100%" style="max-width:420px;background:#fff;border-radius:12px;padding:28px;">
                      <tr>
                        <td>
                          <p style="margin:0 0 16px;text-align:center;">
                            <img src="$LOGO_URL" alt="Orion Services" width="96" height="96"
                                 style="display:inline-block;width:96px;height:auto;border:0;">
                          </p>
                          <h1 style="margin:0 0 12px;color:#002b50;font-size:24px;text-align:center;">Entrar</h1>
                          <p style="margin:0 0 16px;text-align:center;color:#44546f;">
                            Depois de entrar, o VS Code será chamado. Você pode fechar esta aba.
                          </p>
                          $errorHtml
                          <form method="post" action="authorize">
                            <input type="hidden" name="response_type" value="code">
                            <input type="hidden" name="client_id" value="${escape(clientId)}">
                            <input type="hidden" name="redirect_uri" value="${escape(redirectUri)}">
                            <input type="hidden" name="code_challenge" value="${escape(codeChallenge)}">
                            <input type="hidden" name="code_challenge_method" value="S256">
                            <input type="hidden" name="state" value="${escape(state ?: "")}">
                            $secondFactor
                            <button type="submit" style="margin-top:20px;width:100%;background:#002b50;color:#fff;border:0;border-radius:7px;padding:14px;font-weight:bold;">
                              Continuar
                            </button>
                          </form>
                        </td>
                      </tr>
                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>
            """.trimIndent()
        return Response.ok(html).type("${MediaType.TEXT_HTML};charset=UTF-8").build()
    }

    fun completed(redirectUrl: String): Response {
        val safeUrl = escape(redirectUrl)
        val html =
            """
            <!DOCTYPE html>
            <html lang="pt-BR">
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <meta http-equiv="refresh" content="0;url=$safeUrl">
              <title>Login concluído</title>
              <link rel="icon" href="$LOGO_URL">
            </head>
            <body style="margin:0;background:#f4f7fa;font-family:Arial,Helvetica,sans-serif;color:#172b4d;">
              <table role="presentation" width="100%" style="min-height:100vh;">
                <tr>
                  <td align="center" style="padding:32px 16px;">
                    <table role="presentation" width="100%" style="max-width:420px;background:#fff;border-radius:12px;padding:28px;">
                      <tr>
                        <td style="text-align:center;">
                          <img src="$LOGO_URL" alt="Orion Services" width="96" height="96"
                               style="display:inline-block;width:96px;height:auto;border:0;">
                          <h1 style="margin:16px 0 12px;color:#002b50;font-size:24px;">Login concluído</h1>
                          <p style="margin:0 0 16px;color:#44546f;">
                            O VS Code foi chamado. Você pode fechar esta aba.
                          </p>
                          <p style="margin:0;">
                            <a href="$safeUrl" style="color:#005ea8;">Abrir o VS Code</a>
                          </p>
                        </td>
                      </tr>
                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>
            """.trimIndent()
        return Response.ok(html).type("${MediaType.TEXT_HTML};charset=UTF-8").build()
    }

    fun error(message: String): Response =
        Response
            .status(Response.Status.BAD_REQUEST)
            .type("${MediaType.TEXT_HTML};charset=UTF-8")
            .entity(
                """
                <!DOCTYPE html>
                <html lang="pt-BR"><head><meta charset="UTF-8"><title>Não foi possível entrar</title>
                <link rel="icon" href="$LOGO_URL"></head>
                <body style="font-family:Arial,Helvetica,sans-serif;padding:32px;text-align:center;background:#f4f7fa;color:#172b4d;">
                  <img src="$LOGO_URL" alt="Orion Services" width="96" height="96"
                       style="display:inline-block;width:96px;height:auto;border:0;">
                  <h1>Não foi possível entrar</h1>
                  <p>${escape(message)}</p>
                </body></html>
                """.trimIndent(),
            ).build()

    private const val LOGO_URL = "https://orion-services.dev/assets/img/icon1.png"

    private fun escape(value: String): String =
        value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
