package org.openstream.player.data.resolver

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.openstream.player.core.model.ResolvedStream

interface StreamResolver {
    suspend fun resolve(
        apiBase: String,
        playbackKey: String,
        forceRefresh: Boolean = false,
        qualityLabel: String? = null,
        staleLink: Boolean = false
    ): ResolvedStream
}

class CompositeStreamResolver(
    private val collapsResolver: CollapsResolver,
    private val hdvbResolver: HdvbResolver,
    private val cdnVideoHubResolver: CdnVideoHubResolver,
    private val allohaVeoResolver: AllohaVeoResolver
) : StreamResolver {

    override suspend fun resolve(
        apiBase: String,
        playbackKey: String,
        forceRefresh: Boolean,
        qualityLabel: String?,
        staleLink: Boolean
    ): ResolvedStream = withContext(Dispatchers.IO) {
        val key = playbackKey.trim()
        when {
            key.startsWith("hdvb|") ->
                hdvbResolver.resolveFromKey(key.removePrefix("hdvb|").trim())

            key.startsWith("hdvb:") ->
                hdvbResolver.resolveFromKey(key.removePrefix("hdvb:").trim())

            key.startsWith("veo:") ->
                allohaVeoResolver.resolveVeoveo(apiBase, key.removePrefix("veo:").trim())

            key.startsWith("alloha|locked|", ignoreCase = true) ||
                key.startsWith("alloha|", ignoreCase = true) ->
                allohaVeoResolver.resolveAlloha(
                    apiBase = apiBase,
                    payload = key,
                    qualityLabel = qualityLabel,
                    forceRefresh = forceRefresh || staleLink,
                    staleLink = staleLink
                )

            key.startsWith("collaps|") ->
                collapsResolver.resolveFromKey(
                    payload = key.removePrefix("collaps|").trim(),
                    forceRefresh = staleLink || forceRefresh
                )

            else ->
                cdnVideoHubResolver.resolve(
                    vkId = key,
                    apiBase = apiBase,
                    forceRefresh = forceRefresh
                )
        }
    }
}
