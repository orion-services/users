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
package dev.orion.users.adapters.controllers

import com.fasterxml.jackson.databind.ObjectMapper
import dev.orion.users.adapters.gateways.entities.UserEntity
import dev.orion.users.adapters.gateways.entities.WebAuthnCredentialEntity
import dev.orion.users.adapters.gateways.repository.WebAuthnCredentialRepository
import dev.orion.users.adapters.out.persistence.UserEntityMapper
import dev.orion.users.adapters.presenters.AuthenticationDTO
import dev.orion.users.adapters.presenters.LoginResponseDTO
import dev.orion.users.application.port.`in`.AuthenticateUCI
import dev.orion.users.application.port.`in`.CreateUserUCI
import dev.orion.users.application.port.`in`.ResendValidationEmailUCI
import dev.orion.users.application.port.`in`.SocialAuthUCI
import dev.orion.users.application.port.`in`.TwoFactorAuthUCI
import dev.orion.users.application.port.`in`.UpdateUser
import dev.orion.users.application.port.`in`.WebAuthnUCI
import dev.orion.users.application.port.out.UserPersistencePort
import dev.orion.users.domain.model.EmailNotValidatedException
import dev.orion.users.domain.model.User
import dev.orion.users.frameworks.mail.MailTemplate
import dev.orion.users.frameworks.rest.PasswordResetPages
import dev.orion.users.frameworks.rest.PasswordResetService
import dev.orion.users.frameworks.rest.SessionService
import dev.orion.users.frameworks.rest.TwoFactorChallengeStore
import io.quarkus.hibernate.reactive.panache.common.WithSession
import io.smallrye.mutiny.Uni
import io.smallrye.mutiny.coroutines.awaitSuspending
import jakarta.enterprise.context.ApplicationScoped
import jakarta.inject.Inject
import jakarta.ws.rs.core.Response
import org.apache.commons.codec.digest.DigestUtils
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/**
 * The controller class.
 */
@WithSession
@ApplicationScoped
class UserController : BasicController() {
    @Inject
    lateinit var createUC: CreateUserUCI

    @Inject
    lateinit var authenticationUC: AuthenticateUCI

    @Inject
    lateinit var resendValidationEmailUC: ResendValidationEmailUCI

    @Inject
    lateinit var socialAuthUC: SocialAuthUCI

    @Inject
    lateinit var twoFactorAuthUC: TwoFactorAuthUCI

    @Inject
    lateinit var webAuthnUC: WebAuthnUCI

    @Inject
    lateinit var updateUserUC: UpdateUser

    @Inject
    lateinit var userPersistence: UserPersistencePort

    @Inject
    lateinit var userEntityMapper: UserEntityMapper

    @Inject
    lateinit var webAuthnCredentialRepository: WebAuthnCredentialRepository

    @Inject
    lateinit var twoFactorChallengeStore: TwoFactorChallengeStore

    @Inject
    lateinit var sessionService: SessionService

    @Inject
    lateinit var passwordResetService: PasswordResetService

    @ConfigProperty(name = "users.password.reset.url", defaultValue = "http://localhost:8080/users/resetPassword")
    lateinit var passwordResetUrl: String

    private val objectMapper = ObjectMapper()

    /**
     * Create a new user. Validates the business rules, persists the user and
     * sends an e-mail to the user confirming the registration.
     *
     * @param name     : The user name
     * @param email    : The user e-mail
     * @param password : The user password
     * @return : Returns a Uni<UserEntity> object
     */
    fun createUser(
        name: String,
        email: String,
        password: String,
    ): Uni<UserEntity> =
        toUni {
            val user: User = createUC.createUser(name, email, password)
            val created = userPersistence.createUser(user)
            val entity = userEntityMapper.toEntity(created)
            sendValidationEmail(entity).awaitSuspending()
            entity
        }

    /**
     * Validates the e-mail of a user.
     *
     * @param email : The e-mail of the user
     * @param code  : The validation code
     * @return : Returns a Uni<UserEntity> object
     */
    fun validateEmail(
        email: String,
        code: String,
    ): Uni<UserEntity> =
        toUni {
            authenticationUC.requireEmailValidationParams(email, code)
            val validated = userPersistence.validateEmail(email, code)
            userEntityMapper.toEntity(validated)
        }

