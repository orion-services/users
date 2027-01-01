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
 * HTML pages for the password reset flow.
 */
object PasswordResetPages {
    fun form(token: String): Response =
        html(
            Response.Status.OK,
            """
            <!DOCTYPE html>
            <html lang="pt-BR">
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <title>Redefinir senha</title>
            </head>
            <body style="margin:0;padding:0;background-color:#f4f7fa;font-family:Arial,Helvetica,sans-serif;color:#172b4d;">
              <table role="presentation" width="100%" style="width:100%;min-height:100vh;background-color:#f4f7fa;">
                <tr>
                  <td align="center" style="padding:32px 16px;">
                    <table role="presentation" width="100%" style="max-width:600px;background:#ffffff;border-radius:12px;
                           box-shadow:0 4px 16px rgba(0,43,80,0.10);">
                      <tr>
                        <td align="center" style="padding:36px 32px 12px;">
                          <h1 style="margin:0;font-size:26px;color:#002b50;">Redefinir senha</h1>
                        </td>
                      </tr>
                      <tr>
                        <td style="padding:0 32px 36px;">
                          <p style="margin:0 0 20px;font-size:16px;line-height:1.6;color:#44546f;text-align:center;">
                            Escolha uma nova senha com pelo menos 8 caracteres.
                          </p>
                          <form method="post" action="/users/resetPassword">
                            <input type="hidden" name="token" value="${escape(token)}">
                            <label style="display:block;margin-bottom:8px;font-size:14px;">Nova senha</label>
                            <input type="password" name="newPassword" minlength="8" required
                                   style="width:100%;padding:12px;border:1px solid #d0d7de;border-radius:7px;box-sizing:border-box;">
                            <button type="submit"
                                    style="margin-top:20px;width:100%;background-color:#002b50;color:#ffffff;
                                           padding:14px 26px;border:0;border-radius:7px;font-size:16px;font-weight:bold;">
                              Salvar nova senha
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
            """.trimIndent(),
        )

    fun success(): Response =
        html(
            Response.Status.OK,
            page(
                "Senha redefinida",
                "Sua senha foi atualizada. Entre novamente com a nova senha.",
            ),
        )

    fun error(): Response =
        html(
            Response.Status.BAD_REQUEST,
            page(
                "Não foi possível redefinir a senha",
                "O link de redefinição é inválido ou expirou. Peça um novo e-mail e tente de novo.",
            ),
        )

    private fun page(
        title: String,
        body: String,
    ): String =
        """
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
                      <h1 style="margin:0;font-size:26px;color:#002b50;">${escape(title)}</h1>
                    </td>
                  </tr>
                  <tr>
                    <td align="center" style="padding:0 32px 36px;">
                      <p style="margin:0;font-size:16px;line-height:1.6;color:#44546f;">${escape(body)}</p>
                    </td>
                  </tr>
                </table>
              </td>
            </tr>
          </table>
        </body>
        </html>
        """.trimIndent()

    private fun html(
        status: Response.Status,
        body: String,
    ): Response =
        Response
            .status(status)
            .entity(body)
            .type("${MediaType.TEXT_HTML};charset=UTF-8")
            .build()

    private fun escape(value: String): String =
        value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
