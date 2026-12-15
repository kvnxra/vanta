package org.openstream.player.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.openstream.player.R
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.model.CatalogFilter
import org.openstream.player.core.model.CatalogMetadata
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterSheet(
    currentFilter: CatalogFilter,
    metadata: CatalogMetadata,
    onApply: (CatalogFilter) -> Unit,
    onDismiss: () -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    var draft by remember(currentFilter) { mutableStateOf(currentFilter) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = shapeTokens.sheetTop,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Фильтры каталога",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Sort
            Text(
                text = "Сортировка",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "popularity" to "Популярность",
                    "rating" to "Рейтинг",
                    "year" to "Год выхода"
                ).forEach { (key, label) ->
                    CinematicFilterChip(
                        selected = draft.sort == key,
                        onClick = { draft = draft.copy(sort = key) },
                        label = label
                    )
                }
            }

            // Rating source
            Text(
                text = "Источник рейтинга",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("imdb" to "IMDb", "tmdb" to "TMDB", "kp" to "Кинопоиск").forEach { (key, label) ->
                    CinematicFilterChip(
                        selected = draft.ratingSource == key,
                        onClick = { draft = draft.copy(ratingSource = key) },
                        label = label
                    )
                }
            }

            // Minimum rating
            val minRatingVal = draft.ratingFrom ?: 0f
            Text(
                text = if (minRatingVal > 0f) {
                    "Минимальный рейтинг: ${String.format(Locale.US, "%.1f", minRatingVal)}"
                } else {
                    "Минимальный рейтинг: любой"
                },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Slider(
                value = minRatingVal,
                onValueChange = {
                    val stepped = (it * 2f).toInt() / 2f
                    draft = draft.copy(ratingFrom = if (stepped <= 0f) null else stepped)
                },
                valueRange = 0f..9f
            )

            // Year presets
            Text(
                text = "Годы выпуска",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val yearPresets = listOf(
                    Triple("Все", null, null),
                    Triple("2024–2026", 2024, 2026),
                    Triple("2020–2023", 2020, 2023),
                    Triple("2010–2019", 2010, 2019),
                    Triple("2000–2009", 2000, 2009),
                    Triple("До 2000", null, 1999)
                )
                yearPresets.forEach { (label, yFrom, yTo) ->
                    val selected = draft.yearFrom == yFrom && draft.yearTo == yTo
                    CinematicFilterChip(
                        selected = selected,
                        onClick = { draft = draft.copy(yearFrom = yFrom, yearTo = yTo) },
                        label = label
                    )
                }
            }

            // Countries
            if (metadata.countries.isNotEmpty()) {
                Text(
                    text = "Страны",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    metadata.countries.take(24).forEach { country ->
                        val selected = draft.countries.contains(country.code)
                        val isUssr = country.code.equals("SU", ignoreCase = true) ||
                            country.name.contains("СССР", ignoreCase = true)
                        CinematicFilterChip(
                            selected = selected,
                            onClick = {
                                val next = if (selected) {
                                    draft.countries - country.code
                                } else {
                                    draft.countries + country.code
                                }
                                draft = draft.copy(countries = next)
                            },
                            leadingIcon = if (isUssr) {
                                {
                                    Image(
                                        painter = painterResource(R.drawable.ic_flag_su),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            label = country.name
                        )
                    }
                }
            }

            // Genres
            if (metadata.genres.isNotEmpty()) {
                Text(
                    text = "Жанры",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    metadata.genres.forEach { genre ->
                        val selected = draft.genreIds.contains(genre.id)
                        CinematicFilterChip(
                            selected = selected,
                            onClick = {
                                val next = if (selected) {
                                    draft.genreIds - genre.id
                                } else {
                                    draft.genreIds + genre.id
                                }
                                draft = draft.copy(genreIds = next)
                            },
                            label = genre.name
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        val reset = CatalogFilter(ageMin = currentFilter.ageMin)
                        onApply(reset)
                    },
                    shape = shapeTokens.control,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Сбросить")
                }
                Button(
                    onClick = { onApply(draft) },
                    shape = shapeTokens.control,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Применить")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