    /**
     * Renews the validation code of a pending account and sends a new e-mail.
     * Missing or already validated accounts complete without sending mail.
     */
    fun resendValidationEmail(email: String): Uni<Void> =
        toUniVoid {
            val pending = resendValidationEmailUC.resendValidationEmail(email)
            if (pending != null) {
                sendValidationEmail(userEntityMapper.toEntity(pending)).awaitSuspending()
            }
        }

    /**
     * Authenticates the user in the service.
     *
     * @param email    : The user e-mail
     * @param password : The user password
     * @return : Returns a JSON Web Token (JWT)
     */
    fun authenticate(
        email: String,
        password: String,
    ): Uni<String> =
        toUni {
            val auth = authenticationUC.authenticate(email, password)
            val domain =
                userPersistence.authenticate(auth.email!!, auth.password!!)
                    ?: throw IllegalArgumentException("Invalid credentials")
            requireValidatedEmail(domain)
            generateJWT(domain)
        }

    /**
     * Authenticates a user with the provided email and password.
     * If the user has 2FA enabled, returns a response indicating that 2FA code is required.
     *
     * @param email    the email of the user
     * @param password the password of the user
     * @return a Uni object that emits a LoginResponseDTO
     */
    fun login(
        email: String,
        password: String,
    ): Uni<LoginResponseDTO> =
        toUni {
            val auth = authenticationUC.authenticate(email, password)
            val domain =
                userPersistence.authenticate(auth.email!!, auth.password!!)
                    ?: throw IllegalArgumentException("Invalid credentials")
            requireValidatedEmail(domain)

            val response = LoginResponseDTO()
            if (domain.using2FA && domain.require2FAForBasicLogin) {
                response.requires2FA = true
                response.message = "2FA code required"
                response.challengeToken =
                    twoFactorChallengeStore.issue(
                        domain.email ?: email,
                        TwoFactorChallengeStore.Factor.BASIC,
                    )
            } else {
                response.authentication = sessionService.issue(domain)
                response.requires2FA = false
            }
            response
        }

    /**
     * Creates a user, sends the validation e-mail and returns a
     * LoginResponseDTO without a session token.
     *
     * @param name     : The user name
     * @param email    : The user e-mail
     * @param password : The user password
     * @return A Uni<LoginResponseDTO> object
     */
    fun createAuthenticate(
        name: String,
        email: String,
        password: String,
    ): Uni<LoginResponseDTO> =
        toUni {
            val entity = this@UserController.createUser(name, email, password).awaitSuspending()

            val authDto = AuthenticationDTO()
            authDto.token = null
            authDto.user = entity

            val response = LoginResponseDTO()
            response.authentication = authDto
            response.requires2FA = false
            response.message = EmailNotValidatedException.MESSAGE
            response
        }

    /**
     * Authenticates a user with a social provider (Google).
     * If the user doesn't exist, creates it automatically.
     * If the user has 2FA enabled and requires it for social login, returns a response
     * indicating that 2FA code is required.
     *
     * @param email    The email from the social provider
     * @param name     The name from the social provider
     * @param provider The provider name ("google")
     * @return A Uni<LoginResponseDTO> object (may contain JWT or indicate 2FA is required)
     */
    fun loginWithSocialProvider(
        email: String,
        name: String,
        provider: String,
    ): Uni<LoginResponseDTO> =
        toUni {
            val socialUser: User = socialAuthUC.validateSocialAuth(email, name, provider)
            val existingDomain = userPersistence.findUserByEmail(email)

            if (existingDomain != null) {
                val response = LoginResponseDTO()
                if (existingDomain.using2FA && existingDomain.require2FAForSocialLogin) {
                    response.requires2FA = true
                    response.message = "2FA code required"
                    response.challengeToken =
                        twoFactorChallengeStore.issue(
                            existingDomain.email ?: email,
                            TwoFactorChallengeStore.Factor.SOCIAL,
                        )
                } else {
                    response.authentication = sessionService.issue(existingDomain)
                    response.requires2FA = false
                }
                response
            } else {
                val newUser = User()
                newUser.name = socialUser.name
                newUser.email = socialUser.email
                newUser.emailValid = socialUser.emailValid
                newUser.password = DigestUtils.sha256Hex(UUID.randomUUID().toString())
                val newDomain = userPersistence.createUser(newUser)

                val response = LoginResponseDTO()
                response.authentication = sessionService.issue(newDomain)
                response.requires2FA = false
                response
            }
        }

