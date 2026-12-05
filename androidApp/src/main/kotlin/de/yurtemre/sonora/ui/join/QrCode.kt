package de.yurtemre.sonora.ui.join

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.screens.devicesync.DeviceSyncCard

/** The smallest QR matrix for [text] (no quiet zone), or null when it does not fit. Pure ZXing core, no Play services. */
internal fun encodeQr(text: String): BitMatrix? = try {
    QRCodeWriter().encode(
        text,
        BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
    )
} catch (_: Exception) {
    null
}

/**
 * Draws [text] as a QR code: black modules on a white square with a quiet zone, whatever the theme (scanners need
 * the contrast). [description] is what TalkBack announces.
 */
@Composable
internal fun QrCodeImage(text: String, description: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { encodeQr(text) } ?: return
    Canvas(
        modifier
            .size(220.dp)
            .background(Color.White)
            .padding(12.dp)
            .aspectRatio(1f)
            .semantics { contentDescription = description },
    ) {
        val cell = size.width / matrix.width
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y]) {
                    drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                }
            }
        }
    }
}

/** The host's join QR in a card with a short caption; recomposes (new code, new QR) when [link] changes. */
@Composable
internal fun JoinQrCard(link: JoinLink, description: String) {
    DeviceSyncCard {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QrCodeImage(link.toUri(), description)
            Text(
                stringResource(R.string.qrjoin_show_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
