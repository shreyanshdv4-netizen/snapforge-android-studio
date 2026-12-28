package com.snapforge.studio.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.snapforge.studio.model.AiProvider
import com.snapforge.studio.model.AspectRatioOption
import com.snapforge.studio.model.StylePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.random.Random

data class GeneratedImagePayload(
    val bitmap: Bitmap,
    val fullPrompt: String,
    val providerUsed: AiProvider
)

class ImageGenerationRepository {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(35, TimeUnit.SECONDS)
        .readTimeout(95, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun generateImage(
        prompt: String,
        style: StylePreset,
        aspectRatio: AspectRatioOption,
        settings: ApiSettingsState
    ): Result<GeneratedImagePayload> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmedPrompt = prompt.trim()
            require(trimmedPrompt.isNotEmpty()) { "Enter a prompt to generate an image." }

            val styledPrompt = "$trimmedPrompt, ${style.promptSuffix}"

            val imageBytes = when (settings.selectedProvider) {
                AiProvider.POLLINATIONS -> fetchFromPollinations(styledPrompt, aspectRatio)
                AiProvider.GEMINI -> {
                    require(settings.geminiApiKey.isNotBlank()) {
                        "Gemini API key is empty. Paste your key in Settings or switch to Pollinations AI (Free)."
                    }
                    fetchFromGemini(
                        prompt = styledPrompt,
                        aspectRatio = aspectRatio,
                        apiKey = settings.geminiApiKey,
                        modelName = settings.geminiModel
                    )
                }
                AiProvider.HUGGING_FACE -> {
                    require(settings.huggingFaceApiKey.isNotBlank()) {
                        "Hugging Face token is empty. Paste your token in Settings or switch to Pollinations AI (Free)."
                    }
                    fetchFromHuggingFace(
                        prompt = styledPrompt,
                        aspectRatio = aspectRatio,
                        apiKey = settings.huggingFaceApiKey,
                        modelId = settings.huggingFaceModel
                    )
                }
            }

            val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                ?: throw IOException("Received an invalid image response from ${settings.selectedProvider.displayName}.")

            GeneratedImagePayload(
                bitmap = bitmap,
                fullPrompt = styledPrompt,
                providerUsed = settings.selectedProvider
            )
        }
    }

    private fun fetchFromPollinations(
        prompt: String,
        aspectRatio: AspectRatioOption
    ): ByteArray {
        val encodedPrompt = URLEncoder.encode(prompt, "UTF-8").replace("+", "%20")
        val seed = Random.nextInt(10_000, 9_999_999)
        val url = "https://image.pollinations.ai/prompt/$encodedPrompt" +
            "?width=${aspectRatio.widthPx}&height=${aspectRatio.heightPx}&seed=$seed&nologo=true&model=flux"

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "SnapForgeStudio/1.0 (Android 11+)")
            .header("Accept", "image/*")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Pollinations endpoint returned HTTP ${response.code}. Please tap Retry.")
            }
            val bytes = response.body?.bytes()
            if (bytes == null || bytes.isEmpty()) {
                throw IOException("Empty response from Pollinations image server.")
            }
            return bytes
        }
    }

    private fun fetchFromGemini(
        prompt: String,
        aspectRatio: AspectRatioOption,
        apiKey: String,
        modelName: String
    ): ByteArray {
        val resolvedModel = modelName.trim().ifEmpty { ApiSettingsState.DEFAULT_GEMINI_MODEL }

        // 1. Primary path: Modern Gemini Interactions API (gemini-nano-banana-2.1, gemini-3.1-flash-lite-image, gemini-nano-banana-3)
        if (!resolvedModel.startsWith("imagen-")) {
            val interactionsBody = JSONObject().apply {
                put("model", resolvedModel)
                put("input", prompt)
                put(
                    "response_format",
                    JSONObject().apply {
                        put("type", "image")
                        put("aspect_ratio", aspectRatio.label)
                    }
                )
            }

            val interactionsRequest = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/interactions")
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .post(interactionsBody.toString().toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(interactionsRequest).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    extractBase64FromInteractionsJson(rawBody)?.let { b64 ->
                        return Base64.decode(b64, Base64.DEFAULT)
                    }
                }
                // Fallback to generateContent endpoint if user specified a generateContent-compatible image model
                val fallbackResult = tryGeminiGenerateContentFallback(resolvedModel, prompt, apiKey)
                if (fallbackResult != null) return fallbackResult

                val apiMsg = runCatching {
                    JSONObject(rawBody).optJSONObject("error")?.optString("message")
                }.getOrNull()
                throw IOException(
                    apiMsg?.takeIf { it.isNotBlank() }
                        ?: "Gemini API returned HTTP ${response.code}. Verify your API key and model in Settings."
                )
            }
        } else {
            // Imagen :predict endpoint support if user enters an imagen-* model ID
            val predictBody = JSONObject().apply {
                put("instances", JSONArray().put(JSONObject().put("prompt", prompt)))
                put(
                    "parameters",
                    JSONObject().apply {
                        put("sampleCount", 1)
                        put("aspectRatio", aspectRatio.label)
                    }
                )
            }
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$resolvedModel:predict")
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .post(predictBody.toString().toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiMsg = runCatching {
                        JSONObject(rawBody).optJSONObject("error")?.optString("message")
                    }.getOrNull()
                    throw IOException(apiMsg ?: "Gemini Imagen API returned HTTP ${response.code}.")
                }
                val predictions = JSONObject(rawBody).optJSONArray("predictions")
                val b64 = predictions?.optJSONObject(0)?.optString("bytesBase64Encoded")
                if (b64.isNullOrBlank()) {
                    throw IOException("Imagen response did not include image bytes.")
                }
                return Base64.decode(b64, Base64.DEFAULT)
            }
        }
    }

    private fun tryGeminiGenerateContentFallback(
        modelName: String,
        prompt: String,
        apiKey: String
    ): ByteArray? {
        return runCatching {
            val payload = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().put(
                        "responseModalities",
                        JSONArray().put("TEXT").put("IMAGE")
                    )
                )
            }
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent")
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                val parts = json.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts") ?: return null
                for (i in 0 until parts.length()) {
                    val inlineData = parts.optJSONObject(i)?.optJSONObject("inlineData")
                    val b64 = inlineData?.optString("data")
                    if (!b64.isNullOrBlank()) {
                        return Base64.decode(b64, Base64.DEFAULT)
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun extractBase64FromInteractionsJson(rawJson: String): String? {
        val root = JSONObject(rawJson)
        // Convenience top-level output_image if present
        root.optJSONObject("output_image")?.optString("data")?.takeIf { it.isNotBlank() }?.let {
            return it
        }
        // Standard steps -> model_output -> content -> type == "image" -> data
        val steps = root.optJSONArray("steps") ?: return null
        for (i in steps.length() - 1 downTo 0) {
            val step = steps.optJSONObject(i) ?: continue
            if (step.optString("type") == "model_output") {
                val content = step.optJSONArray("content") ?: continue
                for (j in content.length() - 1 downTo 0) {
                    val block = content.optJSONObject(j) ?: continue
                    if (block.optString("type") == "image") {
                        val data = block.optString("data")
                        if (data.isNotBlank()) return data
                    }
                }
            }
        }
        return null
    }

    private fun fetchFromHuggingFace(
        prompt: String,
        aspectRatio: AspectRatioOption,
        apiKey: String,
        modelId: String
    ): ByteArray {
        val resolvedModel = modelId.trim().ifEmpty { ApiSettingsState.DEFAULT_HF_MODEL }
        val payload = JSONObject().apply {
            put("inputs", prompt)
            put(
                "parameters",
                JSONObject().apply {
                    put("width", aspectRatio.widthPx)
                    put("height", aspectRatio.heightPx)
                }
            )
        }

        val request = Request.Builder()
            .url("https://router.huggingface.co/hf-inference/models/$resolvedModel")
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .header("Accept", "image/png, image/jpeg")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val errText = response.body?.string().orEmpty()
                val parsedErr = runCatching { JSONObject(errText).optString("error") }.getOrNull()
                throw IOException(
                    parsedErr?.takeIf { it.isNotBlank() }
                        ?: "Hugging Face API returned HTTP ${response.code}. Check your token in Settings."
                )
            }
            val bytes = response.body?.bytes()
            if (bytes == null || bytes.isEmpty()) {
                throw IOException("Empty response from Hugging Face Inference API.")
            }
            return bytes
        }
    }
}
