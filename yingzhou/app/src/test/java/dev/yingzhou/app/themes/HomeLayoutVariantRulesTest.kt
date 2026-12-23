package dev.yingzhou.app.themes

import org.junit.Assert.*
import org.junit.Test

// 优化55 首页布局变体：分类/横竖屏/深浅色选择、优先级与回落、契约版本校验。
// 写好不运行（本机无 JDK），随打包跑全量。
class HomeLayoutVariantRulesTest {

    private fun variant(
        id: String,
        categoryId: String? = null,
        orientation: HomeOrientation = HomeOrientation.ANY,
        colorMode: HomeColorMode = HomeColorMode.ANY,
        priority: Int = 0,
        enabled: Boolean = true,
        layoutId: String = "custom",
    ) = HomeLayoutVariant(id, layoutId, categoryId, orientation, colorMode, priority, enabled)

    private fun resolve(
        variants: List<HomeLayoutVariant>,
        query: HomeLayoutQuery,
        defaultVariantId: String? = null,
        contractVersion: Int = HomeLayoutVariantRules.CONTRACT_VERSION,
    ) = HomeLayoutVariantRules.resolve(
        HomeLayoutVariantSet(contractVersion, variants, defaultVariantId), query,
    )

    @Test fun exactMatchBeatsEveryPartialMatch() {
        val variants = listOf(
            variant("generic"),
            variant("cat-only", categoryId = "movie"),
            variant("cat-land", categoryId = "movie", orientation = HomeOrientation.LANDSCAPE),
            variant(
                "exact", categoryId = "movie",
                orientation = HomeOrientation.LANDSCAPE, colorMode = HomeColorMode.DARK,
            ),
        )
        val r = resolve(variants, HomeLayoutQuery("movie", HomeOrientation.LANDSCAPE, dark = true))
        assertEquals("exact", r.variant.id)
        assertEquals(HomeLayoutMatchTier.EXACT, r.tier)
        assertEquals(7, r.specificity)
        assertFalse(r.isFallback)
    }

    @Test fun categoryBeatsOrientationPlusColor() {
        // 回落顺序：先保分类（4）再保横竖+深浅（2+1）。
        val variants = listOf(
            variant(
                "land-dark", orientation = HomeOrientation.LANDSCAPE,
                colorMode = HomeColorMode.DARK, priority = 100,
            ),
            variant("cat-only", categoryId = "tv", priority = -100),
        )
        val r = resolve(variants, HomeLayoutQuery("tv", HomeOrientation.LANDSCAPE, dark = true))
        assertEquals("cat-only", r.variant.id)
        assertEquals(HomeLayoutMatchTier.CATEGORY, r.tier)
    }

    @Test fun orientationBeatsColor() {
        val variants = listOf(
            variant("dark-only", colorMode = HomeColorMode.DARK, priority = 100),
            variant("land-only", orientation = HomeOrientation.LANDSCAPE),
        )
        val r = resolve(variants, HomeLayoutQuery(null, HomeOrientation.LANDSCAPE, dark = true))
        assertEquals("land-only", r.variant.id)
        assertEquals(HomeLayoutMatchTier.ORIENTATION, r.tier)
    }

    @Test fun priorityOnlyBreaksTiesWithinSameSpecificity() {
        val variants = listOf(
            variant("generic-high", priority = 100),
            variant("cat-low", categoryId = "anime", priority = -100),
        )
        // priority 不能越级：分类变体仍胜通用高优先级。
        assertEquals(
            "cat-low",
            resolve(variants, HomeLayoutQuery("anime")).variant.id,
        )
        val tied = listOf(
            variant("first", categoryId = "anime", priority = 1),
            variant("second", categoryId = "anime", priority = 5),
        )
        assertEquals("second", resolve(tied, HomeLayoutQuery("anime")).variant.id)
    }

