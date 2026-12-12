package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.AudioTrackState
import com.example.model.CharacterPreset
import com.example.model.DynamicBackgroundEffect
import com.example.model.GeminiSceneRecommendation
import com.example.model.HandOrbMode
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiDirectorService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class GeminiDirectorService {

    private val sceneSchema = Schema.obj(
        properties = mapOf(
            "bpm" to Schema.integer(description = "Recommended tempo in BPM from 60 to 200"),
            "grooveStyleIndex" to Schema.integer(description = "1=Classic Nod, 2=Side Sway, 3=Energetic Bounce, 4=Heavy Bass Bob"),
            "bounceIntensity" to Schema.integer(description = "Bounce intensity percentage 0 to 100"),
            "backgroundEffect" to Schema.enumeration(
                values = listOf("NONE", "ANIME_EYES", "MERGING_ORBS"),
                description = "Dynamic background effect behind character"
            ),
            "combatMode" to Schema.boolean(description = "Whether to enable Awakened Combat Mode"),
            "signatureAura" to Schema.boolean(description = "Whether to enable Standard Mode Signature Aura"),
            "handOrbMode" to Schema.enumeration(
                values = listOf("NONE", "RED", "BLUE", "CUSTOM"),
                description = "Hand Energy Orb selector"
            ),
            "customOrbHex" to Schema.string(description = "Hex color like #FF00AA when handOrbMode is CUSTOM"),
            "directorNote" to Schema.string(description = "Short 1-2 sentence creative direction note"),
        )
    )

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = sceneSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun directScene(
        vibePrompt: String,
        activePreset: CharacterPreset,
        customBitmap: Bitmap?,
        audioTrack: AudioTrackState?,
        onStreamingText: (String) -> Unit,
    ): GeminiSceneRecommendation {
        val trackSummary = if (audioTrack != null) {
            "Loaded audio track '${audioTrack.displayName}' with detected ${audioTrack.detectedBpm} BPM and energy ${(audioTrack.energyLevel * 100).toInt()}%."
        } else {
            "No audio track loaded yet."
        }

        val subjectSummary = if (customBitmap != null) {
            "The user uploaded a custom character image (attached)."
        } else {
            "The active built-in character is ${activePreset.displayName} (${activePreset.standardTitle} / combat: ${activePreset.combatTitle})."
        }

        val instruction = """
            You are the AI Director inside Headbop Studio, an anime chroma-key green-screen animation app.
            Analyze the user's vibe request, the character subject, and any loaded music metadata, then output the ideal animation settings JSON.
            User vibe / prompt: "${vibePrompt.ifBlank { "Match the character and music energy with a dramatic anime green-screen setup!" }}"
            Subject: $subjectSummary
            Music: $trackSummary
            Rules:
            - bpm must be between 60 and 200 (respect loaded audio BPM closely if a track is loaded).
            - grooveStyleIndex: 1=Classic Nod, 2=Side Sway, 3=Energetic Bounce, 4=Heavy Bass Bob.
            - If combatMode is true, set signatureAura=false and handOrbMode="NONE".
            - Keep directorNote concise, punchy, and tailored to the vibe.
        """.trimIndent()

        val promptContent = content {
            if (customBitmap != null) {
                image(customBitmap)
            }
            text(instruction)
        }

        val rawJson = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamingText(buffer.toString())
                }
            }
            buffer.toString()
        }

        val json = JSONObject(rawJson)
        val combat = json.optBoolean("combatMode", false)
        val bgEffect = when (json.optString("backgroundEffect", "NONE")) {
            "ANIME_EYES" -> DynamicBackgroundEffect.ANIME_EYES
            "MERGING_ORBS" -> DynamicBackgroundEffect.MERGING_ORBS
            else -> DynamicBackgroundEffect.NONE
        }
        val orbMode = if (combat) HandOrbMode.NONE else when (json.optString("handOrbMode", "BLUE")) {
            "RED" -> HandOrbMode.RED
            "BLUE" -> HandOrbMode.BLUE
            "CUSTOM" -> HandOrbMode.CUSTOM
            else -> HandOrbMode.NONE
        }

        return GeminiSceneRecommendation(
            bpm = json.optInt("bpm", audioTrack?.detectedBpm ?: 124).coerceIn(60, 200),
            grooveStyleIndex = json.optInt("grooveStyleIndex", 1).coerceIn(1, 4),
            bounceIntensity = json.optInt("bounceIntensity", 80).coerceIn(0, 100),
            backgroundEffect = bgEffect,
            combatMode = combat,
            signatureAura = if (combat) false else json.optBoolean("signatureAura", true),
            handOrbMode = orbMode,
            customOrbHex = json.optString("customOrbHex", "#00E5FF"),
            directorNote = json.optString("directorNote", "Synced stage settings to your vibe!"),
        )
    }
}
