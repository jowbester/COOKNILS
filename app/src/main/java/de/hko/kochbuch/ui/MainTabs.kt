package de.hko.kochbuch.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

enum class MainTab { RECIPES, TRACKING }

/** Untere Leiste zum Wechseln zwischen Rezepten und Tracking. */
@Composable
fun MainTabsBar(selected: MainTab, onSelect: (MainTab) -> Unit) {
    NavigationBar {
        NavigationBarItem(
            selected = selected == MainTab.RECIPES,
            onClick = { onSelect(MainTab.RECIPES) },
            icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, null) },
            label = { Text("Rezepte") },
        )
        NavigationBarItem(
            selected = selected == MainTab.TRACKING,
            onClick = { onSelect(MainTab.TRACKING) },
            icon = { Icon(Icons.Default.LocalFireDepartment, null) },
            label = { Text("Tracking") },
        )
    }
}
