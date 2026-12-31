package com.livecaption.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.livecaption.app.domain.model.Language

@Composable
fun LanguageSelector(
    language: Language,
    choices: List<Language>,
    enabled: Boolean,
    recentTags: List<String> = emptyList(),
    onSelect: (Language) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val recentChoices = remember(choices, recentTags) {
        recentTags.mapNotNull { tag -> choices.firstOrNull { it.bcp47Tag == tag } }
    }
    val otherChoices = remember(choices, recentChoices) {
        choices.filter { it !in recentChoices }
    }

    Box {
        FilledTonalButton(
            onClick = { expanded = true },
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            modifier = Modifier.heightIn(min = 40.dp)
        ) {
            Text(language.displayName, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(6.dp))
            Text("▾", style = MaterialTheme.typography.labelMedium)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (recentChoices.isNotEmpty()) {
                Text(
                    text = "Recent",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                recentChoices.forEach { choice ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                choice.displayName,
                                fontWeight = if (choice == language) FontWeight.SemiBold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            expanded = false
                            onSelect(choice)
                        }
                    )
                }
                if (otherChoices.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                }
            }
            otherChoices.forEach { choice ->
                DropdownMenuItem(
                    text = {
                        Text(
                            choice.displayName,
                            fontWeight = if (choice == language) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(choice)
                    }
                )
            }
        }
    }
}
