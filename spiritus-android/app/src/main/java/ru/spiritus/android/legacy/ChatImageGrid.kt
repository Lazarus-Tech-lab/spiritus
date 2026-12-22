package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.imageGridRows
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.legacy.components.RemoteImage

/** Сетка фото в сообщении (#163): строки по [imageGridRows], квадратные ячейки; одиночная верхняя — шире. */
@Composable
internal fun ImageGrid(
    images: List<AttachmentResponse>,
    secretKey: ByteArray?,
    onImageClick: (AttachmentResponse) -> Unit
) {
    val rows = imageGridRows(images.size)
    var index = 0
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
        for (count in rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
                repeat(count) {
                    val att = images[index++]
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(if (count == 1) 16f / 10f else 1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onImageClick(att) }
                    ) {
                        RemoteImage(
                            path = "/api/attachments/${att.id}/content?variant=thumb",
                            modifier = Modifier.matchParentSize(),
                            authenticated = true,
                            transformBytes = secretKey?.let { key -> { data -> SecretCrypto.decryptFile(key, data) } },
                            contentScale = ContentScale.Crop
                        )
                    }
                }
            }
        }
    }
}
