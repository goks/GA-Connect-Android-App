package com.example.pricelist.util

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

object AuthSession {
    const val ADMIN_EMAIL = "gokulav2@gmail.com"

    /**
     * Resolves the signed-in user inside background workers.
     * FirebaseAuth restores the cached user from disk, but if it is still
     * loading we wait briefly for the auth state listener to emit it.
     */
    suspend fun resolveCurrentUser(timeoutMs: Long = 8_000L): FirebaseUser? {
        val auth = FirebaseAuth.getInstance()
        auth.currentUser?.let { return it }

        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                lateinit var listener: FirebaseAuth.AuthStateListener
                listener = FirebaseAuth.AuthStateListener { state ->
                    val user = state.currentUser
                    if (user != null) {
                        runCatching { auth.removeAuthStateListener(listener) }
                        if (cont.isActive) {
                            cont.resume(user)
                        }
                    }
                }
                auth.addAuthStateListener(listener)
                cont.invokeOnCancellation {
                    runCatching { auth.removeAuthStateListener(listener) }
                }
            }
        }
    }

    suspend fun isAdmin(user: FirebaseUser): Boolean {
        if (user.email.equals(ADMIN_EMAIL, ignoreCase = true)) return true
        return try {
            val snap = withTimeoutOrNull(10_000L) {
                FirebaseFirestore.getInstance()
                    .collection("users")
                    .document(user.uid)
                    .get()
                    .await()
            } ?: return false
            snap.getBoolean("isAdmin") == true || snap.getString("role") == "administrator"
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            false
        }
    }
}

