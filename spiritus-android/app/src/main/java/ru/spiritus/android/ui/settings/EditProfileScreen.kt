package ru.spiritus.android.ui.settings

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppPermissions
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.layoutGravity
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.CropDialog
import ru.spiritus.android.ui.widgets.settingsGroup
import java.io.ByteArrayOutputStream
import java.io.File

/** «Редактировать профиль»: фото (галерея / камера / удалить; GIF — без кадрирования, #173), имя и статус. */
class EditProfileScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.EditProfile
    override val titleRes: Int get() = R.string.profile_edit_title
    private val avatar by lazy { AvatarView(context, 112.dp) }
    private lateinit var name: EditText
    private lateinit var status: EditText
    private var filled = false

    override fun onShown() { vm.selfUser.watch { rebuild() } }

    override fun content(col: LinearLayout) {
        val u = vm.selfUser.value
        (avatar.parent as? android.view.ViewGroup)?.removeView(avatar)
        col.add(avatar, 112.dp, 112.dp) { layoutGravity = Gravity.CENTER_HORIZONTAL; margins(top = 8.dp); clickable(56f.dp) { photoMenu() } }
        if (u != null) avatar.set(u.displayName, u.id, Images.versioned(u.avatarUrl?.let { vm.api.absoluteUrl(it) }, u.updatedAt), scope)
        col.text(string(R.string.profile_change_photo), Type.Tab) { color { it.link }; gravity = Gravity.CENTER; layoutGravity = Gravity.CENTER_HORIZONTAL; clickable(8f.dp) { photoMenu() } }
        val prevName = if (::name.isInitialized) name.text.toString() else null
        val prevStatus = if (::status.isInitialized) status.text.toString() else null
        col.settingsGroup(null) {
            text(string(R.string.profile_name_field), Type.Section, MATCH) { color { it.link }; setPadding(18.dp, 8.dp, 18.dp, 4.dp) }
            name = add(textField(context, string(R.string.profile_name_field)), MATCH, 48.dp) { margins(start = 12.dp, end = 12.dp) }
            text(string(R.string.profile_status_text), Type.Section, MATCH) { color { it.link }; setPadding(18.dp, 12.dp, 18.dp, 4.dp) }
            status = add(textField(context, string(R.string.profile_status_hint)), MATCH, 48.dp) { margins(start = 12.dp, end = 12.dp, bottom = 12.dp) }
        }
        name.setText(prevName ?: u?.displayName.orEmpty())
        status.setText(prevStatus ?: u?.statusText.orEmpty())
        if (u != null) filled = true
        col.button(string(R.string.common_save)) { save() }
    }

    private fun save() = launch {
        val n = name.text.toString().trim()
        if (n.isEmpty()) return@launch
        try {
            vm.onProfileUpdated(vm.api.updateMe(n, status.text.toString().trim().take(255)))
            app.toast(string(R.string.profile_saved))
            close()
        } catch (e: Exception) { app.toast(apiErrorText(context, e)) }
    }

    private fun photoMenu() {
        val items = mutableListOf(
            MenuItem(string(R.string.attach_gallery), R.drawable.ic_image) {
                app.launch(ActivityResultContracts.PickVisualMedia(), PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) { uri -> uri?.let { picked(it) } }
            },
            MenuItem(string(R.string.attach_camera), R.drawable.ic_camera) { camera() },
        )
        if (vm.selfUser.value?.avatarUrl != null) items += MenuItem(string(R.string.common_delete), R.drawable.ic_trash, danger = true) {
            launch { runCatching { vm.onProfileUpdated(vm.api.deleteAvatar()) }.onFailure { app.toast(apiErrorText(context, it)) } }
        }
        app.overlays.show(Sheet(context, string(R.string.profile_change_photo), items))
    }

    private fun camera() {
        app.requestPermissions(arrayOf(Manifest.permission.CAMERA), R.string.perm_camera_denied, { AppPermissions.has(context, Manifest.permission.CAMERA) }) { ok ->
            if (!ok) return@requestPermissions
            val f = File(File(context.cacheDir, "photos").apply { mkdirs() }, "avatar_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
            app.launch(ActivityResultContracts.TakePicture(), uri) { done -> if (done) picked(uri) }
        }
    }

    private fun picked(uri: Uri) = launch {
        // #173: анимированная аватарка (GIF) уходит как есть — кадрирование убило бы анимацию.
        if (context.contentResolver.getType(uri) == "image/gif") {
            runCatching { vm.onProfileUpdated(vm.api.uploadAvatarFromUri(uri)) }.onFailure { app.toast(apiErrorText(context, it)) }
            return@launch
        }
        val bmp = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull() } ?: return@launch
        app.overlays.show(CropDialog(context, bmp) { cropped ->
            launch {
                val bytes = withContext(Dispatchers.IO) { ByteArrayOutputStream().also { cropped.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray() }
                runCatching { vm.onProfileUpdated(vm.api.uploadAvatarBytes(bytes, "avatar.jpg", "image/jpeg")) }.onFailure { app.toast(apiErrorText(context, it)) }
            }
        })
    }
}
