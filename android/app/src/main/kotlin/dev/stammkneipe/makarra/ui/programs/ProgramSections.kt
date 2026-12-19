package dev.stammkneipe.makarra.ui.programs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.home.HomeCatalog
import dev.stammkneipe.makarra.ui.home.label

/**
 * Makarra's programs in "Trainingsplan wählen", one section per first category in the app's order
 * (ADR-037). Programs the equipment cannot do are left out, with one line saying how many.
 */
internal fun LazyListScope.builtinSections(
    builtin: List<Program>,
    equipment: HomeEquipment,
    onOpen: (Program) -> Unit,
) {
    val sections = HomeCatalog.programSections(builtin, equipment)
    sections.forEachIndexed { index, section ->
        item(key = "section-${section.category.name}") {
            val title = stringResource(section.category.label())
            Box(Modifier.padding(top = if (index == 0) 0.dp else Dash.gap)) { DashSectionTitle(title) }
        }
        items(section.items, key = { "builtin-${it.id}" }) { program -> ProgramRow(program, onOpen) }
    }
    val hidden = builtin.size - sections.sumOf { it.items.size }
    if (hidden > 0) {
        item(key = "hidden") {
            Text(
                stringResource(R.string.home_programs_hidden, hidden),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
