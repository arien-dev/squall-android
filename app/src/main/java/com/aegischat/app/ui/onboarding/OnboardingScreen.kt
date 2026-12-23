package com.aegischat.app.ui.onboarding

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aegischat.app.ui.theme.PrimaryButton
import com.aegischat.app.ui.theme.SquallThemeTokens
import com.aegischat.app.ui.theme.SquallCard

private data class OnboardingStep(val title: String, val body: String)

private val steps = listOf(
    OnboardingStep(
        "Deine anonyme ID",
        "SQUALL erzeugt eine 8-stellige Haupt-ID und ein Ende-zu-Ende-Schlüsselpaar nur für dich. " +
            "Keine E-Mail, keine Telefonnummer, kein Tracking. Dein privater Schlüssel verlässt das Gerät nur verschlüsselt.",
    ),
    OnboardingStep(
        "Burner-IDs",
        "Für einzelne Kontakte kannst du temporäre 8-stellige Burner-IDs mit Ablaufzeit erzeugen und als Absender wählen. " +
            "Deine Haupt-ID bleibt dabei verborgen.",
    ),
    OnboardingStep(
        "Ende-zu-Ende-Verschlüsselung",
        "Jede Nachricht, Datei und jeder Anruf wird lokal mit AES-256-GCM verschlüsselt. " +
            "Der Server speichert nur Ciphertext. Prüfe die Sicherheitsnummer deines Kontakts, bevor du sensible Daten teilst.",
    ),
)

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val colors = SquallThemeTokens.colors
    var index by remember { mutableIntStateOf(0) }
    val step = steps[index]
    Box(
        Modifier.fillMaxSize().background(colors.page).safeDrawingPadding().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            SquallCard(Modifier.fillMaxWidth(), corner = 22.dp) {
                Column(
                    Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("SQUALL", color = colors.accent, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.height(14.dp))
                    Text(step.title, color = colors.text, fontSize = 23.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Text(step.body, color = colors.secondary, fontSize = 15.sp, textAlign = TextAlign.Center, lineHeight = 21.sp)
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        steps.indices.forEach { i ->
                            Box(
                                Modifier.size(if (i == index) 9.dp else 7.dp)
                                    .background(if (i == index) colors.accent else colors.fill, CircleShape),
                            )
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        if (index > 0) {
                            TextButton(onClick = { index-- }) { Text("Zurück", color = colors.accent) }
                        } else {
                            TextButton(onClick = onDone) { Text("Überspringen", color = colors.secondary) }
                        }
                        PrimaryButton(
                            text = if (index == steps.lastIndex) "Los geht's" else "Weiter",
                            onClick = { if (index == steps.lastIndex) onDone() else index++ },
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
    }
}
