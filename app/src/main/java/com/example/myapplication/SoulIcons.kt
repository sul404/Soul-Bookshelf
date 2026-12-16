package com.example.myapplication

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource

enum class SoulSymbol(@param:DrawableRes val resource: Int) {
    IMAGE(R.drawable.ic_image), LOGO(R.drawable.soul_monochrome), BOOKMARK(R.drawable.ic_bookmark), BOOKMARKED(R.drawable.ic_bookmarked), BOOK(R.drawable.ic_book), ADD(R.drawable.ic_add), FOLDER(R.drawable.ic_folder), FILE(R.drawable.ic_file),
    SEARCH(R.drawable.ic_search), SORT(R.drawable.ic_sort), MORE(R.drawable.ic_more), SETTINGS(R.drawable.ic_settings),
    BACK(R.drawable.ic_back), NEXT(R.drawable.ic_next), PREVIOUS(R.drawable.ic_previous), SAVE(R.drawable.ic_save),
    REFRESH(R.drawable.ic_refresh), DELETE(R.drawable.ic_delete), CLOSE(R.drawable.ic_close), CHECK(R.drawable.ic_check),
    SCROLL(R.drawable.ic_scroll), INVERT(R.drawable.ic_invert), WIDTH(R.drawable.ic_width), DIRECTION(R.drawable.ic_direction),
    ROTATE(R.drawable.ic_rotate), SPLIT(R.drawable.ic_split), SUN(R.drawable.ic_sun), MOON(R.drawable.ic_moon),
    SYSTEM(R.drawable.ic_system), NUMBER(R.drawable.ic_number), CLOCK(R.drawable.ic_clock), SIZE(R.drawable.ic_size),
    PROGRESS(R.drawable.ic_progress), TEXT(R.drawable.ic_text)
}
@Composable fun SoulIcon(symbol: SoulSymbol, description: String? = null, modifier: Modifier = Modifier.size(22.dp)) {
    Icon(painterResource(symbol.resource), description, modifier)
}
@Composable fun SoulIconButton(symbol: SoulSymbol, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) { SoulIcon(symbol, label) }
}
@Composable fun IconLabel(symbol: SoulSymbol, label: String) {
    SoulIcon(symbol); Spacer(Modifier.width(8.dp)); Text(label)
}
fun FileOrder.symbol() = when (this) { FileOrder.NUMBER -> SoulSymbol.NUMBER; FileOrder.NAME -> SoulSymbol.TEXT; FileOrder.MODIFIED -> SoulSymbol.CLOCK; FileOrder.SIZE -> SoulSymbol.SIZE; FileOrder.PROGRESS -> SoulSymbol.PROGRESS }
fun SpreadMode.symbol() = when (this) { SpreadMode.ORIGINAL -> SoulSymbol.FILE; SpreadMode.ROTATE -> SoulSymbol.ROTATE; SpreadMode.SPLIT -> SoulSymbol.SPLIT }
fun AppAppearance.symbol() = when (this) { AppAppearance.SYSTEM -> SoulSymbol.SYSTEM; AppAppearance.DARK -> SoulSymbol.MOON; AppAppearance.LIGHT -> SoulSymbol.SUN }
