package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.preferences.PulsePhonePreferences
import com.example.data.repository.DisplayCallLogItem
import com.example.ui.theme.CallAnswerEmerald
import com.example.ui.theme.CallMissedCrimson
import com.example.ui.theme.Sim1OceanBlue
import com.example.ui.theme.Sim2DeepTeal

/**
 * Long-Press Context & Dual-SIM Action Menu for a Call Log item.
 * Navigates to full-screen pages (Contact Profile, Call Details, Full Call History)
 * and opens the Enlarged Photo Popup only for viewing the photo.
 */
@Composable
fun CallLogLongPressMenuDialog(
    item: DisplayCallLogItem,
    isDualSimAvailable: Boolean,
    sim1Label: String,
    sim2Label: String,
    prefs: PulsePhonePreferences,
    onCallWithSim: (Int) -> Unit,
    onOpenContactProfile: () -> Unit,
    onOpenDetails: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenPhotoPopup: () -> Unit,
    onEditBeforeCall: () -> Unit,
    onOneTapSave: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val primarySimSlot = if (isDualSimAvailable) item.simSlot.coerceIn(1, 2) else 1
    val otherSimSlot = if (primarySimSlot == 1) 2 else 1
    val primarySimName = if (primarySimSlot == 1) sim1Label else sim2Label
    val otherSimName = if (otherSimSlot == 1) sim1Label else sim2Label

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ContactAvatar(name = item.displayName, photoUri = item.photoUri, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.number,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ContextMenuRow(
                    icon = Icons.Filled.Call,
                    tint = if (isDualSimAvailable) {
                        if (primarySimSlot == 1) Sim1OceanBlue else Sim2DeepTeal
                    } else {
                        CallAnswerEmerald
                    },
                    title = if (isDualSimAvailable) "Call Back ($primarySimName)" else "Call Back",
                    subtitle = if (isDualSimAvailable) "Last-used SIM for this number" else null,
                    testTag = "long_press_call_primary_sim",
                    onClick = {
                        onDismiss()
                        onCallWithSim(primarySimSlot)
                    }
                )

                // Dual-SIM Other-SIM option: shown ONLY when Dual-SIM is installed
                if (isDualSimAvailable) {
                    ContextMenuRow(
                        icon = Icons.Filled.SimCard,
                        tint = if (otherSimSlot == 1) Sim1OceanBlue else Sim2DeepTeal,
                        title = "Call with $otherSimName",
                        subtitle = "Switch to secondary SIM for this call",
                        testTag = "long_press_call_other_sim",
                        onClick = {
                            onDismiss()
                            onCallWithSim(otherSimSlot)
                        }
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                )

                ContextMenuRow(
                    icon = Icons.Filled.Person,
                    tint = MaterialTheme.colorScheme.primary,
                    title = "Contact & Photo Page",
                    testTag = "long_press_contact_profile",
                    onClick = {
                        onDismiss()
                        onOpenContactProfile()
                    }
                )
                ContextMenuRow(
                    icon = Icons.Filled.History,
                    tint = MaterialTheme.colorScheme.tertiary,
                    title = "Full Call History Page",
                    testTag = "long_press_call_history",
                    onClick = {
                        onDismiss()
                        onOpenHistory()
                    }
                )
                ContextMenuRow(
                    icon = Icons.Filled.Info,
                    tint = MaterialTheme.colorScheme.secondary,
                    title = "Call Details Page",
                    testTag = "long_press_call_details",
                    onClick = {
                        onDismiss()
                        onOpenDetails()
                    }
                )
                ContextMenuRow(
                    icon = Icons.Filled.Photo,
                    tint = MaterialTheme.colorScheme.primary,
                    title = "View Enlarged Photo",
                    testTag = "long_press_view_photo",
                    onClick = {
                        onDismiss()
                        onOpenPhotoPopup()
                    }
                )
                ContextMenuRow(
                    icon = Icons.Filled.Dialpad,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    title = "Edit Number in Dialpad",
                    testTag = "long_press_edit_dialpad",
                    onClick = {
                        onDismiss()
                        onEditBeforeCall()
                    }
                )

                if (!item.isSavedContact && prefs.showOneTapSaveToGoogleContacts) {
                    ContextMenuRow(
                        icon = Icons.Filled.PersonAdd,
                        tint = Sim2DeepTeal,
                        title = "Save to Google Contacts",
                        testTag = "long_press_save_contact",
                        onClick = {
                            onDismiss()
                            onOneTapSave()
                        }
                    )
                }

                ContextMenuRow(
                    icon = Icons.Filled.DeleteOutline,
                    tint = CallMissedCrimson,
                    title = "Delete from Call Log",
                    testTag = "long_press_delete_log",
                    onClick = {
                        onDismiss()
                        onDelete()
                    }
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun ContextMenuRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String? = null,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
