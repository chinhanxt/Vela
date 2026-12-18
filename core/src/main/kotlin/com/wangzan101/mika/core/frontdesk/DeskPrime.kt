package com.wangzan101.mika.core.frontdesk

import com.wangzan101.mika.core.model.Capabilities
import com.wangzan101.mika.core.model.ChatModel
import com.wangzan101.mika.core.model.Message
import com.wangzan101.mika.core.model.ModelReply
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.model.PrimableChatModel
import com.wangzan101.mika.core.model.Role
import com.wangzan101.mika.core.model.StopReason
import com.wangzan101.mika.core.model.ToolSpec
import kotlinx.serialization.json.JsonObject

/**
 * Warms a prefix-caching server (Ollama, llama.cpp) with what a desk is about to send, while the person is still talking.
 *
 * The desk builds its request itself ([LlmBrain]); rather than copying that, a throwaway brain is built exactly like the
 * real one around this model, seeded with the same turns, and asked [PROBE] ([primeDesk]). The request it would send is
 * caught here: the probe and everything after it (the trailing notes, marked [Message.uncached]) are cut off, and the
 * stable rest — system prompt, tools, the conversation so far — goes to [PrimableChatModel.prime], which reads it and
 * writes one token. Nothing is answered and nothing is spoken. A model that cannot be primed does nothing.
 */
class PrimingModel(private val real: ChatModel) : ChatModel {
    override val capabilities: Capabilities get() = real.capabilities
    override val name: String get() = real.name

    override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
        (real as? PrimableChatModel)?.prime(system, stablePart(messages), tools)
        return ModelReply(emptyList(), StopReason.EndTurn, null)
    }

    companion object {
        /** Stands for the words not said yet; never sent. */
        const val PROBE = "⁣vela-prime⁣"

        /** [messages] up to the probe: the part the next real request starts with. */
        fun stablePart(messages: List<Message>): List<Message> {
            val out = messages.dropLastWhile { it.uncached }.toMutableList()
            val last = out.lastOrNull() ?: return out
            if (last.role != Role.User || last.parts.any { it !is Part.Text }) return out
            val text = last.parts.joinToString("") { (it as Part.Text).text }
            when {
                text == PROBE -> out.removeAt(out.lastIndex)
                // the desk joins a user line to an unanswered one before it; the real words will join it the same way
                text.endsWith("\n$PROBE") -> out[out.lastIndex] = last.copy(parts = listOf(Part.Text(text.removeSuffix("\n$PROBE"))))
            }
            return out
        }

        /** A reply context that says nothing and runs no tools. */
        val Silent: ReplyContext = object : ReplyContext {
            override suspend fun say(delta: String) = Unit
            override suspend fun callTool(name: String, arguments: JsonObject): JsonObject? = null
        }
    }
}

/**
 * Primes the server behind [brain] — a fresh brain built like the desk's next one around a [PrimingModel] — with the
 * conversation [prior] it will be seeded with.
 */
suspend fun primeDesk(brain: DeskBrain, prior: List<com.wangzan101.mika.core.agent.Turn>) {
    brain.seed(prior)
    brain.reply(PrimingModel.PROBE, PrimingModel.Silent)
}
