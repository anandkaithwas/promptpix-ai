package com.promptpix.ai

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class AppTab { DISCOVER, SAVED, MY_EDITS, SETTINGS }

/** Favourite styles, kept on the device by stable catalogue ID. */
object SavedStyles {
    private const val PREFS = "aura_studio"
    private const val KEY = "saved_style_ids"

    fun load(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY, emptySet()).orEmpty().toSet()

    fun store(context: Context, ids: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, ids).apply()
    }

    fun toggle(ids: Set<String>, styleId: String): Set<String> =
        if (styleId in ids) ids - styleId else ids + styleId
}

/** Two-column style grid shared by Discover and Saved. Tap creates; press and hold combines. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StyleGrid(
    styles: List<Effect>,
    selectedIds: List<String>,
    savedIds: Set<String>,
    onGenerate: (Effect) -> Unit,
    onToggleSelected: (Effect) -> Unit,
    onToggleSaved: (Effect) -> Unit
) {
    styles.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { effect ->
                val active = effect.id in selectedIds
                val saved = effect.id in savedIds
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(17.dp))
                        .background(if (active) Color(0xFF493563) else Color(0xFF272132))
                        .combinedClickable(
                            onClickLabel = "Create ${effect.title}",
                            onLongClickLabel = "Combine with other styles",
                            onLongClick = { onToggleSelected(effect) },
                            onClick = { onGenerate(effect) }
                        )
                        .padding(10.dp)
                ) {
                    Box(Modifier.fillMaxWidth().height(78.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(effect.colors))) {
                        Icon(effect.icon, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(34.dp))
                        IconButton(onClick = { onToggleSaved(effect) }, modifier = Modifier.align(Alignment.TopStart)) {
                            Icon(
                                if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (saved) "Remove ${effect.title} from Saved" else "Save ${effect.title}",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (active) Icon(Icons.Rounded.CheckCircle, "Selected", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp))
                    }
                    Text(effect.title, Modifier.padding(top = 7.dp), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 2)
                    Text(effect.category, Modifier.padding(top = 2.dp), fontSize = 10.sp, color = Color(0xFFB9A9D1), maxLines = 1)
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun TabScreen(title: String, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxSize().padding(horizontal = 18.dp).verticalScroll(rememberScrollState())) {
        Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 12.dp))
        content()
    }
}

@Composable
private fun EmptyTab(icon: ImageVector, message: String, onDiscover: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 70.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Color(0xFFC7A8FF), modifier = Modifier.size(54.dp))
        Text(message, Modifier.padding(vertical = 16.dp), fontSize = 14.sp, color = Color(0xFFB9B0C7))
        Button(onClick = onDiscover) { Text("Go to Discover") }
    }
}

@Composable
fun SavedStylesScreen(
    styles: List<Effect>,
    selectedIds: List<String>,
    savedIds: Set<String>,
    status: String,
    onGenerate: (Effect) -> Unit,
    onToggleSelected: (Effect) -> Unit,
    onToggleSaved: (Effect) -> Unit,
    onDiscover: () -> Unit,
    modifier: Modifier = Modifier
) = TabScreen("Saved styles", modifier) {
    val saved = styles.filter { it.id in savedIds }
    if (saved.isEmpty()) {
        EmptyTab(Icons.Rounded.FavoriteBorder, "Tap the heart on any style to keep it here.", onDiscover)
    } else {
        Text("Tap a style to create it on your photo. Press and hold to combine.", fontSize = 11.sp, color = Color(0xFFB9B0C7))
        Text(status, Modifier.padding(top = 4.dp, bottom = 10.dp), fontSize = 11.sp, color = Color(0xFFFFD18A))
        StyleGrid(saved, selectedIds, savedIds, onGenerate, onToggleSelected, onToggleSaved)
    }
}

/** Edit history is a roadmap item, so this says plainly that nothing is stored yet. */
@Composable
fun MyEditsScreen(onDiscover: () -> Unit, modifier: Modifier = Modifier) = TabScreen("My edits", modifier) {
    EmptyTab(Icons.Rounded.Collections, "Edit history is not available yet. Save results from Discover to keep them in your gallery.", onDiscover)
}

@Composable
fun SettingsScreen(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    TabScreen("Settings & device", modifier, content)
