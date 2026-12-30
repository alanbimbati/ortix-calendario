package it.ortix.calendario.cronologia

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import it.ortix.calendario.ui.Model
import it.ortix.calendario.ui.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** I tre quadranti, con i colori storici: gli stessi disegni dei widget. */
enum class Quadrante(val label: String) { OROLOGIO("Orologio di Praga"), ASTROLABIO("Astrolabio"), GLEASON("Mappa di Gleason") }

fun Quadrante.disegna(c: Context, size: Int): Bitmap {
    val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val p = Pen(Canvas(b))
    val t = System.currentTimeMillis() / 1000.0
    when (this) {
        Quadrante.OROLOGIO -> Faces.clock(p, size.toDouble(), t, Place.roman(c))
        Quadrante.ASTROLABIO -> Faces.astro(p, size.toDouble(), t, Place.get(c))
        Quadrante.GLEASON -> Faces.gleason(p, c, size.toDouble(), t, Place.get(c))
    }
    return b
}

/** Quello che il disegno dice, in parole: per chi usa un lettore di schermo e sotto il quadrante. */
fun Quadrante.descrivi(c: Context): String {
    val t = System.currentTimeMillis() / 1000.0
    return when (this) {
        Quadrante.OROLOGIO -> Faces.clockInfo(t, Place.roman(c))
        Quadrante.ASTROLABIO -> Faces.astroInfo(t, Place.get(c))
        Quadrante.GLEASON -> Faces.gleasonInfo(t, Place.get(c))
    }
}

@Composable
fun Dial(q: Quadrante, size: Int, modifier: Modifier = Modifier) {
    val c = LocalContext.current
    var image by remember(q) { mutableStateOf<Bitmap?>(null) }
    var text by remember(q) { mutableStateOf(q.label) }
    LaunchedEffect(q, size) {
        while (true) {
            withContext(Dispatchers.Default) { q.disegna(c, size) to q.descrivi(c) }.let { image = it.first; text = q.label + ". " + it.second }
            delay(60_000 - System.currentTimeMillis() % 60_000)
        }
    }
    Box(modifier.aspectRatio(1f)) { image?.let { Image(it.asImageBitmap(), text, Modifier.fillMaxSize()) } }
}

@Composable
private fun Entry(title: String, below: String, onClick: () -> Unit, lead: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick).padding(14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.padding(end = 16.dp).size(84.dp)) { lead() }
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(below, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AssetImage(path: String) {
    val c = LocalContext.current
    val image = remember(path) { c.assets.open(path).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 }) } }
    image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
}

/** La pagina «Orologio»: le quattro pagine di studio. */
@Composable
fun Studi(m: Model) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val c = LocalContext.current
    val web = remember { webViewVersion(c) }
    val old = web in 1 until WEB_3D
    // Le pagine in 3D sono moduli JavaScript recenti: una WebView vecchia (Android 7 non aggiornato) mostrerebbe una pagina vuota.
    fun open(page: String, title: String) = if (old && page != "guida.html") m.message("Serve Android System WebView $WEB_3D o più recente: qui c'è la $web") else m.open(Screen.Pagine(page, title))
    val no = "Non si apre su questo telefono"
    Entry("L'orologio in 3D", if (old) no else "Giralo, smontalo, scegli data e velocità", { open("viewer.html", "Orologio in 3D") }) { Dial(Quadrante.OROLOGIO, 252) }
    Entry("L'astrolabio", if (old) no else "Nove lezioni pratiche", { open("astrolabio.html", "Astrolabio") }) { Dial(Quadrante.ASTROLABIO, 252) }
    Entry("Un cielo, tre mappe", if (old) no else "Orologio, astrolabio e Gleason sullo stesso cielo, con il globo", { open("mappe.html", "Un cielo, tre mappe") }) { Dial(Quadrante.GLEASON, 252) }
    Entry("La guida", "Come si legge, il meccanismo, orologi simili", { open("guida.html", "La guida") }) { AssetImage("cronologia/www/ingranaggi.png") }
    if (old) Text("Su questo telefono «L'orologio in 3D», «L'astrolabio» e «Un cielo, tre mappe» non si aprono: il componente Android System WebView è alla versione $web e ne serve almeno la $WEB_3D. La guida si apre, e in «Oggi» l'orologio si muove come sempre.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    Text("Tutto nel telefono: le pagine non si collegano a Internet. I collegamenti alle fonti si aprono nel browser.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** La più vecchia WebView con cui le pagine in 3D sono state viste funzionare o che ne ha tutte le funzioni (moduli, import map). */
const val WEB_3D = 89

/** La versione principale della WebView del telefono; 0 se non si riesce a saperla (e allora si prova ad aprire). */
fun webViewVersion(c: android.content.Context): Int = runCatching {
    val name = if (android.os.Build.VERSION.SDK_INT >= 26) android.webkit.WebView.getCurrentWebViewPackage()?.versionName
        else listOf("com.google.android.webview", "com.android.webview", "com.android.chrome").firstNotNullOfOrNull { p -> runCatching { c.packageManager.getPackageInfo(p, 0).versionName }.getOrNull() }
    name?.substringBefore('.')?.toIntOrNull() ?: 0
}.getOrDefault(0)
