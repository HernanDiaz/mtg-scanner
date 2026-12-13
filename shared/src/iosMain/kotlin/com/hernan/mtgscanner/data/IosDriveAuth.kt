package com.hernan.mtgscanner.data

import com.hernan.mtgscanner.ui.toNSData
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import platform.AuthenticationServices.ASPresentationAnchor
import platform.AuthenticationServices.ASWebAuthenticationPresentationContextProvidingProtocol
import platform.AuthenticationServices.ASWebAuthenticationSession
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLComponents
import platform.Foundation.NSURLQueryItem
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlock
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.UIKit.UIApplication
import platform.UIKit.UIDevice
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.random.Random

/**
 * La cuenta de Google en iPhone, sin SDK: OAuth 2 con PKCE en la ventana segura del sistema
 * (ASWebAuthenticationSession), con el cliente OAuth "iOS" de Google Cloud. Solo se pide la
 * carpeta oculta de la app en Drive. El token para renovar el acceso se guarda en el llavero.
 *
 * El id del cliente va en el Info.plist (GoogleClientID, ver iosApp/project.yml); sin él la
 * opción de Drive no aparece.
 */
class IosDriveAuth : DriveAuth {
    val clientId: String? = (NSBundle.mainBundle.objectForInfoDictionaryKey("GoogleClientID") as? String)
        ?.takeIf { it.endsWith(".apps.googleusercontent.com") }

    override val deviceName: String = UIDevice.currentDevice.model

    private var access: String? = null
    private var expiresAt = 0L
    /** La ventana de Google mientras está abierta (si no, se libera y se cierra). */
    private var session: ASWebAuthenticationSession? = null
    private val anchor = AnchorProvider()

    private val scheme get() = "com.googleusercontent.apps." + clientId!!.removeSuffix(".apps.googleusercontent.com")
    private val redirectUri get() = "$scheme:/oauth2redirect"

    override suspend fun accessToken(): String? {
        access?.takeIf { nowMillis() < expiresAt - 60_000 }?.let { return it }
        val id = clientId ?: return null
        val refresh = Keychain.get(K_REFRESH) ?: return null
        val res = http.submitForm(TOKEN_URL, parameters {
            append("client_id", id); append("refresh_token", refresh); append("grant_type", "refresh_token")
        })
        val body = res.bodyAsText()
        if (!res.status.isSuccess()) {
            // Permiso quitado desde la cuenta de Google: hay que volver a conectar.
            if ("invalid_grant" in body) Keychain.delete(K_REFRESH)
            return null
        }
        return remember(body)
    }

    override suspend fun invalidate(token: String) {
        if (access == token) access = null
    }

    override suspend fun signOut() {
        Keychain.get(K_REFRESH)?.let { t -> runCatching { http.submitForm(REVOKE_URL, parameters { append("token", t) }) } }
        Keychain.delete(K_REFRESH)
        access = null
    }

