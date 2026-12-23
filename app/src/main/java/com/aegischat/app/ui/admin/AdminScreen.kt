package com.aegischat.app.ui.admin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aegischat.app.domain.AdminSetting
import com.aegischat.app.domain.AdminSupportTicket
import com.aegischat.app.ui.theme.PrimaryButton
import com.aegischat.app.ui.theme.SquallCard
import com.aegischat.app.ui.theme.SquallTextField
import com.aegischat.app.ui.theme.SquallThemeTokens
import com.aegischat.app.ui.theme.ThinDivider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

@Composable
fun AdminScreen(viewModel: AdminViewModel, onBack: () -> Unit, onOpenChat: (String) -> Unit) {
    val colors = SquallThemeTokens.colors
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Statistik", "Einladungen", "System", "Nutzer", "Tickets")

    Box(Modifier.fillMaxSize().background(colors.page).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Zurück", tint = colors.text) }
                Text("Admin-Dashboard", color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tabs.forEachIndexed { i, label ->
                    Text(
                        label,
                        color = if (i == tab) colors.accent else colors.secondary,
                        fontWeight = if (i == tab) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .background(if (i == tab) colors.fill else colors.surface, RoundedCornerShape(10.dp))
                            .clickable { tab = i; viewModel.clearMessages() }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (!state.error.isNullOrBlank()) Text(state.error ?: "", color = colors.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
            if (!state.message.isNullOrBlank()) Text(state.message ?: "", color = colors.accent, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
            when (tab) {
                0 -> StatsTab(state)
                1 -> InvitesTab(state, viewModel, context)
                2 -> SystemTab(state, viewModel)
                3 -> UsersTab(state, viewModel)
                else -> TicketsTab(state, viewModel, onOpenChat)
            }
        }
    }
}

@Composable
private fun StatsTab(state: AdminUiState) {
    val colors = SquallThemeTokens.colors
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StatCard("Aktive Nutzer", state.stats.activeUsers.toString())
        StatCard("Burner-Nummern", state.stats.burnerNumbers.toString())
        StatCard("Nachrichten", state.stats.messageCount.toString())
        StatCard("Speicherobjekte", state.stats.storageCount.toString())
        StatCard("Speichergröße", formatBytes(state.stats.storageSizeBytes))
    }
}

@Composable
private fun StatCard(label: String, value: String) {
    val colors = SquallThemeTokens.colors
    SquallCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = colors.secondary, fontSize = 15.sp)
            Text(value, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun InvitesTab(state: AdminUiState, viewModel: AdminViewModel, context: Context) {
    val colors = SquallThemeTokens.colors
    var maxUses by remember { mutableStateOf("10") }
    var code by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SquallTextField(value = maxUses, onValueChange = { maxUses = it.filter(Char::isDigit).take(5) }, label = "Max. Nutzungen", modifier = Modifier.weight(1f))
            SquallTextField(value = code, onValueChange = { code = it.take(32) }, label = "Code (optional)", modifier = Modifier.weight(1.4f))
        }
        PrimaryButton("Einladungscode erstellen", onClick = {
            viewModel.createInvite(maxUses.toIntOrNull() ?: 1, code.trim().takeIf { it.isNotBlank() })
            code = ""
        }, modifier = Modifier.fillMaxWidth())
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.invites, key = { it.code }) { invite ->
                SquallCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(invite.code, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(
                                "Genutzt: ${invite.usedCount ?: invite.uses ?: 0} / ${invite.maxUses ?: "∞"}",
                                color = colors.secondary,
                                fontSize = 12.sp,
                            )
                        }
                        TextButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("code", invite.code))
                        }) { Text("Kopieren") }
                        TextButton(onClick = { viewModel.deleteInvite(invite.code) }) { Text("Löschen", color = colors.danger) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemTab(state: AdminUiState, viewModel: AdminViewModel) {
    val colors = SquallThemeTokens.colors
    val json = remember { Json { ignoreUnknownKeys = true; isLenient = true } }
    fun settingValue(key: String): JsonObject? =
        state.settings.firstOrNull { it.key == key }?.value?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }

    val invite = settingValue("require_invite_code")
    val banner = settingValue("banner_config")
    val maint = settingValue("maintenance_mode")
    var inviteEnabled by remember(invite) { mutableStateOf(invite?.get("enabled")?.jsonPrimitive?.booleanOrNull ?: false) }
    var bannerEnabled by remember(banner) { mutableStateOf(banner?.get("enabled")?.jsonPrimitive?.booleanOrNull ?: false) }
    var bannerText by remember(banner) { mutableStateOf(banner?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()) }
    var bannerType by remember(banner) { mutableStateOf(banner?.get("type")?.jsonPrimitive?.contentOrNull ?: "info") }
    var bannerLoc by remember(banner) { mutableStateOf(banner?.get("location")?.jsonPrimitive?.contentOrNull ?: "global") }
    var maintEnabled by remember(maint) { mutableStateOf(maint?.get("enabled")?.jsonPrimitive?.booleanOrNull ?: false) }
    var maintMsg by remember(maint) { mutableStateOf(maint?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()) }
    var confirmMaint by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SquallCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Einladungscode erforderlich", color = colors.text, modifier = Modifier.weight(1f))
                    Switch(checked = inviteEnabled, onCheckedChange = { inviteEnabled = it })
                }
                PrimaryButton("Speichern", onClick = { viewModel.saveSetting("require_invite_code", "{\"enabled\":$inviteEnabled}") }, modifier = Modifier.fillMaxWidth())
            }
        }
        SquallCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Globales Banner", color = colors.text, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Aktiv", color = colors.text, modifier = Modifier.weight(1f))
                    Switch(checked = bannerEnabled, onCheckedChange = { bannerEnabled = it })
                }
                SquallTextField(value = bannerText, onValueChange = { bannerText = it }, label = "Bannertext")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("info", "warning", "beta").forEach { t ->
                        Text(t, color = if (bannerType == t) colors.accent else colors.secondary, modifier = Modifier.background(colors.fill, RoundedCornerShape(8.dp)).clickable { bannerType = t }.padding(8.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("home", "global").forEach { t ->
                        Text(t, color = if (bannerLoc == t) colors.accent else colors.secondary, modifier = Modifier.background(colors.fill, RoundedCornerShape(8.dp)).clickable { bannerLoc = t }.padding(8.dp))
                    }
                }
                val escapedText = bannerText.replace("\\", "\\\\").replace("\"", "\\\"")
                PrimaryButton("Banner speichern", onClick = {
                    viewModel.saveSetting(
                        "banner_config",
                        "{\"enabled\":$bannerEnabled,\"text\":\"$escapedText\",\"type\":\"$bannerType\",\"location\":\"$bannerLoc\"}",
                    )
                }, modifier = Modifier.fillMaxWidth())
            }
        }
        SquallCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Wartungsmodus", color = colors.text, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Aktiv", color = colors.text, modifier = Modifier.weight(1f))
                    Switch(checked = maintEnabled, onCheckedChange = {
                        if (it) confirmMaint = true else maintEnabled = false
                    })
                }
                SquallTextField(value = maintMsg, onValueChange = { maintMsg = it }, label = "Wartungsnachricht")
                val escaped = maintMsg.replace("\\", "\\\\").replace("\"", "\\\"")
                PrimaryButton("Wartung speichern", onClick = {
                    viewModel.saveSetting("maintenance_mode", "{\"enabled\":$maintEnabled,\"message\":\"$escaped\"}")
                }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    if (confirmMaint) {
        AlertDialog(
            onDismissRequest = { confirmMaint = false },
            title = { Text("Wartungsmodus aktivieren?") },
            text = { Text("Nicht-Admins können sich dann nicht registrieren oder anmelden.") },
            confirmButton = { TextButton(onClick = { maintEnabled = true; confirmMaint = false }) { Text("Aktivieren") } },
            dismissButton = { TextButton(onClick = { confirmMaint = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun UsersTab(state: AdminUiState, viewModel: AdminViewModel) {
    val colors = SquallThemeTokens.colors
    val ownNumber = viewModelOwnNumber(viewModel)
    val filtered = state.users.filter {
        state.userSearch.isBlank() || it.username.contains(state.userSearch, true) || it.mainNumber.contains(state.userSearch)
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SquallTextField(value = state.userSearch, onValueChange = viewModel::onUserSearchChange, label = "Nutzer suchen")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filtered, key = { it.id }) { user ->
                SquallCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(user.username, color = colors.text, fontWeight = FontWeight.SemiBold)
                            Text("${user.mainNumber}${if (user.isAdmin) " · Admin" else ""}", color = colors.secondary, fontSize = 12.sp)
                        }
                        if (user.mainNumber != ownNumber) {
                            TextButton(onClick = { viewModel.toggleFreeze(user.id, !user.isDisabled) }) {
                                Text(if (user.isDisabled) "Freigeben" else "Einfrieren", color = if (user.isDisabled) colors.accent else colors.danger)
                            }
                        } else {
                            Text("Eigenes Konto", color = colors.secondary, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun viewModelOwnNumber(viewModel: AdminViewModel): String = viewModel.ownNumber

@Composable
private fun TicketsTab(state: AdminUiState, viewModel: AdminViewModel, onOpenChat: (String) -> Unit) {
    val colors = SquallThemeTokens.colors
    var selected by remember { mutableStateOf<AdminSupportTicket?>(null) }
    var reply by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(state.tickets, key = { it.effectiveId }) { ticket ->
            SquallCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ticket.subject ?: "Ticket", color = colors.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(ticket.status, color = colors.accent, fontSize = 12.sp)
                    }
                    Text("Nutzer: ${ticket.userNumber ?: ticket.username ?: "?"} · ${ticket.category ?: ""}", color = colors.secondary, fontSize = 12.sp)
                    if (!ticket.message.isNullOrBlank()) Text(ticket.message ?: "", color = colors.text, fontSize = 14.sp)
                    ThinDivider()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("open" to "Offen", "in_progress" to "In Bearbeitung", "resolved" to "Gelöst").forEach { (value, label) ->
                            TextButton(onClick = { viewModel.updateTicket(ticket.effectiveId, value, null) }) {
                                Text(label, fontSize = 12.sp, color = if (ticket.status == value) colors.accent else colors.secondary)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { selected = ticket; reply = "" }) { Text("Antworten", color = colors.accent) }
                        if (!ticket.userNumber.isNullOrBlank()) {
                            TextButton(onClick = { onOpenChat(ticket.userNumber!!) }) { Text("Chat öffnen", color = colors.accent) }
                        }
                    }
                }
            }
        }
    }
    if (selected != null) {
        val ticket = selected!!
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Support-Antwort") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Die eigentliche Antwort schreibst du als verschlüsselte Direktnachricht aus deinem Admin-Konto.", color = colors.secondary, fontSize = 12.sp)
                    SquallTextField(value = reply, onValueChange = { reply = it }, label = "Push-Hinweis (optional)")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateTicket(ticket.effectiveId, "in_progress", reply.trim().takeIf { it.isNotBlank() })
                    val number = ticket.userNumber
                    selected = null
                    if (!number.isNullOrBlank()) onOpenChat(number)
                }) { Text("Senden & Chat öffnen") }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Abbrechen") } },
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = -1
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return String.format(java.util.Locale.GERMAN, "%.1f %s", value, units[index])
}
