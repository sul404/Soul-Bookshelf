package com.example.myapplication

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun SettingsDialog(settings: ReaderSettings, onChange: (ReaderSettings) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Appearance & reading") }, text = { LazyColumn {
        item { Text("Collections per row", color = SoulAccent) }
        item { Row { listOf(2, 3).forEach { columns -> Row(Modifier.clickable { onChange(settings.copy(collectionColumns = columns)) }, verticalAlignment = Alignment.CenterVertically) { RadioButton(settings.collectionColumns == columns, { onChange(settings.copy(collectionColumns = columns)) }); Text("$columns"); Spacer(Modifier.width(16.dp)) } } } }
        item { Text("Theme", color = SoulAccent) }
        items(AppAppearance.entries) { appearance -> Row(Modifier.fillMaxWidth().clickable { onChange(settings.copy(appearance = appearance)) }, verticalAlignment = Alignment.CenterVertically) { RadioButton(settings.appearance == appearance, { onChange(settings.copy(appearance = appearance)) }); SoulIcon(appearance.symbol()); Spacer(Modifier.width(10.dp)); Text(appearance.title) } }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        item { SettingSwitch(SoulSymbol.SCROLL, "Continuous scroll", settings.continuous) { onChange(settings.copy(continuous = it)) } }
        item { SettingSwitch(SoulSymbol.INVERT, "Invert page colors", settings.invert) { onChange(settings.copy(invert = it)) } }
        item { SettingSwitch(SoulSymbol.WIDTH, "Normalize page width", settings.normalize) { onChange(settings.copy(normalize = it)) } }
        item { SettingSwitch(SoulSymbol.DIRECTION, "Right-to-left split order", settings.rtl) { onChange(settings.copy(rtl = it)) } }
        item { Text("Wide pages", color = SoulAccent) }
        items(SpreadMode.entries) { mode -> Row(Modifier.fillMaxWidth().clickable { onChange(settings.copy(spread = mode)) }, verticalAlignment = Alignment.CenterVertically) { RadioButton(settings.spread == mode, { onChange(settings.copy(spread = mode)) }); SoulIcon(mode.symbol()); Spacer(Modifier.width(8.dp)); Text(mode.title, fontSize = 12.sp) } }
        item { SettingSwitch(SoulSymbol.SUN, "Keep screen awake", settings.keepAwake) { onChange(settings.copy(keepAwake = it)) } }
        item { Text("Brightness · ${(settings.brightness * 100).toInt()}%"); Slider(settings.brightness, { onChange(settings.copy(brightness = it)) }, valueRange = .1f..1f) }
        item { Text("Pinch to zoom. Double-tap to fit width. Swipe the bottom bar to scrub pages. Scroll past either end to switch files.", color = SoulMuted, fontSize = 11.sp) }
    } }, confirmButton = { TextButton(onClick = onDismiss) { IconLabel(SoulSymbol.CHECK, "Done") } })
}
@Composable private fun SettingSwitch(symbol: SoulSymbol, title: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { SoulIcon(symbol, modifier = Modifier.size(19.dp)); Spacer(Modifier.width(8.dp)); Text(title, Modifier.weight(1f), fontSize = 12.sp); Switch(checked, change) }
}
