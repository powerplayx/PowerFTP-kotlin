package com.powerftp.kotlin.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.powerftp.kotlin.R
import com.powerftp.kotlin.app.AppViewModel
import kotlinx.coroutines.delay

enum class PfButtonStyle { PRIMARY, SECONDARY, GHOST, DANGER }

@Composable
fun PfIcon(
    @DrawableRes icon: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = PfTheme.colors.textPrimary
) {
    Icon(
        painter = painterResource(icon),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint
    )
}

@Composable
fun PfButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    style: PfButtonStyle = PfButtonStyle.SECONDARY,
    enabled: Boolean = true,
    compact: Boolean = false,
    dense: Boolean = false
) {
    val colors = PfTheme.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (compact || dense) 9.dp else 11.dp)
    val background = when (style) {
        PfButtonStyle.PRIMARY -> if (enabled) colors.accent else colors.accent.copy(alpha = 0.35f)
        PfButtonStyle.SECONDARY -> if (focused && enabled) colors.surfaceRaised else colors.surfaceAlt
        PfButtonStyle.GHOST -> if (focused && enabled) colors.surfaceAlt else Color.Transparent
        PfButtonStyle.DANGER -> if (focused && enabled) colors.danger.copy(alpha = 0.28f) else colors.dangerSoft
    }
    val contentColor = when (style) {
        PfButtonStyle.PRIMARY -> colors.onAccent
        PfButtonStyle.SECONDARY -> if (enabled) colors.textPrimary else colors.textMuted
        PfButtonStyle.GHOST -> if (enabled) (if (focused) colors.textPrimary else colors.textSecondary) else colors.textMuted
        PfButtonStyle.DANGER -> if (enabled) colors.danger else colors.textMuted
    }
    val normalBorder = when (style) {
        PfButtonStyle.PRIMARY -> colors.accent
        PfButtonStyle.SECONDARY -> colors.borderStrong
        PfButtonStyle.GHOST -> Color.Transparent
        PfButtonStyle.DANGER -> colors.danger.copy(alpha = 0.55f)
    }
    val borderColor = if (focused && enabled) colors.focus else normalBorder
    val borderWidth = if (focused && enabled) 2.dp else (if (style == PfButtonStyle.GHOST) 0.dp else 1.dp)
    val height = if (dense) 36.dp else if (compact) 38.dp else 44.dp
    Row(
        modifier = modifier
            .heightIn(min = height)
            .clip(shape)
            .background(background)
            .border(borderWidth, borderColor, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (dense) 6.dp else if (compact) 8.dp else 14.dp, vertical = if (dense) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            PfIcon(icon, null, Modifier.size(if (dense) 14.dp else if (compact) 16.dp else 18.dp), contentColor)
            Spacer(Modifier.width(if (dense) 3.dp else if (compact) 4.dp else 7.dp))
        }
        Text(
            text = text,
            color = contentColor,
            fontSize = if (dense) 11.sp else if (compact) 12.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PfIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
    size: Dp = 40.dp
) {
    val colors = PfTheme.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(if (focused && enabled) colors.surfaceAlt else Color.Transparent)
            .border(if (focused && enabled) 2.dp else 0.dp, if (focused && enabled) colors.focus else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        PfIcon(
            icon = icon,
            contentDescription = null,
            modifier = Modifier.size(21.dp),
            tint = tint ?: if (enabled) (if (focused) colors.textPrimary else colors.textSecondary) else colors.textMuted
        )
    }
}

@Composable
fun PfCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    enabled: Boolean = true
) {
    val colors = PfTheme.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .size(38.dp)
            .clip(shape)
            .background(if (focused) colors.accent.copy(alpha = 0.14f) else Color.Transparent)
            .border(if (focused) 2.dp else 0.dp, if (focused) colors.focus else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (checked) colors.accent else Color.Transparent)
                .border(2.dp, if (checked) colors.accent else colors.checkboxBorder, RoundedCornerShape(6.dp))
                .alpha(if (enabled) 1f else 0.45f),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                PfIcon(R.drawable.ic_check, null, Modifier.size(15.dp), colors.onAccent)
            }
        }
    }
}

