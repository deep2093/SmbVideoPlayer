package com.deepak.videolibrary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One visual key across the settings tallies, prompt, local list and server-backed list. */
internal enum class ReviewCategory(val swatch: Int, val icon: ImageVector) {
    SCENE(0, Icons.Outlined.Movie),
    PORTRAIT(1, Icons.Outlined.Person),
    MOVIE(2, Icons.Outlined.PhotoLibrary),
    ALL(0, Icons.Outlined.RateReview),

    /** Not a review: "Merge into…" is made of the same parts. */
    FOLDERS(1, Icons.Outlined.Folder),
}

internal val LocalReviewCategory = staticCompositionLocalOf { ReviewCategory.ALL }

@Composable
internal fun ReviewMark(category: ReviewCategory) {
    val theme = LocalLibraryTheme.current
    if (theme.studio == null) return
    val fill = theme.studioColor(category.swatch)
    Box(
        Modifier.size(32.dp).background(fill, MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center,
    ) {
        Icon(category.icon, contentDescription = null, tint = studioInk(fill), modifier = Modifier.size(19.dp))
    }
}

@Composable
internal fun Modifier.reviewPicture(radius: Dp, source: Boolean = false): Modifier {
    val theme = LocalLibraryTheme.current
    if (theme.studio == null) return clip(RoundedCornerShape(radius))
    val shape = MaterialTheme.shapes.small
    val index = LocalReviewCategory.current.swatch + if (source) 1 else 0
    return clip(shape).border(1.5.dp, theme.studioColor(index), shape)
}

/** The scene and movie count share a launch row. Show each category's own tally above it. */
@Composable
internal fun StudioReviewOverview(waiting: ReviewWaiting) {
    val theme = LocalLibraryTheme.current
    if (theme.studio == null) return
    @Composable
    fun RowScope.Tally(category: ReviewCategory, label: String, count: Int) {
        val fill = theme.studioColor(category.swatch)
        Column(
            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                count.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = studioInk(fill),
                textAlign = TextAlign.Center,
                modifier = Modifier.studioEnter(count, category.swatch * 40)
                    .background(fill, MaterialTheme.shapes.small).padding(horizontal = 12.dp, vertical = 3.dp),
            )
            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
        }
    }
    Row(Modifier.fillMaxWidth().studioPanel().padding(horizontal = 6.dp, vertical = 10.dp)) {
        Tally(ReviewCategory.SCENE, "Scenes", waiting.scenes)
        Tally(ReviewCategory.PORTRAIT, "Portraits", waiting.portraits)
        Tally(ReviewCategory.MOVIE, "Posters", waiting.movies)
    }
}
