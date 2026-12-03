package com.ios27.appstore.ui.screens

import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.Artwork
import com.aurora.gplayapi.model.ContentRating
import com.aurora.gplayapi.model.DataItem
import com.aurora.gplayapi.model.DataSafetyEntry
import com.aurora.gplayapi.model.DataSafetyEntryType
import com.aurora.gplayapi.model.DataSafetyReport
import com.aurora.gplayapi.model.EditorChoiceReason
import com.aurora.gplayapi.model.Rating
import com.aurora.gplayapi.model.Review
import com.aurora.gplayapi.model.Tag
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.nonWebpPlayImageUrl
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.repository.AppDetailRepository
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.repository.TranslationRepository
import com.ios27.appstore.ui.components.ShelfSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDetailDataMappingTest {

    @Test
    fun dataSafetyMapsTrackingLinkedAndSecuritySections() {
        val report = DataSafetyReport(
            packageName = "com.example.social",
            privacyUrl = "https://example.com/privacy",
            entries = listOf(
                DataSafetyEntry(
                    type = DataSafetyEntryType.DATA_SHARED,
                    name = "Data shared",
                    description = "This app may share these data types with third parties",
                    purpose = "Advertising or marketing",
                    subEntries = listOf(
                        DataSafetyEntry(
                            name = "Location",
                            description = "Approximate location",
                            data = listOf(DataItem(name = "Approximate location", reason = "Advertising or marketing"))
                        ),
                        DataSafetyEntry(
                            name = "Device or other IDs",
                            description = "Advertising ID",
                            data = listOf(DataItem(name = "Device or other IDs", reason = "Advertising or marketing"))
                        )
                    )
                ),
                DataSafetyEntry(
                    type = DataSafetyEntryType.DATA_COLLECTED,
                    name = "Data collected",
                    description = "This app may collect these data types",
                    subEntries = listOf(
                        DataSafetyEntry(
                            name = "Personal info",
                            description = "Email address",
                            data = listOf(DataItem(name = "Email address", reason = "Account management"))
                        ),
                        DataSafetyEntry(
                            name = "App info and performance",
                            description = "Crash logs",
                            data = listOf(DataItem(name = "Crash logs", reason = "Analytics"))
                        )
                    )
                ),
                DataSafetyEntry(
                    type = DataSafetyEntryType.SECURITY_PRACTICES,
                    name = "Security practices",
                    description = "",
                    subEntries = listOf(
                        DataSafetyEntry(
                            name = "Data is encrypted in transit",
                            description = "Your data is transferred over a secure connection"
                        ),
                        DataSafetyEntry(
                            name = "You can request that data be deleted",
                            description = "The developer provides a way for you to request deletion"
                        )
                    )
                )
            )
        )

        val sections = AppDetailRepository.mapDataSafetyToPrivacySections(report, emptyList())
        assertEquals(3, sections.size)

        val tracking = sections[0]
        assertEquals(PrivacyCardKind.TRACKING, tracking.kind)
        assertEquals(2, tracking.items.size)
        assertEquals(PrivacyIconType.LOCATION, tracking.items[0].iconType)
        assertEquals(PrivacyIconType.IDENTIFIERS, tracking.items[1].iconType)

        val linked = sections[1]
        assertEquals(PrivacyCardKind.LINKED, linked.kind)
        assertEquals(2, linked.items.size)
        assertEquals(PrivacyIconType.CONTACT_INFO, linked.items[0].iconType)
        assertEquals(PrivacyIconType.DIAGNOSTICS, linked.items[1].iconType)

        val security = sections[2]
        assertEquals(PrivacyCardKind.SAFETY_SUMMARY, security.kind)
        assertEquals(2, security.items.size)
        assertTrue(security.items.all { it.iconType == PrivacyIconType.SECURITY_SHIELD })
    }

    @Test
    fun dataSafetySharedWithoutTrackingPurposeDoesNotClaimTracking() {
        val report = DataSafetyReport(
            packageName = "com.example.banking",
            entries = listOf(
                DataSafetyEntry(
                    type = DataSafetyEntryType.DATA_SHARED,
                    name = "Data shared",
                    description = "Shared only for fraud prevention",
                    purpose = "Fraud prevention, security, and compliance",
                    subEntries = listOf(
                        DataSafetyEntry(
                            name = "Financial info",
                            description = "",
                            data = listOf(DataItem(name = "Purchase history", reason = "Fraud prevention"))
                        )
                    )
                )
            )
        )

        val sections = AppDetailRepository.mapDataSafetyToPrivacySections(report)
        assertEquals(1, sections.size)
        assertEquals(PrivacyCardKind.SAFETY_SUMMARY, sections[0].kind)
        assertEquals(PrivacyIconType.FINANCIAL_INFO, sections[0].items.first().iconType)
        assertEquals(PrivacyIconType.PURCHASES, AppDetailRepository.mapPrivacyIconType("Purchase history"))
    }

    @Test
    fun emptyWebDataSafetyFallsBackTruthfullyToPermissionsSummaryWithoutInventedTracking() {
        // WebDataSafetyApi returns 3 empty DataSafetyEntry shells when a developer gave no report.
        val emptyWebReport = DataSafetyReport(
            packageName = "org.example.foss",
            entries = listOf(
                DataSafetyEntry(type = DataSafetyEntryType.DATA_SHARED, name = "", description = ""),
                DataSafetyEntry(type = DataSafetyEntryType.DATA_COLLECTED, name = "", description = ""),
                DataSafetyEntry(type = DataSafetyEntryType.SECURITY_PRACTICES, name = "", description = "")
            )
        )

        val withPermissions = AppDetailRepository.mapDataSafetyToPrivacySections(
            report = emptyWebReport,
            permissions = listOf(
                "android.permission.CAMERA",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.INTERNET"
            )
        )
        assertEquals(1, withPermissions.size)
        assertEquals(PrivacyCardKind.SAFETY_SUMMARY, withPermissions[0].kind)
        assertEquals("Privacy Details", withPermissions[0].title)
        assertEquals(
            "Review the developer's privacy policy and Google Play permissions before installing.",
            withPermissions[0].subtitle
        )
        assertEquals(listOf("Camera", "Location", "Network Access"), withPermissions[0].items.map { it.label })
        assertFalse(withPermissions.any { it.kind == PrivacyCardKind.TRACKING })

        val withoutPermissions = AppDetailRepository.mapDataSafetyToPrivacySections(null, emptyList())
        assertEquals(1, withoutPermissions.size)
        assertEquals(PrivacyCardKind.SAFETY_SUMMARY, withoutPermissions[0].kind)
        assertTrue(withoutPermissions[0].items.isEmpty())
    }

    @Test
    fun zeroRatingAndEmptyReviewsAreHandledHonestlyWithoutFabrication() {
        val baseApp = AppInfo(
            packageName = "com.example.newapp",
            name = "Brand New App",
            developer = "Indie Studio",
            rating = 0f,
            ratingCount = 0L,
            sizeBytes = 0L,
            isFree = false,
            formattedPrice = "7,500 IQD",
            rawPriceMicros = 7_500_000_000L,
            rawCurrencyCode = "IQD",
            installState = InstallState.GET
        )

        val state = AppDetailRepository.buildDetailUiState(
            packageName = "com.example.newapp",
            appInfo = baseApp,
            webApp = App(
                packageName = "com.example.newapp",
                displayName = "Brand New App",
                developerName = "Indie Studio",
                rating = Rating(average = 0f, count = 0L, label = ""),
                contentRating = ContentRating(title = "Everyone")
            ),
            itemApp = null,
            dataSafety = null,
            reviews = emptyList(),
            moreByDeveloper = emptyList(),
            youMightAlsoLike = emptyList(),
            userStarRating = 0,
            isEnriching = false,
            reviewsLoaded = true
        )

        assertEquals(0f, state.rating, 0.001f)
        assertEquals(0L, state.ratingCount)
        assertEquals("", state.ratingCountFormatted)
        assertTrue(state.reviews.isEmpty())
        assertTrue(state.reviewsLoaded)
        assertNull(state.editorialNote)
        assertEquals("", state.whatsNewChangelog)
        assertEquals("Everyone", state.ageRating)
        assertEquals("Varies with device", state.sizeFormatted)
        assertEquals("", state.sizeNumberOnly)
        assertEquals("", state.sizeUnitOnly)
        // Preserve exact Play pricing/currency micros on AppInfo.
        assertEquals(7_500_000_000L, state.appInfo.rawPriceMicros)
        assertEquals("IQD", state.appInfo.rawCurrencyCode)
        assertEquals("7,500 IQD", state.appInfo.formattedPrice)
    }

    @Test
    fun featuredReviewsWithoutIdsAreNotCollapsedAndBlankReviewsAreFiltered() {
        val reviews = listOf(
            Review(
                title = "",
                comment = "Works great &amp; super fast!",
                commentId = "",
                userName = "Alice",
                rating = 5,
                timeStamp = 1_700_000_000_000L,
                replyText = "Thanks Alice!",
                replyTimeStamp = 1_700_100_000_000L
            ),
            Review(
                title = "",
                comment = "Nice clean design.",
                commentId = "",
                userName = "Bob",
                rating = 4,
                timeStamp = 1_700_050_000_000L
            ),
            Review(
                title = "",
                comment = "   ",
                commentId = "blank-id",
                userName = "Ghost",
                rating = 1
            )
        )

        val mapped = AppDetailRepository.mapReviews(reviews)
        assertEquals(2, mapped.size)
        assertEquals("Works great & super fast!", mapped[0].comment)
        assertEquals("Thanks Alice!", mapped[0].developerReplyText)
        assertEquals("Alice", mapped[0].authorName)
        assertEquals("Bob", mapped[1].authorName)
        assertTrue(mapped[0].id != mapped[1].id)
    }

    @Test
    fun screenshotOrientationMappingDetectsPortraitLandscapeSquareAndUnknown() {
        val iconUrl = "https://play-lh.googleusercontent.com/app_icon=s256-rw"
        val artworks = listOf(
            Artwork(url = iconUrl, width = 512, height = 512), // duplicate of app icon -> skipped
            Artwork(url = "https://play-lh.googleusercontent.com/shot1=w480", width = 1080, height = 1920),
            Artwork(url = "https://play-lh.googleusercontent.com/shot2=w480", width = 1920, height = 1080),
            Artwork(url = "https://play-lh.googleusercontent.com/shot3=w480", width = 1024, height = 1024),
            Artwork(url = "https://play-lh.googleusercontent.com/shot4=w480", width = 0, height = 0),
            Artwork(url = "https://play-lh.googleusercontent.com/shot1=w1280", width = 1080, height = 1920) // dup -> skipped
        )

        val mapped = AppDetailRepository.mapScreenshots(artworks, emptyList(), iconUrl)
        assertEquals(4, mapped.size)

        assertEquals(ScreenshotOrientation.PORTRAIT, mapped[0].orientation)
        assertEquals("https://play-lh.googleusercontent.com/shot1=w1280-rw", mapped[0].url)
        assertEquals("https://play-lh.googleusercontent.com/shot1", mapped[0].fallbackUrl)

        assertEquals(ScreenshotOrientation.LANDSCAPE, mapped[1].orientation)
        assertEquals(ScreenshotOrientation.SQUARE, mapped[2].orientation)
        assertEquals(ScreenshotOrientation.UNKNOWN, mapped[3].orientation)
    }

    @Test
    fun relatedCatalogDeduplicationExcludesCurrentAppAndDeveloperOverlap() {
        val currentPkg = "com.example.main"
        val devApps = listOf(
            AppInfo(packageName = currentPkg, name = "Main"),
            AppInfo(packageName = "com.example.dev1", name = "Dev 1"),
            AppInfo(packageName = "com.example.dev1", name = "Dev 1 Duplicate"),
            AppInfo(packageName = "com.example.dev2", name = "Dev 2")
        )
        val similarApps = listOf(
            AppInfo(packageName = currentPkg, name = "Main"),
            AppInfo(packageName = "com.example.dev2", name = "Dev 2 Overlap"),
            AppInfo(packageName = "com.other.sim1", name = "Sim 1"),
            AppInfo(packageName = "com.other.sim1", name = "Sim 1 Dup"),
            AppInfo(packageName = "com.other.sim2", name = "Sim 2")
        )

        val (dedupedDev, dedupedSim) = AppDetailRepository.deduplicateRelatedCatalogs(
            currentPackage = currentPkg,
            moreByDeveloper = devApps,
            youMightAlsoLike = similarApps
        )

        assertEquals(listOf("com.example.dev1", "com.example.dev2"), dedupedDev.map { it.packageName })
        assertEquals(listOf("com.other.sim1", "com.other.sim2"), dedupedSim.map { it.packageName })
    }

    @Test
    fun editorialNoteAndGenreTagsAndSizeBreakdownMapCleanly() {
        val note = AppDetailRepository.resolveEditorialNote(
            EditorChoiceReason(
                title = "Editors' Choice",
                subtitle = "Standout tactical gameplay",
                description = "Tight controls &amp; fair progression.",
                bulletins = listOf("Smooth 120fps mode", "Controller support")
            )
        )
        assertTrue(note != null && note.contains("Tight controls & fair progression."))
        assertTrue(note!!.contains("• Smooth 120fps mode"))

        val tags = AppDetailRepository.buildGenreTags(
            rawTags = listOf(
                Tag(name = "Action", url = "/store/apps/category/GAME_ACTION"),
                Tag(name = "Multiplayer", url = "/store/search?q=multiplayer+games")
            ),
            categoryName = "Action",
            categoryFeedKey = "category:GAME:GAME_ACTION",
            isGameApp = true
        )
        assertEquals(2, tags.size)
        assertEquals("category:GAME:GAME_ACTION", tags[0].feedKey)
        assertEquals("search:multiplayer games", tags[1].feedKey)

        val mb = AppDetailRepository.formatSizeBreakdown(150L * 1024L * 1024L)
        assertEquals("150 MB", mb.formatted)
        assertEquals("150", mb.numberOnly)
        assertEquals("MB", mb.unitOnly)

        val gb = AppDetailRepository.formatSizeBreakdown(2_684_354_560L) // 2.5 GB
        assertEquals("2.5 GB", gb.formatted)
        assertEquals("2.5", gb.numberOnly)
        assertEquals("GB", gb.unitOnly)
    }

    @Test
    fun playImageUrlHelpersStripHeightCropParamsNormalizeSchemeAndProvideFallbacks() {
        val base = "https://play-lh.googleusercontent.com/shot_asset_01"
        assertEquals("$base=w1280-rw", upgradePlayImageUrl("$base=h310", 1280))
        assertEquals("$base=w1280-rw", upgradePlayImageUrl("$base=w526-h296-c-rw", 1280))
        assertEquals("$base=s256-rw", upgradePlayImageUrl("http://play-lh.googleusercontent.com/shot_asset_01=s512-p-k-no", 256))
        assertEquals("https://lh3.googleusercontent.com/shot_asset_02=w1280-rw", upgradePlayImageUrl("//lh3.googleusercontent.com/shot_asset_02=h310-no", 1280))
        assertEquals("$base=w1280", nonWebpPlayImageUrl("$base=h310-rw", 1280))
        assertEquals("$base=s256", nonWebpPlayImageUrl("$base=w526-h296-c-rw", 256))
        assertEquals(base, rawPlayImageUrl("$base=h310"))
        assertEquals(base, rawPlayImageUrl("$base=h310=w1280-rw"))
        assertEquals("${base}=foo", rawPlayImageUrl("${base}=foo"))
        assertEquals("https://lh3.googleusercontent.com/abc=w100/asset", rawPlayImageUrl("https://lh3.googleusercontent.com/abc=w100/asset"))
    }

    @Test
    fun mapScreenshotsMergesDimensionsFromItemAppDeduplicatesAndPopulatesFallbacks() {
        val webShots = listOf(
            Artwork(url = "http://play-lh.googleusercontent.com/s1=h310", width = 0, height = 0),
            Artwork(url = "https://play-lh.googleusercontent.com/s2=w526-h296-c-rw", width = 0, height = 0)
        )
        val itemShots = listOf(
            Artwork(url = "https://play-lh.googleusercontent.com/s1=w1080-h1920", width = 1080, height = 1920),
            Artwork(url = "https://play-lh.googleusercontent.com/s2=w1920-h1080", width = 1920, height = 1080),
            Artwork(url = "https://play-lh.googleusercontent.com/s3=w720-h1280", width = 720, height = 1280)
        )

        val mapped = AppDetailRepository.mapScreenshots(
            rawArtworks = webShots,
            fallbackUrls = emptyList(),
            iconUrl = "https://play-lh.googleusercontent.com/icon=s256-rw",
            extraArtworks = itemShots
        )

        assertEquals(3, mapped.size)

        assertEquals("https://play-lh.googleusercontent.com/s1=w1280-rw", mapped[0].url)
        assertEquals("https://play-lh.googleusercontent.com/s1=w1280", mapped[0].nonWebpFallbackUrl)
        assertEquals("https://play-lh.googleusercontent.com/s1", mapped[0].fallbackUrl)
        assertEquals(1080, mapped[0].width)
        assertEquals(1920, mapped[0].height)
        assertEquals(ScreenshotOrientation.PORTRAIT, mapped[0].orientation)
        assertEquals(1080f / 1920f, mapped[0].aspectRatio!!, 0.0001f)

        assertEquals(1920, mapped[1].width)
        assertEquals(1080, mapped[1].height)
        assertEquals(ScreenshotOrientation.LANDSCAPE, mapped[1].orientation)
        assertEquals(1920f / 1080f, mapped[1].aspectRatio!!, 0.0001f)

        assertEquals(ScreenshotOrientation.PORTRAIT, mapped[2].orientation)
    }

    @Test
    fun promoVideoExtractionHandlesYoutubeFormatsFallbackThumbAndStrictNull() {
        assertEquals("dQw4w9WgXcQ", AppDetailRepository.extractYoutubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", AppDetailRepository.extractYoutubeVideoId("https://youtu.be/dQw4w9WgXcQ?t=45"))
        assertEquals("dQw4w9WgXcQ", AppDetailRepository.extractYoutubeVideoId("https://www.youtube.com/embed/dQw4w9WgXcQ?rel=0"))
        assertEquals("dQw4w9WgXcQ", AppDetailRepository.extractYoutubeVideoId("https://youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", AppDetailRepository.extractYoutubeVideoId("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", AppDetailRepository.extractYoutubeVideoId("https://play.google.com/video/lava/web/player/yt:movie:dQw4w9WgXcQ?embed=true"))

        val withLavaTrailer = AppDetailRepository.resolvePromoVideo(
            itemApp = null,
            webApp = App(
                packageName = "com.example.lava",
                trailerUrl = "https://play.google.com/video/lava/web/player/yt:movie:dQw4w9WgXcQ?embed=true"
            ),
            iconUrl = null
        )
        val lavaPromo = withLavaTrailer.promoVideo
        assertNotNull(lavaPromo)
        assertEquals("dQw4w9WgXcQ", lavaPromo!!.youtubeVideoId)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", lavaPromo.videoUrl)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", withLavaTrailer.trailerUrl)
        assertEquals("https://img.youtube.com/vi/dQw4w9WgXcQ/hqdefault.jpg", withLavaTrailer.videoThumbnailUrl)

        val withTrailer = AppDetailRepository.buildDetailUiState(
            packageName = "com.example.videoapp",
            appInfo = AppInfo(packageName = "com.example.videoapp", name = "Video App"),
            webApp = null,
            itemApp = App(
                packageName = "com.example.videoapp",
                trailerUrl = "https://www.youtube.com/watch?v=abcDEF12345"
            ),
            dataSafety = null,
            reviews = emptyList(),
            moreByDeveloper = emptyList(),
            youMightAlsoLike = emptyList(),
            userStarRating = 0,
            isEnriching = false,
            reviewsLoaded = true,
            reviewsNextPageToken = "https://play.google.com/reviews?next=2"
        )
        val promo = withTrailer.promoVideo
        assertNotNull(promo)
        assertEquals("abcDEF12345", promo!!.youtubeVideoId)
        assertEquals("https://img.youtube.com/vi/abcDEF12345/hqdefault.jpg", promo.thumbnailUrl)
        assertEquals("https://img.youtube.com/vi/abcDEF12345/hqdefault.jpg", withTrailer.videoThumbnailUrl)
        assertEquals("https://www.youtube.com/watch?v=abcDEF12345", withTrailer.trailerUrl)
        assertTrue(withTrailer.hasMoreReviews)
        assertEquals("https://play.google.com/reviews?next=2", withTrailer.reviewsNextPageToken)

        // When no real video URL exists (even with image artwork), promoVideo must remain strictly null.
        val withoutVideo = AppDetailRepository.buildDetailUiState(
            packageName = "com.example.staticapp",
            appInfo = AppInfo(packageName = "com.example.staticapp", name = "Static App"),
            webApp = App(
                packageName = "com.example.staticapp",
                videoArtwork = Artwork(url = "https://play-lh.googleusercontent.com/not_a_video=w1280-rw")
            ),
            itemApp = null,
            dataSafety = null,
            reviews = emptyList(),
            moreByDeveloper = emptyList(),
            youMightAlsoLike = emptyList(),
            userStarRating = 0,
            isEnriching = false,
            reviewsLoaded = true
        )
        assertNull(withoutVideo.promoVideo)
        assertNull(withoutVideo.trailerUrl)
        assertFalse(withoutVideo.hasMoreReviews)
    }

    @Test
    fun metadataFeedKeysAndShelfSpecsAndPrioritizersBehaveCleanly() {
        val state = AppDetailRepository.buildDetailUiState(
            packageName = "com.example.social",
            appInfo = AppInfo(
                packageName = "com.example.social",
                name = "Chatter",
                category = "SOCIAL",
                ageRating = "12+",
                chartRank = 3,
                languages = "EN,AR,FR"
            ),
            webApp = App(
                packageName = "com.example.social",
                displayName = "Chatter",
                categoryName = "SOCIAL",
                contentRating = ContentRating(title = "Teen")
            ),
            itemApp = null,
            dataSafety = null,
            reviews = emptyList(),
            moreByDeveloper = emptyList(),
            youMightAlsoLike = emptyList(),
            userStarRating = 0,
            isEnriching = false,
            reviewsLoaded = true
        )

        assertNull(state.chartRankFeedKey)
        assertEquals("age_rating:12%2B|APPLICATION|SOCIAL", state.ageRatingFeedKey)
        assertEquals("lang_apps:EN|English+and+2+more|APPLICATION|SOCIAL", state.languageFeedKey)

        // ShelfSpecs formatting & ranking flags
        assertEquals("Top Social", ShelfSpecs.titleFor("chartrank:APPLICATION:SOCIAL"))
        assertEquals("Top Sports", ShelfSpecs.titleFor("chartrank:GAME:GAME_SPORTS"))
        assertEquals("Top Productivity", ShelfSpecs.titleFor("chartrank:APPLICATION:PRODUCTIVITY"))
        assertEquals("Top Games", ShelfSpecs.titleFor("chartrank:GAME:GAME"))
        assertEquals("Top Apps", ShelfSpecs.titleFor("chartrank:APPLICATION:APPLICATION"))
        assertTrue(ShelfSpecs.isRankedFeed("chartrank:APPLICATION:SOCIAL"))
        assertTrue(ShelfSpecs.isRankedFeed("chartrank:GAME:GAME_SPORTS"))

        assertEquals("Everyone", ShelfSpecs.titleFor("age_rating:Everyone|APPLICATION|TOOLS"))
        assertEquals("4+ Apps & Games", ShelfSpecs.titleFor("age_rating:4%2B|APPLICATION|PRODUCTIVITY"))
        assertEquals("10+ Apps & Games", ShelfSpecs.titleFor("age_rating:10%2B|GAME|GAME_ACTION"))
        assertEquals("12+ Apps & Games", ShelfSpecs.titleFor("age_rating:12%2B|APPLICATION|SOCIAL"))
        assertEquals("17+ Apps & Games", ShelfSpecs.titleFor("age_rating:17%2B|GAME|GAME_ACTION"))
        assertEquals("18+ Apps & Games", ShelfSpecs.titleFor("age_rating:18%2B|APPLICATION|ENTERTAINMENT"))
        assertFalse(ShelfSpecs.isRankedFeed("age_rating:12%2B|APPLICATION|SOCIAL"))

        val langKey = state.languageFeedKey!!
        val ageKey = state.ageRatingFeedKey!!
        assertEquals("Apps in English", ShelfSpecs.titleFor(langKey))
        assertEquals("Games in Arabic", ShelfSpecs.titleFor("lang_apps:AR|Arabic|GAME|GAME_ACTION"))
        assertFalse(ShelfSpecs.isRankedFeed(langKey))
        assertFalse(ShelfSpecs.titleFor(ageKey).contains("|"))
        assertFalse(ShelfSpecs.titleFor(langKey).contains("|"))

        val lowApp = AppInfo(packageName = "a.low", name = "Low", ageRating = "Everyone")
        val teenApp = AppInfo(packageName = "b.teen", name = "Teen", ageRating = "12+")
        val midApp = AppInfo(packageName = "c.mid", name = "Mid", ageRating = "10+")
        val prioritizedAge = PlayAppRepository.prioritizeByAgeRatingTier(
            listOf(lowApp, midApp, teenApp),
            "12+"
        )
        assertEquals(listOf("b.teen", "c.mid", "a.low"), prioritizedAge.map { it.packageName })

        val enOnly = AppInfo(packageName = "a.en", name = "En", languages = "EN")
        val arApp = AppInfo(packageName = "b.ar", name = "Ar", languages = "EN,AR")
        val prioritizedLang = PlayAppRepository.prioritizeByLanguageCode(
            listOf(enOnly, arApp),
            "ar"
        )
        assertEquals(listOf("b.ar", "a.en"), prioritizedLang.map { it.packageName })
    }

    @Test
    fun translationRepositoryCatalogRtlAndParserWorkOnJvm() {
        assertTrue(TranslationRepository.ALL_LANGUAGES.size >= 65)
        val requiredCodes = listOf(
            "ar", "en", "tr", "fr", "es", "de", "ru", "ja", "ko", "zh-CN", "zh-TW",
            "fa", "ku", "ur", "he", "pt", "it", "nl", "pl", "uk", "hi", "bn", "id",
            "ms", "th", "vi", "tl", "sv", "no", "da", "fi", "el", "cs", "ro", "hu",
            "bg", "hr", "sr", "sk", "sl", "lt", "lv", "et", "ca", "eu", "gl", "af",
            "sw", "am", "az", "ka", "hy", "kk", "uz", "tg", "ps", "so", "ta", "te",
            "ml", "kn", "mr", "gu", "pa", "ne", "si", "my", "km", "lo", "mn"
        )
        val catalogCodes = TranslationRepository.ALL_LANGUAGES.map { it.code }.toSet()
        assertTrue(requiredCodes.all { it in catalogCodes })
        assertTrue(TranslationRepository.ALL_LANGUAGES.all { it.name.isNotBlank() && it.nativeName.isNotBlank() })

        for (rtl in listOf("ar", "AR", "ar-IQ", "fa", "ku", "ur", "he", "ps")) {
            assertTrue("Expected RTL for $rtl", TranslationRepository.isRtlLanguage(rtl))
        }
        for (ltr in listOf("en", "tr", "fr", "es", "de", "zh-CN", "ja")) {
            assertFalse("Expected LTR for $ltr", TranslationRepository.isRtlLanguage(ltr))
        }

        val arLang = TranslationRepository.findLanguage("AR")
        assertEquals("ar", arLang.code)
        assertEquals("Arabic", arLang.name)
        assertTrue(arLang.isRtl)

        val gtxSample = """[[["تطبيق ","App ",null,null,10],["رائع","great",null,null,10]],null,"en"]"""
        assertEquals("تطبيق رائع", TranslationRepository.parseTranslateResponseJson(gtxSample))
        assertNull(TranslationRepository.parseTranslateResponseJson("not json"))
        assertNull(TranslationRepository.parseTranslateResponseJson("{}"))
    }
}