    /**
     * Delete a user from the service.
     *
     * @param email The user's e-mail
     * @return A Uni<Void> object
     */
    fun deleteUser(email: String): Uni<Void> =
        toUniVoid {
            userPersistence.deleteUser(email)
        }

    /**
     * Generates a QR code for 2FA setup.
     * Validates user credentials, generates a secret key, updates the user,
     * and returns a QR code image.
     *
     * @param email    The email of the user
     * @param password The password of the user
     * @return A Uni that emits a ByteArray containing the QR code image
     */
    fun generate2FAQRCode(
        email: String,
        password: String,
    ): Uni<ByteArray> =
        toUni {
            val user: User = twoFactorAuthUC.generateQRCode(email, password)
            val authenticatedDomain =
                userPersistence.authenticate(user.email!!, user.password!!)
                    ?: throw IllegalArgumentException("Invalid credentials")

            val secretKey = generateSecretKey()
            authenticatedDomain.using2FA = true
            authenticatedDomain.secret2FA = secretKey

            val updatedDomain = userPersistence.updateUser(authenticatedDomain)
            val barCodeData = getAuthenticatorBarCode(secretKey, updatedDomain.email ?: email, issuer)
            createQrCode(barCodeData)
        }

    /**
     * Validates a TOTP code for 2FA authentication after social login.
     *
     * @param email The email of the user
     * @param code  The TOTP code to validate
     * @return A Uni that emits a LoginResponseDTO with JWT if validation succeeds
     */
    fun validateSocialLogin2FA(
        challengeToken: String,
        code: String,
    ): Uni<LoginResponseDTO> =
        toUni {
            val challenge =
                twoFactorChallengeStore.requireValid(
                    challengeToken,
                    TwoFactorChallengeStore.Factor.SOCIAL,
                )
            val email = challenge.email
            twoFactorAuthUC.validateCode(email, code)

            val d =
                userPersistence.findUserByEmail(email)
                    ?: throw IllegalArgumentException("User not found")
            if (!d.using2FA) throw IllegalArgumentException("2FA is not enabled for this user")
            if (!d.require2FAForSocialLogin) throw IllegalArgumentException("2FA is not required for social login for this user")
            val secret = d.secret2FA ?: throw IllegalArgumentException("2FA secret not found")
            if (code != getTOTPCode(secret)) throw IllegalArgumentException("Invalid TOTP code")
            twoFactorChallengeStore.invalidate(challengeToken)

            val response = LoginResponseDTO()
            response.authentication = sessionService.issue(d)
            response.requires2FA = false
            response
        }

    /**
     * Validates a TOTP code for 2FA authentication.
     *
     * @param email The email of the user
     * @param code  The TOTP code to validate
     * @return A Uni that emits a LoginResponseDTO with JWT if validation succeeds
     */
    fun validate2FACode(
        challengeToken: String,
        code: String,
    ): Uni<LoginResponseDTO> =
        toUni {
            val challenge =
                twoFactorChallengeStore.requireValid(
                    challengeToken,
                    TwoFactorChallengeStore.Factor.BASIC,
                )
            val email = challenge.email
            val response = complete2FALogin(email, code)
            twoFactorChallengeStore.invalidate(challengeToken)
            response
        }

    /**
     * Validates a TOTP code during 2FA setup, after the password was already checked.
     */
    fun validate2FASetupCode(
        email: String,
        code: String,
    ): Uni<LoginResponseDTO> =
        toUni {
            complete2FALogin(email, code)
        }

    private suspend fun complete2FALogin(
        email: String,
        code: String,
    ): LoginResponseDTO {
        twoFactorAuthUC.validateCode(email, code)

        val d =
            userPersistence.findUserByEmail(email)
                ?: throw IllegalArgumentException("User not found")
        if (!d.using2FA) throw IllegalArgumentException("2FA is not enabled for this user")
        val secret = d.secret2FA ?: throw IllegalArgumentException("2FA secret not found")
        if (code != getTOTPCode(secret)) throw IllegalArgumentException("Invalid TOTP code")
        requireValidatedEmail(d)

        val response = LoginResponseDTO()
        response.authentication = sessionService.issue(d)
        response.requires2FA = false
        return response
    }

