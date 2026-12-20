package com.plazamayor.qrview.core.domain.parser

import com.plazamayor.qrview.core.domain.model.ParseStatus
import com.plazamayor.qrview.core.domain.model.PaymentChannel
import com.plazamayor.qrview.core.domain.model.StoreConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BcpYapePaymentParserTest {

    private val parser = BcpYapePaymentParser()

    @Test
    fun `reconoce paquete oficial com_bcp_bo_wallet como Yape Bolivia aunque el texto no diga yape`() {
        val result = parser.parse(
            RawNotificationPayload(
                sourcePackage = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                title = "Pago recibido",
                body = "Recibiste Bs 120.50 de Maria Lopez por pago QR. Op. 849201",
                postedAtMillis = 1_765_000_000_000L
            )
        )

        assertEquals(ParseStatus.PARSED, result.parseStatus)
        assertEquals(PaymentChannel.YAPE_BOLIVIA, result.channel)
        assertEquals(120.50, result.amount!!, 0.001)
        assertEquals("BOB", result.currency)
        assertEquals("Maria Lopez", result.senderName)
        assertEquals("849201", result.referenceCode)
    }

    @Test
    fun `parsea notificacion real de Yape Bolivia y limpia el prefijo QR DE`() {
        val result = parser.parse(
            RawNotificationPayload(
                sourcePackage = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                title = "Recibiste un yapeo",
                body = "QR DE DOUGLAS FREDDY MENDE te envió Bs. 1.00",
                postedAtMillis = 1_765_000_010_000L
            )
        )

        assertEquals(ParseStatus.PARSED, result.parseStatus)
        assertEquals(PaymentChannel.YAPE_BOLIVIA, result.channel)
        assertEquals(1.00, result.amount!!, 0.001)
        assertEquals("BOB", result.currency)
        assertEquals("DOUGLAS FREDDY MENDE", result.senderName)
    }

    @Test
    fun `parsea notificacion de Yape Bolivia con coma decimal`() {
        val result = parser.parse(
            RawNotificationPayload(
                sourcePackage = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                title = "Yape",
                body = "Carlos Mamani te yapeó Bs. 35,50",
                postedAtMillis = 1_765_000_010_000L
            )
        )

        assertEquals(ParseStatus.PARSED, result.parseStatus)
        assertEquals(PaymentChannel.YAPE_BOLIVIA, result.channel)
        assertEquals(35.50, result.amount!!, 0.001)
        assertEquals("BOB", result.currency)
        assertEquals("Carlos Mamani", result.senderName)
    }

    @Test
    fun `no corta apellidos cuando el nombre tiene punto de inicial o asteriscos`() {
        val withInitial = parser.parse(
            RawNotificationPayload(
                sourcePackage = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                title = "Pago recibido",
                body = "Recibiste Bs 15.00 de DOUGLAS F. MENDEZ por QR",
                postedAtMillis = 1_765_000_011_000L
            )
        )
        assertEquals("DOUGLAS F. MENDEZ", withInitial.senderName)

        val withMask = parser.parse(
            RawNotificationPayload(
                sourcePackage = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                title = "Recibiste un yapeo",
                body = "DOUGLAS F* MENDEZ C* te envió Bs. 1.00",
                postedAtMillis = 1_765_000_012_000L
            )
        )
        assertEquals("DOUGLAS F* MENDEZ C*", withMask.senderName)
    }

    @Test
    fun `parsea montos con separador de miles en formato latino y anglosajon`() {
        assertEquals(1250.50, parser.parseFlexibleDecimal("1.250,50")!!, 0.001)
        assertEquals(1250.50, parser.parseFlexibleDecimal("1,250.50")!!, 0.001)
        assertEquals(20.0, parser.parseFlexibleDecimal("20")!!, 0.001)
    }

    @Test
    fun `marca como UNRECOGNIZED una notificacion promocional de Yape sin monto`() {
        val result = parser.parse(
            RawNotificationPayload(
                sourcePackage = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                title = "Yape Bolivia",
                body = "Aprovecha nuestras promociones y gana premios hoy mismo",
                postedAtMillis = 1_765_000_020_000L
            )
        )

        assertEquals(ParseStatus.UNRECOGNIZED, result.parseStatus)
        assertEquals(PaymentChannel.YAPE_BOLIVIA, result.channel)
        assertNull(result.amount)
    }

    @Test
    fun `genera misma idempotencyKey dentro de ventana de 5 segundos y distinta despues`() {
        val first = parser.parse(
            RawNotificationPayload(
                sourcePackage = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                title = "Yape",
                body = "Recibiste Bs 50.00",
                postedAtMillis = 10_000L
            )
        )
        val duplicate = parser.parse(
            RawNotificationPayload(
                sourcePackage = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                title = "Yape",
                body = "Recibiste Bs 50.00",
                postedAtMillis = 12_000L
            )
        )
        val laterPayment = parser.parse(
            RawNotificationPayload(
                sourcePackage = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                title = "Yape",
                body = "Recibiste Bs 50.00",
                postedAtMillis = 20_000L
            )
        )

        assertEquals(first.idempotencyKey, duplicate.idempotencyKey)
        assertNotEquals(first.idempotencyKey, laterPayment.idempotencyKey)
    }
}
