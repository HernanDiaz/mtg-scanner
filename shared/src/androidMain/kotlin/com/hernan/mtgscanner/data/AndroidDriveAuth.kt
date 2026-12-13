package com.hernan.mtgscanner.data

import android.content.Context
import android.os.Build
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import io.ktor.client.request.forms.submitForm
import io.ktor.http.parameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * La cuenta de Google en Android (Google Identity Services): pide permiso solo para la
 * carpeta oculta de la app en Drive. Google recuerda el permiso: después los tokens se
 * obtienen sin mostrar nada. Para Google, la app se identifica por su paquete y la huella
 * de su firma (cliente OAuth "Android" en Google Cloud).
 */
class AndroidDriveAuth(private val context: Context) : DriveAuth {
    private val prefs = context.getSharedPreferences("drive_auth", Context.MODE_PRIVATE)

    override val deviceName: String = Build.MODEL ?: "Android"

    override suspend fun accessToken(): String? {
        if (!prefs.getBoolean(K_SIGNED_IN, false)) return null
        val result = runCatching { authorize(context) }.getOrNull() ?: return null
        return if (result.hasResolution()) null else result.accessToken
    }

    override suspend fun invalidate(token: String) = withContext(Dispatchers.IO) {
        runCatching { GoogleAuthUtil.clearToken(context, token) }
        Unit
    }

    override suspend fun signOut() {
        val token = accessToken()
        prefs.edit().putBoolean(K_SIGNED_IN, false).apply()
        if (token != null) {
            runCatching { http.submitForm("https://oauth2.googleapis.com/revoke", parameters { append("token", token) }) }
            invalidate(token)
        }
    }

    /** Tras dar permiso en la pantalla de Google. */
    fun signedIn() = prefs.edit().putBoolean(K_SIGNED_IN, true).apply()

    companion object {
        private const val K_SIGNED_IN = "signed_in"

        val request: AuthorizationRequest = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_APPDATA_SCOPE)))
            .build()

        suspend fun authorize(context: Context): AuthorizationResult =
            Identity.getAuthorizationClient(context).authorize(request).await()
    }
}

/** Espera a una tarea de Play Services. */
suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
