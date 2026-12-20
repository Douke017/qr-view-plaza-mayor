package com.plazamayor.qrview.core.domain.parser

import com.plazamayor.qrview.core.domain.model.ParseStatus
import com.plazamayor.qrview.core.domain.model.PaymentCapture
import com.plazamayor.qrview.core.domain.model.PaymentChannel
import com.plazamayor.qrview.core.domain.model.SyncStatus
import java.security.MessageDigest
import java.util.Locale

data class RawNotificationPayload(
    val sourcePackage: String,
    val title: String,
    val body: String,
    val postedAtMillis: Long
)

class BcpYapePaymentParser {

    fun parse(payload: RawNotificationPayload): PaymentCapture {
        val cleanTitle = payload.title.trim()
        val cleanBody = payload.body.trim()
        val combined = "$cleanTitle $cleanBody".trim()

        val channel = detectChannel(payload.sourcePackage, combined)
        val currencyAndAmount = extractAmount(combined)
        val hasPaymentSignal = PAYMENT_KEYWORDS_REGEX.containsMatchIn(combined)
        val sender = extractSender(cleanBody).takeIf { !it.isNullOrBlank() }
            ?: extractSender(cleanTitle)
        val reference = extractReference(combined)

        val isParsed = currencyAndAmount != null && (hasPaymentSignal || channel != PaymentChannel.UNKNOWN)
        val idempotencyKey = buildIdempotencyKey(
            sourcePackage = payload.sourcePackage,
            title = cleanTitle,
            body = cleanBody,
            postedAtMillis = payload.postedAtMillis
        )

        return PaymentCapture(
            idempotencyKey = idempotencyKey,
            sourcePackage = payload.sourcePackage,
            channel = channel,
            rawTitle = cleanTitle,
            rawText = cleanBody,
            amount = if (isParsed) currencyAndAmount.second else null,
            currency = currencyAndAmount?.first ?: "BOB",
            senderName = sender,
            referenceCode = reference,
            parseStatus = if (isParsed) ParseStatus.PARSED else ParseStatus.UNRECOGNIZED,
            syncStatus = SyncStatus.PENDING,
            capturedAtMillis = payload.postedAtMillis
        )
    }

    internal fun detectChannel(sourcePackage: String, text: String): PaymentChannel {
        val pkgLower = sourcePackage.lowercase(Locale.ROOT)
        val textLower = text.lowercase(Locale.ROOT)
        return when {
            pkgLower == "com.bcp.bo.wallet" || "yape" in pkgLower || "yape" in textLower -> PaymentChannel.YAPE_BOLIVIA
            "bcp" in pkgLower || "bcp" in textLower || "credinet" in pkgLower -> PaymentChannel.BCP_BOLIVIA
            else -> PaymentChannel.UNKNOWN
        }
    }

    internal fun extractAmount(text: String): Pair<String, Double>? {
        val match = CURRENCY_AMOUNT_REGEX.find(text) ?: return null
        val rawCurrency = match.groupValues[1].uppercase(Locale.ROOT)
        val rawNumber = match.groupValues[2]

        val normalizedCurrency = when {
            rawCurrency.startsWith("BS") || rawCurrency == "BOB" -> "BOB"
            rawCurrency == "USD" || rawCurrency == "\$US" || rawCurrency == "US$" -> "USD"
            else -> "BOB"
        }

        val amount = parseFlexibleDecimal(rawNumber) ?: return null
        if (amount <= 0.0) return null
        return normalizedCurrency to amount
    }

    internal fun parseFlexibleDecimal(raw: String): Double? {
        val cleaned = raw.trim().replace(" ", "")
        val lastDot = cleaned.lastIndexOf('.')
        val lastComma = cleaned.lastIndexOf(',')

        val normalized = when {
            lastDot != -1 && lastComma != -1 -> {
                if (lastComma > lastDot) {
                    // Format: 1.250,50 -> 1250.50
                    cleaned.replace(".", "").replace(",", ".")
                } else {
                    // Format: 1,250.50 -> 1250.50
                    cleaned.replace(",", "")
                }
            }
            lastComma != -1 -> {
                val decimals = cleaned.length - lastComma - 1
                if (decimals == 2 || decimals == 1) {
                    cleaned.replace(",", ".")
                } else {
                    cleaned.replace(",", "")
                }
            }
            else -> cleaned
        }

        return normalized.toDoubleOrNull()
    }

