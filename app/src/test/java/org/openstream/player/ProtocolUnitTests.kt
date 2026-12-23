package org.openstream.player

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.google.gson.Gson
import com.google.gson.JsonParser
import org.junit.Test
import androidx.compose.ui.unit.dp
import org.openstream.player.core.designsystem.WindowLayoutMetrics
import org.openstream.player.core.designsystem.WindowWidthClass
import org.openstream.player.core.model.DefaultSessionIdProvider
import org.openstream.player.data.local.AppSettings
import org.openstream.player.data.local.DownloadStatus
import org.openstream.player.data.local.EpisodeWatchEntity
import org.openstream.player.data.local.HomeSectionConfigCodec
import org.openstream.player.data.local.HomeSectionId
import org.openstream.player.data.local.SubtitleDelayEntity
import org.openstream.player.data.local.WatchProgressEntity
import org.openstream.player.data.update.AppUpdateChecker
import org.openstream.player.data.update.ChangelogBlock
import org.openstream.player.data.update.ChangelogParser
import org.openstream.player.data.update.GitHubReleaseAssetDto
import org.openstream.player.data.offline.OfflineDownloader
import org.openstream.player.data.torrserver.TorrFileStat
import org.openstream.player.data.torrserver.TorrServeClient
import org.openstream.player.data.torrserver.TorrentStat
import org.openstream.player.core.model.CatalogSection
import org.openstream.player.ui.screens.catalog.CatalogViewModel
import org.openstream.player.ui.screens.library.DownloadStatusFilter
import org.openstream.player.ui.screens.library.LibraryMediaFilter
import org.openstream.player.ui.screens.library.LibraryViewModel
import org.openstream.player.core.model.DeviceIdStrategy
import org.openstream.player.core.model.StreamFallbackException
import org.openstream.player.core.model.StreamVoiceGrouping
import org.openstream.player.core.model.StreamVoiceOption
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.data.network.AllohaKeyParser
import org.openstream.player.data.network.CompatJsonMapper
import org.openstream.player.data.network.DohDnsResolver
import org.openstream.player.data.network.DohMode
import org.openstream.player.data.network.Ipv4OnlyDns
import org.openstream.player.data.network.MirrorSelector
import org.openstream.player.data.network.RemoteAppConfig
import org.openstream.player.data.network.RemoteMirrorsConfig
import org.openstream.player.data.network.SimpleCache
import org.openstream.player.data.repository.DirectTorrentAggregator
import org.openstream.player.data.resolver.AllohaVeoResolver
import org.openstream.player.data.resolver.CollapsResolver
import org.openstream.player.player.PlayerTrackDeduplicator
import org.openstream.player.player.PlayerTrackOption
import org.openstream.player.player.PlayerUiState
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class ProtocolUnitTests {

    @Test
    fun simpleCache_coalescesInflightRequests() = runTest {
        val cache = SimpleCache<String, String>(ttlMs = 60_000L)
        val calls = AtomicInteger(0)

        val d1 = async {
            cache.getOrPut("movie_1") {
                calls.incrementAndGet()
                delay(50)
                "ok"
            }
        }
        val d2 = async {
            cache.getOrPut("movie_1") {
                calls.incrementAndGet()
                delay(50)
                "ok"
            }
        }

        assertEquals("ok", d1.await())
        assertEquals("ok", d2.await())
        assertEquals(1, calls.get())
    }

    @Test
    fun sessionIdProvider_rotatesUuidOnRequestAndMaintainsPool() {
        val provider = DefaultSessionIdProvider(DeviceIdStrategy.PER_SESSION_UUID, poolSize = 4)
        val first = provider.currentSessionId()
        assertEquals(first, provider.getDeviceId())
        assertTrue(provider.sessionPoolSnapshot().size >= 4)

        val rotated = provider.rotateSessionId()
        assertNotEquals(first, rotated)
        assertEquals(rotated, provider.currentSessionId())
        assertEquals(rotated, provider.getDeviceId())
    }

    @Test
    fun allohaKeyParser_normalizesLockedAndUnlockedPrefixes() {
        val locked = AllohaVeoResolver.parseAllohaKey("alloha|locked|tok_abc|LostFilm|2|7")
        val open = AllohaKeyParser.parse("alloha|tok_abc|LostFilm|2|7")

        assertNotNull(locked)
        assertNotNull(open)
        assertTrue(locked!!.isLocked)
        assertFalse(open!!.isLocked)
        assertEquals("tok_abc", locked.tokenMovie)
        assertEquals("LostFilm", locked.translation)
        assertEquals(2, locked.season)
        assertEquals(7, locked.episode)
        assertEquals(locked.copy(isLocked = false), open)

        val noSeason = AllohaKeyParser.parse("alloha|locked|tok_movie||0|0")
        assertNotNull(noSeason)
        assertEquals("tok_movie", noSeason!!.tokenMovie)
        assertNull(noSeason.translation)
        assertNull(noSeason.season)
        assertNull(noSeason.episode)
        assertNull(AllohaKeyParser.parse("collaps|12345|1|1"))
    }

    @Test
    fun allohaResolver_rotatesSessionIdOn429AndExtractsReserveAndIpHint() {
        val provider = DefaultSessionIdProvider(DeviceIdStrategy.PER_SESSION_UUID)
        val seenIds = CopyOnWriteArrayList<String>()
        val callCount = AtomicInteger(0)

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val deviceId = req.header("X-Device-Id").orEmpty()
                seenIds.add(deviceId)
                val idx = callCount.incrementAndGet()
                val code: Int
                val jsonBody: String
                if (idx <= 2) {
                    code = 429
                    jsonBody = """{"limit": 10, "error": "rate limit"}"""
                } else {
                    code = 200
                    jsonBody = """
                        {
                          "hls": "https://cdn-main.example.com/master.m3u8",
                          "reserve": "https://cdn-reserve.example.com/master.m3u8",
                          "ip_hint": "IPv4",
                          "subtitles": [
                            {"label": "(Rus) Русские", "language": "ru", "url": "https://cdn-main.example.com/ru.vtt", "default": true}
                          ]
                        }
                    """.trimIndent()
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 429) "Too Many Requests" else "OK")
                    .body(jsonBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val resolver = AllohaVeoResolver(mockClient, provider, retryDelayMs = 0L)
        val resolved = resolver.resolveAlloha(
            apiBase = "https://api.example.com/api",
            payload = "alloha|locked|tok_429|Дубляж|1|3",
            qualityLabel = "1080p",
            forceRefresh = true,
            staleLink = false
        )

        assertEquals(3, callCount.get())
        assertEquals(3, seenIds.distinct().size)
        assertEquals(10, provider.lastReportedLimit())
        assertEquals("https://cdn-main.example.com/master.m3u8", resolved.hlsUrl)
        assertEquals("https://cdn-reserve.example.com/master.m3u8", resolved.reserveUrl)
        assertEquals("IPv4", resolved.ipHint)
        assertTrue(resolver.allohaIpv4Only)
        assertEquals(1, resolved.subtitles.size)
        assertEquals("Русские", resolved.subtitles.first().label)
    }

    @Test
    fun allohaResolver_throwsAlternativesAfterThree429RetriesAndUsesReserveWhenPrimaryMissing() {
        val provider = DefaultSessionIdProvider(DeviceIdStrategy.PER_SESSION_UUID)
        val attempts = AtomicInteger(0)
        val always429Client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                attempts.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .body("""{"limit": 5}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val failingResolver = AllohaVeoResolver(always429Client, provider, retryDelayMs = 0L)
        val thrown = runCatching {
            failingResolver.resolveAlloha("https://api.example.com/api", "alloha|tok_fail", null, true, false)
        }.exceptionOrNull() as? StreamFallbackException

        assertNotNull(thrown)
        assertEquals(4, attempts.get())
        assertTrue(thrown!!.isDailyLimit)
        assertEquals(5, thrown.dailyLimit)
        assertEquals(listOf("Collaps", "HDVB", "CdnVideoHub"), thrown.alternativeProviders)

        val reserveOnlyClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"reserve_url": "https://cdn-backup.example.com/video.m3u8", "ip_hint": "IPv4"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val reserveResolver = AllohaVeoResolver(reserveOnlyClient, provider, retryDelayMs = 0L)
        val stream = reserveResolver.resolveAlloha("https://api.example.com/api", "alloha|tok_res", null, true, false)
        assertEquals("https://cdn-backup.example.com/video.m3u8", stream.primaryUrl())
        assertEquals("https://cdn-backup.example.com/video.m3u8", stream.reserveUrl)
        assertEquals("IPv4", stream.ipHint)
    }

    @Test
    fun ipv4OnlyDns_filtersOutIpv6Addresses() {
        val delegate = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = listOf(
                InetAddress.getByAddress(hostname, byteArrayOf(0x20, 0x01, 0x0d, 0xb8.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1)),
                InetAddress.getByAddress(hostname, byteArrayOf(93, 184.toByte(), 216.toByte(), 34))
            )
        }
        val filtered = Ipv4OnlyDns(delegate).lookup("cdn.example.com")
        assertEquals(1, filtered.size)
        assertTrue(filtered.first() is Inet4Address)
        assertFalse(filtered.any { it is Inet6Address })
    }

    @Test
    fun directTorrentAggregator_deduplicatesByInfoHashFiltersCamRipAndSorts() {
        val aggregator = DirectTorrentAggregator(OkHttpClient())
        val hashA = "0123456789abcdef0123456789abcdef01234567"
        val hashB = "fedcba9876543210fedcba9876543210fedcba98"

        val entries = listOf(
            TorrentEntry(
                title = "Movie 2025 1080p WEB-DL",
                magnetOrUrl = "magnet:?xt=urn:btih:$hashA&dn=Movie",
                seeders = 18,
                quality = "1080p",
                tracker = "Compat"
            ),
            TorrentEntry(
                title = "Movie 2025 1080p WEB-DL Duplicate",
                magnetOrUrl = "magnet:?xt=urn:btih:${hashA.uppercase()}&dn=MovieDup",
                seeders = 54,
                quality = "1080p",
                tracker = "JacRed"
            ),
            TorrentEntry(
                title = "Movie 2025 2160p 4K HDR",
                magnetOrUrl = "magnet:?xt=urn:btih:$hashB&dn=Movie4K",
                seeders = 90,
                quality = "2160p",
                tracker = "Torznab"
            ),
            TorrentEntry(
                title = "Movie 2025 CAMRip 720p",
                magnetOrUrl = "magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                seeders = 150,
                quality = "720p",
                tracker = "JacRed"
            )
        )

        val result = aggregator.mergeAndDeduplicate(entries, excludeCamRip = true)
        assertEquals(2, result.size)
        assertEquals(hashB, result[0].infoHash)
        assertEquals(90, result[0].seeders)
        assertEquals(hashA, result[1].infoHash)
        assertEquals(54, result[1].seeders)
    }

    @Test
    fun directTorrentAggregator_parsesJacRedJsonAndTorznabXml() {
        val aggregator = DirectTorrentAggregator(OkHttpClient())
        val jacRedJson = """
            [
              {
                "title": "Dune 2024 2160p",
                "magnet": "magnet:?xt=urn:btih:1111111111111111111111111111111111111111",
                "size": 2147483648,
                "sid": 42,
                "pir": 5,
                "voices": ["Red Head Sound"],
                "tracker": "RuTracker"
              }
            ]
        """.trimIndent()
        val jr = aggregator.parseJacRedJson(jacRedJson)
        assertEquals(1, jr.size)
        assertEquals("1111111111111111111111111111111111111111", jr.first().infoHash)
        assertEquals("2160p", jr.first().quality)
        assertEquals(42, jr.first().seeders)
        assertEquals("Red Head Sound", jr.first().voice)

        val torznabXml = """
            <rss version="2.0" xmlns:torznab="http://torznab.com/schemas/2015/feed">
              <channel>
                <item>
                  <title>Dune 2024 1080p</title>
                  <link>https://indexer.example.com/dl/1</link>
                  <enclosure url="https://indexer.example.com/dl/1" length="1073741824"/>
                  <torznab:attr name="magneturl" value="magnet:?xt=urn:btih:2222222222222222222222222222222222222222"/>
                  <torznab:attr name="seeders" value="77"/>
                  <prowlarrindexer>NNMClub</prowlarrindexer>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val tz = aggregator.parseTorznabXml(torznabXml)
        assertEquals(1, tz.size)
        assertEquals("2222222222222222222222222222222222222222", tz.first().infoHash)
        assertEquals(77, tz.first().seeders)
        assertEquals("NNMClub", tz.first().tracker)
    }

    @Test
    fun collapsResolver_parsesMovieHtmlAndAdSkips() {
        val sampleHtml = """
            <script>
            makePlayer({
              source: {
                hls: "https://cdn.example.com/master.m3u8",
                audio: {"names": ["Дубляж", "delete", "Оригинал"], "order": [2, 0, 1]},
                cc: [{"name": "Русские - 1", "url": "https://cdn.example.com/ru.vtt"}],
                sections: [{"type": "ads", "start": "10.5", "end": "25.0"}]
              }
            });
            </script>
        """.trimIndent()

        val resolver = CollapsResolver(OkHttpClient())
        val parsed = resolver.parseHtml(sampleHtml)
        val movie = parsed["0|0"]
        assertNotNull(movie)
        assertEquals("https://cdn.example.com/master.m3u8", movie!!.hls)
        assertEquals(listOf(2 to "Оригинал", 0 to "Дубляж"), movie.audio.toList())
        assertEquals(1, movie.subtitles.size)
        assertEquals("Русские", movie.subtitles.first().label)
        assertTrue(movie.adSkips.size == 1)
        assertEquals(10500L, movie.adSkips.first().startMs)
        assertEquals(25000L, movie.adSkips.first().endMs)
    }

    @Test
    fun streamVoiceGrouping_mergesByVoiceAndBalancerAndAllohaLocked() {
        val raw = listOf(
            StreamVoiceOption(
                label = "СВ-Дубль",
                playbackKey = "hdvb|tok1|1080",
                provider = "hdvb",
                quality = "1080p",
                resolutions = listOf(1080)
            ),
            StreamVoiceOption(
                label = "  СВ-Дубль ",
                playbackKey = "hdvb|tok1|720",
                provider = "HDVB",
                quality = "720p",
                resolutions = listOf(720, 480)
            ),
            StreamVoiceOption(
                label = "СВ-Дубль",
                playbackKey = "alloha|locked|tok_alloha|0|0|0",
                provider = "Alloha",
                quality = "1080p",
                isLocked = true,
                resolutions = listOf(1080, 720, 480, 360)
            ),
            StreamVoiceOption(
                label = "Paramount Comedy",
                playbackKey = "veo:42",
                provider = "veoveo",
                quality = "1080p",
                resolutions = listOf(1080, 720)
            )
        )

        val grouped = StreamVoiceGrouping.groupVoices(raw)
        assertEquals(3, grouped.size)

        val hdvbGroup = grouped.first { it.provider == "HDVB" && it.label == "СВ-Дубль" }
        assertEquals(listOf(1080, 720, 480), hdvbGroup.resolutions)
        assertEquals("hdvb|tok1|1080", hdvbGroup.playbackKeyForQuality("1080p"))
        assertEquals("hdvb|tok1|720", hdvbGroup.playbackKeyForQuality("720p"))

        val allohaGroup = grouped.first { it.provider == "Alloha" && it.label == "СВ-Дубль" }
        assertTrue(allohaGroup.isLocked)
        assertEquals(listOf(1080, 720, 480, 360), allohaGroup.resolutions)
        assertEquals("alloha|locked|tok_alloha|0|0|0", allohaGroup.playbackKeyForQuality("1080p"))

        val veoGroup = grouped.first { it.provider == "VeoVeo" }
        assertEquals("Paramount Comedy", veoGroup.label)

        // Verify CompatJsonMapper.parseAllohaCatalog preserves alloha|locked| keys
        val allohaJson = """
            {
              "locked": true,
              "stream_lists_alloha": {
                "movieVoices": [
                  {
                    "label": "LostFilm",
                    "playbackKey": "alloha|locked|abc123|0|0|0",
                    "resolutions": [1080, 720]
                  }
                ]
              }
            }
        """.trimIndent()
        val mapper = CompatJsonMapper(MirrorSelector(DohDnsResolver()))
        val parsedAlloha = mapper.parseAllohaCatalog(JsonParser.parseString(allohaJson))
        assertEquals(1, parsedAlloha.voices.size)
        assertEquals("Alloha", parsedAlloha.voices.first().provider)
        assertTrue(parsedAlloha.voices.first().isLocked)
        assertEquals("alloha|locked|abc123|0|0|0", parsedAlloha.voices.first().playbackKey)
    }

    @Test
    fun playerTrackDeduplicator_removesDuplicateAudioTracksByLabelAndLanguage() {
        val rawTracks = listOf(
            PlayerTrackOption(id = "a1", groupIndex = 0, trackIndex = 0, label = "Paramount comedy", isSelected = false, language = "ru"),
            PlayerTrackOption(id = "a2", groupIndex = 0, trackIndex = 1, label = "Paramount comedy", isSelected = false, language = "ru"),
            PlayerTrackOption(id = "a3", groupIndex = 0, trackIndex = 2, label = "MTV", isSelected = false, language = "ru"),
            PlayerTrackOption(id = "a4", groupIndex = 0, trackIndex = 3, label = "  MTV ", isSelected = true, language = "RU"),
            PlayerTrackOption(id = "a5", groupIndex = 0, trackIndex = 4, label = "Paramount comedy", isSelected = false, language = "en")
        )

        val deduped = PlayerTrackDeduplicator.deduplicateAudioTracks(rawTracks)
        assertEquals(3, deduped.size)
        assertEquals("Paramount comedy", deduped[0].label)
        assertEquals("ru", deduped[0].language)
        assertEquals("MTV", deduped[1].label)
        assertTrue(deduped[1].isSelected)
        assertEquals("en", deduped[2].language)
    }

    @Test
    fun windowLayoutMetrics_adaptsColumnsAndPaddingByWidth() {
        val compact = WindowLayoutMetrics.fromWidth(390.dp)
        assertEquals(WindowWidthClass.COMPACT, compact.widthClass)
        assertEquals(2, compact.gridColumns)
        assertTrue(compact.isCompact)

        val medium = WindowLayoutMetrics.fromWidth(720.dp)
        assertEquals(WindowWidthClass.MEDIUM, medium.widthClass)
        assertEquals(3, medium.gridColumns)
        assertTrue(medium.isMediumOrWider)

        val expanded = WindowLayoutMetrics.fromWidth(1200.dp)
        assertEquals(WindowWidthClass.EXPANDED, expanded.widthClass)
        assertEquals(5, expanded.gridColumns)
        assertTrue(expanded.isExpanded)
    }

    @Test
    fun libraryFilters_filterMediaTypesAndDownloadStatuses() {
        assertTrue(LibraryViewModel.matchesMediaFilter("movie", LibraryMediaFilter.MOVIE))
        assertTrue(LibraryViewModel.matchesMediaFilter("cartoon", LibraryMediaFilter.MOVIE))
        assertFalse(LibraryViewModel.matchesMediaFilter("tv", LibraryMediaFilter.MOVIE))
        assertTrue(LibraryViewModel.matchesMediaFilter("tv", LibraryMediaFilter.SERIES))
        assertTrue(LibraryViewModel.matchesMediaFilter("anime", LibraryMediaFilter.SERIES))

        assertTrue(LibraryViewModel.matchesDownloadFilter(DownloadStatus.DOWNLOADING.name, DownloadStatusFilter.ACTIVE))
        assertTrue(LibraryViewModel.matchesDownloadFilter(DownloadStatus.QUEUED.name, DownloadStatusFilter.ACTIVE))
        assertFalse(LibraryViewModel.matchesDownloadFilter(DownloadStatus.COMPLETED.name, DownloadStatusFilter.ACTIVE))
        assertTrue(LibraryViewModel.matchesDownloadFilter(DownloadStatus.COMPLETED.name, DownloadStatusFilter.COMPLETED))
        assertTrue(LibraryViewModel.matchesDownloadFilter(DownloadStatus.FAILED.name, DownloadStatusFilter.FAILED))
    }

    @Test
    fun torrServeClient_filtersSamplesExtrasExtensionsAndSortsEpisodes() {
        val rawFiles = listOf(
            TorrFileStat(id = 1, path = "Show/Sample/sample.mkv", length = 45L * 1024L * 1024L),
            TorrFileStat(id = 2, path = "Show/extras/trailer.mp4", length = 80L * 1024L * 1024L),
            TorrFileStat(id = 3, path = "Show/poster.jpg", length = 2L * 1024L * 1024L),
            TorrFileStat(id = 4, path = "Show/legacy.wmv", length = 500L * 1024L * 1024L),
            TorrFileStat(id = 5, path = "Show/S01E03.1080p.WEB-DL.mkv", length = 1_200L * 1024L * 1024L),
            TorrFileStat(id = 6, path = "Show/1x01.Pilot.mp4", length = 1_100L * 1024L * 1024L),
            TorrFileStat(id = 7, path = "Show/Season 1/02.Second.avi", length = 950L * 1024L * 1024L),
            TorrFileStat(id = 8, path = "Show/S02E01.Next.webm", length = 1_000L * 1024L * 1024L)
        )

        val sorted = TorrServeClient.filterAndSortVideoFiles(rawFiles)
        assertEquals(listOf(6, 7, 5, 8), sorted.map { it.id })

        val ep1 = TorrServeClient.parseEpisodeInfo("Show/1x01.Pilot.mp4")
        assertEquals(1, ep1.seasonNumber)
        assertEquals(1, ep1.episodeNumber)

        val ep2 = TorrServeClient.parseEpisodeInfo("Show/Season 1/02.Second.avi")
        assertEquals(1, ep2.seasonNumber)
        assertEquals(2, ep2.episodeNumber)

        val ep3 = TorrServeClient.parseEpisodeInfo("Show/S01E03.1080p.WEB-DL.mkv")
        assertEquals(1, ep3.seasonNumber)
        assertEquals(3, ep3.episodeNumber)

        val bare = TorrServeClient.parseEpisodeInfo("03.mkv")
        assertNull(bare.seasonNumber)
        assertEquals(3, bare.episodeNumber)

        assertEquals("MKV", TorrServeClient.containerFormatFromFileName("movie.MKV"))
        assertEquals("M2TS", TorrServeClient.containerFormatFromFileName("00001.m2ts"))
        assertNull(TorrServeClient.containerFormatFromFileName("poster.jpg"))
    }

    @Test
    fun torrServeClient_singleMovieFiltersOutSampleFile() {
        val movieFiles = listOf(
            TorrFileStat(id = 1, path = "Movie.2025/Movie.2025.2160p.mkv", length = 12_000L * 1024L * 1024L),
            TorrFileStat(id = 2, path = "Movie.2025/sample.mkv", length = 60L * 1024L * 1024L),
            TorrFileStat(id = 3, path = "Movie.2025/Movie.2025.sample.mkv", length = 40L * 1024L * 1024L),
            TorrFileStat(id = 4, path = "Movie.2025/extras/making_of.mp4", length = 250L * 1024L * 1024L)
        )
        val result = TorrServeClient.filterAndSortVideoFiles(movieFiles)
        assertEquals(1, result.size)
        assertEquals(1, result.first().id)
    }

    @Test
    fun torrentProgressKeysAndPlaybackKey_areDeterministicAndRoundTrip() {
        assertEquals(
            "torrent|abcdef012345|3",
            WatchProgressEntity.buildTorrentId("ABCDEF012345", 3)
        )
        assertEquals(
            "torrent|abcdef012345|3",
            EpisodeWatchEntity.buildTorrentId(" abcdef012345 ", 3)
        )

        val magnet = "magnet:?xt=urn:btih:abcdef012345&dn=Show"
        val encoded = OfflineDownloader.buildTorrentPlaybackKey(magnet, 7)
        val (decodedLink, decodedFileId) = OfflineDownloader.parseTorrentPlaybackKey(encoded)
        assertEquals(magnet, decodedLink)
        assertEquals(7, decodedFileId)

        val (plainLink, plainFileId) = OfflineDownloader.parseTorrentPlaybackKey(magnet)
        assertEquals(magnet, plainLink)
        assertNull(plainFileId)
    }

    @Test
    fun homeSectionConfig_serializesTogglesReordersAndHandlesCorruptJson() {
        val defaults = HomeSectionConfigCodec.defaultList()
        assertEquals(
            listOf(
                HomeSectionId.CONTINUE_WATCHING,
                HomeSectionId.RECOMMENDATIONS,
                HomeSectionId.TRENDING,
                HomeSectionId.MOVIES,
                HomeSectionId.SERIES,
                HomeSectionId.CARTOONS,
                HomeSectionId.ANIME,
                HomeSectionId.TOP_RATED
            ),
            defaults.map { it.id }
        )

        val toggled = HomeSectionConfigCodec.toggleEnabled(defaults, HomeSectionId.ANIME, false)
        assertFalse(toggled.first { it.id == HomeSectionId.ANIME }.enabled)

        val movedUp = HomeSectionConfigCodec.moveUp(toggled, HomeSectionId.TRENDING)
        assertEquals(HomeSectionId.TRENDING, movedUp[1].id)
        assertEquals(HomeSectionId.RECOMMENDATIONS, movedUp[2].id)

        val movedDown = HomeSectionConfigCodec.moveDown(movedUp, HomeSectionId.CONTINUE_WATCHING)
        assertEquals(HomeSectionId.TRENDING, movedDown[0].id)
        assertEquals(HomeSectionId.CONTINUE_WATCHING, movedDown[1].id)
        assertEquals((0 until HomeSectionId.entries.size).toList(), movedDown.map { it.order })

        val encoded = HomeSectionConfigCodec.encode(movedDown)
        val decoded = HomeSectionConfigCodec.decode(encoded)
        assertEquals(movedDown, decoded)

        // Corrupt JSON falls back to defaults
        assertEquals(defaults, HomeSectionConfigCodec.decode("{not-valid-json"))
        assertEquals(defaults, HomeSectionConfigCodec.decode("[]"))

        // Partial JSON appends missing sections at the end as enabled
        val partialJson = """[{"id":"anime","enabled":false,"order":0},{"id":"movies","enabled":true,"order":1}]"""
        val merged = HomeSectionConfigCodec.decode(partialJson)
        assertEquals(HomeSectionId.entries.size, merged.size)
        assertEquals(HomeSectionId.ANIME, merged[0].id)
        assertFalse(merged[0].enabled)
        assertEquals(HomeSectionId.MOVIES, merged[1].id)
        assertTrue(merged[2].enabled)
        assertEquals((0 until HomeSectionId.entries.size).toList(), merged.map { it.order })

        // Case-insensitive slug/title mapping
        assertTrue(
            CatalogViewModel.matchesHomeSection(
                CatalogSection(id = "Top_Anime", title = "Аниме", mediaType = "anime"),
                HomeSectionId.ANIME
            )
        )
        assertTrue(
            CatalogViewModel.matchesHomeSection(
                CatalogSection(id = "pop", title = "Популярное", mediaType = "all"),
                HomeSectionId.TRENDING
            )
        )
        assertTrue(
            CatalogViewModel.matchesHomeSection(
                CatalogSection(id = "best_rating", title = "Лучшие", mediaType = "all"),
                HomeSectionId.TOP_RATED
            )
        )
        assertFalse(
            CatalogViewModel.matchesHomeSection(
                CatalogSection(id = "cartoons", title = "Мультфильмы", mediaType = "cartoon"),
                HomeSectionId.MOVIES
            )
        )
    }

    @Test
    fun compatJsonMapper_parsesLiveCatalogsMapMetadataAndCredits() {
        val mapper = CompatJsonMapper(MirrorSelector(DohDnsResolver()))

        val catalogsJson = """
            {
              "catalogs": {
                "all_movies": "Фильмы",
                "all_tv": "Сериалы",
                "all_cartoons": "Мультфильмы",
                "anime_id": "Аниме",
                "spider_top_id": "Топ паука"
              },
              "usage": "GET /catalog/:name или GET /api/catalog/:name — получить каталог"
            }
        """.trimIndent()
        val sections = mapper.parseCatalogs(JsonParser.parseString(catalogsJson))
        assertEquals(5, sections.size)
        assertEquals("all_movies", sections[0].id)
        assertEquals("Фильмы", sections[0].title)
        assertEquals("spider_top_id", sections[4].id)
        assertTrue(CatalogViewModel.matchesHomeSection(sections[0], HomeSectionId.MOVIES))
        assertTrue(CatalogViewModel.matchesHomeSection(sections[1], HomeSectionId.SERIES))
        assertTrue(CatalogViewModel.matchesHomeSection(sections[2], HomeSectionId.CARTOONS))
        assertTrue(CatalogViewModel.matchesHomeSection(sections[3], HomeSectionId.ANIME))
        assertTrue(CatalogViewModel.matchesHomeSection(sections[4], HomeSectionId.TOP_RATED))

        val metadataJson = """
            {
              "catalogs": {"all_movies": "Фильмы"},
              "genres": {
                "movie": [
                  {"id": 28, "name": "боевик"},
                  {"id": 12, "name": "приключения"}
                ],
                "tv": [
                  {"id": 28, "name": "боевик"},
                  {"id": 18, "name": "драма"}
                ]
              }
            }
        """.trimIndent()
        val metadata = mapper.parseMetadata(JsonParser.parseString(metadataJson))
        assertEquals(3, metadata.genres.size)
        assertEquals(listOf(28, 12, 18), metadata.genres.map { it.id })

        val personJson = """
            {
              "id": 34517,
              "name": "Трей Паркер",
              "original_name": "Trey Parker",
              "profile_path": "/3tJe8t90lrcQzXj9cRcpW9wmj2c.jpg",
              "known_for_department": "Writing",
              "popularity": 3.1076
            }
        """.trimIndent()
        val creditsJson = """
            {
              "id": 34517,
              "count": 2,
              "total": 32,
              "limit": 2,
              "offset": 0,
              "next_offset": 2,
              "data": [
                {
                  "id": 1315772,
                  "media_type": "movie",
                  "title": "Миньоны и монстры",
                  "original_title": "Minions & Monsters",
                  "release_date": "2026-06-24",
                  "poster_url": "https://spider01.com/api/images/w300/wXYgbjPjaFW6mV1y15DQbGDen1Y.jpg",
                  "vote_average": 7.498,
                  "imdb_rating": 6.3,
                  "weighted_rating": 7.2,
                  "countries": ["US"],
                  "age_rating": "6+"
                },
                {
                  "id": 1290938,
                  "media_type": "movie",
                  "title": "Южный Парк: Конец ожирения",
                  "original_title": "South Park: The End of Obesity",
                  "release_date": "2024-05-24",
                  "poster_path": "/uvmz9QExwxBCrhKkFah0slqMmmi.jpg",
                  "vote_average": 7.357,
                  "imdb_rating": 7.1,
                  "countries": ["US"],
                  "age_rating": "16+"
                }
              ]
            }
        """.trimIndent()
        val person = mapper.parsePerson(
            JsonParser.parseString(personJson),
            JsonParser.parseString(creditsJson)
        )
        assertEquals("34517", person.id)
        assertEquals("Трей Паркер", person.name)
        assertNotNull(person.photoUrl)
        assertEquals(2, person.credits.size)
        assertEquals("1315772", person.credits[0].id)
        assertEquals("Миньоны и монстры", person.credits[0].title)
        assertEquals(2026, person.credits[0].year)
        assertEquals("1290938", person.credits[1].id)
    }

    @Test
    fun compatJsonMapper_parsesLiveMovieDetailsTrailerObjectAndSearchProfileUrl() {
        val mapper = CompatJsonMapper(MirrorSelector(DohDnsResolver()))
        val movieJson = """
            {
              "id": 550,
              "media_type": "movie",
              "title": "Бойцовский клуб",
              "original_title": "Fight Club",
              "release_date": "1999-10-15",
              "runtime": 139,
              "poster_url": "https://spider01.com/api/images/w500/66RvLrRJTm4J8l3uHXWF09AICol.jpg",
              "backdrop_url": "https://spider01.com/api/images/w1280/c6OLXfKAk5BKeR6broC8pYiCquX.jpg",
              "imdb_rating": 8.8,
              "vote_average": 8.4,
              "trailer": {
                "key": "wPiyAoTY8Ys",
                "site": "YouTube",
                "url": "https://www.youtube.com/watch?v=wPiyAoTY8Ys",
                "name": "Трейлер"
              },
              "cast": [
                {
                  "id": 819,
                  "name": "Эдвард Нортон",
                  "profile_path": "/8nytsqL59SFJTVYVrN72k6qkGgJ.jpg",
                  "character": "Narrator"
                }
              ],
              "directors": [
                {
                  "id": 7467,
                  "name": "Дэвид Финчер",
                  "profile_path": "/tpEczFclQZeKAiCeKZZ0adRvtfz.jpg",
                  "job": "Director",
                  "department": "Directing"
                }
              ],
              "similar": []
            }
        """.trimIndent()
        val movie = mapper.parseMovieDetails(JsonParser.parseString(movieJson), "550")
        assertEquals("550", movie.id)
        assertEquals("Бойцовский клуб", movie.title)
        assertEquals("wPiyAoTY8Ys", movie.trailerKey)
        assertEquals(1, movie.cast.size)
        assertEquals(1, movie.directors.size)

        val searchJson = """
            {
              "data": [],
              "people": [
                {
                  "id": 34517,
                  "name": "Трей Паркер",
                  "profile_url": "https://spider01.com/api/images/w300/3tJe8t90lrcQzXj9cRcpW9wmj2c.jpg"
                }
              ]
            }
        """.trimIndent()
        val search = mapper.parseSearchResults(JsonParser.parseString(searchJson))
        assertEquals(1, search.persons.size)
        assertTrue(search.persons[0].photoUrl.orEmpty().contains("3tJe8t90lrcQzXj9cRcpW9wmj2c.jpg"))
    }

    @Test
    fun remoteAppConfigAndMirrorsConfig_parseSerializedNamesAndFallbackChain() {
        val gson = Gson()
        val appConfigJson = """
            {
              "ok": true,
              "api_base_url": "https://spider01.com/api",
              "min_version_code": 0,
              "min_version_code_mobile": 11000,
              "telegram_url": "https://t.me/seena_app"
            }
        """.trimIndent()
        val appConfig = gson.fromJson(appConfigJson, RemoteAppConfig::class.java)
        assertTrue(appConfig.ok)
        assertEquals("https://spider01.com/api", appConfig.apiBase)
        assertEquals(11000, appConfig.minVersionCodeMobile)
        assertEquals("https://t.me/seena_app", appConfig.telegramUrl)

        val mirrorsJson = """
            {
              "schema_version": 1,
              "version": "1.10.0",
              "code": 11000,
              "api_base_url": "https://spider9.example/api",
              "catalog_mirrors": ["spider9.example", "spider6.site"],
              "rf_mirror": "spider6.site",
              "config_hosts": ["seena.tv"],
              "update_hosts": ["seenatech.online"],
              "static_ips": {
                "spider9.example": ["198.51.100.10"]
              },
              "requires_signing": false
            }
        """.trimIndent()
        val parsed = gson.fromJson(mirrorsJson, RemoteMirrorsConfig::class.java)
        assertEquals("1.10.0", parsed.version)
        assertEquals(11000, parsed.code)
        assertEquals("https://spider9.example/api", parsed.apiBaseUrl)

        val dns = DohDnsResolver()
        val selector = MirrorSelector(dns)
        assertEquals(
            listOf(
                MirrorSelector.DEFAULT_MIRRORS_RAW_URL,
                MirrorSelector.DEFAULT_MIRRORS_JSDELIVR_URL
            ),
            selector.mirrorsSourceCandidates()
        )
        selector.setMirrorsSourceUrl("https://vps.example.com/mirrors.json")
        assertEquals("https://vps.example.com/mirrors.json", selector.mirrorsSourceCandidates().first())
        assertTrue(selector.applyCachedMirrorsJson(mirrorsJson, gson))
        assertTrue(selector.availableCatalogMirrors().contains("spider9.example"))
        assertTrue(dns.isManagedHost("spider9.example"))
    }

    @Test
    fun subtitleDelayEntity_keysRemainDeterministic() {
        assertEquals(
            "torrent|abcdef012345|4",
            SubtitleDelayEntity.buildTorrentKey(" ABCDEF012345 ", 4)
        )
        assertEquals(
            "movie|550",
            SubtitleDelayEntity.buildMovieKey(" 550 ")
        )
    }

    @Test
    fun appSettings_torrentIndicatorsAndDohSerializationRoundTrip() {
        val defaults = AppSettings()
        assertTrue(defaults.showTorrentPeers)
        assertTrue(defaults.showTorrentSeeds)
        assertTrue(defaults.showTorrentSpeed)
        assertTrue(defaults.showTorrentBuffer)
        assertEquals(DohMode.AUTO_RACE, defaults.dohMode)

        val playerDefaults = PlayerUiState()
        assertTrue(playerDefaults.showTorrentPeers)
        assertTrue(playerDefaults.showTorrentSeeds)
        assertTrue(playerDefaults.showTorrentSpeed)
        assertTrue(playerDefaults.showTorrentBuffer)
        assertEquals(0, playerDefaults.torrConnectedSeeders)

        val statDefault = TorrentStat(
            hash = "abc",
            title = "Test",
            torrentSize = 100L,
            files = emptyList()
        )
        assertEquals(0, statDefault.connectedSeeders)

        val custom = defaults.copy(
            showTorrentPeers = false,
            showTorrentSeeds = true,
            showTorrentSpeed = false,
            showTorrentBuffer = true,
            dohMode = DohMode.SYSTEM_ONLY
        )
        val gson = Gson()
        val decoded = gson.fromJson(gson.toJson(custom), AppSettings::class.java)
        assertFalse(decoded.showTorrentPeers)
        assertTrue(decoded.showTorrentSeeds)
        assertFalse(decoded.showTorrentSpeed)
        assertTrue(decoded.showTorrentBuffer)
        assertEquals(DohMode.SYSTEM_ONLY, decoded.dohMode)
    }

    @Test
    fun appUpdateChecker_comparesSemverAndSelectsReleaseApk() {
        assertEquals("1.2.3", AppUpdateChecker.normalizeVersion("v1.2.3"))
        assertEquals("1.2.3", AppUpdateChecker.normalizeVersion("V1.2.3"))
        assertEquals(0, AppUpdateChecker.compareSemver("v1.2.3", "1.2.3"))
        assertTrue(AppUpdateChecker.isNewerVersion("v1.2.4", "1.2.3"))
        assertTrue(AppUpdateChecker.isNewerVersion("v2.0.0", "1.9.9"))
        assertFalse(AppUpdateChecker.isNewerVersion("v1.2.3", "1.2.3"))
        assertFalse(AppUpdateChecker.isNewerVersion("v1.0.9", "1.1.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("v1.10.0", "1.2.0"))

        val assets = listOf(
            GitHubReleaseAssetDto(
                name = "checksums.txt",
                size = 128L,
                browserDownloadUrl = "https://example.com/checksums.txt"
            ),
            GitHubReleaseAssetDto(
                name = "vanta-v1.2.0-debug.apk",
                size = 50_000_000L,
                browserDownloadUrl = "https://example.com/vanta-debug.apk"
            ),
            GitHubReleaseAssetDto(
                name = "vanta-v1.2.0-arm64.apk",
                size = 42_000_000L,
                browserDownloadUrl = "https://example.com/vanta-arm64.apk"
            ),
            GitHubReleaseAssetDto(
                name = "vanta-v1.2.0-release.apk",
                size = 40_000_000L,
                browserDownloadUrl = "https://example.com/vanta-release.apk"
            )
        )
        val picked = AppUpdateChecker.selectBestApkAsset(assets)
        assertNotNull(picked)
        assertEquals("vanta-v1.2.0-release.apk", picked!!.name)

        // Fallback when release asset absent -> prefers arm64 over debug
        val fallbackPicked = AppUpdateChecker.selectBestApkAsset(assets.dropLast(1))
        assertEquals("vanta-v1.2.0-arm64.apk", fallbackPicked?.name)

        // No APK assets -> null
        assertNull(AppUpdateChecker.selectBestApkAsset(listOf(assets.first())))
    }

    @Test
    fun changelogParser_convertsMarkdownToCleanBlocks() {
        val markdown = """
            ## Что нового
            - Исправлен **HUD** торрента в [плеере](https://example.com)
            * Добавлена `subtitleDelayMs` и сброс `0.0 с`
            1. Подключён `core-splashscreen`
            ---
            Обычный абзац с *курсивом*
            и продолжением строки.
        """.trimIndent()

        val blocks = ChangelogParser.parse(markdown)
        assertEquals(
            listOf(
                ChangelogBlock.Heading("Что нового", level = 2),
                ChangelogBlock.Bullet("Исправлен HUD торрента в плеере"),
                ChangelogBlock.Bullet("Добавлена subtitleDelayMs и сброс 0.0 с"),
                ChangelogBlock.Bullet("Подключён core-splashscreen"),
                ChangelogBlock.Paragraph("Обычный абзац с курсивом и продолжением строки.")
            ),
            blocks
        )
        assertTrue(ChangelogParser.parse("   \n  ").isEmpty())
    }

    @Test
    fun appUpdateChecker_respects24HourSnoozeAndAutoCheckInterval() {
        val dayMs = AppUpdateChecker.AUTO_CHECK_INTERVAL_MS
        val now = 10_000_000_000L
        val snoozedUntil = now + AppUpdateChecker.SNOOZE_DURATION_MS

        assertTrue(AppUpdateChecker.isSnoozed(snoozedUntil, now))
        assertTrue(AppUpdateChecker.isSnoozed(snoozedUntil, snoozedUntil - 1L))
        assertFalse(AppUpdateChecker.isSnoozed(snoozedUntil, snoozedUntil))
        assertFalse(AppUpdateChecker.isSnoozed(snoozedUntil, snoozedUntil + 1L))

        // First launch (never checked) runs auto-check when not snoozed
        assertTrue(AppUpdateChecker.shouldRunAutoCheck(lastCheckAtMs = 0L, nowMs = now))
        // Snoozed blocks auto-check even if never checked
        assertFalse(
            AppUpdateChecker.shouldRunAutoCheck(
                lastCheckAtMs = 0L,
                nowMs = now,
                snoozedUntilMs = snoozedUntil
            )
        )
        // Checked 23h ago -> skip; checked 24h ago -> run
        assertFalse(AppUpdateChecker.shouldRunAutoCheck(lastCheckAtMs = now - dayMs + 1000L, nowMs = now))
        assertTrue(AppUpdateChecker.shouldRunAutoCheck(lastCheckAtMs = now - dayMs, nowMs = now))
    }
}
