package com.wangzan101.mika.frontdesk

import android.content.Context
import com.wangzan101.mika.core.model.ChatModel
import com.wangzan101.mika.core.agent.RetryingChatModel
import com.wangzan101.mika.core.net.LocalHosts
import com.wangzan101.mika.core.model.ModelRole
import com.wangzan101.mika.core.model.ModelSession
import com.wangzan101.mika.settings.ModelChoice
import com.wangzan101.mika.settings.ProviderStore
import com.wangzan101.mika.settings.configFor
import com.wangzan101.mika.settings.effectiveRoles
import com.wangzan101.mika.settings.fallbackChain
import com.wangzan101.mika.settings.primaryModelFor
import com.wangzan101.mika.settings.modelForRoleConfig
import com.wangzan101.mika.voice.model.ThinkModel
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import com.wangzan101.mika.voice.model.VoiceSelections
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 前台(聊天和通话)用的思考模型:按「通话方式」里选的自定/轻/主模型及其备援链构建。
 * 选了轻模型但没配时退回主模型(并按开关带上主模型备援链)。主模型都没配或自定模型未配时返回 null。
 * 一律包一层 [RetryingChatModel]:一时的故障先在同一个模型上重试,再换备援,和任务主循环同一套规则;只有一个模型也重试。
 */
fun deskModel(
    context: Context,
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
    /** 把每个用途最后的思考档位过一遍(AI 电话用 [phoneEffortCap]);自定模型、主模型、轻模型都生效。 */
    effortCap: ((String?) -> String?)? = null,
): ChatModel? {
    val selections = VoiceModelEnvironment.get(context).catalog.state.value.selections
    val store = ProviderStore.get(context)
    return resolveDeskModel(store, selections, session, mainOverride, mainEffort, effortCap)
}

/**
 * AI 电话的思考档位:对方在线上等着,一句回复想好几秒就冷场了。比 low 慢的档位(含没设档位、走服务商默认的)
 * 都按 low 请求,已经是 none / minimal / low 的不动;模型不认 low 时照旧不带档位。
 */
val phoneEffortCap: (String?) -> String? = { effort -> if (effort in FAST_EFFORTS) effort else "low" }

/**
 * Talking with Vela: somebody waits in silence for the first word, so unless a depth was chosen the model answers at once.
 * Models that know no such level are asked as before.
 */
val talkEffort: (String?) -> String? = { effort -> effort ?: "minimal" }

private val FAST_EFFORTS = setOf("none", "minimal", "low")

internal fun resolveDeskModel(
    store: ProviderStore,
    selections: VoiceSelections,
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
    effortCap: ((String?) -> String?)? = null,
): ChatModel? {
    val models = resolveDeskModelList(store, selections, session, mainOverride, mainEffort, effortCap)
    return if (models.isEmpty()) null else RetryingChatModel(models)
}

internal fun resolveDeskModelList(
    store: ProviderStore,
    selections: VoiceSelections,
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
    effortCap: ((String?) -> String?)? = null,
): List<ChatModel> {
    val useChain = selections.thinkUseFallbackChain
    // 自定模型照旧按全局主模型的档位建(不跟对话自己选的档位);有档位上限时按上限压
    val ownEffort = store.effectiveRoles(effortCap = effortCap).reasoningEffort(ModelRole.Main)
    return when (selections.think) {
        ThinkModel.Own -> {
            val primaryId = selections.thinkOwnConfigId ?: return emptyList()
            val primary = store.modelForRoleConfig(ModelRole.Main, primaryId, session, ownEffort) ?: return emptyList()
            if (!useChain) return listOf(primary)
            val backups = selections.thinkOwnFallbacks
                .asSequence()
                .filter { it != primaryId }
                .distinct()
                .mapNotNull { store.modelForRoleConfig(ModelRole.Main, it, session, ownEffort) }
                .toList()
            listOf(primary) + backups
        }
        ThinkModel.Main -> {
            val primary = store.primaryModelFor(ModelRole.Main, session, mainOverride, mainEffort, effortCap) ?: return emptyList()
            if (!useChain) return listOf(primary)
            listOf(primary) + store.fallbackChain(ModelRole.Main, session, mainOverride, mainEffort, effortCap).first
        }
        ThinkModel.Light -> {
            val light = store.primaryModelFor(ModelRole.Light, session, mainOverride, mainEffort, effortCap)
            if (light != null) {
                if (!useChain) return listOf(light)
                listOf(light) + store.fallbackChain(ModelRole.Light, session, mainOverride, mainEffort, effortCap).first
            } else {
                val main = store.primaryModelFor(ModelRole.Main, session, mainOverride, mainEffort, effortCap) ?: return emptyList()
                if (!useChain) return listOf(main)
                listOf(main) + store.fallbackChain(ModelRole.Main, session, mainOverride, mainEffort, effortCap).first
            }
        }
    }
}

/**
 * The desk's main model runs on a server of one's own (Ollama, LM Studio, a machine at home or behind one's tunnel):
 * reading a prompt costs nothing there, so warming its cache ahead of a turn is worth it. On a paid service it would
 * bill the whole prompt once more, so it is not done.
 */
fun deskServerIsOwn(context: Context): Boolean {
    val store = ProviderStore.get(context)
    val provider = store.configFor(ModelRole.Main)?.providerId?.let(store::provider) ?: return false
    return ownServer(provider.name, provider.baseUrl)
}

internal fun ownServer(name: String, baseUrl: String): Boolean {
    if (name in OWN_SERVERS) return true
    val host = baseUrl.trim().toHttpUrlOrNull()?.host ?: return false
    return LocalHosts.isLocal(host) || LocalHosts.isPrivateOrMesh(host)
}

/** The presets for servers people run themselves. */
private val OWN_SERVERS by lazy { com.wangzan101.mika.settings.ProviderPresets.all.filter { it.selfHosted }.map { it.label }.toSet() }
