package com.mxstudio.player

import com.mxstudio.player.network.MoviesRepository
import com.mxstudio.player.network.StreamExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class MoviesRepositoryScraperTest {

    @Test
    fun sanitizeImgUrl_rewritesStaleMirrorAndLiveMetahubUrls() {
        assertEquals(
            "https://www.tamilblasters.store/wp-content/uploads/2024/01/poster.jpg",
            MoviesRepository.sanitizeImgUrl("https://www.1tamilblasters.shop/wp-content/uploads/2024/01/poster.jpg")
        )
        assertEquals(
            "https://images.metahub.space/poster/medium/tt1234567/img",
            MoviesRepository.sanitizeImgUrl("https://live.metahub.space/poster/medium/tt1234567/img")
        )
        assertEquals("", MoviesRepository.sanitizeImgUrl("https://example.com/[redacted].jpg"))
        assertEquals("", MoviesRepository.sanitizeImgUrl("https://example.com/no-poster.png"))
    }

    @Test
    fun gatewayDetection_distinguishesServerGatewaysFromTerminalHostsAndNavLinks() {
        assertTrue(
            MoviesRepository.isMultiServerGatewayUrl(
                "https://www.kuttymovies.love/movies/download/54321",
                "Download Server",
                "dwnLink"
            )
        )
        assertTrue(
            MoviesRepository.isMultiServerGatewayUrl(
                "https://page.downloadkutty.xyz/download-page/70865",
                "Download Server 1",
                ""
            )
        )
        assertTrue(
            MoviesRepository.isMultiServerGatewayUrl(
                "https://view.kollyview.xyz/open/file/12345",
                "Server 1",
                ""
            )
        )
        assertTrue(
            MoviesRepository.isMultiServerGatewayUrl(
                "https://download.kollydown.xyz/download/page/12345",
                "Fast Server",
                ""
            )
        )
        assertTrue(
            MoviesRepository.isMultiServerGatewayUrl(
                "https://moviesda38.com/download/98765/",
                "Single Part 1080p",
                ""
            )
        )
        assertTrue(
            MoviesRepository.isMultiServerGatewayUrl(
                "https://dubpage.site/view/abc123",
                "Server 1",
                ""
            )
        )
        assertFalse(
            MoviesRepository.isMultiServerGatewayUrl(
                "https://streamwish.to/e/xyz999",
                "Watch Server 2",
                ""
            )
        )
        assertFalse(
            MoviesRepository.isMultiServerGatewayUrl(
                "https://cdn.example.com/movie-1080p.mp4",
                "Direct MP4",
                ""
            )
        )
        assertFalse(
            MoviesRepository.isMultiServerGatewayUrl(
                "https://www.kuttymovies.love/2025-tamil-movies.html",
                "2025 Tamil Movies",
                ""
            )
        )
    }

    @Test
    fun wrapperDetection_preventsMisclassifyingHtmlDownloadPagesAsDirectVideo() {
        assertTrue(
            MoviesRepository.isNonDirectWrapperUrl(
                "https://www.apexfinancemortgageinsurancewealthcapital.buzz/files/www.TamilBlasters.Store_1080p.mkv"
            )
        )
        assertFalse(
            MoviesRepository.isTrueDirectVideoUrl(
                "https://www.apexfinancemortgageinsurancewealthcapital.buzz/files/www.TamilBlasters.Store_1080p.mkv"
            )
        )
        assertFalse(
            MoviesRepository.isTrueDirectVideoUrl(
                "https://download.isaidub.dad/download.php?url=https://s03.dubshare.one/movie_1080p_HD.mp4"
            )
        )
        assertFalse(
            MoviesRepository.isTrueDirectVideoUrl(
                "https://y5.kuttyload.xyz/dload/dlshr.php?t=123&f=movie.mp4"
            )
        )
        assertTrue(
            MoviesRepository.isTrueDirectVideoUrl(
                "https://cdn.streamcash.to/videos/abc123/index.m3u8"
            )
        )
        assertTrue(
            MoviesRepository.isTrueDirectVideoUrl(
                "https://pub-123.r2.cloudflarestorage.com/movies/sample_1080p.mp4"
            )
        )
    }

    @Test
    fun qualityFiltering_flagsSub720pAndKeeps1080pAnd720p() {
        assertTrue(MoviesRepository.isSub720pQualityLabel("480p"))
        assertTrue(MoviesRepository.isSub720pQualityLabel("360p"))
        assertFalse(MoviesRepository.isSub720pQualityLabel("1080p"))
        assertFalse(MoviesRepository.isSub720pQualityLabel("720p"))

        assertTrue(MoviesRepository.hasSub720pMarker("Movie (2026) 480p HDRip.mp4"))
        assertTrue(MoviesRepository.hasSub720pMarker("Movie (2026) 360p.mp4"))
        assertFalse(MoviesRepository.hasSub720pMarker("Movie (2026) [360p+720p+1080p]"))
        assertFalse(MoviesRepository.hasSub720pMarker("Movie (2026) 1080p FHD.mkv"))
    }

    @Test
    fun streamExtractor_decodesStreamcashAndOnestreamAndPreservesSignedGateways() {
        val payload = """{"vid":99,"src":"https://cdn.streamcash.to/videos/vid99/index.m3u8"}"""
        val b64 = Base64.getEncoder().encodeToString(payload.toByteArray(StandardCharsets.UTF_8))
        val streamcashHtml = """<html><script>window.__PCr='$b64';</script></html>"""
        assertEquals(
            "https://cdn.streamcash.to/videos/vid99/index.m3u8",
            StreamExtractor.extractHostSpecificStreamUrl(streamcashHtml, "https://streamcash.to/watch/vid99")
        )

        val onestreamHtml = """
            <html><body>
                <video id="videoPlayer" controls>
                    <source src="https://fastly.fastbytes.xyz/open.php?dl=abc123" type="video/mp4" />
                </video>
            </body></html>
        """.trimIndent()
        assertEquals(
            "https://fastly.fastbytes.xyz/open.php?dl=abc123",
            StreamExtractor.extractHostSpecificStreamUrl(onestreamHtml, "https://play.onestream.today/stream/page/123")
        )

        assertNull(
            StreamExtractor.unwrapRedirectUrlParams(
                "https://download.isaidub.dad/download.php?url=https://s03.dubshare.one/movie_1080p_HD.mp4"
            )
        )
        assertEquals(
            "https://streamwish.to/e/xyz999",
            StreamExtractor.unwrapRedirectUrlParams(
                "https://redirect.example.com/go?url=https%3A%2F%2Fstreamwish.to%2Fe%2Fxyz999"
            )
        )
    }

    @Test
    fun streamExtractor_nextStepPrefers1080pAndFollowsSwissuploadButtons() {
        val qualityChoiceHtml = """
            <html><body>
                <a href="https://example.com/watch_480p.mp4">480p MP4</a>
                <a href="https://example.com/watch_720p.mp4">720p HD</a>
                <a href="https://example.com/watch_1080p.mp4">1080p Full HD</a>
            </body></html>
        """.trimIndent()
        assertEquals(
            "https://example.com/watch_1080p.mp4",
            StreamExtractor.extractNextStep(qualityChoiceHtml, "https://www.kuttymovies.love/kuttymovies/70860.html").nextUrl
        )

        val swissuploadStep1 = """
            <html><body>
                <a class="download-button" href="https://www.apexfinancemortgageinsurancewealthcapital.buzz/download/film_1080p.mkv">Download</a>
            </body></html>
        """.trimIndent()
        assertEquals(
            "https://www.apexfinancemortgageinsurancewealthcapital.buzz/download/film_1080p.mkv",
            StreamExtractor.extractNextStep(
                swissuploadStep1,
                "https://www.apexfinancemortgageinsurancewealthcapital.buzz/files/film_1080p.mkv"
            ).nextUrl
        )
    }

    @Test
    fun siteDirectoryFilter_rejectsHubPagesAndKeepsActualMoviePages() {
        assertTrue(MoviesRepository.isSiteNavigationOrDirectoryPage("https://moviesda38.com/tamil-latest-updates/"))
        assertTrue(MoviesRepository.isSiteNavigationOrDirectoryPage("https://www.kuttymovies.love/tamil-yearly-collections-movies.html"))
        assertTrue(MoviesRepository.isSiteNavigationOrDirectoryPage("https://isaidubmovies.com/tamil-atoz-dubbed-movies/a"))
        assertFalse(MoviesRepository.isSiteNavigationOrDirectoryPage("https://moviesda38.com/coolie-2025-tamil-movie/"))
        assertFalse(MoviesRepository.isSiteNavigationOrDirectoryPage("https://www.kuttymovies.love/kuttymovies/coolie_2025.html"))
    }

    @Test
    fun inferHostDisplayName_formatsCrispMultiServerLabels() {
        assertEquals(
            "Server 1 (StreamWish)",
            MoviesRepository.inferHostDisplayName("https://streamwish.to/e/abc", "Download Server 1")
        )
        assertEquals(
            "Server 2 (Pixeldrain)",
            MoviesRepository.inferHostDisplayName("https://pixeldrain.com/u/xyz", "Server 2")
        )
        assertEquals(
            "Direct MP4",
            MoviesRepository.inferHostDisplayName("https://cdn.site.com/film_1080p.mp4", "Fast Link")
        )
    }
}