    /** Abre la ventana de Google. Devuelve null si se conectó, "" si se canceló, o el error. */
    @OptIn(ExperimentalEncodingApi::class)
    suspend fun signIn(): String? {
        val id = clientId ?: return "no client id"
        val verifier = Base64.UrlSafe.encode(Random.nextBytes(48)).trimEnd('=')
        val challenge = Base64.UrlSafe.encode(sha256(verifier.encodeToByteArray())).trimEnd('=')
        val url = AUTH_URL + "?client_id=" + id.encodeURLParameter() +
            "&redirect_uri=" + redirectUri.encodeURLParameter() +
            "&response_type=code&scope=" + DRIVE_APPDATA_SCOPE.encodeURLParameter() +
            "&code_challenge=$challenge&code_challenge_method=S256"
        val callback = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Result<NSURL?>> { cont ->
                val s = ASWebAuthenticationSession(NSURL(string = url), scheme) { result, error ->
                    session = null
                    cont.resume(if (error != null) Result.failure(Exception(error.code.toString())) else Result.success(result))
                }
                s.presentationContextProvider = anchor
                session = s
                if (!s.start()) { session = null; cont.resume(Result.failure(Exception("start"))) }
                cont.invokeOnCancellation { s.cancel() }
            }
        }
        // 1 = el usuario cerró la ventana (ASWebAuthenticationSessionErrorCodeCanceledLogin).
        val returned = callback.getOrElse { e -> return if (e.message == "1") "" else e.message }
        val items = NSURLComponents(returned!!, resolvingAgainstBaseURL = false).queryItems.orEmpty().filterIsInstance<NSURLQueryItem>()
        fun item(name: String) = items.firstOrNull { it.name == name }?.value
        val code = item("code") ?: return item("error") ?: "no code"
        val res = http.submitForm(TOKEN_URL, parameters {
            append("client_id", id); append("code", code); append("code_verifier", verifier)
            append("grant_type", "authorization_code"); append("redirect_uri", redirectUri)
        })
        val body = res.bodyAsText()
        if (!res.status.isSuccess()) return body.take(200)
        val refresh = Json.parseToJsonElement(body).jsonObject["refresh_token"]?.jsonPrimitive?.content ?: return "no refresh token"
        Keychain.set(K_REFRESH, refresh)
        remember(body)
        return null
    }

    private fun remember(body: String): String? {
        val o = Json.parseToJsonElement(body).jsonObject
        access = o["access_token"]?.jsonPrimitive?.content
        expiresAt = nowMillis() + (o["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600) * 1000
        return access
    }

    private fun sha256(data: ByteArray): ByteArray {
        val out = UByteArray(CC_SHA256_DIGEST_LENGTH)
        data.usePinned { d -> out.usePinned { o -> CC_SHA256(d.addressOf(0), data.size.convert(), o.addressOf(0)) } }
        return out.toByteArray()
    }

    private class AnchorProvider : NSObject(), ASWebAuthenticationPresentationContextProvidingProtocol {
        override fun presentationAnchorForWebAuthenticationSession(session: ASWebAuthenticationSession): ASPresentationAnchor {
            val scenes = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
            return scenes.flatMap { it.windows.filterIsInstance<UIWindow>() }.firstOrNull { it.isKeyWindow() }
                ?: scenes.firstOrNull()?.windows?.firstOrNull() as? UIWindow ?: UIWindow()
        }
    }

    private companion object {
        const val AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
        const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        const val REVOKE_URL = "https://oauth2.googleapis.com/revoke"
        const val K_REFRESH = "google_refresh_token"
    }
}

/** Textos guardados en el llavero de iOS (solo esta app los ve). */
private object Keychain {
    private const val SERVICE = "com.hernan.mtgscanner.drive"

    fun set(account: String, value: String) {
        delete(account)
        val data = value.encodeToByteArray().toNSData()
        query(account, kSecValueData to CFBridgingRetain(data), kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlock) { q ->
            SecItemAdd(q, null)
        }
    }

    fun get(account: String): String? = memScoped {
        val result = alloc<CFTypeRefVar>()
        val status = query(account, kSecReturnData to kCFBooleanTrue, kSecMatchLimit to kSecMatchLimitOne) { q ->
            SecItemCopyMatching(q, result.ptr)
        }
        if (status != errSecSuccess) return null
        val data = CFBridgingRelease(result.value) as? NSData ?: return null
        NSString.create(data, NSUTF8StringEncoding)?.toString()
    }

    fun delete(account: String) {
        query(account) { q -> SecItemDelete(q) }
    }

    private fun <T> query(account: String, vararg extra: Pair<CFStringRef?, CFTypeRef?>, block: (CFMutableDictionaryRef?) -> T): T {
        val service = CFBridgingRetain(SERVICE)
        val acc = CFBridgingRetain(account)
        val q = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        CFDictionaryAddValue(q, kSecClass, kSecClassGenericPassword)
        CFDictionaryAddValue(q, kSecAttrService, service)
        CFDictionaryAddValue(q, kSecAttrAccount, acc)
        extra.forEach { (k, v) -> CFDictionaryAddValue(q, k, v) }
        try {
            return block(q)
        } finally {
            CFRelease(q)
            CFRelease(service)
            CFRelease(acc)
            // Lo que se retuvo para la consulta (los datos al guardar).
            extra.firstOrNull { it.first == kSecValueData }?.second?.let(::CFRelease)
        }
    }
}
