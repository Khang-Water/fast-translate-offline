package com.example.translationapp.site

import com.example.translationapp.engine.Lang
import org.json.JSONObject

enum class AckStage { RECEIVED, PLAYED, UNDERSTOOD }

sealed interface SiteMessage {
    val sessionId: String
    val messageId: String
    val senderId: String
    val sentAtMs: Long

    data class Hello(
        override val sessionId: String,
        override val messageId: String,
        override val senderId: String,
        override val sentAtMs: Long,
        val displayName: String,
        val targetLang: Lang,
        val headsetConnected: Boolean,
    ) : SiteMessage

    data class FloorRequest(
        override val sessionId: String,
        override val messageId: String,
        override val senderId: String,
        override val sentAtMs: Long,
        val sourceLang: Lang,
    ) : SiteMessage

    data class FloorCancel(
        override val sessionId: String,
        override val messageId: String,
        override val senderId: String,
        override val sentAtMs: Long,
        val requestId: String,
    ) : SiteMessage

    data class FloorGrant(
        override val sessionId: String,
        override val messageId: String,
        override val senderId: String,
        override val sentAtMs: Long,
        val holderId: String,
        val leaseId: String,
        val expiresAtMs: Long,
    ) : SiteMessage

    data class FloorRelease(
        override val sessionId: String,
        override val messageId: String,
        override val senderId: String,
        override val sentAtMs: Long,
        val leaseId: String,
    ) : SiteMessage

    data class Utterance(
        override val sessionId: String,
        override val messageId: String,
        override val senderId: String,
        override val sentAtMs: Long,
        val sourceLang: Lang,
        val sourceText: String,
    ) : SiteMessage

    data class SafetyCommand(
        override val sessionId: String,
        override val messageId: String,
        override val senderId: String,
        override val sentAtMs: Long,
        val phraseId: String,
        val expiresAtMs: Long,
    ) : SiteMessage

    data class Ack(
        override val sessionId: String,
        override val messageId: String,
        override val senderId: String,
        override val sentAtMs: Long,
        val originalMessageId: String,
        val stage: AckStage,
    ) : SiteMessage
}

object SiteProtocol {
    const val VERSION = 1
    const val MAX_BYTES = 32 * 1024
    const val MAX_TEXT_CHARS = 4_000

    fun encode(message: SiteMessage): ByteArray {
        val json = JSONObject()
            .put("v", VERSION)
            .put("type", message.typeName())
            .put("sessionId", message.sessionId)
            .put("messageId", message.messageId)
            .put("senderId", message.senderId)
            .put("sentAtMs", message.sentAtMs)
        when (message) {
            is SiteMessage.Hello -> json
                .put("displayName", message.displayName.take(64))
                .put("targetLang", message.targetLang.name)
                .put("headsetConnected", message.headsetConnected)
            is SiteMessage.FloorRequest -> json.put("sourceLang", message.sourceLang.name)
            is SiteMessage.FloorCancel -> json.put("requestId", message.requestId)
            is SiteMessage.FloorGrant -> json
                .put("holderId", message.holderId)
                .put("leaseId", message.leaseId)
                .put("expiresAtMs", message.expiresAtMs)
            is SiteMessage.FloorRelease -> json.put("leaseId", message.leaseId)
            is SiteMessage.Utterance -> {
                require(message.sourceText.length <= MAX_TEXT_CHARS) { "Utterance too long" }
                json.put("sourceLang", message.sourceLang.name).put("sourceText", message.sourceText)
            }
            is SiteMessage.SafetyCommand -> json
                .put("phraseId", message.phraseId)
                .put("expiresAtMs", message.expiresAtMs)
            is SiteMessage.Ack -> json
                .put("originalMessageId", message.originalMessageId)
                .put("stage", message.stage.name)
        }
        return json.toString().toByteArray(Charsets.UTF_8).also {
            require(it.size <= MAX_BYTES) { "Site message exceeds $MAX_BYTES bytes" }
        }
    }

    fun decode(bytes: ByteArray): SiteMessage {
        require(bytes.size <= MAX_BYTES) { "Site message exceeds $MAX_BYTES bytes" }
        val json = JSONObject(bytes.toString(Charsets.UTF_8))
        require(json.getInt("v") == VERSION) { "Unsupported protocol version" }
        val sessionId = json.requiredText("sessionId")
        val messageId = json.requiredText("messageId")
        val senderId = json.requiredText("senderId")
        val sentAtMs = json.getLong("sentAtMs")
        return when (json.requiredText("type")) {
            "HELLO" -> SiteMessage.Hello(
                sessionId, messageId, senderId, sentAtMs,
                json.requiredText("displayName").take(64),
                json.lang("targetLang"),
                json.getBoolean("headsetConnected"),
            )
            "FLOOR_REQUEST" -> SiteMessage.FloorRequest(
                sessionId, messageId, senderId, sentAtMs, json.lang("sourceLang"),
            )
            "FLOOR_CANCEL" -> SiteMessage.FloorCancel(
                sessionId, messageId, senderId, sentAtMs, json.requiredText("requestId"),
            )
            "FLOOR_GRANT" -> SiteMessage.FloorGrant(
                sessionId, messageId, senderId, sentAtMs,
                json.requiredText("holderId"), json.requiredText("leaseId"), json.getLong("expiresAtMs"),
            )
            "FLOOR_RELEASE" -> SiteMessage.FloorRelease(
                sessionId, messageId, senderId, sentAtMs, json.requiredText("leaseId"),
            )
            "UTTERANCE" -> SiteMessage.Utterance(
                sessionId, messageId, senderId, sentAtMs,
                json.lang("sourceLang"),
                json.requiredText("sourceText").also {
                    require(it.length <= MAX_TEXT_CHARS) { "Utterance too long" }
                },
            )
            "SAFETY_COMMAND" -> SiteMessage.SafetyCommand(
                sessionId, messageId, senderId, sentAtMs,
                json.requiredText("phraseId"), json.getLong("expiresAtMs"),
            )
            "ACK" -> SiteMessage.Ack(
                sessionId, messageId, senderId, sentAtMs,
                json.requiredText("originalMessageId"),
                enumValueOf<AckStage>(json.requiredText("stage")),
            )
            else -> error("Unknown site message type")
        }
    }

    fun isExpired(message: SiteMessage, nowMs: Long): Boolean = when (message) {
        is SiteMessage.FloorGrant -> nowMs >= message.expiresAtMs
        is SiteMessage.SafetyCommand -> nowMs >= message.expiresAtMs
        else -> false
    }

    private fun SiteMessage.typeName(): String = when (this) {
        is SiteMessage.Hello -> "HELLO"
        is SiteMessage.FloorRequest -> "FLOOR_REQUEST"
        is SiteMessage.FloorCancel -> "FLOOR_CANCEL"
        is SiteMessage.FloorGrant -> "FLOOR_GRANT"
        is SiteMessage.FloorRelease -> "FLOOR_RELEASE"
        is SiteMessage.Utterance -> "UTTERANCE"
        is SiteMessage.SafetyCommand -> "SAFETY_COMMAND"
        is SiteMessage.Ack -> "ACK"
    }

    private fun JSONObject.requiredText(name: String): String =
        getString(name).trim().also { require(it.isNotEmpty()) { "$name is blank" } }

    private fun JSONObject.lang(name: String): Lang = enumValueOf(requiredText(name))
}
