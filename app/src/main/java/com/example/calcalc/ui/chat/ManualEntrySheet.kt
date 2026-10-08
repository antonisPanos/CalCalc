package com.example.calcalc.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.calcalc.data.model.FoodItem
import com.example.calcalc.data.model.totalCalories

/** One editable line of the manual table. Kept as raw text so half-typed input survives. */
private data class ManualRow(
    val name: String = "",
    val quantity: String = "",
    val calories: String = "",
) {
    val isBlank: Boolean get() = name.isBlank() && quantity.isBlank() && calories.isBlank()

    /** A started row that cannot be saved yet: it needs both a description and calories. */
    val isIncomplete: Boolean get() = !isBlank && toFoodItem() == null

    fun toFoodItem(): FoodItem? {
        val kcal = calories.toIntOrNull() ?: return null
        if (name.isBlank()) return null
        return FoodItem(name = name.trim(), quantity = quantity.trim(), calories = kcal)
    }
}

/**
 * Logging without the model, for when the Gemini quota is spent. Saving here commits the
 * entry straight away, so no later model turn can replace the hand-typed rows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualEntrySheet(
    onDismiss: () -> Unit,
    onSave: (List<FoodItem>) -> Unit,
) {
    val rows = remember { mutableStateListOf(ManualRow()) }
    val items = rows.mapNotNull { it.toFoodItem() }
    val canSave = items.isNotEmpty() && rows.none { it.isIncomplete }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Fully expanded from the start: half a sheet leaves no room above the keyboard.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp)
        ) {
            Text("Add manually", style = MaterialTheme.typography.titleLarge)
            Text(
                "Saved as typed — the AI is not used.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HeaderCell("Description", Modifier.weight(DESCRIPTION_WEIGHT))
                HeaderCell("Quantity", Modifier.weight(QUANTITY_WEIGHT))
                HeaderCell("kcal", Modifier.weight(CALORIES_WEIGHT))
                Spacer(Modifier.size(REMOVE_SIZE))
            }

            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                rows.forEachIndexed { index, row ->
                    RowEditor(
                        row = row,
                        onChange = { rows[index] = it },
                        // The last row can only be cleared, never removed, so the table is
                        // never left without a line to type into.
                        onRemove = if (rows.size > 1) ({ rows.removeAt(index) }) else null,
                    )
                }
                TextButton(onClick = { rows.add(ManualRow()) }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  Add row")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${items.totalCalories()} kcal",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(enabled = canSave, onClick = { onSave(items) }) { Text("Save") }
            }
        }
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 4.dp, bottom = 4.dp),
    )
}

@Composable
private fun RowEditor(
    row: ManualRow,
    onChange: (ManualRow) -> Unit,
    onRemove: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = row.name,
            onValueChange = { onChange(row.copy(name = it)) },
            placeholder = { Text("Toast") },
            singleLine = true,
            isError = row.isIncomplete && row.name.isBlank(),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.weight(DESCRIPTION_WEIGHT),
        )
        OutlinedTextField(
            value = row.quantity,
            onValueChange = { onChange(row.copy(quantity = it)) },
            placeholder = { Text("2 slices") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.weight(QUANTITY_WEIGHT),
        )
        OutlinedTextField(
            value = row.calories,
            onValueChange = { text ->
                onChange(row.copy(calories = text.filter(Char::isDigit).take(MAX_CALORIE_DIGITS)))
            },
            placeholder = { Text("0") },
            singleLine = true,
            isError = row.isIncomplete && row.calories.isBlank(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.weight(CALORIES_WEIGHT),
        )
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(REMOVE_SIZE)) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Remove row",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Spacer(Modifier.size(REMOVE_SIZE))
        }
    }
}

private const val DESCRIPTION_WEIGHT = 1.5f
private const val QUANTITY_WEIGHT = 1.1f
private const val CALORIES_WEIGHT = 0.9f
private val REMOVE_SIZE = 32.dp

/** 99 999 kcal is far beyond any single line; the cap only stops runaway typing. */
private const val MAX_CALORIE_DIGITS = 5
