package com.aegischat.app.ui.chats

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aegischat.app.AppViewModel
import com.aegischat.app.domain.ChatItem
import com.aegischat.app.domain.Group
import com.aegischat.app.ui.theme.EmptyState
import com.aegischat.app.ui.theme.SquallAvatar
import com.aegischat.app.ui.theme.SquallTextField
import com.aegischat.app.ui.theme.SquallThemeTokens
import com.aegischat.app.ui.theme.ThinDivider
import com.aegischat.app.ui.theme.formatTime
import java.util.Locale

@Composable
fun ChatsScreen(
    viewModel: ChatsViewModel,
    appViewModel: AppViewModel,
    onOpenChat: (peer: String, roomId: String?) -> Unit,
    onOpenGroup: (Group) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBurners: () -> Unit,
    onOpenQr: () -> Unit,
    onOpenAdmin: () -> Unit,
    onLogout: () -> Unit,
) {
    val colors = SquallThemeTokens.colors
    val appState by appViewModel.state.collectAsState()
    val chats by viewModel.chats.collectAsState()
    val contacts by viewModel.contacts.collectAsState()
    val groups by viewModel.groups.collectAsState()
    val connected by viewModel.connected.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val actionError by viewModel.actionError.collectAsState()
    val busy by viewModel.busy.collectAsState()

    var menuOpen by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }
    var showAddContact by remember { mutableStateOf(false) }
    var showCreateGroup by remember { mutableStateOf(false) }
    var contactToEdit by remember { mutableStateOf<String?>(null) }
    var contactToDelete by remember { mutableStateOf<String?>(null) }
    var chatToDelete by remember { mutableStateOf<ChatItem?>(null) }
    var groupToDelete by remember { mutableStateOf<Group?>(null) }
    var showDeleteAll by remember { mutableStateOf(false) }

    val session = appState.session
    val ownName = session?.displayName ?: "SQUALL"
    val ownId = session?.mainNumber ?: ""
    val query = searchQuery.trim().lowercase(Locale.GERMAN)

    val filteredChats = remember(chats, query) {
        if (query.isBlank()) chats else chats.filter {
            it.title.lowercase().contains(query) || it.peer.lowercase().contains(query) || it.preview.lowercase().contains(query)
        }
    }
    val filteredGroups = remember(groups, query) {
        if (query.isBlank()) groups else groups.filter { it.name.lowercase().contains(query) }
    }

    val pendingShare = appState.pendingShareText
    if (!pendingShare.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("In Chat teilen") },
            text = {
                Column {
                    Text("Geteilter Text:", color = colors.secondary, fontSize = 12.sp)
                    Text(pendingShare.take(300), color = colors.text, fontSize = 14.sp, modifier = Modifier.padding(bottom = 10.dp))
                    Text("Chat auswählen (Text wird in das Eingabefeld übernommen):", color = colors.secondary, fontSize = 12.sp)
                    LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                        items(contacts, key = { it.number }) { contact ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onOpenChat(contact.number, null) }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SquallAvatar(name = contact.display, size = 36.dp)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(contact.display, color = colors.text, fontSize = 15.sp)
                                    Text(contact.number, color = colors.secondary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { appViewModel.consumeSharedText() }) { Text("Abbrechen") } },
        )
    }

    Box(Modifier.fillMaxSize().background(colors.page).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SquallAvatar(name = ownName, size = 42.dp, avatarUrl = session?.profile?.avatarUrl, online = connected)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(ownName, color = colors.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ownId, color = colors.secondary, fontSize = 13.sp, letterSpacing = 0.5.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (connected) "Online" else "Verbinde …",
                            color = if (connected) Color(0xFF34C759) else colors.secondary,
                            fontSize = 12.sp,
                        )
                    }
                }
                IconButton(onClick = { showAddContact = true }) {
                    Icon(Icons.Filled.PersonAdd, contentDescription = "Kontakt hinzufügen", tint = colors.accent)
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Menü", tint = colors.text)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Einstellungen") },
                            leadingIcon = { Icon(Icons.Filled.Settings, null) },
                            onClick = { menuOpen = false; onOpenSettings() },
                        )
                        DropdownMenuItem(
                            text = { Text("Burner-IDs") },
                            leadingIcon = { Icon(Icons.Filled.Tag, null) },
                            onClick = { menuOpen = false; onOpenBurners() },
                        )
                        DropdownMenuItem(
                            text = { Text("QR-Code") },
                            leadingIcon = { Icon(Icons.Filled.QrCode, null) },
                            onClick = { menuOpen = false; onOpenQr() },
                        )
                        if (appState.session?.profile?.isAdmin == true) {
                            DropdownMenuItem(
                                text = { Text("Admin-Dashboard") },
                                leadingIcon = { Icon(Icons.Filled.Settings, null) },
                                onClick = { menuOpen = false; onOpenAdmin() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Alle Chats löschen", color = colors.danger) },
                            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = colors.danger) },
                            onClick = { menuOpen = false; showDeleteAll = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Abmelden", color = colors.danger) },
                            leadingIcon = { Icon(Icons.Filled.Logout, null, tint = colors.danger) },
                            onClick = { menuOpen = false; onLogout() },
                        )
                    }
                }
            }

            // Search
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SquallTextField(
                    value = searchQuery,
                    onValueChange = viewModel::onSearchChange,
                    placeholder = "Chats und Kontakte suchen",
                    leadingIcon = Icons.Filled.Search,
                    modifier = Modifier.weight(1f),
                )
            }

            // Segmented tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .background(colors.fill, RoundedCornerShape(10.dp))
                    .padding(3.dp),
            ) {
                SegmentButton("Chats", tab == 0, Modifier.weight(1f)) { tab = 0 }
                SegmentButton("Gruppen", tab == 1, Modifier.weight(1f)) { tab = 1 }
            }

            val errorText = actionError
            if (!errorText.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(errorText, color = colors.danger, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = viewModel::clearError) { Text("OK", color = colors.accent) }
                }
            }

            if (tab == 0) {
                if (filteredChats.isEmpty()) {
                    EmptyState(
                        icon = Icons.Filled.Chat,
                        title = "Noch keine Chats",
                        subtitle = "Füge einen Kontakt über die 8-stellige ID oder den Nutzernamen hinzu.",
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 12.dp)) {
                        items(filteredChats, key = { it.peer + "|" + it.roomId }) { item ->
                            ChatRow(
                                item = item,
                                onClick = { onOpenChat(item.peer, item.roomId.takeIf { it.isNotBlank() }) },
                                onDelete = { chatToDelete = item },
                            )
                            ThinDivider()
                        }
                    }
                }
            } else {
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${groups.size} Gruppen", color = colors.secondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showCreateGroup = true }) {
                            Icon(Icons.Filled.GroupAdd, contentDescription = null, tint = colors.accent)
                            Spacer(Modifier.width(4.dp))
                            Text("Neue Gruppe", color = colors.accent)
                        }
                    }
                    if (filteredGroups.isEmpty()) {
                        EmptyState(
                            icon = Icons.Filled.Group,
                            title = "Keine Gruppen",
                            subtitle = "Erstelle eine lokale Gruppe aus deinen Kontakten. Nachrichten werden einzeln verschlüsselt.",
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
                            items(filteredGroups, key = { it.id }) { group ->
                                GroupRow(
                                    group = group,
                                    onClick = { onOpenGroup(group) },
                                    onDelete = { groupToDelete = group },
                                )
                                ThinDivider()
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddContact) {
        AddContactDialog(
            busy = busy,
            onDismiss = { showAddContact = false; viewModel.clearError() },
            onAdd = { queryText, nickname, done ->
                viewModel.addContact(queryText, nickname) { ok ->
                    if (ok) showAddContact = false
                    done(ok)
                }
            },
        )
    }

    if (showCreateGroup) {
        CreateGroupDialog(
            contacts = contacts,
            onDismiss = { showCreateGroup = false },
            onCreate = { name, members ->
                viewModel.createGroup(name, members) { group ->
                    if (group != null) {
                        showCreateGroup = false
                        onOpenGroup(group)
                    }
                }
            },
        )
    }

    if (contactToEdit != null) {
        var nickname by remember(contactToEdit) {
            mutableStateOf(contacts.firstOrNull { it.number == contactToEdit }?.nickname.orEmpty())
        }
        AlertDialog(
            onDismissRequest = { contactToEdit = null },
            title = { Text("Kontakt umbenennen") },
            text = {
                SquallTextField(value = nickname, onValueChange = { nickname = it }, label = "Spitzname")
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameContact(contactToEdit!!, nickname)
                    contactToEdit = null
                }) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { contactToEdit = null }) { Text("Abbrechen") } },
        )
    }

    if (chatToDelete != null) {
        AlertDialog(
            onDismissRequest = { chatToDelete = null },
            title = { Text("Chat löschen?") },
            text = { Text("Der Chatverlauf wird für beide Seiten gelöscht.") },
            confirmButton = {
                TextButton(onClick = {
                    val item = chatToDelete
                    chatToDelete = null
                    if (item != null) {
                        if (item.roomId.isNotBlank()) viewModel.deleteChat(item.roomId)
                        else item.peer.let { number -> viewModel.deleteContact(number) }
                    }
                }) { Text("Löschen", color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { chatToDelete = null }) { Text("Abbrechen") } },
        )
    }

    if (showDeleteAll) {
        AlertDialog(
            onDismissRequest = { showDeleteAll = false },
            title = { Text("Alle Chats löschen?") },
            text = { Text("Alle Chatverläufe werden für beide Seiten gelöscht.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteAll = false
                    viewModel.deleteAllChats()
                }) { Text("Alle löschen", color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { showDeleteAll = false }) { Text("Abbrechen") } },
        )
    }

    if (groupToDelete != null) {
        AlertDialog(
            onDismissRequest = { groupToDelete = null },
            title = { Text("Gruppe löschen?") },
            text = { Text("Die Gruppe „${groupToDelete?.name}“ wird lokal entfernt.") },
            confirmButton = {
                TextButton(onClick = {
                    val id = groupToDelete?.id
                    groupToDelete = null
                    if (id != null) viewModel.deleteGroup(id)
                }) { Text("Löschen", color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { groupToDelete = null }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun SegmentButton(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = SquallThemeTokens.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.surface else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) colors.text else colors.secondary,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun ChatRow(item: ChatItem, onClick: () -> Unit, onDelete: () -> Unit) {
    val colors = SquallThemeTokens.colors
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquallAvatar(name = item.title, size = 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.title,
                    color = colors.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                Text(item.peer, color = colors.secondary, fontSize = 12.sp, maxLines = 1)
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.preview.ifBlank { "Neuer Chat – tippe zum Schreiben" },
                    color = colors.secondary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (item.lastMessageAt > 0) {
                    Spacer(Modifier.width(8.dp))
                    Text(formatTime(item.lastMessageAt), color = colors.secondary, fontSize = 12.sp)
                }
            }
        }
        if (item.unreadCount > 0) {
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .heightIn(min = 22.dp)
                    .clip(CircleShape)
                    .background(colors.accentFill)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("${item.unreadCount}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (item.roomId.isNotBlank()) {
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Chat-Optionen", tint = colors.secondary, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Chat löschen", color = colors.danger) },
                        leadingIcon = { Icon(Icons.Filled.Delete, null, tint = colors.danger) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupRow(group: Group, onClick: () -> Unit, onDelete: () -> Unit) {
    val colors = SquallThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquallAvatar(name = group.name, size = 46.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(group.name, color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("${group.members.size} Mitglieder", color = colors.secondary, fontSize = 13.sp)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Gruppe löschen", tint = colors.danger)
        }
    }
}

@Composable
private fun AddContactDialog(
    busy: Boolean,
    onDismiss: () -> Unit,
    onAdd: (String, String, (Boolean) -> Unit) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kontakt hinzufügen") },
        text = {
            Column {
                SquallTextField(value = query, onValueChange = { query = it }, label = "8-stellige ID oder Nutzername")
                Spacer(Modifier.height(10.dp))
                SquallTextField(value = nickname, onValueChange = { nickname = it }, label = "Spitzname (optional)")
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = { onAdd(query, nickname) { } }) {
                Text(if (busy) "Suche …" else "Hinzufügen")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun CreateGroupDialog(
    contacts: List<com.aegischat.app.domain.LocalContact>,
    onDismiss: () -> Unit,
    onCreate: (String, List<String>) -> Unit,
) {
    val colors = SquallThemeTokens.colors
    var name by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Neue Gruppe") },
        text = {
            Column {
                SquallTextField(value = name, onValueChange = { name = it }, label = "Gruppenname")
                Spacer(Modifier.height(10.dp))
                Text("Mitglieder aus Kontakten", color = colors.secondary, fontSize = 13.sp)
                if (contacts.isEmpty()) {
                    Text("Noch keine Kontakte vorhanden.", color = colors.secondary, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                        items(contacts, key = { it.number }) { contact ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (selected.contains(contact.number)) selected.remove(contact.number)
                                    else selected.add(contact.number)
                                }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = selected.contains(contact.number),
                                    onCheckedChange = { checked ->
                                        if (checked) selected.add(contact.number) else selected.remove(contact.number)
                                    },
                                )
                                Column {
                                    Text(contact.display, color = colors.text, fontSize = 15.sp)
                                    Text(contact.number, color = colors.secondary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && selected.isNotEmpty(), onClick = { onCreate(name, selected.toList()) }) {
                Text("Erstellen")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