    /**
     * Starts WebAuthn registration process.
     *
     * @param email The email of the user
     * @param origin Optional origin URL to extract rpId from
     * @return A JSON string containing PublicKeyCredentialCreationOptions
     */
    fun startWebAuthnRegistration(
        email: String,
        origin: String? = null,
    ): Uni<String> =
        toUni {
            webAuthnUC.startRegistration(email)

            val user =
                userPersistence.findUserByEmail(email)
                    ?: throw IllegalArgumentException("User not found")

            val challengeBytes = ByteArray(32)
            SecureRandom().nextBytes(challengeBytes)
            val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(challengeBytes)
            val userId =
                Base64
                    .getUrlEncoder()
                    .withoutPadding()
                    .encodeToString((user.email ?: email).toByteArray())

            val rpName = issuer
            val rpId = origin?.let { extractRpIdFromOrigin(it) } ?: "localhost"
            val userName = user.email ?: email
            val userDisplayName = user.name ?: user.email ?: email

            val options =
                mapOf(
                    "rp" to mapOf("name" to rpName, "id" to rpId),
                    "user" to mapOf("id" to userId, "name" to userName, "displayName" to userDisplayName),
                    "challenge" to challenge,
                    "pubKeyCredParams" to
                        listOf(
                            mapOf("type" to "public-key", "alg" to -7),
                            mapOf("type" to "public-key", "alg" to -257),
                        ),
                    "authenticatorSelection" to
                        mapOf(
                            "authenticatorAttachment" to "platform",
                            "userVerification" to "preferred",
                        ),
                    "timeout" to 60000L,
                    "attestation" to "none",
                )

            objectMapper.writeValueAsString(mapOf("options" to options, "challenge" to challenge))
        }

    /**
     * Finishes WebAuthn registration process.
     *
     * @param email     The email of the user
     * @param response  The registration response from the client (JSON string)
     * @param origin    The origin (complete site address) where the device was registered
     * @param deviceName Optional name for the device
     * @return true if registration was successful
     */
    fun finishWebAuthnRegistration(
        email: String,
        response: String,
        origin: String,
        deviceName: String?,
    ): Uni<Boolean> =
        toUni {
            webAuthnUC.finishRegistration(email, response, origin, deviceName)
            userPersistence.findUserByEmail(email)
                ?: throw IllegalArgumentException("User not found")

            val credentialEntity = WebAuthnCredentialEntity()
            credentialEntity.userEmail = email
            credentialEntity.credentialId = UUID.randomUUID().toString()
            credentialEntity.publicKey = response
            credentialEntity.counter = 0
            credentialEntity.origin = origin
            credentialEntity.notes = deviceName ?: "Unknown Device"
            credentialEntity.deviceName = deviceName ?: "Unknown Device"

            webAuthnCredentialRepository.saveCredential(credentialEntity).awaitSuspending()
            true
        }

    /**
     * Starts WebAuthn authentication process.
     *
     * @param email The email of the user
     * @return A JSON string containing PublicKeyCredentialRequestOptions
     */
    fun startWebAuthnAuthentication(email: String): Uni<String> =
        toUni {
            webAuthnUC.startAuthentication(email)
            userPersistence.findUserByEmail(email)
                ?: throw IllegalArgumentException("User not found")

            val credentials = webAuthnCredentialRepository.findByUserEmail(email).awaitSuspending()
            if (credentials.isNullOrEmpty()) {
                throw IllegalArgumentException("No WebAuthn credentials found for user")
            }

            val challengeBytes = ByteArray(32)
            SecureRandom().nextBytes(challengeBytes)
            val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(challengeBytes)

            val allowCredentials =
                credentials.mapNotNull { cred ->
                    cred.credentialId?.let { id -> mapOf("type" to "public-key", "id" to id) }
                }
            val rpId = credentials.firstOrNull()?.origin?.let { extractRpIdFromOrigin(it) } ?: "localhost"

            val options =
                mapOf(
                    "challenge" to challenge,
                    "rpId" to rpId,
                    "allowCredentials" to allowCredentials,
                    "userVerification" to "preferred",
                    "timeout" to 60000L,
                )

            objectMapper.writeValueAsString(mapOf("options" to options, "challenge" to challenge))
        }

