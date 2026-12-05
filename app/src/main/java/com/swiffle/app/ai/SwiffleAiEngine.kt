package com.swiffle.app.ai

import android.content.Context
import com.swiffle.app.ai.client.GeminiApiClient
import com.swiffle.app.ai.client.GroqApiClient
import com.swiffle.app.ai.client.NVIDIA_CONTENT_BLOCKED
import com.swiffle.app.ai.client.NVIDIA_NIM_MODEL
import com.swiffle.app.ai.client.NvidiaNimClient
import com.swiffle.app.ai.client.NvidiaTrialSession
import com.swiffle.app.ai.client.ManagedAiSession
import com.swiffle.app.ai.client.ManagedSwiffleAiClient
import com.swiffle.app.ai.client.OpenRouterApiClient
import com.swiffle.app.ai.client.PollinationsApiClient
import com.swiffle.app.ai.offline.GemmaEmbeddingEngine
import com.swiffle.app.ai.offline.SwiffleOfflineModels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach

/**
 * The Master Intelligence Orchestrator for Swiffle AI.
 *
 * Implements the Multi-Provider Architecture:
 * 1. Google Gemini Free-Tier Models (`gemini-2.5-flash`, `gemini-2.5-flash-lite`, `gemini-2.5-pro`)
 * 2. Custom Groq Cloud LPUs (`llama-3.3-70b-versatile`, `llama-3.1-8b-instant`, `llama-4-scout-17b`)
 * 3. Custom OpenRouter API (`meta-llama/llama-3.3-70b-instruct:free`, `qwen/qwen-2.5-72b-instruct:free`)
 * 4. Pollinations Streaming Fallback & On-Device EmbeddingGemma 2 LiteRT-LM Retrieval
 */