@Composable
fun PfTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    password: Boolean = false,
    minHeight: Dp = 44.dp,
    fontSize: TextUnit = 13.sp,
    onDone: (() -> Unit)? = null,
    keyboardType: KeyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
    focusRequester: FocusRequester? = null
) {
    val colors = PfTheme.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    var fieldModifier = modifier
    if (focusRequester != null) fieldModifier = fieldModifier.focusRequester(focusRequester)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = fieldModifier.onFocusChanged { focused = it.isFocused },
        enabled = enabled,
        singleLine = true,
        textStyle = TextStyle(
            color = if (enabled) colors.textPrimary else colors.textMuted,
            fontSize = fontSize,
            fontWeight = FontWeight.Medium
        ),
        cursorBrush = SolidColor(colors.accent),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .heightIn(min = minHeight)
                    .clip(shape)
                    .background(if (enabled) colors.surfaceAlt else colors.surface)
                    .border(
                        width = if (focused && enabled) 2.dp else 1.dp,
                        color = if (focused && enabled) colors.focus else colors.borderStrong,
                        shape = shape
                    )
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty() && placeholder != null) {
                    Text(
                        text = placeholder,
                        color = colors.textMuted,
                        fontSize = fontSize,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                innerTextField()
            }
        }
    )
}

@Composable
fun PfSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = PfTheme.colors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(colors.surfaceAlt)
            .border(1.dp, colors.borderStrong, RoundedCornerShape(11.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            var focused by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(8.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 36.dp)
                    .clip(shape)
                    .background(if (selected) colors.accent else Color.Transparent)
                    .border(
                        if (focused && enabled) 2.dp else 0.dp,
                        if (focused && enabled) colors.focus else Color.Transparent,
                        shape
                    )
                    .onFocusChanged { focused = it.isFocused }
                    .clickable(enabled = enabled, role = Role.Tab, onClick = { onSelected(index) })
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (!enabled) colors.textMuted else if (selected) colors.onAccent else colors.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun PfComboBox(
    options: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false,
    contentDescription: String? = null
) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    var expanded by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (compact) 9.dp else 10.dp)
    val firstItemFocus = remember { FocusRequester() }
    LaunchedEffect(expanded) {
        if (expanded && tv && options.isNotEmpty()) {
            delay(90)
            runCatching { firstItemFocus.requestFocus() }
        }
    }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .widthIn(min = if (compact) 82.dp else 98.dp)
                .heightIn(min = if (compact) 38.dp else 44.dp)
                .clip(shape)
                .background(if (enabled) colors.surfaceAlt else colors.surface)
                .border(
                    width = if (focused && enabled) 2.dp else 1.dp,
                    color = if (focused && enabled) colors.focus else colors.borderStrong,
                    shape = shape
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(enabled = enabled, role = Role.Button, onClick = { expanded = true })
                .then(
                    if (contentDescription.isNullOrBlank()) Modifier
                    else Modifier.semantics { this.contentDescription = contentDescription }
                )
                .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = options.getOrNull(selectedIndex).orEmpty(),
                color = if (enabled) colors.textPrimary else colors.textMuted,
                fontSize = if (compact) 13.sp else 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(4.dp))
            PfIcon(
                R.drawable.ic_chevron_down,
                null,
                Modifier.size(16.dp),
                if (enabled) colors.textSecondary else colors.textMuted
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .widthIn(min = if (compact) 132.dp else 152.dp)
                .background(colors.surface)
        ) {
            options.forEachIndexed { index, label ->
                PfOptionRow(
                    text = label,
                    icon = if (index == selectedIndex) R.drawable.ic_check else null,
                    onClick = {
                        expanded = false
                        onSelected(index)
                    },
                    modifier = if (index == 0) Modifier.focusRequester(firstItemFocus) else Modifier
                )
            }
        }
    }
}

@Composable
fun PfToggle(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false
) {
    val colors = PfTheme.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (compact) 9.dp else 10.dp)
    Row(
        modifier = modifier
            .heightIn(min = if (compact) 38.dp else 44.dp)
            .clip(shape)
            .background(if (focused) colors.surfaceAlt else Color.Transparent)
            .border(if (focused) 2.dp else 0.dp, if (focused) colors.focus else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(
                horizontal = if (compact) 6.dp else 8.dp,
                vertical = if (compact) 4.dp else 6.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val trackWidth = if (compact) 34.dp else 38.dp
        val trackHeight = if (compact) 20.dp else 22.dp
        Box(
            modifier = Modifier
                .width(trackWidth)
                .height(trackHeight)
                .clip(RoundedCornerShape(if (compact) 10.dp else 11.dp))
                .background(if (checked) colors.accent else colors.borderStrong),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .padding(2.dp)
                    .size(if (compact) 16.dp else 18.dp)
                    .clip(CircleShape)
                    .background(if (checked) colors.onAccent else colors.textSecondary)
            )
        }
        Spacer(Modifier.width(if (compact) 7.dp else 9.dp))
        Text(
            text = label,
            color = if (enabled) colors.textPrimary else colors.textMuted,
            fontSize = if (compact) 12.sp else 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PfPill(
    text: String,
    color: Color,
    background: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun PfProgressBar(progress: Float?, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    val colors = PfTheme.colors
    if (progress == null) {
        LinearProgressIndicator(
            modifier = modifier
                .height(height)
                .clip(RoundedCornerShape(2.dp)),
            color = colors.accent,
            trackColor = colors.progressTrack
        )
    } else {
        Box(
            modifier = modifier
                .height(height)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.progressTrack)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .background(colors.accent)
            )
        }
    }
}

@Composable
fun PfScreenHeader(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    val colors = PfTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PfIconButton(R.drawable.ic_arrow_back, "Back", onBack)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = trailing)
    }
}

