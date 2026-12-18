package com.aegischat.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun ThemePreviewContent() {
    val colors = SquallThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("SQUALL – Sicher chatten. Ohne Spuren.", color = colors.text, fontSize = 21.sp)
        SquallCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Einstellungen", color = colors.text, fontSize = 17.sp)
                Text("Sekundärer Text", color = colors.secondary, fontSize = 13.sp)
                PrimaryButton("Anmelden", onClick = {}, modifier = Modifier.fillMaxWidth())
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SquallAvatar(name = "Alice", online = true)
            Column {
                Text("Alice", color = colors.text, fontSize = 16.sp)
                Text("12345678", color = colors.secondary, fontSize = 12.sp)
            }
        }
        Text("Nachricht konnte nicht entschlüsselt werden", color = colors.danger, fontSize = 13.sp)
    }
}

@Preview(name = "SQUALL Light", showBackground = true, widthDp = 390, heightDp = 700)
@Composable
fun SquallThemeLightPreview() {
    SquallTheme(darkTheme = false) { ThemePreviewContent() }
}

@Preview(name = "SQUALL Dark", showBackground = true, widthDp = 390, heightDp = 700, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun SquallThemeDarkPreview() {
    SquallTheme(darkTheme = true) { ThemePreviewContent() }
}