    @Test fun declarationOrderBreaksRemainingTies() {
        val variants = listOf(
            variant("declared-first", orientation = HomeOrientation.PORTRAIT),
            variant("declared-second", orientation = HomeOrientation.PORTRAIT),
        )
        assertEquals(
            "declared-first",
            resolve(variants, HomeLayoutQuery(null, HomeOrientation.PORTRAIT)).variant.id,
        )
    }

    @Test fun disabledAndMismatchedVariantsAreSkipped() {
        val variants = listOf(
            variant("disabled-exact", categoryId = "movie", enabled = false),
            variant("other-category", categoryId = "tv"),
            variant("wrong-orientation", orientation = HomeOrientation.LANDSCAPE),
            variant("wrong-color", colorMode = HomeColorMode.LIGHT),
            variant("generic"),
        )
        val r = resolve(variants, HomeLayoutQuery("movie", HomeOrientation.PORTRAIT, dark = true))
        assertEquals("generic", r.variant.id)
        assertEquals(HomeLayoutMatchTier.GENERIC, r.tier)
    }

    @Test fun homeRootDoesNotMatchCategoryVariants() {
        val variants = listOf(variant("movie-only", categoryId = "movie"))
        val r = resolve(variants, HomeLayoutQuery(categoryId = null))
        assertEquals(HomeLayoutMatchTier.BUILTIN, r.tier)
        assertEquals("layered-default", r.layoutId)
        assertTrue(r.isFallback)
    }

    @Test fun noMatchFallsBackToDeclaredDefaultEvenIfItsConditionsDiffer() {
        val variants = listOf(
            variant("movie-land", categoryId = "movie", orientation = HomeOrientation.LANDSCAPE),
            variant("fallback", categoryId = "tv", orientation = HomeOrientation.LANDSCAPE),
        )
        val r = resolve(
            variants, HomeLayoutQuery("anime", HomeOrientation.PORTRAIT),
            defaultVariantId = "fallback",
        )
        assertEquals("fallback", r.variant.id)
        assertEquals(HomeLayoutMatchTier.DEFAULT, r.tier)
        assertTrue(r.isFallback)
    }

    @Test fun missingOrDisabledDefaultFallsBackToBuiltin() {
        val variants = listOf(variant("off", categoryId = "movie", enabled = false))
        assertEquals(
            HomeLayoutMatchTier.BUILTIN,
            resolve(variants, HomeLayoutQuery("tv"), defaultVariantId = "off").tier,
        )
        assertEquals(
            HomeLayoutMatchTier.BUILTIN,
            resolve(variants, HomeLayoutQuery("tv"), defaultVariantId = "ghost").tier,
        )
        assertEquals(
            HomeLayoutMatchTier.BUILTIN,
            resolve(emptyList(), HomeLayoutQuery()).tier,
        )
    }

    @Test fun darkLightAndAnyColorSelection() {
        val variants = listOf(
            variant("any-color"),
            variant("dark-home", colorMode = HomeColorMode.DARK),
            variant("light-home", colorMode = HomeColorMode.LIGHT),
        )
        assertEquals("dark-home", resolve(variants, HomeLayoutQuery(dark = true)).variant.id)
        assertEquals("light-home", resolve(variants, HomeLayoutQuery(dark = false)).variant.id)
        // 只有 ANY 时深浅都吃。
        assertEquals(
            "any-color",
            resolve(listOf(variant("any-color")), HomeLayoutQuery(dark = true)).variant.id,
        )
    }

    @Test fun unsupportedContractVersionResolvesToBuiltinAndFailsValidation() {
        val set = HomeLayoutVariantSet(
            contractVersion = HomeLayoutVariantRules.MAX_SUPPORTED_VERSION + 1,
            variants = listOf(variant("future", categoryId = "movie")),
        )
        val r = HomeLayoutVariantRules.resolve(set, HomeLayoutQuery("movie"))
        assertEquals(HomeLayoutMatchTier.BUILTIN, r.tier)
        assertEquals("layered-default", r.layoutId)
        assertTrue(HomeLayoutVariantRules.validate(set).any { "契约版本" in it })
        assertFalse(HomeLayoutVariantRules.isValid(set))
    }

