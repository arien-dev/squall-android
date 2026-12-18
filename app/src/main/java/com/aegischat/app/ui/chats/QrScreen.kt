package com.aegischat.app.ui.chats

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aegischat.app.ui.theme.PrimaryButton
import com.aegischat.app.ui.theme.SquallCard
import com.aegischat.app.ui.theme.SquallThemeTokens
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

@Composable
fun QrScreen(
    mainNumber: String,
    onBack: () -> Unit,
    onScanned: (String) -> Unit,
) {
    val colors = SquallThemeTokens.colors
    val qrBitmap = remember(mainNumber) {
        runCatching {
            val options = com.google.zxing.EncodeHintType.MARGIN to 1
            val writer = com.google.zxing.qrcode.QRCodeWriter()
            val matrix = writer.encode(mainNumber, BarcodeFormat.QR_CODE, 520, 520, mapOf(options))
            val width = matrix.width
            val height = matrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    pixels[y * width + x] = if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                }
            }
            Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents?.trim()
        if (!contents.isNullOrBlank()) {
            // Accept plain IDs/usernames as well as squall://.../id URIs
            val cleaned = contents.removePrefix("squall://").substringAfterLast("/").trim()
            if (cleaned.isNotBlank()) onScanned(cleaned)
        }
    }

    Box(Modifier.fillMaxSize().background(colors.page).safeDrawingPadding()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück", tint = colors.text) }
                Text("QR-Code", color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(14.dp))
            SquallCard(Modifier.fillMaxWidth(), corner = 22.dp) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Deine SQUALL-ID", color = colors.secondary, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(mainNumber, color = colors.text, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Spacer(Modifier.height(18.dp))
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR-Code deiner ID",
                            modifier = Modifier.size(240.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Andere können diesen Code scannen, um dich als Kontakt hinzuzufügen.",
                        color = colors.secondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            PrimaryButton(
                text = "QR-Code scannen",
                onClick = {
                    scanner.launch(
                        ScanOptions()
                            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("QR-Code scannen")
                            .setBeepEnabled(false)
                            .setOrientationLocked(false),
                    )
                },
                icon = Icons.Filled.QrCodeScanner,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}
