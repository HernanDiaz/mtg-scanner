package com.hernan.mtgscanner.ui

import androidx.compose.runtime.Composable
import com.hernan.mtgscanner.scan.PagePhoto

/** Hacer una foto a resolución completa o elegirla de la galería, para leer una página de carpeta. */
class PagePhotoSource(val takePhoto: () -> Unit, val pickPhoto: () -> Unit)

/** [onPhoto] recibe la foto ya preparada (derecha y reducida a [PAGE_MAX_SIDE]) o null si se canceló. */
@Composable
expect fun rememberPagePhotoSource(onPhoto: (PagePhoto?) -> Unit): PagePhotoSource

/** Lado mayor de la foto de página: con 4000 px la letra pequeña de 9 cartas aún se lee. */
const val PAGE_MAX_SIDE = 4000
