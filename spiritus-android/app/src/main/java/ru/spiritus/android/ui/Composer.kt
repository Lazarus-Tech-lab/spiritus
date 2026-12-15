@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package ru.spiritus.android.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.spiritus.android.R

/**
 * Поле ввода как в Telegram (ROADMAP 2.1):
 * `[😊 | Сообщение…            | 📎] [🎤/⭕ или ➤]`.
 *
 * Принимает картинки/GIF из буфера обмена и с клавиатуры (2.3): [onMediaReceived]
 * получает Uri (их нужно сразу скопировать — право на чтение временное).
 */
private val VideoMediaType = MediaType("video/*")

@Composable
fun ChatComposer(
    state: TextFieldState,
    panelOpen: Boolean,
    onTogglePanel: () -> Unit,
    onFieldFocused: () -> Unit,
    onAttach: () -> Unit,
    onMediaReceived: (List<Uri>) -> Unit,
    canSend: Boolean,
    sending: Boolean,
    onSend: () -> Unit,
    recordButton: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnMedia by rememberUpdatedState(onMediaReceived)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFieldFocused() }

    Row(
        modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.weight(1f)
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                IconButton(onClick = onTogglePanel) {
                    Icon(
                        if (panelOpen) Icons.Filled.Keyboard else Icons.Filled.EmojiEmotions,
                        contentDescription = stringResource(R.string.emoji_picker),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BasicTextField(
                    state = state,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 14.dp)
                        .contentReceiver { content ->
                            // Только картинки/видео: текстовые вставки (в т.ч. ссылки) остаются обычным текстом.
                            if (!content.hasMediaType(MediaType.Image) && !content.hasMediaType(VideoMediaType)) {
                                return@contentReceiver content
                            }
                            val received = mutableListOf<Uri>()
                            val rest = content.consume { item ->
                                val uri = item.uri
                                if (uri != null) {
                                    received += uri
                                    true
                                } else false
                            }
                            if (received.isNotEmpty()) currentOnMedia(received)
                            rest
                        },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
                    interactionSource = interaction,
                    decorator = { inner ->
                        Box {
                            if (state.text.isEmpty()) {
                                Text(
                                    stringResource(R.string.chat_message_hint),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            inner()
                        }
                    }
                )
                IconButton(onClick = onAttach) {
                    Icon(
                        Icons.Filled.AttachFile,
                        contentDescription = stringResource(R.string.chat_attach),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        AnimatedContent(
            targetState = canSend,
            transitionSpec = { (scaleIn() + fadeIn()) togetherWith (scaleOut() + fadeOut()) },
            label = "composer-action"
        ) { showSend ->
            if (showSend) {
                FilledIconButton(
                    onClick = onSend,
                    enabled = !sending,
                    shape = CircleShape,
                    modifier = Modifier.size(48.dp)
                ) {
                    if (sending) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.common_send))
                }
            } else {
                recordButton()
            }
        }
    }
}
