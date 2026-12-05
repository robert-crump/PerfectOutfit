package com.example.perfectoutfit.feature.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.perfectoutfit.core.model.ALL_BODY_PARTS_HEAD_TO_TOE
import com.example.perfectoutfit.core.model.ActivityType
import com.example.perfectoutfit.core.model.BodyPart

/**
 * Whether the add dialog can add: a category, a non-blank name and at least one activity type,
 * where [lockedActivityType] always counts.
 */
internal fun canAddItem(
    bodyPart: BodyPart?,
    name: String,
    activityTypes: Set<ActivityType>,
    lockedActivityType: ActivityType?
): Boolean = bodyPart != null && name.isNotBlank() && (activityTypes.isNotEmpty() || lockedActivityType != null)

/**
 * The one dialog for adding a clothing item to the wardrobe (the Wardrobe and the log wizard's
 * items step). With [initialBodyPart] null the user picks a category. [lockedActivityType] is
 * ticked and cannot be unticked; [onAdd] always receives it among the activity types.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddItemDialog(
    initialBodyPart: BodyPart?,
    initialActivityTypes: Set<ActivityType>,
    onAdd: (BodyPart, String, Set<ActivityType>) -> Unit,
    onDismiss: () -> Unit,
    lockedActivityType: ActivityType? = null
) {
    var text by remember { mutableStateOf("") }
    var selectedBodyPart by remember { mutableStateOf(initialBodyPart) }
    var activityTypes by remember { mutableStateOf(initialActivityTypes + setOfNotNull(lockedActivityType)) }
    var bodyPartExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(selectedBodyPart?.let { "Add Item to ${it.displayName}" } ?: "Add Item")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (initialBodyPart == null) {
                    // No section given: the user picks a body part.
                    ExposedDropdownMenuBox(
                        expanded = bodyPartExpanded,
                        onExpandedChange = { bodyPartExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = selectedBodyPart?.displayName ?: "Select category",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Category") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(bodyPartExpanded)
                            }
                        )
                        ExposedDropdownMenu(
                            expanded = bodyPartExpanded,
                            onDismissRequest = { bodyPartExpanded = false }
                        ) {
                            ALL_BODY_PARTS_HEAD_TO_TOE.forEach { bp ->
                                DropdownMenuItem(
                                    text = { Text(bp.displayName) },
                                    onClick = {
                                        selectedBodyPart = bp
                                        bodyPartExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Item name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                ActivityTypeChips(
                    selected = activityTypes,
                    onSelectedChange = { activityTypes = it },
                    lockedActivityType = lockedActivityType
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    selectedBodyPart?.let { onAdd(it, text, activityTypes + setOfNotNull(lockedActivityType)) }
                },
                enabled = canAddItem(selectedBodyPart, text, activityTypes, lockedActivityType)
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Multi-select activity type chips (icon + label) for an item's activity types;
 * [lockedActivityType] shows ticked and disabled.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActivityTypeChips(
    selected: Set<ActivityType>,
    onSelectedChange: (Set<ActivityType>) -> Unit,
    lockedActivityType: ActivityType? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Activities", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActivityType.entries.forEach { activityType ->
                val isLocked = activityType == lockedActivityType
                val isSelected = isLocked || activityType in selected
                FilterChip(
                    selected = isSelected,
                    enabled = !isLocked,
                    onClick = {
                        onSelectedChange(if (isSelected) selected - activityType else selected + activityType)
                    },
                    label = { Text(activityType.displayName) },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(activityType.iconRes),
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize)
                        )
                    }
                )
            }
        }
    }
}