    /**
     * Finishes WebAuthn authentication process.
     *
     * @param email    The email of the user
     * @param response The authentication response from the client (JSON string)
     * @return A LoginResponseDTO with JWT if authentication succeeds
     */
    fun finishWebAuthnAuthentication(
        email: String,
        response: String,
    ): Uni<LoginResponseDTO> =
        toUni {
            webAuthnUC.finishAuthentication(email, response)

            val user =
                userPersistence.findUserByEmail(email)
                    ?: throw IllegalArgumentException("User not found")

            val credentials = webAuthnCredentialRepository.findByUserEmail(email).awaitSuspending()
            if (credentials.isNullOrEmpty()) {
                throw IllegalArgumentException("No WebAuthn credentials found")
            }

            val credential = credentials.first()
            credential.counter++
            webAuthnCredentialRepository.saveCredential(credential).awaitSuspending()
            requireValidatedEmail(user)

            val loginResponse = LoginResponseDTO()
            loginResponse.authentication = sessionService.issue(user)
            loginResponse.requires2FA = false
            loginResponse
        }

    /**
     * Starts password recovery. The current password is left unchanged and a
     * one-time reset link is sent only when the account exists. The caller
     * always sees the same completion so the response does not leak whether
     * the e-mail is registered.
     *
     * @param email : The e-mail of the user
     * @return A Uni<Void> that completes after the recovery work
     */
    fun recoverPassword(email: String): Uni<Void> =
        toUniVoid {
            authenticationUC.recoverPassword(email)
            DigestUtils.sha256Hex(email)
            val user = userPersistence.findUserByEmail(email)
            if (user != null) {
                val token = passwordResetService.issue(email)
                sendRecoveryEmail(email, resetLink(token)).awaitSuspending()
            } else {
                DigestUtils.sha256Hex("missing:$email")
            }
        }

    /**
     * Completes a password reset with a one-time token and invalidates sessions.
     */
    fun resetPassword(
        token: String,
        newPassword: String,
    ): Uni<Void> =
        toUniVoid {
            if (newPassword.length < 8) {
                throw IllegalArgumentException("Invalid arguments")
            }
            val email = passwordResetService.consume(token)
            userPersistence.setPassword(email, DigestUtils.sha256Hex(newPassword))
            sessionService.revokeAll(email)
        }

    fun resetPasswordPage(token: String?): Uni<Response> =
        toUni {
            val raw = token ?: ""
            if (passwordResetService.peekValid(raw)) {
                PasswordResetPages.form(raw)
            } else {
                PasswordResetPages.error()
            }
        }

    private fun resetLink(token: String): String = passwordResetUrl + "?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8)

    /**
     * Sends a password reset link to the user.
     */
    private fun sendRecoveryEmail(
        email: String,
        url: String,
    ): Uni<Void> =
        MailTemplate
            .recoverPwd(url)
            .to(email)
            .subject("Redefinição de senha")
            .send()
            .onItem()
            .transform { null }

    /**
     * Updates user information (name, email and/or password). Validates the token,
     * updates the fields, generates a new JWT, and sends a validation email if email was changed.
     *
     * @param email       : The current email of the user
     * @param name        : The new name (optional)
     * @param newEmail    : The new email address (optional)
     * @param password    : The current password (required if updating password)
     * @param newPassword : The new password (optional)
     * @param jwtEmail    : The email from the JWT token (for validation)
     * @return A Uni<LoginResponseDTO> that emits the authentication response with token and user
     */
    fun updateUser(
        email: String,
        name: String?,
        newEmail: String?,
        password: String?,
        newPassword: String?,
        jwtEmail: String,
        isAdmin: Boolean = false,
    ): Uni<LoginResponseDTO> =
        toUni {
            updateUserUC.updateUser(email, name, newEmail, password, newPassword)
            if (!isAdmin) checkTokenEmail(email, jwtEmail)

            val nameUpdated = !name.isNullOrBlank()
            val emailUpdated = !newEmail.isNullOrBlank()
            val passwordUpdate = !newPassword.isNullOrBlank() && !password.isNullOrBlank()

            var userDomain =
                userPersistence.findUserByEmail(email)
                    ?: throw IllegalArgumentException("User not found")

            if (passwordUpdate) {
                val encryptedPassword = DigestUtils.sha256Hex(password)
                if (encryptedPassword != userDomain.password) {
                    throw IllegalArgumentException("Current password is incorrect")
                }
            }

            if (emailUpdated) {
                val updated = userPersistence.updateEmail(email, newEmail)
                sendValidationEmail(userEntityMapper.toEntity(updated)).awaitSuspending()
                userDomain = updated
            }

            if (nameUpdated) {
                userDomain.name = name
                userDomain = userPersistence.updateUser(userDomain)
            }

            if (passwordUpdate) {
                val encryptedPassword = DigestUtils.sha256Hex(password)
                val encryptedNewPassword = DigestUtils.sha256Hex(newPassword)
                val emailForPwdUpdate = userDomain.email ?: email
                userDomain = userPersistence.changePassword(encryptedPassword, encryptedNewPassword, emailForPwdUpdate)
            }

            val response = LoginResponseDTO()
            if (userDomain.emailValid) {
                response.authentication = sessionService.issue(userDomain)
            } else {
                val dto = AuthenticationDTO()
                dto.user = userEntityMapper.toEntity(userDomain)
                dto.token = null
                response.authentication = dto
                response.message = EmailNotValidatedException.MESSAGE
            }
            response.requires2FA = false
            response
        }

