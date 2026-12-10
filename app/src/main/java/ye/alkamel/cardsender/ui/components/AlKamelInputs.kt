package ye.alkamel.cardsender.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelSizes
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme

@Composable
fun AlKamelTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    leadingIcon: ImageVector? = null,
    supportingText: String? = null,
    errorText: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 6,
    forceLtrContent: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    tag: String = ""
) {
    val textStyle = if (forceLtrContent) {
        MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr)
    } else {
        MaterialTheme.typography.bodyLarge
    }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier),
        label = { Text(label, style = MaterialTheme.typography.bodyMedium) },
        placeholder = placeholder?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        leadingIcon = leadingIcon?.let {
            {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    modifier = Modifier.size(AlKamelSizes.iconMedium)
                )
            }
        },
        trailingIcon = if (value.isNotEmpty() && singleLine) {
            {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(
                        imageVector = AlKamelIcons.Clear,
                        contentDescription = "مسح النص",
                        modifier = Modifier.size(AlKamelSizes.iconSmall)
                    )
                }
            }
        } else null,
        isError = !errorText.isNullOrBlank(),
        supportingText = when {
            !errorText.isNullOrBlank() -> { { Text(errorText) } }
            !supportingText.isNullOrBlank() -> { { Text(supportingText) } }
            else -> null
        },
        textStyle = textStyle,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        shape = RoundedCornerShape(AlKamelRadius.md),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
            focusedLabelColor = MaterialTheme.colorScheme.primary,
            unfocusedLabelColor = AlKamelTheme.colors.textMuted,
            focusedPlaceholderColor = AlKamelTheme.colors.textMuted,
            unfocusedPlaceholderColor = AlKamelTheme.colors.textMuted,
            unfocusedBorderColor = if (AlKamelTheme.colors.isDark) AlKamelTheme.colors.cardBorder else AlKamelTheme.colors.cardBorderStrong,
            focusedBorderColor = MaterialTheme.colorScheme.primary
        ),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions
    )
}

@Composable
fun AlKamelSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
    tag: String = "search_bar"
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = AlKamelSizes.buttonHeight)
            .testTag(tag),
        placeholder = {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = AlKamelTheme.colors.textMuted
            )
        },
        leadingIcon = {
            Icon(
                imageVector = AlKamelIcons.Search,
                contentDescription = "بحث",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(AlKamelSizes.iconMedium)
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = AlKamelIcons.Clear,
                        contentDescription = "مسح البحث",
                        modifier = Modifier.size(AlKamelSizes.iconSmall)
                    )
                }
            }
        } else null,
        singleLine = true,
        shape = RoundedCornerShape(AlKamelRadius.pill),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedBorderColor = if (AlKamelTheme.colors.isDark) AlKamelTheme.colors.cardBorder else AlKamelTheme.colors.cardBorderStrong,
            focusedBorderColor = MaterialTheme.colorScheme.primary
        ),
        keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() })
    )
}

@Composable
fun AlKamelFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tag: String = ""
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 40.dp)
            .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier),
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false
            )
        },
        leadingIcon = icon?.let {
            {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        },
        shape = RoundedCornerShape(AlKamelRadius.pill),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surface,
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            labelColor = if (AlKamelTheme.colors.isDark) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            iconColor = if (AlKamelTheme.colors.isDark) MaterialTheme.colorScheme.onSurfaceVariant else AlKamelTheme.colors.textMuted,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = if (AlKamelTheme.colors.isDark) AlKamelTheme.colors.cardBorder else AlKamelTheme.colors.cardBorderStrong,
            selectedBorderColor = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
fun <T> AlKamelChoiceChipsRow(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
    ) {
        items.forEach { (key, label) ->
            AlKamelFilterChip(
                label = label,
                selected = selected == key,
                onClick = { onSelect(key) }
            )
        }
    }
}
