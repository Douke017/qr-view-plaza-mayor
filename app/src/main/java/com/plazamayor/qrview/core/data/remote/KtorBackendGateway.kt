package com.plazamayor.qrview.core.data.remote

import com.plazamayor.qrview.core.domain.model.PaymentCapture
import com.plazamayor.qrview.core.domain.model.StoreConfig
import com.plazamayor.qrview.core.domain.port.BackendGateway
import com.plazamayor.qrview.core.domain.port.DeviceHealthSnapshot
import com.plazamayor.qrview.core.domain.port.GatewayResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

class KtorBackendGateway(
    private val httpClient: HttpClient = defaultHttpClient()
) : BackendGateway {

    override suspend fun sendPaymentCapture(
        config: StoreConfig,
        capture: PaymentCapture
    ): GatewayResult {
        if (!config.isBackendConfigured) {
            return GatewayResult.Failure("Backend no configurado", retryable = false)
        }

        val endpoint = "${config.backendBaseUrl.trimEnd('/')}/api/v1/payments/push"
        val payload = PushPaymentEventRequest(
            idempotencyKey = capture.idempotencyKey,
            branchId = config.branchId,
            sourcePackage = capture.sourcePackage,
            channel = capture.channel.name,
            parseStatus = capture.parseStatus.name,
            amount = capture.amount,
            currency = capture.currency,
            senderName = capture.senderName,
            referenceCode = capture.referenceCode,
            rawTitle = capture.rawTitle,
            rawText = capture.rawText,
            capturedAtMillis = capture.capturedAtMillis
        )

        return executePost(endpoint = endpoint, apiKey = config.apiKey, body = payload)
    }

    override suspend fun sendHeartbeat(
        config: StoreConfig,
        health: DeviceHealthSnapshot
    ): GatewayResult {
        if (!config.isBackendConfigured) {
            return GatewayResult.Failure("Backend no configurado", retryable = false)
        }

        val endpoint = "${config.backendBaseUrl.trimEnd('/')}/api/v1/devices/heartbeat"
        val payload = DeviceHeartbeatRequest(
            branchId = health.branchId,
            batteryPercent = health.batteryPercent,
            isCharging = health.isCharging,
            notificationListenerConnected = health.notificationListenerConnected,
            pendingOutboxCount = health.pendingOutboxCount,
            timestampMillis = health.timestampMillis,
            networkType = health.networkType,
            lastSyncError = health.lastSyncError
        )

        return executePost(endpoint = endpoint, apiKey = config.apiKey, body = payload)
    }

    override suspend fun sendDiagnosticLog(
        config: StoreConfig,
        level: String,
        code: String,
        message: String
    ): GatewayResult {
        if (!config.isBackendConfigured) {
            return GatewayResult.Failure("Backend no configurado", retryable = false)
        }

        val endpoint = "${config.backendBaseUrl.trimEnd('/')}/api/v1/devices/log"
        val payload = DeviceDiagnosticLogRequest(
            branchId = config.branchId,
            level = level,
            code = code,
            message = message.take(300)
        )

        return executePost(endpoint = endpoint, apiKey = config.apiKey, body = payload)
    }

    private suspend inline fun <reified T> executePost(
        endpoint: String,
        apiKey: String,
        body: T
    ): GatewayResult = try {
        val response = httpClient.post(endpoint) {
            contentType(ContentType.Application.Json)
            if (apiKey.isNotBlank()) {
                header("X-API-Key", apiKey)
            }
            setBody(body)
        }
        when {
            response.status.isSuccess() || response.status.value == 409 -> GatewayResult.Success
            response.status.value in 400..499 && response.status.value != 408 && response.status.value != 429 -> {
                GatewayResult.Failure("HTTP ${response.status.value}", retryable = false)
            }
            else -> GatewayResult.Failure("HTTP ${response.status.value}", retryable = true)
        }
    } catch (e: Exception) {
        GatewayResult.Failure(e.message ?: "Error de red", retryable = true)
    }

    companion object {
        fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        encodeDefaults = true
                    }
                )
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 15_000
            }
        }
    }
}
