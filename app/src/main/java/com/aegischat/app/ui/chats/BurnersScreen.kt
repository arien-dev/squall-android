package com.aegischat.app.ui.chats

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aegischat.app.data.session.ChatRepository
import com.aegischat.app.ui.theme.EmptyState
import com.aegischat.app.ui.theme.PrimaryButton
import com.aegischat.app.ui.theme.SquallCard
import com.aegischat.app.ui.theme.SquallThemeTokens
import kotlinx.coroutines.launch

@Composable
fun BurnersScreen(
    repository: ChatRepository,
    mainNumber: String,
    onBack: () -> Unit,
) {
    val colors = SquallThemeTokens.colors
    val burners by repository.observeBurners().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(colors.page).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück", tint = colors.text) }
                Text("Burner-IDs", color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                SquallCard(Modifier.fillMaxWidth(), corner = 14.dp) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Tag, contentDescription = null, tint = colors.accent)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Haupt-ID", color = colors.secondary, fontSize = 12.sp)
                            Text(mainNumber, color = colors.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (!error.isNullOrBlank()) {
                    Text(error!!, color = colors.danger, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                }
                PrimaryButton(
                    text = "Neue Burner-ID anlegen",
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            runCatching { repository.createBurner() }
                                .onFailure { error = it.message ?: "Burner-ID konnte nicht angelegt werden." }
                            busy = false
                        }
                    },
                    loading = busy,
                    icon = Icons.Filled.Add,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                if (burners.isEmpty()) {
                    EmptyState(
                        icon = Icons.Filled.Tag,
                        title = "Keine Burner-IDs",
                        subtitle = "Erstelle temporäre IDs, um deine Haupt-ID nicht preiszugeben.",
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                        items(burners, key = { it.id }) { burner ->
                            SquallCard(Modifier.fillMaxWidth(), corner = 14.dp) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(burner.burnerNumber, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                                        Text(
                                            if (burner.active) "Aktiv" else "Inaktiv",
                                            color = if (burner.active) colors.accent else colors.secondary,
                                            fontSize = 12.sp,
                                        )
                                    }
                                    IconButton(onClick = {
                                        scope.launch {
                                            runCatching { repository.deleteBurner(burner.id) }
                                                .onFailure { error = it.message ?: "Löschen fehlgeschlagen." }
                                        }
                                    }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Löschen", tint = colors.danger)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