    internal fun extractSender(text: String): String? {
        for (regex in SENDER_PATTERNS) {
            val match = regex.find(text) ?: continue
            val candidate = match.groupValues[1]
                .trim()
                .replace(SENDER_PREFIX_REGEX, "")
                .replace(MULTIPLE_SPACES_REGEX, " ")
                .trim()
                .trimEnd(',', ';', '!', '?')
                .let { raw ->
                    // Conserva el punto final solo si es una inicial de una letra (ej. "DOUGLAS F.")
                    if (raw.endsWith(".") && !SINGLE_INITIAL_END_REGEX.containsMatchIn(raw)) {
                        raw.trimEnd('.')
                    } else {
                        raw
                    }
                }
            if (candidate.length >= 2) {
                return candidate
            }
        }
        return null
    }

    internal fun extractReference(text: String): String? {
        val match = REFERENCE_REGEX.find(text) ?: return null
        return match.groupValues[1].trim().takeIf { it.isNotBlank() }
    }

    internal fun buildIdempotencyKey(
        sourcePackage: String,
        title: String,
        body: String,
        postedAtMillis: Long
    ): String {
        // Ventana de 5 segundos para evitar duplicados si Android re-emite la misma notificación
        val timeBucket = postedAtMillis / 5_000L
        val normalized = "${sourcePackage.lowercase(Locale.ROOT)}|$timeBucket|${title.trim()}|${body.trim()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { "%02x".format(it) }.take(32)
    }

    companion object {
        private val CURRENCY_AMOUNT_REGEX = Regex(
            pattern = """(?i)\b(Bs\.?|BOB|USD|${'$'}us|US${'$'})\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)"""
        )

        private val PAYMENT_KEYWORDS_REGEX = Regex(
            pattern = """(?iu)\b(recibiste|recibido|abono|abonado|pago|pagó|qr|yape[oó]|transferencia|envi[oó]|cobro|acredit[oó])\b"""
        )

        private val SENDER_PATTERNS = listOf(
            // "QR DE DOUGLAS FREDDY MENDEZ te envió Bs. 1.00" / "Juan Perez te yapeó Bs 25"
            Regex("""(?iu)^([A-Za-zÁÉÍÓÚÜÑáéíóúüñ0-9 ._\-*'&/()]{2,100}?)\s+te\s+(?:envi[oó]|yape[oó]|pag[oó]|transfiri[oó])(?=\s|$)"""),
            // "Recibiste Bs 50.00 de DOUGLAS F. MENDEZ por QR" (no corta en puntos de iniciales como "F.")
            Regex("""(?iu)\b(?:de|por parte de|remitente:?)\s+([A-Za-zÁÉÍÓÚÜÑáéíóúüñ0-9 ._\-*'&/()]{2,100}?)(?=\s+(?:por|via|vía|con|en|el|al|te|nro|ref|op\.?|código|codigo)(?=\s|$)|[,!;\n]|\.(?:\s+(?:op|ref|nro|c[oó]d)|$)|$)""")
        )

        private val SENDER_PREFIX_REGEX = Regex("""(?iu)^(?:qr\s+de\s+|qr\s*[:\-]\s*|¡?yape!?\s*[:\-]?\s*)""")
        private val MULTIPLE_SPACES_REGEX = Regex("""\s{2,}""")
        private val SINGLE_INITIAL_END_REGEX = Regex("""(?iu)(?:^|\s)[A-Za-zÁÉÍÓÚÜÑáéíóúüñ]\.$""")

        private val REFERENCE_REGEX = Regex(
            pattern = """(?i)\b(?:op\.?|operaci[oó]n|ref\.?|referencia|nro\.?|comprobante|c[oó]digo)\s*[:#-]?\s*([A-Za-z0-9-]{4,24})\b"""
        )
    }
}
