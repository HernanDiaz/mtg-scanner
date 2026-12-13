package com.hernan.mtgscanner.data

import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.content.ByteArrayContent
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.random.Random

/** La cuenta de Google de cada plataforma, con permiso solo para la carpeta oculta de la app en Drive. */
interface DriveAuth {
    /** Token de acceso sin mostrar nada; null si no hay cuenta conectada (o no se puede ahora). */
    suspend fun accessToken(): String?

    /** El token ha dejado de valer (401): que el siguiente sea nuevo. */
    suspend fun invalidate(token: String)

    /** Quita el permiso y olvida la cuenta. */
    suspend fun signOut()

    /** Nombre del móvil, para decir de dónde viene una copia ("Pixel 8", "iPhone"). */
    val deviceName: String
}

/**
 * Sincronización con Google Drive: una copia de la colección (cartas, mazos y sus listas,
 * deseos, historial de valor y avisos) en la carpeta oculta de la app en el Drive del usuario.
 * No se juntan cambios carta a carta: gana la copia más reciente, y si han cambiado las dos
 * (este móvil y otro) se pregunta. Los precios no se copian (se vuelven a descargar) ni las
 * fotos de las cartas (se quedan en cada móvil).
 */
class DriveSync(
    private val store: CollectionStore,
    private val auth: DriveAuth,
    private val printing: suspend () -> (String) -> CardPrinting?,
    private val photos: CardPhotos?,
    private val prefs: Prefs = platformPrefs("drive_sync"),
    private val drive: DriveFiles = HttpDriveFiles(auth),
) {
    /** Una copia en Drive. [stamp]: quién y cuándo la subió (cambia en cada subida). */
    data class Remote(val id: String, val stamp: String, val hash: String?, val device: String, val savedAt: Long, val cards: Int)

    sealed interface Outcome {
        data object UpToDate : Outcome
        data object Uploaded : Outcome
        data class Downloaded(val device: String, val cards: Int) : Outcome
        /** Han cambiado este móvil y la copia de Drive: hay que elegir ([resolve]). */
        data class Conflict(val remote: Remote) : Outcome
        data object NotConnected : Outcome
        /** La copia la hizo una versión más nueva de la app. */
        data object TooNew : Outcome
        data class Failed(val message: String) : Outcome
    }

    data class State(
        val connected: Boolean = false,
        val account: String? = null,
        val lastSync: Long? = null,
        val running: Boolean = false,
        val conflict: Remote? = null,
        val last: Outcome? = null,
    )

    private val _state = MutableStateFlow(
        State(prefs.getBoolean(K_ENABLED, false), prefs.getString(K_ACCOUNT, null), prefs.getLong(K_LAST, 0L).takeIf { it > 0 })
    )
    val state: StateFlow<State> = _state
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Lo que hay que contar aunque no se esté mirando: que se bajó otra copia o que la app es antigua. */
    private val _notices = MutableSharedFlow<Outcome>(extraBufferCapacity = 4)
    val notices: SharedFlow<Outcome> = _notices

    /** Sincroniza en segundo plano (al abrir la app y al dejarla); no hace nada sin cuenta conectada. */
    fun syncSoon() {
        if (_state.value.connected) scope.launch { sync() }
    }

    /** "Ahora no" en el conflicto: se vuelve a preguntar en la próxima sincronización. */
    fun postponeConflict() = _state.update { it.copy(conflict = null) }

    /** Este móvil, para reconocer sus propias copias. */
    private val deviceId: String = prefs.getString(K_DEVICE, null) ?: Random.nextLong().toULong().toString(16).also {
        prefs.edit().putString(K_DEVICE, it).apply()
    }

    /** Tras conectar la cuenta: se guarda y se sincroniza. */
    suspend fun connected(): Outcome {
        prefs.edit().putBoolean(K_ENABLED, true).apply()
        _state.update { it.copy(connected = true) }
        runCatching {
            val token = auth.accessToken() ?: return@runCatching
            val email = drive.account(token)
            prefs.edit().putString(K_ACCOUNT, email).apply()
            _state.update { it.copy(account = email) }
        }
        return sync()
    }

    /** Desconecta la cuenta; con [deleteRemote], antes borra la copia de Drive. */
    suspend fun disconnect(deleteRemote: Boolean): Boolean = mutex.withLock {
        val deleted = if (!deleteRemote) true else runCatching {
            val token = auth.accessToken() ?: return@runCatching false
            drive.find(token)?.let { r -> drive.delete(token, r.id) }
            true
        }.getOrDefault(false)
        if (!deleted) return false
        runCatching { auth.signOut() }
        prefs.edit().remove(K_ENABLED).remove(K_ACCOUNT).remove(K_STAMP).remove(K_HASH).remove(K_LAST).apply()
        _state.value = State()
        true
    }

    /** Sube o baja lo que haga falta. No hace nada sin cuenta conectada. */
    suspend fun sync(): Outcome = run { token -> syncWith(token) }

    /** Tras un conflicto: quedarse con la copia de Drive ([useRemote]) o con la de este móvil. */
    suspend fun resolve(useRemote: Boolean): Outcome = run { token ->
        val remote = drive.find(token)
        if (useRemote && remote != null) download(token, remote) else upload(token, snapshot(), remote?.id)
    }

    private suspend fun run(block: suspend (String) -> Outcome): Outcome {
        if (!_state.value.connected) return Outcome.NotConnected
        return mutex.withLock {
            _state.update { it.copy(running = true) }
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val token = auth.accessToken() ?: return@withContext Outcome.Failed("no token")
                    block(token)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Outcome.Failed(e.message ?: e.toString())
                }
            }
            val now = nowMillis()
            val ok = outcome is Outcome.UpToDate || outcome is Outcome.Uploaded || outcome is Outcome.Downloaded
            if (ok) prefs.edit().putLong(K_LAST, now).apply()
            if (outcome is Outcome.Downloaded || outcome is Outcome.TooNew) _notices.tryEmit(outcome)
            _state.update {
                it.copy(running = false, last = outcome, lastSync = if (ok) now else it.lastSync,
                    conflict = (outcome as? Outcome.Conflict)?.remote)
            }
            outcome
        }
    }

    private suspend fun syncWith(token: String): Outcome {
        val local = snapshot()
        val remote = drive.find(token) ?: return upload(token, local, null)
        val localChanged = local.hash != prefs.getString(K_HASH, null) && !(prefs.getString(K_HASH, null) == null && store.isEmpty())
        val remoteChanged = remote.stamp != prefs.getString(K_STAMP, null)
        return when {
            !remoteChanged && !localChanged -> Outcome.UpToDate
            !remoteChanged -> upload(token, local, remote.id)
            remote.hash == local.hash -> { remember(remote.stamp, local.hash); Outcome.UpToDate }
            !localChanged -> download(token, remote)
            else -> Outcome.Conflict(remote)
        }
    }

    // ------------------------------------------------------------------ copia

    private class Snapshot(val json: String, val hash: String, val cards: Int)

    @OptIn(ExperimentalEncodingApi::class)
    private fun snapshot(): Snapshot {
        val tables = store.dumpTables()
        val json = buildJsonObject {
            put("format", FORMAT)
            put("schema", CollectionStore.VERSION)
            putJsonObject("tables") {
                for ((name, t) in tables) {
                    put(name, buildJsonObject {
                        put("columns", JsonArray(t.columns.map(::JsonPrimitive)))
                        put("rows", buildJsonArray { t.rows.forEach { r -> add(JsonArray(r.map(::encode))) } })
                    })
                }
            }
        }.toString()
        // Huella sin depender del orden de las filas.
        val hash = fnv64(tables.flatMap { (name, t) -> listOf(name + t.columns) + t.rows.map { r -> r.map(::encode).toString() }.sorted() })
        return Snapshot(json, hash, tables["entries"]?.rows?.size ?: 0)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun encode(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is Long -> JsonPrimitive(v)
        is Int -> JsonPrimitive(v)
        is Double -> JsonPrimitive(v)
        is ByteArray -> buildJsonObject { put("b64", Base64.encode(v)) }
        else -> JsonPrimitive(v.toString())
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun decode(e: JsonElement): Any? = when {
        e is JsonNull -> null
        e is JsonObject -> e["b64"]?.jsonPrimitive?.content?.let { Base64.decode(it) }
        e is JsonPrimitive && e.isString -> e.content
        e is JsonPrimitive -> e.longOrNull ?: e.doubleOrNull ?: e.content
        else -> null
    }

    private suspend fun upload(token: String, local: Snapshot, existingId: String?): Outcome {
        val savedAt = nowMillis()
        val stamp = "$deviceId-$savedAt"
        val remote = Remote(existingId ?: "", stamp, local.hash, auth.deviceName.take(60), savedAt, local.cards)
        drive.upload(token, remote, local.json)
        remember(stamp, local.hash)
        return Outcome.Uploaded
    }

    private suspend fun download(token: String, remote: Remote): Outcome {
        val text = drive.download(token, remote.id)
        val root = Json.parseToJsonElement(text).jsonObject
        if (root["schema"]!!.jsonPrimitive.int > CollectionStore.VERSION || root["format"]!!.jsonPrimitive.int > FORMAT) {
            return Outcome.TooNew
        }
        val tables = root["tables"]!!.jsonObject.mapValues { (_, t) ->
            val o = t.jsonObject
            CollectionStore.TableDump(
                o["columns"]!!.jsonArray.map { it.jsonPrimitive.content },
                o["rows"]!!.jsonArray.map { r -> r.jsonArray.map(::decode) },
            )
        }
        val find = printing()
        val (before, after) = store.replaceTables(tables, find)
        // Las fotos van por copia (id) y son de este móvil: se quedan las que siguen siendo de la misma carta.
        photos?.removeOrphans(after.filter { (id, card) -> before[id] == card }.keys)
        remember(remote.stamp, snapshot().hash)
        return Outcome.Downloaded(remote.device, remote.cards)
    }

    private fun remember(stamp: String, hash: String) {
        prefs.edit().putString(K_STAMP, stamp).putString(K_HASH, hash).apply()
    }

    private companion object {
        const val FORMAT = 1
        const val K_ENABLED = "enabled"
        const val K_ACCOUNT = "account"
        const val K_STAMP = "remote_stamp"
        const val K_HASH = "local_hash"
        const val K_LAST = "last_sync"
        const val K_DEVICE = "device_id"
    }
}

/**
 * Desactivada de momento: necesita un proyecto de Google Cloud con su pantalla de permiso y
 * los clientes OAuth (Android: paquete + SHA-1 de cada firma; iOS: id del cliente en el
 * Info.plist como GoogleClientID). Con false, la opción no aparece y no se sincroniza nada.
 */
const val DRIVE_SYNC_ENABLED = false

/** Ámbito del permiso: solo la carpeta oculta de la app (no ve el resto del Drive). */
const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

/** El fichero de la copia en Drive. */
interface DriveFiles {
    suspend fun find(token: String): DriveSync.Remote?
    /** Crea el fichero (id vacío) o lo sustituye. */
    suspend fun upload(token: String, info: DriveSync.Remote, json: String)
    suspend fun download(token: String, id: String): String
    suspend fun delete(token: String, id: String)
    suspend fun account(token: String): String?
}

/** La API REST de Drive v3, en la carpeta oculta de la app (appDataFolder). */
class HttpDriveFiles(private val auth: DriveAuth) : DriveFiles {

    override suspend fun find(token: String): DriveSync.Remote? {
        val q = "name = '$FILE_NAME'".encodeURLParameter()
        val res = request(token) { t ->
            http.get("$API/files?spaces=appDataFolder&q=$q&orderBy=modifiedTime%20desc&fields=files(id,appProperties)") { bearer(t) }
        }
        val file = Json.parseToJsonElement(res.bodyAsText()).jsonObject["files"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
        val p = file["appProperties"]?.jsonObject
        fun prop(k: String) = p?.get(k)?.jsonPrimitive?.content
        val id = file["id"]!!.jsonPrimitive.content
        return DriveSync.Remote(
            id = id, stamp = prop("stamp") ?: id, hash = prop("hash"), device = prop("device") ?: "?",
            savedAt = prop("savedAt")?.toLongOrNull() ?: 0L, cards = prop("cards")?.toIntOrNull() ?: 0,
        )
    }

    override suspend fun upload(token: String, info: DriveSync.Remote, json: String) {
        val meta = buildJsonObject {
            put("name", FILE_NAME)
            if (info.id.isEmpty()) put("parents", JsonArray(listOf(JsonPrimitive("appDataFolder"))))
            putJsonObject("appProperties") {
                put("stamp", info.stamp); put("hash", info.hash); put("device", info.device)
                put("savedAt", info.savedAt.toString()); put("cards", info.cards.toString())
            }
        }.toString()
        val boundary = "mtgscanner-" + Random.nextLong().toULong().toString(16)
        val body = ("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
            "--$boundary\r\nContent-Type: application/json\r\n\r\n$json\r\n--$boundary--\r\n").encodeToByteArray()
        val content = ByteArrayContent(body, ContentType.parse("multipart/related; boundary=$boundary"))
        request(token) { t ->
            if (info.id.isEmpty()) http.post("$UPLOAD/files?uploadType=multipart&fields=id") { bearer(t); setBody(content) }
            else http.patch("$UPLOAD/files/${info.id}?uploadType=multipart&fields=id") { bearer(t); setBody(content) }
        }
    }

    override suspend fun download(token: String, id: String): String =
        request(token) { t -> http.get("$API/files/$id?alt=media") { bearer(t) } }.bodyAsText()

    override suspend fun delete(token: String, id: String) {
        request(token) { t -> http.delete("$API/files/$id") { bearer(t) } }
    }

    override suspend fun account(token: String): String? {
        val res = request(token) { t -> http.get("$API/about?fields=user(emailAddress)") { bearer(t) } }
        return Json.parseToJsonElement(res.bodyAsText()).jsonObject["user"]?.jsonObject?.get("emailAddress")?.jsonPrimitive?.content
    }

    /** Hace la petición; si el token ha caducado (401), una vez más con uno nuevo. */
    private suspend fun request(token: String, call: suspend (String) -> HttpResponse): HttpResponse {
        var res = call(token)
        if (res.status == HttpStatusCode.Unauthorized) {
            auth.invalidate(token)
            res = call(auth.accessToken() ?: error("401"))
        }
        if (!res.status.isSuccess()) error("Drive ${res.status.value}: ${res.bodyAsText().take(200)}")
        return res
    }

    private fun HttpRequestBuilder.bearer(token: String) = header("Authorization", "Bearer $token")

    private companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val FILE_NAME = "mtgscanner-collection.json"
    }
}
