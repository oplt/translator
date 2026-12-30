package com.livecaption.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.livecaption.app.domain.model.Language

@Composable
fun LanguageSelector(language: Language, choices: List<Language>, enabled: Boolean, onSelect: (Language) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled) { Text(language.displayName) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(text = { Text(choice.displayName) }, onClick = {
                    expanded = false
                    onSelect(choice)
                })
            }
        }
    }
}
