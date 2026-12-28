package io.github.nanomuse.server

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AppServerCredentialStoreTest {

    @Test
    fun credentialsRoundTripEncryptedAndCanBeCleared() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val suffix = UUID.randomUUID().toString()
        val preferencesName = "app_server_credentials_test_$suffix"
        val keyAlias = "app_server_credentials_test_$suffix"
        val store = AppServerCredentialStore(context, preferencesName, keyAlias)
        val credentials = AppServerCredentialStore.Credentials(
            baseUrl = "https://agent.example.test",
            token = "test-server-token-never-store-plaintext",
        )

        try {
            store.save(credentials)

            assertEquals(credentials, store.load())
            val persistedValues = context.getSharedPreferences(
                preferencesName,
                Context.MODE_PRIVATE,
            ).all.values.joinToString("|")
            assertFalse(persistedValues.contains(credentials.token))

            store.clear()
            assertNull(store.load())
        } finally {
            store.clear()
            context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
            java.security.KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                if (containsAlias(keyAlias)) deleteEntry(keyAlias)
            }
        }
    }
}
