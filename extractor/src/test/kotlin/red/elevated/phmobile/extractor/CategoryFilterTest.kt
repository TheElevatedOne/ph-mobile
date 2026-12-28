package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.model.BrowseFilters
import red.elevated.phmobile.extractor.model.BrowseSort
import red.elevated.phmobile.extractor.model.FilterCategory
import red.elevated.phmobile.extractor.model.Period
import red.elevated.phmobile.extractor.model.Production
import red.elevated.phmobile.extractor.parser.FilterCategoriesParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryFilterTest {
    private val anal = FilterCategory(35, "anal", "Anal")
    private val teen = FilterCategory(37, "18-25", "18-25")

    @Test
    fun parsesTheFilterMenu() {
        val cats = FilterCategoriesParser.parse(Fixtures.doc("video_list_category.html"))
        assertEquals(116, cats.size)
        assertTrue(cats.contains(FilterCategory(37, "18-25", "18-25")))
        assertTrue(cats.any { it.id == 105 && it.slug == "60fps-1" })
    }

    @Test
    fun twoIncludedCategoriesUseTheIncategoriesPath() {
        // Same shape as the captured /video/incategories/anal/18-25?p=homemade&max_duration=20
        assertEquals("/video/incategories/anal/18-25?p=homemade&max_duration=20",
            browsePath(BrowseFilters(include = listOf(anal, teen), production = Production.HOMEMADE, maxDuration = 20), 1))
    }

    @Test
    fun oneIncludedCategoryIsC() {
        assertEquals("/video?c=35&o=tr&t=a&page=2", browsePath(BrowseFilters(include = listOf(anal), sort = BrowseSort.TOP_RATED), 2))
    }

    @Test
    fun allTimeIsSaid() {
        // Without `t` the site shows this week's most viewed and this month's top rated.
        assertEquals("/video?o=mv&t=a", browsePath(BrowseFilters(sort = BrowseSort.MOST_VIEWED), 1))
        assertEquals("/video/incategories/anal/18-25?p=professional&o=tr&t=w&min_duration=10&max_duration=20",
            browsePath(BrowseFilters(BrowseSort.TOP_RATED, Period.WEEK, Production.PROFESSIONAL, minDuration = 10, maxDuration = 20, include = listOf(anal, teen)), 1))
        // The other orders have no period.
        assertEquals("/video?o=lg&min_duration=30", browsePath(BrowseFilters(BrowseSort.LONGEST, Period.WEEK, minDuration = 30), 1))
    }

    @Test
    fun excludedCategoriesAreDashJoinedIds() {
        assertEquals("/video?c=35&exclude_category=37-105",
            browsePath(BrowseFilters(include = listOf(anal), exclude = listOf(teen, FilterCategory(105, "60fps-1", "60FPS"))), 1))
        // at most 10
        val many = (1..12).map { FilterCategory(it, "s$it", "n$it") }
        assertEquals("/video?exclude_category=1-2-3-4-5-6-7-8-9-10", browsePath(BrowseFilters(exclude = many), 1))
    }

    @Test
    fun threeIncludedCategoriesUseTheIncategoriesPath() {
        val f = red.elevated.phmobile.extractor.model.BrowseFilters(include = listOf(
            red.elevated.phmobile.extractor.model.FilterCategory(1, "18-25", "18-25"),
            red.elevated.phmobile.extractor.model.FilterCategory(2, "pussy-licking", "Pussy Licking"),
            red.elevated.phmobile.extractor.model.FilterCategory(3, "lesbian", "Lesbian"),
        ), exclude = listOf(red.elevated.phmobile.extractor.model.FilterCategory(13, "blowjob", "Blowjob"), red.elevated.phmobile.extractor.model.FilterCategory(35, "anal", "Anal")))
        assertEquals("/video/incategories/18-25/pussy-licking/lesbian?exclude_category=13-35", browsePath(f, 1))
    }
}