    /**
     * Refuses to issue a session while the account e-mail is still pending.
     */
    private fun requireValidatedEmail(user: User) {
        if (!user.emailValid) {
            throw EmailNotValidatedException()
        }
    }

    /**
     * Updates 2FA settings for a user.
     *
     * @param email                    The email of the user (from JWT)
     * @param require2FAForBasicLogin  Whether 2FA is required for basic login
     * @param require2FAForSocialLogin Whether 2FA is required for social login
     * @param jwtEmail                 The email from the JWT token (for validation)
     * @return A Uni<UserEntity> with updated settings
     */
    fun update2FASettings(
        email: String?,
        require2FAForBasicLogin: Boolean,
        require2FAForSocialLogin: Boolean,
        jwtEmail: String,
        password: String?,
        totpCode: String?,
    ): Uni<UserEntity> =
        toUni {
            if (!email.isNullOrBlank()) {
                checkTokenEmail(email, jwtEmail)
            }
            val domain =
                userPersistence.findUserByEmail(jwtEmail)
                    ?: throw IllegalArgumentException("User not found")
            confirmSecondFactor(domain, password, totpCode)
            domain.require2FAForBasicLogin = require2FAForBasicLogin
            domain.require2FAForSocialLogin = require2FAForSocialLogin
            val updated = userPersistence.updateUser(domain)
            userEntityMapper.toEntity(updated)
        }

    private fun confirmSecondFactor(
        user: User,
        password: String?,
        totpCode: String?,
    ) {
        val passwordOk =
            !password.isNullOrBlank() &&
                DigestUtils.sha256Hex(password) == user.password
        val totpOk =
            !totpCode.isNullOrBlank() &&
                user.using2FA &&
                !user.secret2FA.isNullOrBlank() &&
                totpCode == getTOTPCode(user.secret2FA!!)
        if (!passwordOk && !totpOk) {
            throw IllegalArgumentException("Current password or TOTP code required")
        }
    }

    /**
     * Extracts the rpId (Relying Party ID) from an origin URL.
     */
    private fun extractRpIdFromOrigin(origin: String): String =
        try {
            val uri = java.net.URI(origin)
            uri.host ?: "localhost"
        } catch (e: Exception) {
            origin
                .replace(Regex("^https?://"), "")
                .replace(Regex(":\\d+$"), "")
                .takeIf { it.isNotBlank() } ?: "localhost"
        }

    /**
     * Lists all users in the service.
     *
     * @return A Uni<List<UserEntity>> containing all users
     */
    fun listAllUsers(): Uni<List<UserEntity>> =
        toUni {
            userPersistence.listAllUsers().map { userEntityMapper.toEntity(it) }
        }

    /**
     * Gets a user by email.
     *
     * @param email The email of the user
     * @return A Uni<UserEntity> containing the user if found
     */
    fun getUserByEmail(email: String): Uni<UserEntity> =
        toUni {
            val domain =
                userPersistence.findUserByEmail(email)
                    ?: throw IllegalArgumentException("User not found")
            userEntityMapper.toEntity(domain)
        }
}
