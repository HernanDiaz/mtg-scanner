package com.hernan.mtgscanner.ui

import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable

@Composable
actual fun rememberOpenDocument(onPicked: (String) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onPicked(it.toString()) }
    }
    return { launcher.launch(arrayOf("*/*")) }
}

@Composable
actual fun rememberCreateDocument(mime: String, onCreated: (String) -> Unit): (suggestedName: String) -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
        uri?.let { onCreated(it.toString()) }
    }
    return { name -> launcher.launch(name) }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)

@Composable
actual fun rememberNotificationPermission(): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return {
        if (android.os.Build.VERSION.SDK_INT >= 33) launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
}

@Composable
actual fun rememberDriveSignIn(onResult: (error: String?) -> Unit): () -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val done = androidx.compose.runtime.rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val error = when {
            r.resultCode != android.app.Activity.RESULT_OK -> ""
            else -> runCatching {
                com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(context)
                    .getAuthorizationResultFromIntent(r.data).accessToken
            }.fold({ if (it != null) null else "no token" }, { it.message ?: it.toString() })
        }
        if (error == null) com.hernan.mtgscanner.data.AndroidDriveAuth(context).signedIn()
        done.value(error)
    }
    return {
        scope.launch {
            runCatching { com.hernan.mtgscanner.data.AndroidDriveAuth.authorize(context) }.fold(
                { res ->
                    val pending = res.pendingIntent
                    if (res.hasResolution() && pending != null) {
                        launcher.launch(androidx.activity.result.IntentSenderRequest.Builder(pending.intentSender).build())
                    } else {
                        com.hernan.mtgscanner.data.AndroidDriveAuth(context).signedIn()
                        done.value(null)
                    }
                },
                { e -> done.value(e.message ?: e.toString()) },
            )
        }
    }
}