    @Test fun malformedVariantIsSkippedAtResolveTime() {
        val variants = listOf(
            variant("Bad Id!", categoryId = "movie"),
            variant("blank-layout", categoryId = "movie", layoutId = " "),
            variant("generic"),
        )
        assertEquals("generic", resolve(variants, HomeLayoutQuery("movie")).variant.id)
    }

    @Test fun validationReportsShapeAndAmbiguityProblems() {
        val set = HomeLayoutVariantSet(
            variants = listOf(
                variant("dup", categoryId = "movie"),
                variant("dup", categoryId = "tv"),
                variant("ok-id", layoutId = "Bad Layout"),
                variant("prio", priority = HomeLayoutVariantRules.MAX_PRIORITY + 1),
                variant("same-a", orientation = HomeOrientation.PORTRAIT),
                variant("same-b", orientation = HomeOrientation.PORTRAIT),
                variant("blank-cat", categoryId = "  "),
            ),
            defaultVariantId = "missing-default",
        )
        val errors = HomeLayoutVariantRules.validate(set)
        assertTrue(errors.toString(), errors.any { "ID 重复" in it })
        assertTrue(errors.toString(), errors.any { "布局 ID" in it })
        assertTrue(errors.toString(), errors.any { "优先级" in it })
        assertTrue(errors.toString(), errors.any { "条件与优先级完全相同" in it })
        assertTrue(errors.toString(), errors.any { "分类为空" in it })
        assertTrue(errors.toString(), errors.any { "默认变体「missing-default」不存在" in it })
    }

    @Test fun validationAcceptsSameConditionsWithDifferentPriorityAndWildcard() {
        val set = HomeLayoutVariantSet(
            variants = listOf(
                variant("base", categoryId = "*", orientation = HomeOrientation.PORTRAIT),
                variant("override", categoryId = "any", orientation = HomeOrientation.PORTRAIT, priority = 10),
            ),
            defaultVariantId = "base",
        )
        assertEquals(emptyList<String>(), HomeLayoutVariantRules.validate(set))
        // 通配写法归一化为不限分类，高优先级覆盖胜出。
        assertEquals("override", HomeLayoutVariantRules.resolve(set, HomeLayoutQuery()).variant.id)
    }

    @Test fun validationRejectsTooManyVariantsAndDisabledDefault() {
        val many = (1..HomeLayoutVariantRules.MAX_VARIANTS + 1).map {
            variant("v$it", categoryId = "cat$it")
        }
        assertTrue(
            HomeLayoutVariantRules.validate(HomeLayoutVariantSet(variants = many))
                .any { "太多" in it },
        )
        val disabledDefault = HomeLayoutVariantSet(
            variants = listOf(variant("off", enabled = false)),
            defaultVariantId = "off",
        )
        assertTrue(
            HomeLayoutVariantRules.validate(disabledDefault).any { "已被禁用" in it },
        )
    }

    @Test fun parseAcceptsDeclarativeContractWithDefaults() {
        val result = HomeLayoutVariantRules.parse(
            mapOf(
                "contractVersion" to 1,
                "defaultVariantId" to "generic",
                "variants" to listOf(
                    mapOf("id" to "generic", "layoutId" to "layered-default"),
                    mapOf(
                        "id" to "movie-dark-land", "layoutId" to "cinema-banner",
                        "categoryId" to "movie", "orientation" to "landscape",
                        "colorMode" to "dark", "priority" to 3, "enabled" to true,
                    ),
                    mapOf(
                        "id" to "wild", "layoutId" to "custom", "categoryId" to "*",
                        "orientation" to "portrait",
                    ),
                ),
            ),
        )
        val set = (result as HomeLayoutVariantRules.ParseResult.Success).set
        assertEquals(3, set.variants.size)
        assertEquals(HomeOrientation.ANY, set.variants[0].orientation)
        assertEquals(0, set.variants[0].priority)
        assertTrue(set.variants[0].enabled)
        assertNull(set.variants[2].categoryId)
        val r = HomeLayoutVariantRules.resolve(
            set, HomeLayoutQuery("movie", HomeOrientation.LANDSCAPE, dark = true),
        )
        assertEquals("movie-dark-land", r.variant.id)
        assertEquals("cinema-banner", r.layoutId)
    }

