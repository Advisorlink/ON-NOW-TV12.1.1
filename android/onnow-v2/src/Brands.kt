package tv.rebornplay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Home row of rectangle tiles: the streaming networks or the studios. */
@Composable
fun V2BrandRow(kind: String, row: Int, rowNav: RowNav?, onOpen: (Brand) -> Unit) {
    var list by remember(kind) { mutableStateOf(Gorilla.brandsReady(kind)) }
    LaunchedEffect(kind) {
        if (list.isEmpty()) {
            list = withContext(Dispatchers.IO) { runCatching { Gorilla.brands(kind) }.getOrDefault(emptyList()) }
            // The row was opened before its tiles arrived: give it the highlight now.
            if (list.isNotEmpty() && rowNav != null && (rowNav.current == row || (rowNav.paged && rowNav.page == row - 1 && (rowNav.current ?: 0) >= 0))) { withFrameNanos { }; withFrameNanos { }; rowNav.focusPending() }
        }
    }
    if (list.isEmpty()) { Box(Modifier.fillMaxWidth().height(170.dp)); return }
    BrandShelf(if (kind == "networks") "Networks" else "Studios", if (kind == "networks") "networks" else "collections", list, row, rowNav, onOpen)
}

/** Everything from one network or studio, as a poster grid. */
@Composable
fun BrandScreen(kind: String, slug: String, name: String, onOpen: (Item) -> Unit) {
    var items by remember { mutableStateOf<List<Item>?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(slug) {
        val all = ArrayList<Item>()
        for (page in 1..6) {
            val more = withContext(Dispatchers.IO) { runCatching { Gorilla.brandTitles(kind, slug, page) }.getOrDefault(emptyList()) }
            if (more.isEmpty()) break
            all += more.filter { it.poster != null }; items = all.distinctBy { it.id }
        }
        if (items == null) items = emptyList()
    }
    val list = items ?: run { Spinner("Loading $name"); return }
    if (list.isNotEmpty()) FocusOnShow(first, slug)
    Column(Modifier.fillMaxSize().padding(top = 80.dp)) {
        Row(Modifier.padding(start = 64.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
            Eyebrow(if (kind == "networks") "Network" else "Studio", Modifier.padding(bottom = 7.dp)); Spacer(Modifier.width(14.dp))
            Text(name, color = Txt, fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = 26.sp)
            Spacer(Modifier.width(18.dp)); Mono("${list.size} titles", 10.sp, Txt3, modifier = Modifier.padding(bottom = 8.dp))
        }
        TitleGrid(list, first, onOpen)
    }
}

/** Sign-in background: the original V2 artwork, darkened on the left and along the bottom so the words stay readable. */
@Composable
fun V2LoginBackdrop() {
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Bg0))
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(tv.vesper.app.R.drawable.v2_login_bg), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    val k = androidx.compose.ui.graphics.Color(0xFF05080F)
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to k.copy(alpha = 0.90f), 0.42f to k.copy(alpha = 0.62f), 1f to k.copy(alpha = 0.55f))))
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to k.copy(alpha = 0.35f), 0.30f to androidx.compose.ui.graphics.Color.Transparent, 0.62f to androidx.compose.ui.graphics.Color.Transparent, 1f to k.copy(alpha = 0.75f))))
}
