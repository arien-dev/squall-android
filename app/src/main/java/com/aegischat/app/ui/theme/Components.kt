package com.aegischat.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.BitmapFactory
import com.aegischat.app.SquallApp
import com.aegischat.app.data.api.AvatarUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SquallTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    onTrailingClick: (() -> Unit)? = null,
) {
    val colors = SquallThemeTokens.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        label = label?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it, color = colors.secondary) } },
        singleLine = singleLine,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        leadingIcon = leadingIcon?.let { { Icon(it, contentDescription = null, tint = colors.secondary) } },
        trailingIcon = if (trailingIcon != null) {
            {
                Icon(
                    trailingIcon,
                    contentDescription = null,
                    tint = colors.secondary,
                    modifier = if (onTrailingClick != null) Modifier.clickable { onTrailingClick() } else Modifier,
                )
            }
        } else null,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.fill,
            unfocusedContainerColor = colors.fill,
            disabledContainerColor = colors.fill,
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent,
            disabledBorderColor = Color.Transparent,
            errorBorderColor = colors.danger,
            cursorColor = colors.accent,
            focusedTextColor = colors.text,
            unfocusedTextColor = colors.text,
            focusedLabelColor = colors.secondary,
            unfocusedLabelColor = colors.secondary,
            focusedPlaceholderColor = colors.secondary,
            unfocusedPlaceholderColor = colors.secondary,
        ),
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 17.sp, color = colors.text),
    )
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
) {
    val colors = SquallThemeTokens.colors
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 50.dp),
        enabled = enabled && !loading,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.accentFill,
            contentColor = Color.White,
            disabledContainerColor = colors.accentFill.copy(alpha = 0.45f),
            disabledContentColor = Color.White.copy(alpha = 0.8f),
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SquallCard(
    modifier: Modifier = Modifier,
    corner: Dp = 22.dp,
    content: @Composable () -> Unit,
) {
    val colors = SquallThemeTokens.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(corner),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.separator),
        shadowElevation = if (colors.isDark) 0.dp else 3.dp,
        tonalElevation = 0.dp,
    ) {
        content()
    }
}

@Composable
fun SquallSettingsGroup(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = SquallThemeTokens.colors
    Column(modifier.fillMaxWidth()) {
        if (!title.isNullOrBlank()) {
            Text(
                title.uppercase(Locale.GERMAN),
                color = colors.secondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp, top = 4.dp),
            )
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.separator),
            shadowElevation = if (colors.isDark) 0.dp else 1.dp,
        ) {
            Column { content() }
        }
    }
}

@Composable
fun SettingsRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    trailing: @Composable () -> Unit = {},
    onClick: (() -> Unit)? = null,
    destructive: Boolean = false,
) {
    val colors = SquallThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (destructive) colors.danger else colors.accent,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (destructive) colors.danger else colors.text,
                fontSize = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = colors.secondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

@Composable
fun SquallAvatar(
    name: String,
    size: Dp = 48.dp,
    avatarUrl: String? = null,
    online: Boolean = false,
) {
    val colors = SquallThemeTokens.colors
    val context = LocalContext.current
    // Only internal /api/avatars/<id> paths are loaded, authenticated with the Bearer token.
    val safePath = AvatarUrls.normalize(avatarUrl)
    var bitmap by remember(safePath) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(safePath) {
        val app = context.applicationContext as? SquallApp
        bitmap = if (safePath != null && app != null) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = app.container.api.downloadAvatarPath(safePath)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
        } else {
            null
        }
    }
    Box(modifier = Modifier.size(size)) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    initials(name),
                    color = colors.accent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = (size.value * 0.36f).sp,
                )
            }
        }
        if (online) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.26f)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF34C759)),
            )
        }
    }
}

fun initials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(1).uppercase()
        else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = SquallThemeTokens.colors
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(56.dp))
        Spacer(Modifier.size(12.dp))
        Text(title, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.size(6.dp))
            Text(subtitle, color = colors.secondary, fontSize = 15.sp)
        }
    }
}

@Composable
fun ThinDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(start = 16.dp).background(SquallThemeTokens.colors.separator).size(1.dp, 0.5.dp))
}

fun formatTime(millis: Long): String = if (millis <= 0) "" else SimpleDateFormat("HH:mm", Locale.GERMAN).format(Date(millis))

fun formatDateSeparator(millis: Long): String {
    if (millis <= 0) return ""
    val now = System.currentTimeMillis()
    val fmt = SimpleDateFormat("dd.MM.yyyy", Locale.GERMAN)
    val day = fmt.format(Date(millis))
    val today = fmt.format(Date(now))
    val yesterday = fmt.format(Date(now - 86_400_000L))
    return when (day) {
        today -> "Heute"
        yesterday -> "Gestern"
        else -> day
    }
}

fun formatFileSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.GERMAN, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.GERMAN, "%.1f MB", bytes / (1024.0 * 1024.0))
}
