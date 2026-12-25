package com.stillswarm.base.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.stillswarm.base.ui.Dimens
import com.stillswarm.base.ui.R

/**
 * Outlined text field with string-based labels. Slots are omitted entirely when null, so no
 * helper space is reserved for absent supporting text. Only one of [supportingText] and
 * [errorText] may be set; a non-null [errorText] turns on the error styling and replaces the
 * supporting text.
 */
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    supportingText: String? = null,
    errorText: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    keyboardType: KeyboardType = KeyboardType.Unspecified,
    imeAction: ImeAction = ImeAction.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    clearable: Boolean = false,
    clearContentDescription: String = stringResource(R.string.stillswarm_clear),
    shape: Shape = RoundedCornerShape(Dimens.small),
) {
    require(supportingText == null || errorText == null) {
        "AppTextField supports either supportingText or errorText, not both."
    }
    require(trailingContent == null || !clearable) {
        "AppTextField supports either trailingContent or clearable, not both."
    }
    val isError = errorText != null
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        isError = isError,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        shape = shape,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = keyboardActions,
        label = label?.let { text -> { Text(text = text) } },
        placeholder = placeholder?.let { text -> { Text(text = text) } },
        leadingIcon = leadingIcon,
        trailingIcon =
            when {
                trailingContent != null -> trailingContent
                clearable && value.isNotEmpty() && enabled && !readOnly ->
                    {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = clearContentDescription,
                                modifier = Modifier.clickable(
                                    enabled = enabled,
                                    role = Role.Button,
                                    onClick = { onValueChange("") },
                                ),
                            )
                        }
                    }
                else -> null
            },
        supportingText =
            when {
                errorText != null -> {
                    { Text(text = errorText) }
                }
                supportingText != null -> {
                    { Text(text = supportingText) }
                }
                else -> null
            },
    )
}
