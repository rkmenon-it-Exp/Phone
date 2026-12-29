package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.data.local.CallDirection
import com.example.data.local.CallLogEntity
import com.example.data.local.ContactEntity
import com.example.data.repository.DisplayCallLogItem
import com.example.data.repository.T9SearchEngine
import com.example.ui.components.CallDirectionIcon
import com.example.ui.components.ContactAvatar
import com.example.ui.components.SimSlotBadge
import com.example.ui.theme.CallAnswerEmerald
import com.example.ui.theme.CallFavoriteAmber
import com.example.ui.theme.CallMissedCrimson
import com.example.ui.theme.Sim1OceanBlue
import com.example.ui.theme.Sim2DeepTeal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface CallLogDetailRoute {
    data class ContactProfile(val item: DisplayCallLogItem) : CallLogDetailRoute
    data class CallHistory(val item: DisplayCallLogItem) : CallLogDetailRoute
    data class CallDetails(val item: DisplayCallLogItem) : CallLogDetailRoute
}

/**
 * Full-Screen Contact & Caller Profile Page (replaces popup preview).
 * Tapping the customer's avatar/photo opens the EnlargedPhotoPopup.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactProfilePage(
    item: DisplayCallLogItem,
    matchedContact: ContactEntity?,
    rawCallLogs: List<CallLogEntity>,
    isDualSimAvailable: Boolean,
    sim1Label: String,
    sim2Label: String,
    onBack: () -> Unit,
    onCallWithSim: (Int) -> Unit,
    onOpenPhotoPopup: (String, String, String?) -> Unit,
    onOpenFullHistory: () -> Unit,
    onOpenCallDetails: (DisplayCallLogItem) -> Unit,
    onEditContact: (ContactEntity) -> Unit,
    onOneTapSaveContact: () -> Unit,
    onOpenSaveEditor: () -> Unit,
    onToggleFavorite: (ContactEntity) -> Unit,
    onEditInDialpad: () -> Unit
) {
    BackHandler(onBack = onBack)

    val displayName = matchedContact?.displayName ?: item.displayName
    val photoUri = matchedContact?.photoUri ?: item.photoUri
    val targetKey = remember(item.number) { T9SearchEngine.numberMatchKey(item.number) }
    val matchingLogs = remember(rawCallLogs, targetKey) {
        rawCallLogs
            .filter { T9SearchEngine.numberMatchKey(it.number) == targetKey }
            .sortedByDescending { it.timestamp }
    }
    val dateFormatter = remember { SimpleDateFormat("MMM d • h:mm a", Locale.getDefault()) }
    val lastSim = if (isDualSimAvailable) (matchingLogs.firstOrNull()?.simSlot ?: item.simSlot).coerceIn(1, 2) else 1
    val otherSim = if (lastSim == 1) 2 else 1
    val lastSimName = if (lastSim == 1) sim1Label else sim2Label
    val otherSimName = if (otherSim == 1) sim1Label else sim2Label

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Contact Profile", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("contact_profile_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (matchedContact != null) {
                        IconButton(
                            onClick = { onToggleFavorite(matchedContact) },
                            modifier = Modifier.testTag("contact_profile_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (matchedContact.isFavorite) Icons.Filled.Star else Icons.Filled.StarOutline,
                                contentDescription = "Toggle favorite",
                                tint = if (matchedContact.isFavorite) CallFavoriteAmber else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onEditContact(matchedContact) },
                            modifier = Modifier.testTag("contact_profile_edit_button")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit contact")
                        }
                    } else {
                        IconButton(
                            onClick = onOpenSaveEditor,
                            modifier = Modifier.testTag("contact_profile_add_button")
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = "Add to contacts", tint = Sim2DeepTeal)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero Customer Photo & Identity Card
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onOpenPhotoPopup(displayName, item.number, photoUri) }
                                .testTag("contact_profile_hero_photo"),
                            contentAlignment = Alignment.BottomEnd
                        ) {
                            ContactAvatar(
                                name = displayName,
                                photoUri = photoUri,
                                size = 108.dp
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                shadowElevation = 3.dp,
                                modifier = Modifier.size(30.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.ZoomIn,
                                        contentDescription = "Tap to enlarge photo",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.number,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = when {
                                    matchedContact != null -> "${matchedContact.groupName} • Saved Contact"
                                    item.callerIdSource != null -> "Not in contacts • via ${item.callerIdSource.label}"
                                    else -> "Not in contacts"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }

                        Spacer(Modifier.height(18.dp))

                        // Call Buttons (Auto-adapts to Single vs Dual SIM)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onCallWithSim(lastSim) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isDualSimAvailable) {
                                        if (lastSim == 1) Sim1OceanBlue else Sim2DeepTeal
                                    } else {
                                        CallAnswerEmerald
                                    },
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("contact_profile_call_primary")
                            ) {
                                Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (isDualSimAvailable) "Call ($lastSimName)" else "Call Now")
                            }

                            if (isDualSimAvailable) {
                                OutlinedButton(
                                    onClick = { onCallWithSim(otherSim) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("contact_profile_call_other_sim")
                                ) {
                                    Icon(
                                        Icons.Filled.SimCard,
                                        contentDescription = null,
                                        tint = if (otherSim == 1) Sim1OceanBlue else Sim2DeepTeal,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(otherSimName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onOpenFullHistory,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("contact_profile_open_history")
                            ) {
                                Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("History (${matchingLogs.size})", maxLines = 1)
                            }

                            FilledTonalButton(
                                onClick = onEditInDialpad,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("contact_profile_open_dialpad")
                            ) {
                                Icon(Icons.Filled.Dialpad, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Dialpad", maxLines = 1)
                            }
                        }

                        if (matchedContact == null) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = onOneTapSaveContact,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("contact_profile_one_tap_save")
                            ) {
                                Icon(Icons.Filled.PersonAdd, contentDescription = null, tint = Sim2DeepTeal, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("One-Tap Save to Google Contacts")
                            }
                        }
                    }
                }
            }

            // Additional Saved Contact Info (Email, Secondary Number, Notes)
            if (matchedContact != null &&
                (!matchedContact.email.isNullOrBlank() || !matchedContact.secondaryNumber.isNullOrBlank() || matchedContact.notes.isNotBlank())
            ) {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Contact Details",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (!matchedContact.secondaryNumber.isNullOrBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Call, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(matchedContact.secondaryNumber, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if (!matchedContact.email.isNullOrBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Email, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(matchedContact.email, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if (matchedContact.notes.isNotBlank()) {
                                Row(verticalAlignment = Alignment.Top) {
                                    Icon(Icons.Filled.Notes, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(matchedContact.notes, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }

            // Recent Calls Preview Section
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Calls (${matchingLogs.size})",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    if (matchingLogs.isNotEmpty()) {
                        TextButton(onClick = onOpenFullHistory) {
                            Text("View Full History")
                        }
                    }
                }
            }

            if (matchingLogs.isEmpty()) {
                item {
                    Text(
                        text = "No call history recorded for this number yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(matchingLogs.take(5), key = { "profile_log_${it.id}" }) { entry ->
                    val direction = runCatching { CallDirection.valueOf(entry.direction) }
                        .getOrDefault(CallDirection.OUTGOING)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenCallDetails(
                                    item.copy(
                                        representativeId = entry.id,
                                        groupedIds = listOf(entry.id),
                                        direction = direction,
                                        timestamp = entry.timestamp,
                                        durationSec = entry.durationSec,
                                        simSlot = entry.simSlot,
                                        callCount = 1
                                    )
                                )
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CallDirectionIcon(direction = direction)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = dateFormatter.format(Date(entry.timestamp)),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                )
                                Text(
                                    text = buildString {
                                        append(direction.name.lowercase().replaceFirstChar { it.uppercase() })
                                        if (entry.durationSec > 0L) {
                                            append(" • ${T9SearchEngine.formatDuration(entry.durationSec)}")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isDualSimAvailable) {
                                SimSlotBadge(simSlot = entry.simSlot)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-Screen Total Call History Page for a specific contact/number.
 * Shows every archived call entry from Room, summary stats, and one-tap callback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallHistoryPage(
    item: DisplayCallLogItem,
    matchedContact: ContactEntity?,
    rawCallLogs: List<CallLogEntity>,
    isDualSimAvailable: Boolean,
    sim1Label: String,
    sim2Label: String,
    onBack: () -> Unit,
    onCallWithSim: (Int) -> Unit,
    onOpenPhotoPopup: (String, String, String?) -> Unit,
    onOpenContactProfile: () -> Unit,
    onOpenEntryDetails: (DisplayCallLogItem) -> Unit,
    onOneTapSaveContact: () -> Unit
) {
    BackHandler(onBack = onBack)

    val displayName = matchedContact?.displayName ?: item.displayName
    val photoUri = matchedContact?.photoUri ?: item.photoUri
    val targetKey = remember(item.number) { T9SearchEngine.numberMatchKey(item.number) }
    val matchingEntries = remember(rawCallLogs, targetKey) {
        rawCallLogs
            .filter { T9SearchEngine.numberMatchKey(it.number) == targetKey }
            .sortedByDescending { it.timestamp }
    }

    val incomingCount = remember(matchingEntries) {
        matchingEntries.count { it.direction == CallDirection.INCOMING.name }
    }
    val outgoingCount = remember(matchingEntries) {
        matchingEntries.count { it.direction == CallDirection.OUTGOING.name }
    }
    val missedCount = remember(matchingEntries) {
        matchingEntries.count { it.direction == CallDirection.MISSED.name || it.direction == CallDirection.REJECTED.name }
    }
    val totalDurationSec = remember(matchingEntries) {
        matchingEntries.sumOf { it.durationSec }
    }

    val dateFormatter = remember { SimpleDateFormat("EEE, MMM d, yyyy • h:mm a", Locale.getDefault()) }
    val primarySim = if (isDualSimAvailable) (matchingEntries.firstOrNull()?.simSlot ?: item.simSlot).coerceIn(1, 2) else 1
    val otherSim = if (primarySim == 1) 2 else 1
    val primarySimName = if (primarySim == 1) sim1Label else sim2Label
    val otherSimName = if (otherSim == 1) sim1Label else sim2Label

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Total Call History (${matchingEntries.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("call_history_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenContactProfile,
                        modifier = Modifier.testTag("call_history_open_contact_button")
                    ) {
                        Icon(Icons.Filled.Person, contentDescription = "Open contact profile")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Summary & Quick Actions Header Card
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onOpenPhotoPopup(displayName, item.number, photoUri) }
                                    .testTag("call_history_avatar_photo")
                            ) {
                                ContactAvatar(name = displayName, photoUri = photoUri, size = 56.dp)
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.number,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Total Talk Time: ${if (totalDurationSec > 0L) T9SearchEngine.formatDuration(totalDurationSec) else "0s"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (matchedContact == null) {
                                IconButton(
                                    onClick = onOneTapSaveContact,
                                    modifier = Modifier.testTag("call_history_save_button")
                                ) {
                                    Icon(Icons.Filled.PersonAdd, contentDescription = "Save to Google Contacts", tint = Sim2DeepTeal)
                                }
                            }
                        }

                        // Stats Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HistoryStatPill("Total", matchingEntries.size.toString(), MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                            HistoryStatPill("In", incomingCount.toString(), CallAnswerEmerald, Modifier.weight(1f))
                            HistoryStatPill("Out", outgoingCount.toString(), Sim1OceanBlue, Modifier.weight(1f))
                            HistoryStatPill("Missed", missedCount.toString(), CallMissedCrimson, Modifier.weight(1f))
                        }

                        // Callback Buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onCallWithSim(primarySim) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isDualSimAvailable) {
                                        if (primarySim == 1) Sim1OceanBlue else Sim2DeepTeal
                                    } else {
                                        CallAnswerEmerald
                                    },
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("call_history_call_primary")
                            ) {
                                Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (isDualSimAvailable) "Call ($primarySimName)" else "Call Back")
                            }
                            if (isDualSimAvailable) {
                                OutlinedButton(
                                    onClick = { onCallWithSim(otherSim) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("call_history_call_other_sim")
                                ) {
                                    Icon(
                                        Icons.Filled.SimCard,
                                        contentDescription = null,
                                        tint = if (otherSim == 1) Sim1OceanBlue else Sim2DeepTeal,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(otherSimName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            if (matchingEntries.isEmpty()) {
                item {
                    Text(
                        text = "No archived calls found for ${item.number}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                items(matchingEntries, key = { "full_hist_${it.id}" }) { entry ->
                    val direction = runCatching { CallDirection.valueOf(entry.direction) }
                        .getOrDefault(CallDirection.OUTGOING)
                    val isMissed = direction == CallDirection.MISSED || direction == CallDirection.REJECTED

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenEntryDetails(
                                    item.copy(
                                        representativeId = entry.id,
                                        groupedIds = listOf(entry.id),
                                        direction = direction,
                                        timestamp = entry.timestamp,
                                        durationSec = entry.durationSec,
                                        simSlot = entry.simSlot,
                                        callCount = 1
                                    )
                                )
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CallDirectionIcon(direction = direction)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = dateFormatter.format(Date(entry.timestamp)),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isMissed) CallMissedCrimson else MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = buildString {
                                        append(direction.name.lowercase().replaceFirstChar { it.uppercase() })
                                        if (entry.durationSec > 0L) {
                                            append(" • Duration: ${T9SearchEngine.formatDuration(entry.durationSec)}")
                                        } else {
                                            append(" • 0s")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isDualSimAvailable) {
                                SimSlotBadge(simSlot = entry.simSlot)
                            }
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = "View details",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryStatPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.12f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Full-Screen Call Details Page (replaces popup details dialog).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallDetailsPage(
    item: DisplayCallLogItem,
    matchedContact: ContactEntity?,
    isDualSimAvailable: Boolean,
    sim1Label: String,
    sim2Label: String,
    onBack: () -> Unit,
    onCallWithSim: (Int) -> Unit,
    onOpenPhotoPopup: (String, String, String?) -> Unit,
    onOpenContactProfile: () -> Unit,
    onOpenFullHistory: () -> Unit,
    onEditInDialpad: () -> Unit,
    onOneTapSaveContact: () -> Unit,
    onDeleteLog: () -> Unit
) {
    BackHandler(onBack = onBack)

    val displayName = matchedContact?.displayName ?: item.displayName
    val photoUri = matchedContact?.photoUri ?: item.photoUri
    val exactTimestamp = remember(item.timestamp) {
        SimpleDateFormat("EEE, MMM d, yyyy • h:mm:ss a", Locale.getDefault()).format(Date(item.timestamp))
    }
    val directionLabel = when (item.direction) {
        CallDirection.INCOMING -> "Incoming Call"
        CallDirection.OUTGOING -> "Outgoing Call"
        CallDirection.MISSED -> "Missed Call"
        CallDirection.REJECTED -> "Rejected Call"
        CallDirection.VOICEMAIL -> "Voicemail"
    }
    val lastSim = if (isDualSimAvailable) item.simSlot.coerceIn(1, 2) else 1
    val otherSim = if (lastSim == 1) 2 else 1
    val lastSimName = if (lastSim == 1) sim1Label else sim2Label
    val otherSimName = if (otherSim == 1) sim1Label else sim2Label

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Call Details") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("call_details_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            onDeleteLog()
                            onBack()
                        },
                        modifier = Modifier.testTag("call_details_delete_button")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete call log", tint = CallMissedCrimson)
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onOpenPhotoPopup(displayName, item.number, photoUri) }
                                .testTag("call_details_avatar_photo")
                        ) {
                            ContactAvatar(name = displayName, photoUri = photoUri, size = 60.dp)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.number,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(onClick = onOpenContactProfile) {
                            Text("Profile")
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PageDetailRow("Call Type", directionLabel)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        PageDetailRow("Date & Time", exactTimestamp)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        PageDetailRow(
                            "Duration",
                            if (item.durationSec > 0L) T9SearchEngine.formatDuration(item.durationSec) else "Not answered / 0s"
                        )
                        if (isDualSimAvailable) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                            PageDetailRow("SIM Used", "$lastSimName (SIM $lastSim)")
                        }
                        if (item.callCount > 1) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                            PageDetailRow("Grouped Calls", "${item.callCount} consecutive entries")
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        PageDetailRow(
                            "Contact Status",
                            when {
                                matchedContact != null -> "Saved (${matchedContact.groupName})"
                                item.callerIdSource != null -> "Not in contacts • via ${item.callerIdSource.label}"
                                else -> "Not in contacts"
                            }
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { onCallWithSim(lastSim) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isDualSimAvailable) {
                                if (lastSim == 1) Sim1OceanBlue else Sim2DeepTeal
                            } else {
                                CallAnswerEmerald
                            },
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (isDualSimAvailable) "Call ($lastSimName)" else "Call Back")
                    }
                    if (isDualSimAvailable) {
                        OutlinedButton(
                            onClick = { onCallWithSim(otherSim) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.SimCard, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(otherSimName, maxLines = 1)
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = onOpenFullHistory,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("All History")
                    }
                    FilledTonalButton(
                        onClick = onEditInDialpad,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Dialpad, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Dialpad")
                    }
                }
            }

            if (matchedContact == null) {
                item {
                    OutlinedButton(
                        onClick = onOneTapSaveContact,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.PersonAdd, contentDescription = null, tint = Sim2DeepTeal, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Save to Google Contacts")
                    }
                }
            }
        }
    }
}

@Composable
private fun PageDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End
        )
    }
}

/**
 * Enlarged Photo Popup — used ONLY when showing a customer's enlarged photo.
 */
@Composable
fun EnlargedPhotoPopup(
    displayName: String,
    number: String,
    photoUri: String?,
    onOpenContactProfile: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.84f))
                .clickable(onClick = onDismiss)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 14.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = false) {}
                    .testTag("enlarged_photo_popup")
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!photoUri.isNullOrBlank()) {
                            AsyncImage(
                                model = photoUri,
                                contentDescription = "$displayName full photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            ContactAvatar(
                                name = displayName,
                                photoUri = null,
                                size = 160.dp
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                        ) {
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("enlarged_photo_close_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Close photo popup",
                                    tint = Color.White
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = number,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (onOpenContactProfile != null) {
                            FilledTonalButton(
                                onClick = {
                                    onDismiss()
                                    onOpenContactProfile()
                                },
                                modifier = Modifier.testTag("enlarged_photo_open_profile_button")
                            ) {
                                Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Contact")
                            }
                        }
                    }
                }
            }
        }
    }
}
