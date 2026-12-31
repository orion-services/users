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
package dev.orion.users.adapters.out.persistence

import dev.orion.users.application.port.`in`.CreateUserUCI
import dev.orion.users.application.port.out.UserPersistencePort
import io.quarkus.hibernate.reactive.panache.Panache
import io.quarkus.test.junit.QuarkusTest
import io.quarkus.vertx.VertxContextSupport
import io.smallrye.mutiny.Uni
import jakarta.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@QuarkusTest
class UserPersistenceRenewIT {
    @Inject
    lateinit var userPersistence: UserPersistencePort

    @Inject
    lateinit var createUserUC: CreateUserUCI

    private val password = "Password@123"

    @Test
    fun renewsValidationCodeForPendingAccount() {
        val email = "persist.pending.renew@test.com"
        val created =
            await {
                val user = createUserUC.createUser("Persist Pending Renew", email, password)
                userPersistence.createUser(user)
            }
        val oldCode = created.emailValidationCode

        val renewed = await { userPersistence.renewEmailValidationCode(email) }

        assertNotNull(renewed)
        assertNotEquals(oldCode, renewed!!.emailValidationCode)
        assertFalse(renewed.emailValid)

        val stored = await { userPersistence.findUserByEmail(email) }
        assertNotNull(stored)
        assertEquals(renewed.emailValidationCode, stored!!.emailValidationCode)
        assertFalse(stored.emailValid)
    }

    @Test
    fun keepsConfirmedAccountIntact() {
        val email = "persist.confirmed.renew@test.com"
        val created =
            await {
                val user = createUserUC.createUser("Persist Confirmed Renew", email, password)
                userPersistence.createUser(user)
            }
        await { userPersistence.validateEmail(email, created.emailValidationCode) }
        val confirmed = await { userPersistence.findUserByEmail(email) }
        assertNotNull(confirmed)
        assertTrue(confirmed!!.emailValid)
        val codeBefore = confirmed.emailValidationCode

        val renewed = await { userPersistence.renewEmailValidationCode(email) }

        assertNull(renewed)
        val stored = await { userPersistence.findUserByEmail(email) }
        assertNotNull(stored)
        assertTrue(stored!!.emailValid)
        assertEquals(codeBefore, stored.emailValidationCode)
    }

    @Test
    fun returnsNullWhenEmailDoesNotExist() {
        val renewed = await { userPersistence.renewEmailValidationCode("persist.missing.renew@test.com") }
        assertNull(renewed)
    }

    private fun <T> await(block: suspend () -> T): T =
        VertxContextSupport
            .subscribeAndAwait {
                Panache.withSession {
                    Uni.createFrom().emitter<Holder<T>> { em ->
                        CoroutineScope(Dispatchers.Unconfined).launch {
                            try {
                                em.complete(Holder(block()))
                            } catch (e: Throwable) {
                                em.fail(e)
                            }
                        }
                    }
                }
            }.value

    private data class Holder<T>(
        val value: T,
    )
}
