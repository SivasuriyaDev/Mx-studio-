package com.mxstudio.player

import com.mxstudio.player.network.MoviesRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoviesRepositoryScraperTest {

    @Test
    fun sanitizeImgUrl_rewritesStaleMirrorAndLiveMetahubUrls() {
        assertEquals(
            "https://www.1tamilblasters.dad/wp-content/uploads/2024/01/poster.jpg",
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