@Composable
fun PfCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = PfTheme.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
    ) {
        content()
    }
}

@Composable
fun PfOptionRow(
    text: String,
    icon: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    enabled: Boolean = true
) {
    val colors = PfTheme.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val tint = when {
        !enabled -> colors.textMuted
        destructive -> colors.danger
        focused -> colors.textPrimary
        else -> colors.textSecondary
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(if (focused && enabled) colors.surfaceAlt else Color.Transparent)
            .border(if (focused && enabled) 2.dp else 0.dp, if (focused && enabled) colors.focus else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            PfIcon(icon, null, Modifier.size(20.dp), tint)
            Spacer(Modifier.width(12.dp))
        }
        Text(
            text = text,
            color = if (destructive && enabled) colors.danger else if (enabled) colors.textPrimary else colors.textMuted,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

data class PfOption(
    val text: String,
    val icon: Int? = null,
    val destructive: Boolean = false,
    val onClick: () -> Unit
)

@Composable
fun PfDialogCard(
    onDismiss: () -> Unit,
    maxWidth: Dp = 540.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = PfTheme.colors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = true,
            decorFitsSystemWindows = false
        )
    ) {
        PfProvideAppDensity {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = maxWidth)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.surface)
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(18.dp))
                        .padding(20.dp)
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    destructive: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = "Cancel"
) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val dismissFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (tv) {
            delay(90)
            runCatching { dismissFocus.requestFocus() }
        }
    }
    PfDialogCard(onDismiss = onDismiss) {
        Text(text = title, color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(text = message, color = colors.textSecondary, fontSize = 14.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PfButton(
                text = dismissLabel,
                onClick = onDismiss,
                style = PfButtonStyle.SECONDARY,
                modifier = Modifier.focusRequester(dismissFocus)
            )
            Spacer(Modifier.width(10.dp))
            PfButton(
                text = confirmLabel,
                onClick = onConfirm,
                style = if (destructive) PfButtonStyle.DANGER else PfButtonStyle.PRIMARY
            )
        }
    }
}

@Composable
fun PfTextPromptDialog(
    title: String,
    message: String?,
    label: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = PfTheme.colors
    var value by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(100)
        runCatching { focus.requestFocus() }
    }
    PfDialogCard(onDismiss = onDismiss) {
        Text(text = title, color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (!message.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(text = message, color = colors.textSecondary, fontSize = 13.sp, lineHeight = 19.sp)
        }
        Spacer(Modifier.height(16.dp))
        Text(text = label, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        PfTextField(
            value = value,
            onValueChange = { value = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = label,
            onDone = { if (value.trim().isNotEmpty()) onConfirm(value.trim()) },
            focusRequester = focus
        )
        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            PfButton(text = "Cancel", onClick = onDismiss, style = PfButtonStyle.SECONDARY)
            Spacer(Modifier.width(10.dp))
            PfButton(
                text = confirmLabel,
                onClick = { onConfirm(value.trim()) },
                style = PfButtonStyle.PRIMARY,
                enabled = value.trim().isNotEmpty()
            )
        }
    }
}

@Composable
fun PfOptionDialog(
    title: String,
    message: String? = null,
    options: List<PfOption>,
    onDismiss: () -> Unit
) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (tv && options.isNotEmpty()) {
            delay(90)
            runCatching { firstFocus.requestFocus() }
        }
    }
    PfDialogCard(onDismiss = onDismiss) {
        Text(text = title, color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (!message.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(text = message, color = colors.textSecondary, fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
        ) {
            options.forEachIndexed { index, option ->
                PfOptionRow(
                    text = option.text,
                    icon = option.icon,
                    destructive = option.destructive,
                    onClick = {
                        onDismiss()
                        option.onClick()
                    },
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PfButton(text = "Close", onClick = onDismiss, style = PfButtonStyle.SECONDARY)
        }
    }
}

@Composable
fun PfStatusLine(vm: AppViewModel, modifier: Modifier = Modifier) {
    val colors = PfTheme.colors
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (vm.statusIsError) colors.danger else colors.textMuted)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = vm.statusMessage.ifBlank { "Ready." },
            color = if (vm.statusIsError) colors.danger else colors.textSecondary,
            fontSize = 11.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