class SwiffleAiEngine(
    private val context: Context,
    val networkMonitor: SwiffleNetworkMonitor = SwiffleNetworkMonitor(context),
    val offlineModelManager: SwiffleOfflineModels = SwiffleOfflineModels(context),
    private val geminiClient: GeminiApiClient = GeminiApiClient(),
    private val groqClient: GroqApiClient = GroqApiClient(),
    private val openRouterClient: OpenRouterApiClient = OpenRouterApiClient(),
    private val pollinationsClient: PollinationsApiClient = PollinationsApiClient(),
    val gemmaEmbeddingEngine: GemmaEmbeddingEngine = GemmaEmbeddingEngine(context)
) {

    private val managedClient = ManagedSwiffleAiClient()
    private val nvidiaClient = NvidiaNimClient()

    /**
     * Public entry-point: Queries Swiffle AI with contextual document grounding.
     */
    fun query(
        userPrompt: String,
        documentContext: String? = null,
        task: SwiffleAiTask = SwiffleAiTask.AskQuestion,
        modelTier: SwiffleModelTier? = null,
        additionalSystemInstructions: String? = null,
        allowUnconfiguredFallback: Boolean = true,
        geminiDiscoveryBudgetMs: Long? = null,
        conversationHistory: String? = null
    ): Flow<SwiffleAiStreamEvent> = flow {
        val managedEndpoint = ManagedAiSession.endpoint(context)
        if (managedEndpoint.isNotBlank()) {
            val endpoint = ManagedAiSession.parseEndpoint(managedEndpoint)
            val token = ManagedAiSession.token(context)
            if (!networkMonitor.isCurrentlyOnline()) {
                emit(SwiffleAiStreamEvent.Error(SwiffleAiException.NetworkUnavailable()))
            } else if (endpoint == null || token.isBlank()) {
                emit(SwiffleAiStreamEvent.Error(SwiffleAiException.InvalidApiKey("Swiffle AI service")))
            } else {
                emitAll(managedClient.stream(endpoint, token, userPrompt, documentContext, conversationHistory,
                    task, reasoning = modelTier == SwiffleModelTier.ULTRA || !documentContext.isNullOrBlank()))
            }
            return@flow
        }
        // Never forward a document to an anonymous provider the reader did not configure.
        val allowAnonymous = allowUnconfiguredFallback && documentContext.isNullOrBlank()

        val messages = mutableListOf<AiChatMessage>()

        val customAiName = SwiffleAiConfig.getCustomAiName(context)
        val customInstructions = SwiffleAiConfig.getCustomAiInstructions(context)

        val enhancedSystemPrompt = buildSwiffleAiResponsePrompt(
            aiName = customAiName,
            task = task,
            customInstructions = customInstructions,
            additionalSystemInstructions = additionalSystemInstructions
        )
        messages.add(AiChatMessage(role = "system", content = enhancedSystemPrompt))

        val fullUserContent = buildSwiffleAiUserContent(userPrompt, documentContext, conversationHistory)
        messages.add(AiChatMessage(role = "user", content = fullUserContent))

        val geminiApiKey = SwiffleAiConfig.getGeminiApiKey(context).first()
        val groqApiKey = SwiffleAiConfig.getGroqApiKey(context).first()
        val openRouterApiKey = SwiffleAiConfig.getOpenRouterApiKey(context).first()
        val previousProvider = SwiffleAiConfig.getPreferredProvider(context)
        val preferredProvider = when {
            geminiApiKey.isNotBlank() -> SwiffleAiConfig.PROVIDER_AUTO
            previousProvider == SwiffleAiConfig.PROVIDER_GROQ && groqApiKey.isNotBlank() -> previousProvider
            previousProvider == SwiffleAiConfig.PROVIDER_OPENROUTER && openRouterApiKey.isNotBlank() -> previousProvider
            else -> SwiffleAiConfig.PROVIDER_AUTO
        }

        val isOnline = networkMonitor.isCurrentlyOnline()

        if (!isOnline) {
            emit(
                SwiffleAiStreamEvent.Error(
                    SwiffleAiException.Unknown(
                        "You are currently offline. Connect to the internet to use Cloud AI (Gemini / Groq / OpenRouter), or use on-device Gemma 2 Embedding search for semantic document lookup."
                    )
                )
            )
            return@flow
        }

        val nvidiaKey = NvidiaTrialSession.activeKey()
        if (nvidiaKey.isNotBlank()) {
            var producedAnswer = false
            var finished = false
            var nvidiaFailure: SwiffleAiException? = null
            val deep = modelTier == SwiffleModelTier.ULTRA || !documentContext.isNullOrBlank() ||
                task == SwiffleAiTask.Summarize || task == SwiffleAiTask.ExtractTables
            if (!SwiffleAiConfig.isModelInCooldown(context, NVIDIA_NIM_MODEL)) {
                nvidiaClient.stream(nvidiaKey, messages, deep).collect { event ->
                    when (event) {
                        is SwiffleAiStreamEvent.Token -> {
                            producedAnswer = producedAnswer || event.text.isNotBlank()
                            emit(event)
                        }
                        is SwiffleAiStreamEvent.Completed -> {
                            finished = true
                            SwiffleAiConfig.recordDetailedUsage(
                                context = context, modelId = NVIDIA_NIM_MODEL, provider = "NVIDIA NIM",
                                promptTokens = event.promptTokens, outputTokens = event.outputTokens,
                                thoughtTokens = event.thoughtTokens, totalTokens = event.totalTokens,
                                latencyMs = event.latencyMs
                            )
                            emit(event)
                        }
                        is SwiffleAiStreamEvent.Error -> nvidiaFailure = event.error
                        else -> Unit
                    }
                }
            }
            if (finished) return@flow
            val failure = nvidiaFailure
            if (failure is SwiffleAiException.RateLimitExhausted) {
                SwiffleAiConfig.recordRateLimitHit(context, NVIDIA_NIM_MODEL, "NVIDIA NIM",
                    failure.retryAfterSec, "NVIDIA NIM reached its rate limit.")
            }
            if (producedAnswer || failure === NVIDIA_CONTENT_BLOCKED) {
                emit(SwiffleAiStreamEvent.Error(failure ?: SwiffleAiException.StreamInterrupted("The answer was interrupted.")))
                return@flow
            }
            // Trial route falls back only before any answer and only to explicitly configured providers.
            if (openRouterApiKey.isNotBlank() && executeOpenRouterFreePool(openRouterApiKey, messages, task, modelTier)) return@flow
            if (groqApiKey.isNotBlank() && executeGroqFreePool(groqApiKey, messages, task, modelTier)) return@flow
            if (geminiApiKey.isNotBlank() && executeGeminiFreePool(geminiApiKey, messages, task, modelTier, geminiDiscoveryBudgetMs)) return@flow
            emit(SwiffleAiStreamEvent.Error(failure ?: SwiffleAiException.ModelUnavailable("NVIDIA NIM")))
            return@flow
        }

        if (!allowAnonymous) {
            val hasConfiguredProvider = when (preferredProvider) {
                SwiffleAiConfig.PROVIDER_GEMINI, SwiffleAiConfig.PROVIDER_FIREBASE_GEMINI -> geminiApiKey.isNotBlank()
                SwiffleAiConfig.PROVIDER_OPENROUTER -> openRouterApiKey.isNotBlank() || geminiApiKey.isNotBlank()
                else -> groqApiKey.isNotBlank() || openRouterApiKey.isNotBlank() || geminiApiKey.isNotBlank()
            }
            if (!hasConfiguredProvider) {
                emit(SwiffleAiStreamEvent.Error(SwiffleAiException.InvalidApiKey("Swiffle AI")))
                return@flow
            }
        }

        var customSuccess = false

        when (preferredProvider) {
            SwiffleAiConfig.PROVIDER_GROQ -> {
                if (groqApiKey.isNotBlank()) {
                    customSuccess = executeGroqFreePool(groqApiKey, messages, task, modelTier)
                }
                if (!customSuccess && openRouterApiKey.isNotBlank()) {
                    customSuccess = executeOpenRouterFreePool(openRouterApiKey, messages, task, modelTier)
                }
                if (!customSuccess && geminiApiKey.isNotBlank()) {
                    customSuccess = executeGeminiFreePool(geminiApiKey, messages, task, modelTier, geminiDiscoveryBudgetMs)
                }
            }

            SwiffleAiConfig.PROVIDER_OPENROUTER -> {
                if (openRouterApiKey.isNotBlank()) {
                    customSuccess = executeOpenRouterFreePool(openRouterApiKey, messages, task, modelTier)
                }
                if (!customSuccess && geminiApiKey.isNotBlank()) {
                    customSuccess = executeGeminiFreePool(geminiApiKey, messages, task, modelTier, geminiDiscoveryBudgetMs)
                }
            }

            SwiffleAiConfig.PROVIDER_GEMINI, SwiffleAiConfig.PROVIDER_FIREBASE_GEMINI -> {
                if (geminiApiKey.isNotBlank()) {
                    customSuccess = executeGeminiFreePool(geminiApiKey, messages, task, modelTier, geminiDiscoveryBudgetMs)
                    if (!customSuccess) {
                        emit(
                            SwiffleAiStreamEvent.Error(
                                SwiffleAiException.Unknown(
                                    "Gemini could not complete this request right now. Check your GEMINI_API_KEY in AI Studio Secrets or Settings → AI Providers & Cloud Integrations, or inspect Usage & Limits for active free-tier cooldowns."
                                )
                            )
                        )
                        return@flow
                    }
                } else {
                    emit(
                        SwiffleAiStreamEvent.Error(
                            SwiffleAiException.InvalidApiKey(
                                "Google Gemini API key not configured. Add GEMINI_API_KEY in AI Studio Secrets or Settings → AI Providers & Cloud Integrations."
                            )
                        )
                    )
                    return@flow
                }
            }

            else -> {
                // Automatic mode prefers the configured Gemini pool, and falls
                // back only to other providers for which the user supplied a key.
                if (geminiApiKey.isNotBlank()) {
                    customSuccess = executeGeminiFreePool(geminiApiKey, messages, task, modelTier, geminiDiscoveryBudgetMs)
                }
                if (!customSuccess && groqApiKey.isNotBlank()) {
                    customSuccess = executeGroqFreePool(groqApiKey, messages, task, modelTier)
                }
                if (!customSuccess && openRouterApiKey.isNotBlank()) {
                    if (groqApiKey.isNotBlank()) {
                        emit(
                            SwiffleAiStreamEvent.EngineSwitched(
                                fromEngine = "Groq Free Tier",
                                toEngine = "OpenRouter Free Tier",
                                reason = "Groq free-tier quota exhausted. Routing to OpenRouter free pool."
                            )
                        )
                    }
                    customSuccess = executeOpenRouterFreePool(openRouterApiKey, messages, task, modelTier)
                }
            }
        }

        if (!customSuccess && (!allowAnonymous || geminiApiKey.isNotBlank())) {
            emit(SwiffleAiStreamEvent.Error(SwiffleAiException.Unknown(
                "No configured AI provider could answer. Check Settings → AI Providers & Cloud Integrations, then try again."
            )))
            return@flow
        }

        if (!customSuccess) {
            try {
                val fallbackModel = modelTier?.pollinationsModelId ?: "openai-fast"
                emitAll(
                    pollinationsClient.streamChat(
                        messages = messages,
                        model = fallbackModel,
                        temperature = modelTier?.defaultTemperature ?: 0.3f
                    ).onEach { event ->
                        if (event is SwiffleAiStreamEvent.Completed) {
                            SwiffleAiConfig.recordDetailedUsage(
                                context = context,
                                modelId = event.modelId.ifBlank { fallbackModel },
                                provider = "Pollinations Cloud",
                                promptTokens = event.promptTokens,
                                outputTokens = event.outputTokens.takeIf { it > 0 } ?: (event.fullText.length / 4),
                                thoughtTokens = event.thoughtTokens,
                                totalTokens = event.totalTokens,
                                latencyMs = event.latencyMs
                            )
                        }
                    }
                )
            } catch (_: Exception) {
                emit(
                    SwiffleAiStreamEvent.Error(
                        SwiffleAiException.Unknown(
                            "The cloud AI service could not be reached right now. Please check your connection or verify your API keys in Settings."
                        )
                    )
                )
            }
        }
    }

    /**
     * Ranks text already shared with the full PDF Ask surface on this device.
     * This does not read or transmit pages beyond that surface's explicit context.
     */
    fun queryWithRag(
        docId: String,
        userPrompt: String,
        currentPageContext: String? = null,
        task: SwiffleAiTask = SwiffleAiTask.AskQuestion,
        modelTier: SwiffleModelTier? = null,
        additionalSystemInstructions: String? = null
    ): Flow<SwiffleAiStreamEvent> = flow {
        val search = withContext(Dispatchers.Default) {
            gemmaEmbeddingEngine.searchSimilarChunks(docId, userPrompt, topK = 3) {
                ensureActive()
            }
        }
        when (search.mode) {
            com.swiffle.app.ai.offline.RetrievalMode.EMBEDDING_GEMMA ->
                emit(SwiffleAiStreamEvent.StatusUpdate("Ranked PDF passages on this device."))
            com.swiffle.app.ai.offline.RetrievalMode.KEYWORD ->
                emit(SwiffleAiStreamEvent.StatusUpdate("Using keyword search for this PDF."))
            else -> Unit
        }
        val combinedContext = buildString {
            if (search.matches.isNotEmpty()) {
                val normalizedContext = currentPageContext.orEmpty().replace(Regex("\\s+"), " ")
                append("Prioritize these relevant passage anchors in the supplied PDF context:\n")
                search.matches.forEach { (chunk, _) ->
                    val anchor = if (normalizedContext.contains(chunk.text)) {
                        chunk.text.take(100).let { if (it.length < chunk.text.length) "$it…" else it }
                    } else chunk.text
                    append("- $anchor\n")
                }
                append("\n")
            }
            if (!currentPageContext.isNullOrBlank()) append(currentPageContext.trim())
        }.ifBlank { null }
        emitAll(query(
            userPrompt = userPrompt,
            documentContext = combinedContext,
            task = task,
            modelTier = modelTier,
            additionalSystemInstructions = additionalSystemInstructions
        ))
    }

    /**
     * Stage 1: Exhausts the entire Cloud Groq Free-Tier model pool before handing off to OpenRouter.
     * Automatically skips any model currently in an active 429 cooldown or at its daily free RPD cap.
     */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<SwiffleAiStreamEvent>.executeGroqFreePool(
        apiKey: String,
        messages: List<AiChatMessage>,
        task: SwiffleAiTask,
        modelTier: SwiffleModelTier?
    ): Boolean {
        if (apiKey.isBlank()) return false

        val preferredGroqModel = SwiffleAiConfig.getPreferredGroqModel(context)
        val primaryModel = modelTier?.groqModelId
            ?: preferredGroqModel.ifBlank { groqClient.resolveModelForTask(task) }

        val candidateModels = linkedSetOf(primaryModel).apply {
            SwiffleAiConfig.GROQ_FREE_MODELS.forEach { add(it.modelId) }
        }.toList()

        for ((idx, modelId) in candidateModels.withIndex()) {
            if (SwiffleAiConfig.isModelInCooldown(context, modelId) ||
                SwiffleAiConfig.isModelDailyQuotaExhausted(context, modelId)
            ) {
                continue
            }

            var hasAnswer = false
            try {
                emit(
                    SwiffleAiStreamEvent.StatusUpdate(
                        if (idx == 0) {
                            "Opening a high-speed Groq streaming session."
                        } else {
                            "Switching to another Groq free-tier model to continue streaming."
                        }
                    )
                )
                emitAll(
                    groqClient.streamChat(
                        apiKey = apiKey,
                        model = modelId,
                        messages = messages,
                        temperature = modelTier?.defaultTemperature ?: 0.2f
                    ).onEach { event ->
                        if (event is SwiffleAiStreamEvent.Token && event.text.isNotBlank()) hasAnswer = true
                        if (event is SwiffleAiStreamEvent.Completed) {
                            SwiffleAiConfig.recordDetailedUsage(
                                context = context,
                                modelId = event.modelId.ifBlank { modelId },
                                provider = "Groq Cloud",
                                promptTokens = event.promptTokens,
                                outputTokens = event.outputTokens.takeIf { it > 0 } ?: (event.fullText.length / 4),
                                thoughtTokens = event.thoughtTokens,
                                totalTokens = event.totalTokens,
                                latencyMs = event.latencyMs
                            )
                        }
                    }
                )
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (hasAnswer) {
                    emit(SwiffleAiStreamEvent.Error(SwiffleAiException.StreamInterrupted("The response was interrupted.")))
                    return true
                }
                when (e) {
                    is SwiffleAiException.RateLimitExhausted -> {
                        SwiffleAiConfig.recordRateLimitHit(context, modelId, "Groq Cloud",
                            e.retryAfterSec, "The AI provider reached its rate limit.")
                    }
                    is SwiffleAiException.InvalidApiKey -> break
                    is SwiffleAiException.ModelUnavailable -> {
                        SwiffleAiConfig.recordRateLimitHit(context, modelId, "Groq Cloud",
                            30L, "The AI model is temporarily unavailable.")
                    }
                    else -> Unit
                }
            }
        }
        return false
    }

    /**
     * Stage 2: Exhausts the entire OpenRouter `:free` model pool before handing off to Google Gemini.
     */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<SwiffleAiStreamEvent>.executeOpenRouterFreePool(
        openRouterApiKey: String,
        messages: List<AiChatMessage>,
        task: SwiffleAiTask,
        modelTier: SwiffleModelTier?
    ): Boolean {
        if (openRouterApiKey.isBlank()) return false

        val candidateModels = listOf(SwiffleAiConfig.OPENROUTER_MODEL_AUTO_FREE)

        for ((idx, modelId) in candidateModels.withIndex()) {
            if (SwiffleAiConfig.isModelInCooldown(context, modelId) ||
                SwiffleAiConfig.isModelDailyQuotaExhausted(context, modelId)
            ) {
                continue
            }

            var hasAnswer = false
            try {
                emit(
                    SwiffleAiStreamEvent.StatusUpdate(
                        if (idx == 0) {
                            "Opening an OpenRouter free-tier streaming session."
                        } else {
                            "Switching to another OpenRouter free-tier model to maintain speed."
                        }
                    )
                )
                emitAll(
                    openRouterClient.streamChat(
                        apiKey = openRouterApiKey,
                        model = modelId,
                        messages = messages,
                        temperature = modelTier?.defaultTemperature ?: 0.2f
                    ).onEach { event ->
                        if (event is SwiffleAiStreamEvent.Token && event.text.isNotBlank()) hasAnswer = true
                        if (event is SwiffleAiStreamEvent.Completed) {
                            SwiffleAiConfig.recordDetailedUsage(
                                context = context,
                                modelId = event.modelId.ifBlank { modelId },
                                provider = "OpenRouter",
                                promptTokens = event.promptTokens,
                                outputTokens = event.outputTokens.takeIf { it > 0 } ?: (event.fullText.length / 4),
                                thoughtTokens = event.thoughtTokens,
                                totalTokens = event.totalTokens,
                                latencyMs = event.latencyMs
                            )
                        }
                    }
                )
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (hasAnswer) {
                    emit(SwiffleAiStreamEvent.Error(SwiffleAiException.StreamInterrupted("The response was interrupted.")))
                    return true
                }
                when (e) {
                    is SwiffleAiException.RateLimitExhausted -> {
                        SwiffleAiConfig.recordRateLimitHit(context, modelId, "OpenRouter",
                            e.retryAfterSec, "The AI provider reached its rate limit.")
                    }
                    is SwiffleAiException.InvalidApiKey -> break
                    is SwiffleAiException.ModelUnavailable -> {
                        SwiffleAiConfig.recordRateLimitHit(context, modelId, "OpenRouter",
                            30L, "The AI model is temporarily unavailable.")
                    }
                    else -> Unit
                }
            }
        }
        return false
    }

    /** Automatic allowlisted text routing. Only a pre-answer failure can switch models. */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<SwiffleAiStreamEvent>.executeGeminiFreePool(
        geminiApiKey: String,
        messages: List<AiChatMessage>,
        task: SwiffleAiTask,
        modelTier: SwiffleModelTier?,
        discoveryBudgetMs: Long?
    ): Boolean {
        if (geminiApiKey.isBlank()) return false
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val isVertexExpress = geminiApiKey.trim().startsWith("AQ.")
        val catalog = try {
            // The reader can start with the vetted text list if cold model discovery stalls.
            if (discoveryBudgetMs == null) geminiClient.discoverTextModels(geminiApiKey)
            else withTimeoutOrNull(discoveryBudgetMs) { geminiClient.discoverTextModels(geminiApiKey) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SwiffleAiException.InvalidApiKey) {
            emit(SwiffleAiStreamEvent.Error(e))
            return true
        } catch (_: Exception) {
            null
        }
        val candidates = if (isVertexExpress) {
            // Compatibility for existing Vertex Express credentials. This is not
            // expanded using the Google Developer catalog, which scopes a different API.
            listOfNotNull(modelTier?.geminiModelId, SwiffleAiConfig.GEMINI_MODEL_FLASH,
                SwiffleAiConfig.GEMINI_MODEL_FLASH_LITE, SwiffleAiConfig.GEMINI_MODEL_PRO).distinct()
        } else GeminiTextRouting.candidates(catalog, modelTier, task)

        var attempts = 0
        for (modelId in candidates) {
            // No more than this many live calls, even if a longer list is available.
            // Fast failures can pass to a different vetted model within the time budget.
            if (attempts >= GeminiTextRouting.MAX_CANDIDATES || android.os.SystemClock.elapsedRealtime() - startedAt > 28_000L) break
            if (SwiffleAiConfig.isModelInCooldown(context, modelId) ||
                SwiffleAiConfig.isModelDailyQuotaExhausted(context, modelId)
            ) continue

            var hasAnswer = false
            try {
                emit(SwiffleAiStreamEvent.StatusUpdate(
                    if (attempts++ == 0) "Connecting to your AI provider…"
                    else "Trying another available model…"
                ))
                geminiClient.streamChat(
                    apiKey = geminiApiKey,
                    model = modelId,
                    messages = messages,
                    temperature = modelTier?.defaultTemperature ?: 0.25f
                ).collect { event ->
                    if (event is SwiffleAiStreamEvent.Token && event.text.isNotBlank()) hasAnswer = true
                    if (event is SwiffleAiStreamEvent.Completed) {
                        SwiffleAiConfig.recordDetailedUsage(
                            context = context,
                            modelId = modelId,
                            provider = "Google Gemini",
                            promptTokens = event.promptTokens,
                            outputTokens = event.outputTokens,
                            thoughtTokens = event.thoughtTokens,
                            totalTokens = event.totalTokens,
                            latencyMs = event.latencyMs
                        )
                        emit(event.copy(modelId = ""))
                    } else {
                        emit(event)
                    }
                }
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: SwiffleAiException.InvalidApiKey) {
                emit(SwiffleAiStreamEvent.Error(e))
                return true
            } catch (e: SwiffleAiException.StreamInterrupted) {
                emit(SwiffleAiStreamEvent.Error(e))
                return true
            } catch (e: SwiffleAiException.RateLimitExhausted) {
                SwiffleAiConfig.recordRateLimitHit(
                    context, modelId, "Google Gemini", e.retryAfterSec,
                    "The provider reached a temporary rate limit."
                )
            } catch (_: Exception) {
                SwiffleAiConfig.recordRateLimitHit(
                    context, modelId, "Google Gemini", 30L,
                    "The provider is temporarily unavailable."
                )
            }
            if (hasAnswer) {
                emit(SwiffleAiStreamEvent.Error(
                    SwiffleAiException.StreamInterrupted("The response ended before it was complete.")
                ))
                return true
            }
        }
        return false
    }
}
