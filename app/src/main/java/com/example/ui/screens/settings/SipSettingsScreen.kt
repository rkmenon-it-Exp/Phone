package com.example.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.SipAccountEntity
import com.example.data.local.SipTransport
import com.example.data.preferences.PulsePhonePreferences
import com.example.sip.SipRegistrationStatus
import com.example.ui.theme.CallAnswerEmerald
import com.example.ui.theme.CallMissedCrimson
import com.example.ui.viewmodel.PulsePhoneViewModel

@Composable
fun SipSettingsContent(
    prefs: PulsePhonePreferences,
    viewModel: PulsePhoneViewModel,
    onRequestSipPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accounts by viewModel.sipAccounts.collectAsStateWithLifecycle()
    val statuses by viewModel.sipRegistrationStates.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item(key = "sip_master_toggle") {
            SettingsSectionHeader("SIP / IP Calling")
            SettingsSwitchRow(
                title = "Enable SIP / IP Calling",
                subtitle = if (prefs.sipEnabled) {
                    "Active IP lines appear in the Dialpad and Call Log line picker."
                } else {
                    "Off — all IP buttons are hidden and the SIP engine is stopped."
                },
                checked = prefs.sipEnabled,
                onCheckedChange = { enabled ->
                    if (enabled) onRequestSipPermissions()
                    viewModel.setSipEnabled(enabled)
                },
                testTag = "sip_master_toggle"
            )
        }

        if (!prefs.sipEnabled) {
            item(key = "sip_disabled_card") {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "IP Calling is turned off",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Turn on the master switch above to configure SIP servers and make calls over Wi-Fi or mobile data.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            item(key = "sip_add_account_button") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Saved SIP Accounts (${accounts.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Passwords are encrypted with Android Keystore.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.testTag("add_sip_account_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add")
                    }
                }
            }

            if (accounts.isEmpty()) {
                item(key = "sip_empty_accounts") {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text("No SIP accounts added yet", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Tap Add to connect your first IP line (e.g. IP 1).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(accounts, key = { it.id }) { account ->
                    SipAccountCard(
                        account = account,
                        status = statuses[account.id],
                        onToggleEnabled = { enabled -> viewModel.toggleSipAccountEnabled(account.id, enabled) },
                        onDelete = { viewModel.deleteSipAccount(account.id) }
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        val suggestedLabel = remember(accounts) {
            val existingLabels = accounts.map { it.label.trim().lowercase() }.toSet()
            var index = accounts.size + 1
            while ("ip $index" in existingLabels) index++
            "IP $index"
        }
        AddSipAccountDialog(
            suggestedLabel = suggestedLabel,
            onDismiss = { showAddDialog = false },
            onSave = { label, username, password, domain, port, transport ->
                onRequestSipPermissions()
                viewModel.addSipAccount(
                    label = label,
                    username = username,
                    password = password,
                    domain = domain,
                    port = port,
                    transport = transport
                )
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun SipAccountCard(
    account: SipAccountEntity,
    status: SipRegistrationStatus?,
    onToggleEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val isConnected = status?.isConnected == true
    val dotColor: Color = if (isConnected) CallAnswerEmerald else CallMissedCrimson
    val statusLabel = when {
        !account.isEnabled -> "Disabled"
        isConnected -> "Connected"
        status?.stateName == "Connecting..." -> "Connecting..."
        else -> "Disconnected"
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("sip_account_card_${account.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = dotColor.copy(alpha = 0.16f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Language,
                            contentDescription = account.label,
                            tint = dotColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = account.label,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(dotColor.copy(alpha = 0.14f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = dotColor
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${account.username}@${account.domain}:${account.port} (${account.transport})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = account.isEnabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("sip_account_toggle_${account.id}")
                )
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("sip_account_delete_${account.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Delete ${account.label}",
                        tint = CallMissedCrimson
                    )
                }
            }
            if (!isConnected && !status?.message.isNullOrBlank() && account.isEnabled) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = status?.message.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AddSipAccountDialog(
    suggestedLabel: String,
    onDismiss: () -> Unit,
    onSave: (label: String, username: String, password: String, domain: String, port: Int, transport: SipTransport) -> Unit
) {
    var label by remember { mutableStateOf(suggestedLabel) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var domain by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("5060") }
    var transport by remember { mutableStateOf(SipTransport.UDP) }

    val canSave = label.isNotBlank() && username.isNotBlank() && domain.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add SIP Account") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Display Label") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sip_form_label")
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username / Extension") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sip_form_username")
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (passwordVisible) "Hide password" else "Show password"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sip_form_password")
                )
                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it },
                    label = { Text("Domain / SIP Server") },
                    placeholder = { Text("sip.example.com") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sip_form_domain")
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { input -> portText = input.filter { it.isDigit() }.take(5) },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sip_form_port")
                )
                Column {
                    Text(
                        text = "Transport",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SipTransport.entries.forEach { option ->
                            FilterChip(
                                selected = transport == option,
                                onClick = { transport = option },
                                label = { Text(option.label) },
                                modifier = Modifier.testTag("sip_form_transport_${option.name}")
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedPort = portText.toIntOrNull()?.takeIf { it in 1..65535 } ?: 5060
                    onSave(
                        label.trim(),
                        username.trim(),
                        password,
                        domain.trim(),
                        parsedPort,
                        transport
                    )
                },
                enabled = canSave,
                modifier = Modifier.testTag("sip_form_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