    @Test fun parseRejectsUnknownFieldsBadTypesAndBadEnums() {
        fun errorsOf(raw: Map<String, Any?>): List<String> =
            (HomeLayoutVariantRules.parse(raw) as HomeLayoutVariantRules.ParseResult.Failure).errors

        assertTrue(
            errorsOf(mapOf("contractVersion" to 1, "variants" to emptyList<Any>(), "script" to "x"))
                .any { "未支持的字段：script" in it },
        )
        assertTrue(errorsOf(mapOf("variants" to emptyList<Any>())).any { "缺少 contractVersion" in it })
        assertTrue(errorsOf(mapOf("contractVersion" to 1)).any { "缺少 variants" in it })
        assertTrue(
            errorsOf(mapOf("contractVersion" to "1", "variants" to emptyList<Any>()))
                .any { "contractVersion 需为整数" in it },
        )
        assertTrue(
            errorsOf(
                mapOf(
                    "contractVersion" to 2,
                    "variants" to listOf(mapOf("id" to "a1", "layoutId" to "custom")),
                ),
            ).any { "契约版本 2 不受支持" in it },
        )
        val badVariant = errorsOf(
            mapOf(
                "contractVersion" to 1,
                "variants" to listOf(
                    mapOf(
                        "id" to "a1", "layoutId" to "custom",
                        "orientation" to "diagonal", "colorMode" to "sepia",
                        "priority" to "high", "enabled" to "yes", "onClick" to "evil",
                    ),
                ),
            ),
        )
        assertTrue(badVariant.toString(), badVariant.any { "orientation" in it })
        assertTrue(badVariant.toString(), badVariant.any { "colorMode" in it })
        assertTrue(badVariant.toString(), badVariant.any { "priority 需为整数" in it })
        assertTrue(badVariant.toString(), badVariant.any { "enabled 需为" in it })
        assertTrue(badVariant.toString(), badVariant.any { "未支持的字段：onClick" in it })
    }

    @Test fun declarativeRoundTripPreservesSet() {
        val set = HomeLayoutVariantSet(
            variants = listOf(
                variant("generic", layoutId = "clean-library"),
                variant(
                    "tv-portrait-light", categoryId = "tv",
                    orientation = HomeOrientation.PORTRAIT,
                    colorMode = HomeColorMode.LIGHT, priority = -5, enabled = false,
                ),
            ),
            defaultVariantId = "generic",
        )
        val parsed = HomeLayoutVariantRules.parse(HomeLayoutVariantRules.toDeclarative(set))
        assertEquals(set, (parsed as HomeLayoutVariantRules.ParseResult.Success).set)
    }

    @Test fun orientationForViewport() {
        assertEquals(HomeOrientation.LANDSCAPE, HomeLayoutVariantRules.orientationFor(800, 360))
        assertEquals(HomeOrientation.PORTRAIT, HomeLayoutVariantRules.orientationFor(360, 800))
        assertEquals(HomeOrientation.PORTRAIT, HomeLayoutVariantRules.orientationFor(600, 600))
        assertEquals(HomeOrientation.PORTRAIT, HomeLayoutVariantRules.orientationFor(0, 0))
    }

    @Test fun queryCategoryIsTrimmedAndWildcardMeansRoot() {
        val variants = listOf(
            variant("movie-only", categoryId = "movie"),
            variant("generic"),
        )
        assertEquals("movie-only", resolve(variants, HomeLayoutQuery(" movie ")).variant.id)
        assertEquals("generic", resolve(variants, HomeLayoutQuery("*")).variant.id)
        assertEquals("generic", resolve(variants, HomeLayoutQuery("  ")).variant.id)
    }
}
