package com.hernan.mtgscanner.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.hernan.mtgscanner.scan.IosPagePhoto
import com.hernan.mtgscanner.scan.PagePhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.UIKit.UIImage
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.darwin.NSObject

/** UIKit no retiene el delegado de la cámara: se guarda aquí mientras está abierta. */
private var cameraDelegate: CameraDelegate? = null

/** La cámara del sistema (foto a resolución completa) o la fototeca ([pickPhoto]). */
@Composable
actual fun rememberPagePhotoSource(onPhoto: (PagePhoto?) -> Unit): PagePhotoSource {
    val scope = rememberCoroutineScope()
    val deliver by rememberUpdatedState(onPhoto)
    fun load(image: UIImage?) {
        if (image == null) { deliver(null); return }
        scope.launch {
            val photo = withContext(Dispatchers.Default) { runCatching { IosPagePhoto.from(image, PAGE_MAX_SIDE) }.getOrNull() }
            deliver(photo)
        }
    }
    return remember {
        PagePhotoSource(
            takePhoto = {
                val camera = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
                if (!UIImagePickerController.isSourceTypeAvailable(camera)) {
                    pickPhoto { load(it) }
                } else {
                    val picker = UIImagePickerController()
                    picker.sourceType = camera
                    val delegate = CameraDelegate { image -> cameraDelegate = null; load(image) }
                    cameraDelegate = delegate
                    picker.delegate = delegate
                    topViewController()?.presentViewController(picker, animated = true, completion = null)
                }
            },
            pickPhoto = { pickPhoto { load(it) } },
        )
    }
}

private class CameraDelegate(private val onImage: (UIImage?) -> Unit) :
    NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {

    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        onImage(didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage)
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        picker.dismissViewControllerAnimated(true, completion = null)
        onImage(null)
    }
}
