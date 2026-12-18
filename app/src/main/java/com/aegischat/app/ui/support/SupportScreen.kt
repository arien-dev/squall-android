package com.aegischat.app.ui.support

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aegischat.app.domain.SupportMessage
import com.aegischat.app.domain.SupportTicket
import com.aegischat.app.ui.theme.PrimaryButton
import com.aegischat.app.ui.theme.SquallCard
import com.aegischat.app.ui.theme.SquallTextField
import com.aegischat.app.ui.theme.SquallThemeTokens
import com.aegischat.app.ui.theme.formatTime
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SupportScreen(viewModel: SupportViewModel, onBack: () -> Unit) {
    val colors = SquallThemeTokens.colors
    val state by viewModel.state.collectAsState()

    LaunchedEffect(Unit) { viewModel.loadTickets() }

    Box(Modifier.fillMaxSize().background(colors.page).imePadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { if (state.selected != null) viewModel.closeTicket() else onBack() }) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück", tint = colors.text)
                }
                Text(
                    if (state.selected != null) state.selected?.subject ?: "Ticket" else "Support",
                    color = colors.text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (state.selected == null) {
                    IconButton(onClick = { viewModel.showCreateDialog(true) }) {
                        Icon(Icons.Filled.Add, contentDescription = "Neues Ticket", tint = colors.accent)
                    }
                }
            }

            val selected = state.selected
            if (selected != null) {
                TicketDetail(viewModel = viewModel, state = state, ticket = selected)
            } else {
                TicketList(viewModel = viewModel, state = state)
            }
        }
    }

    if (state.showCreate) {
        CreateTicketDialog(
            busy = state.createBusy,
            error = state.createError,
            onDismiss = { viewModel.showCreateDialog(false) },
            onSubmit = { subject, category, message -> viewModel.createTicket(subject, category, message) },
        )
    }
}

@Composable
private fun TicketList(viewModel: SupportViewModel, state: SupportUiState) {
    val colors = SquallThemeTokens.colors
    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp)) {
        if (state.loading && state.tickets.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accent)
            }
            return@Column
        }
        if (!state.error.isNullOrBlank()) {
            SquallCard(Modifier.fillMaxWidth().padding(top = 8.dp), corner = 14.dp) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Email, contentDescription = null, tint = colors.secondary)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            state.error ?: "",
                            color = if (state.unavailable) colors.secondary else colors.danger,
                            fontSize = 14.sp,
                        )
                    }
                    if (state.unavailable) {
                        Text(
                            "Sobald der Server die Support-Endpunkte bereitstellt, erscheinen hier deine Tickets.",
                            color = colors.secondary,
                            fontSize = 12.sp,
                        )
                    }
                    TextButton(onClick = { viewModel.loadTickets() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Erneut versuchen")
                    }
                }
            }
        }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.tickets.isEmpty() && state.error.isNullOrBlank()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.Email, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(44.dp))
                    Text("Noch keine Support-Tickets", color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    Text("Beschreibe dein Anliegen, um ein Ticket zu öffnen.", color = colors.secondary, fontSize = 13.sp)
                }
            }
            state.tickets.forEach { ticket ->
                TicketCard(ticket = ticket, onClick = { viewModel.openTicket(ticket) })
            }
            if (state.tickets.isNotEmpty() || state.error.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                PrimaryButton(
                    text = "Neues Ticket erstellen",
                    onClick = { viewModel.showCreateDialog(true) },
                    icon = Icons.Filled.Add,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun TicketCard(ticket: SupportTicket, onClick: () -> Unit) {
    val colors = SquallThemeTokens.colors
    SquallCard(Modifier.fillMaxWidth(), corner = 14.dp) {
        Column(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    ticket.subject,
                    color = colors.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Surface(shape = RoundedCornerShape(8.dp), color = statusColor(ticket.status, colors.accent).copy(alpha = 0.15f)) {
                    Text(
                        statusLabel(ticket.status),
                        color = statusColor(ticket.status, colors.accent),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            if (!ticket.lastMessage.isNullOrBlank()) {
                Text(ticket.lastMessage, color = colors.secondary, fontSize = 13.sp, maxLines = 2)
            }
            val time = ticket.updatedAt ?: ticket.createdAt
            if (time != null) {
                Text(formatDateTime(time), color = colors.secondary, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun TicketDetail(viewModel: SupportViewModel, state: SupportUiState, ticket: SupportTicket) {
    val colors = SquallThemeTokens.colors
    val listState = rememberLazyListState()
    val messages = state.messages

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(statusLabel(ticket.status), color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            if (!ticket.category.isNullOrBlank()) {
                Spacer(Modifier.width(10.dp))
                Text(ticket.category, color = colors.secondary, fontSize = 12.sp)
            }
        }
        if (!state.error.isNullOrBlank()) {
            Text(state.error ?: "", color = colors.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        if (state.messagesLoading && messages.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accent)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (messages.isEmpty()) {
                    item {
                        Text(
                            "Noch keine Nachrichten in diesem Ticket.",
                            color = colors.secondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
                items(messages) { message -> MessageBubble(message) }
                item { Spacer(Modifier.height(4.dp)) }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            SquallTextField(
                value = state.replyText,
                onValueChange = viewModel::onReplyChange,
                placeholder = "Antwort schreiben …",
                singleLine = false,
                enabled = !state.sendingReply,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { viewModel.sendReply() },
                enabled = state.replyText.isNotBlank() && !state.sendingReply,
            ) {
                if (state.sendingReply) {
                    CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                } else {
                    Icon(Icons.Filled.Send, contentDescription = "Senden", tint = if (state.replyText.isNotBlank()) colors.accent else colors.secondary)
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(message: SupportMessage) {
    val colors = SquallThemeTokens.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.fromSupport) Alignment.Start else Alignment.End,
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (message.fromSupport) colors.fill else colors.accentFill,
        ) {
            Text(
                message.message,
                color = if (message.fromSupport) colors.text else androidx.compose.ui.graphics.Color.White,
                fontSize = 15.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        message.createdAt?.let {
            Text(
                (if (message.fromSupport) "Support · " else "") + formatTime(it),
                color = colors.secondary,
                fontSize = 10.sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun CreateTicketDialog(
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (String, String, String) -> Unit,
) {
    val colors = SquallThemeTokens.colors
    var subject by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Neues Support-Ticket") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SquallTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = "Betreff",
                    enabled = !busy,
                )
                SquallTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = "Kategorie (optional)",
                    enabled = !busy,
                )
                SquallTextField(
                    value = message,
                    onValueChange = { message = it },
                    label = "Nachricht",
                    singleLine = false,
                    enabled = !busy,
                )
                if (!error.isNullOrBlank()) {
                    Text(error, color = colors.danger, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSubmit(subject, category, message) },
                enabled = !busy,
            ) {
                if (busy) {
                    CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    Text("Ticket öffnen")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Abbrechen") }
        },
    )
}

private fun statusLabel(status: String): String = when (status.lowercase()) {
    "open", "new", "offen" -> "Offen"
    "pending", "in_progress", "progress", "answered" -> "In Bearbeitung"
    "closed", "resolved", "done" -> "Geschlossen"
    else -> status
}

@Composable
private fun statusColor(status: String, accent: androidx.compose.ui.graphics.Color): androidx.compose.ui.graphics.Color {
    return when (status.lowercase()) {
        "closed", "resolved", "done" -> SquallThemeTokens.colors.secondary
        else -> accent
    }
}

private fun formatDateTime(millis: Long): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMAN).format(Date(millis))
