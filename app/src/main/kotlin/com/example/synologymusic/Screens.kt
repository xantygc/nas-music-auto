package com.example.synologymusic

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val client get() = Services.client

/** Clave de caché de una carátula: la URL sin el identificador de sesión (_sid), que cambia en cada inicio de sesión. */
private fun coverKey(url: String) = url.replace(Regex("[?&]_sid=[^&]*"), "")

@Composable
private fun CoverImage(model: Any, modifier: Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val request = remember(model) {
        coil3.request.ImageRequest.Builder(ctx).data(model).apply {
            if (model is String) { val k = coverKey(model); memoryCacheKey(k); diskCacheKey(k) }
        }.build()
    }
    AsyncImage(request, null, modifier, contentScale = contentScale)
}

/** Como runCatching, pero deja pasar la cancelación de corrutinas (si no, se mostraba como error al seguir escribiendo). */
private inline fun <T> attempt(block: () -> T): Result<T> = try { Result.success(block()) }
    catch (e: kotlinx.coroutines.CancellationException) { throw e }
    catch (e: Throwable) { Result.failure(e) }

@Composable
private fun QueueMenu(onNext: () -> Unit, onAdd: () -> Unit, onRadio: (() -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Box {
        IconButton({ open = true }) { Icon(Icons.Filled.MoreVert, "Más opciones") }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Reproducir a continuación") }, { open = false; onNext(); android.widget.Toast.makeText(ctx, "Se reproducirá a continuación", android.widget.Toast.LENGTH_SHORT).show() })
            if (onRadio != null) DropdownMenuItem({ Text("Iniciar radio desde esta canción") }, { open = false; onRadio() })
            DropdownMenuItem({ Text("Añadir a la cola") }, { open = false; onAdd(); android.widget.Toast.makeText(ctx, "Añadido a la cola", android.widget.Toast.LENGTH_SHORT).show() })
        }
    }
}

// ---------------- Conexión ----------------
@Composable
fun LoginScreen(onDone: () -> Unit) {
    val s = Services.settings
    var server by remember { mutableStateOf(s.server) }
    var user by remember { mutableStateOf(s.user) }
    var pass by remember { mutableStateOf(s.password) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var needOtp by remember { mutableStateOf(false) }
    var otp by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().imePadding().padding(28.dp),
        verticalArrangement = Arrangement.Center) {
        Icon(Icons.Filled.LibraryMusic, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text("Conecta con tu Synology", style = MaterialTheme.typography.headlineMedium)
        Text("Usa tu ID de QuickConnect (p. ej. miNAS) o la dirección completa.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(server, { server = it }, label = { Text("QuickConnect o dirección") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(user, { user = it }, label = { Text("Usuario") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(pass, { pass = it }, label = { Text("Contraseña") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        if (needOtp) { Spacer(Modifier.height(12.dp))
            OutlinedTextField(otp, { otp = it }, label = { Text("Código de verificación (2FA)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()) }
        error?.let { Spacer(Modifier.height(12.dp)); Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(24.dp))
        Button(onClick = {
            busy = true; error = null
            s.server = server.trim(); s.user = user.trim(); s.password = pass
            scope.launch {
                try { client.logout(); client.login(otp); onDone() }
                catch (e: Exception) {
                    error = e.message ?: "No se pudo conectar"
                    if ((e as? SynologyException)?.code in listOf(403, 404)) needOtp = true else s.clear()
                }
                busy = false
            }
        }, enabled = !busy && server.isNotBlank() && user.isNotBlank() && pass.isNotBlank(), modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = CircleShape) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary) else Text("Conectar")
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = { Services.setOffline(true); onDone() }, modifier = Modifier.fillMaxWidth()) {
            Text("Entrar en modo sin conexión") }
        TextButton(onClick = { s.demo = true; client.logout(); onDone() }, modifier = Modifier.fillMaxWidth()) { Text("Probar sin NAS (modo demostración)") }
    }
}

// ---------------- Navegación ----------------
private sealed interface Route {
    data class ArtistR(val name: String) : Route
    data class AlbumR(val album: Album) : Route
    data class GenreR(val name: String) : Route
    data object DownloadsR : Route
    data class SongsR(val mode: Int) : Route
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(onLogout: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val stack = remember { mutableStateListOf<Route>() }
    var showPlayer by remember { mutableStateOf(false) }
    var genre by remember { mutableStateOf<String?>(null) }
    val top = stack.lastOrNull()
    BackHandler(enabled = showPlayer) { showPlayer = false }
    BackHandler(enabled = !showPlayer && stack.isNotEmpty()) { stack.removeLast() }

    Box(Modifier.fillMaxSize()) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(title = { Text(when (top) { is Route.ArtistR -> top.name; is Route.AlbumR -> top.album.name; is Route.GenreR -> top.name; Route.DownloadsR -> "Descargas"; is Route.SongsR -> "Canciones"
                    null -> listOf("Inicio", "Artistas", "Álbumes", "Estilos", "Buscar")[tab] }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { if (top != null) IconButton({ stack.removeLast() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
                    actions = { if (top == null) IconButton({ stack += Route.DownloadsR }) { Icon(Icons.Filled.Download, "Descargas") }; if (top == null && !Services.settings.offline) IconButton({ client.resetFamilies(); ListCache.clear() }) { Icon(Icons.Filled.Refresh, "Actualizar listados") }; if (top == null) IconButton(onLogout) { Icon(Icons.AutoMirrored.Filled.Logout, "Cerrar sesión") } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
            },
            bottomBar = {
                Column {
                    if (PlayerConnection.current != null) MiniPlayer(onOpen = { showPlayer = true })
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        listOf(Icons.Filled.Home to "Inicio", Icons.Filled.Person to "Artistas", Icons.Filled.Album to "Álbumes", Icons.Filled.Category to "Estilos", Icons.Filled.Search to "Buscar").forEachIndexed { i, (ic, label) ->
                            NavigationBarItem(selected = tab == i, onClick = { tab = i; stack.clear() }, icon = { Icon(ic, label) }, label = { Text(label) })
                        }
                    }
                }
            }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (val r = top) {
                    is Route.ArtistR -> AlbumGrid(load = { client.albums(r.name) }, key = r.name) { stack += Route.AlbumR(it) }
                    is Route.AlbumR -> AlbumScreen(r.album)
                    is Route.GenreR -> GenreScreen(r.name) { stack += Route.AlbumR(it) }
                    Route.DownloadsR -> DownloadsScreen(onExitOffline = onLogout, onAlbum = { stack += Route.AlbumR(it) })
                    is Route.SongsR -> SongsTab(null, r.mode)
                    null -> when (tab) {
                        0 -> HomeTab(onSongs = { stack += Route.SongsR(it) }, onDownloads = { stack += Route.DownloadsR })
                        1 -> Column { GenreFilter(genre) { genre = it }; ArtistList(genre) { stack += Route.ArtistR(it.name) } }
                        2 -> Column { GenreFilter(genre) { genre = it }; AlbumsTab(genre) { stack += Route.AlbumR(it) } }
                        3 -> GenreList { stack += Route.GenreR(it) }
                        else -> SearchTab(onArtist = { stack += Route.ArtistR(it.name) }, onAlbum = { stack += Route.AlbumR(it) })
                    }
                }
            }
        }
        if (showPlayer) FullPlayer(onClose = { showPlayer = false }, onAlbum = { a -> showPlayer = false; stack += Route.AlbumR(a) })
    }
}

/** Fila de chips con los estilos (géneros) de Audio Station; si la API no responde, no se muestra. */
@Composable
private fun GenreFilter(selected: String?, onSelect: (String?) -> Unit) {
    var genres by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { attempt { client.families() }.onSuccess { f -> genres = f.map { it.name } } }
    if (genres.isEmpty()) return
    androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { FilterChip(selected == null, { onSelect(null) }, { Text("Todos") }) }
        items(genres) { g -> FilterChip(selected == g, { onSelect(if (selected == g) null else g) }, { Text(g) }) }
    }
}

@Composable
private fun <T> Loadable(key: Any, load: suspend () -> T, content: @Composable (T) -> Unit) {
    var state by remember(key) { mutableStateOf<Result<T>?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val cacheVersion = ListCache.version
    LaunchedEffect(key, retry, cacheVersion) { state = null; state = attempt { load() } }
    when (val r = state) {
        null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        else -> r.fold({ content(it) }, {
            Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(it.message ?: "Error de conexión", color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp)); Button({ retry++ }) { Text("Reintentar") }
                OfflineOffer()
            }
        })
    }
}

/** Inicio: lo último escuchado, lo más escuchado y las favoritas (datos del móvil), radio desde lo último y accesos rápidos; igual que en el coche. */
@Composable
private fun HomeTab(onSongs: (Int) -> Unit, onDownloads: () -> Unit) {
    val v = LocalLibrary.version
    val off = Services.settings.offline
    fun keep(l: List<Song>) = l.filter { !off || Downloads.isDownloaded(it.id) }
    val recent = remember(v, off, PlayerConnection.current) { keep(LocalLibrary.recents()) }
    val top = remember(v, off, PlayerConnection.current) { keep(LocalLibrary.top()) }
    val favs = remember(v, off) { keep(LocalLibrary.favorites()) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        recent.firstOrNull()?.let { last ->
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer)
                    .clickable { PlayerConnection.startRadio(Ids.song(last), last.title, last.artist, client.songCoverUrl(last.id)) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Radio, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Radio", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text("Desde «${last.title}»", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        homeSection("Reciente", recent, 2, onSongs)
        homeSection("Más escuchado", top, 3, onSongs)
        homeSection("Favoritas", favs, 1, onSongs)
        if (recent.isEmpty() && top.isEmpty() && favs.isEmpty())
            item { Text("Aquí aparecerán lo último que escuches, lo más escuchado y tus favoritas (con el corazón del reproductor).", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { HomeLink(Icons.Filled.MusicNote, "Todas las canciones") { onSongs(0) } }
        item { HomeLink(Icons.Filled.Download, "Descargas") { onDownloads() } }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.homeSection(title: String, songs: List<Song>, mode: Int, onAll: (Int) -> Unit) {
    if (songs.isEmpty()) return
    item {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            TextButton({ onAll(mode) }) { Text("Ver todo") }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(songs.take(12).size) { i ->
                val s = songs[i]
                Column(Modifier.width(132.dp).clip(RoundedCornerShape(8.dp)).clickable { PlayerConnection.play(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id)) }) {
                    Cover(client.songCoverUrl(s.id), 132.dp, RoundedCornerShape(8.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(s.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun HomeLink(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(16.dp)); Text(text, Modifier.weight(1f))
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Si falla la conexión y hay música descargada, ofrece pasar al modo sin conexión. */
@Composable
private fun OfflineOffer() {
    if (Downloads.hasAny() && !Services.settings.offline)
        TextButton({ Services.setOffline(true) }) { Text("Usar modo sin conexión (${Downloads.all().size} canciones descargadas)") }
}

/** Progreso de la descarga en curso (barra fina y Cancelar) y aviso flotante al terminar; la notificación del sistema lo refleja fuera de la app. */
@Composable
private fun DownloadProgress() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Downloads.progress?.let { (done, total) ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Descargando ${done + 1} de $total", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                TextButton({ Downloads.cancel() }) { Text("Cancelar") }
            }
            LinearProgressIndicator(progress = { if (total > 0) done.toFloat() / total else 0f }, Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)))
        }
    }
    val msg = Downloads.message
    LaunchedEffect(msg) { if (msg != null) { android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show(); Downloads.message = null } }
}

/** Descargas: espacio usado, álbumes guardados (con opción de borrarlos) y salida del modo sin conexión. */
@Composable
private fun DownloadsScreen(onExitOffline: () -> Unit, onAlbum: (Album) -> Unit) {
    val v = Downloads.version
    val songs = remember(v) { Downloads.all() }
    val albums = remember(songs) { songs.groupBy { it.album to it.albumArtist.ifEmpty { it.artist } }.entries.sortedBy { it.key.first.lowercase() } }
    val mb = remember(v) { Downloads.sizeBytes() / 1_048_576 }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(16.dp)) {
                Text("${songs.size} canciones · ${albums.size} álbumes · $mb MB", style = MaterialTheme.typography.titleMedium)
                Downloads.status?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                Spacer(Modifier.height(8.dp))
                if (Services.settings.offline) OutlinedButton(onExitOffline) { Text("Salir del modo sin conexión") }
                else Text("Para descargar, abre un álbum y pulsa «Descargar álbum».", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (songs.isEmpty()) item { Text("Aún no hay música descargada.", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(albums.size) { i ->
            val (key, list) = albums[i].let { it.key to it.value }
            Row(Modifier.fillMaxWidth().clickable { onAlbum(Album(key.first, key.second)) }.padding(start = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(client.albumCoverUrl(key.first, key.second), 48.dp); Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(key.first, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${key.second} · ${list.size} canciones", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ Downloads.delete(list.map { it.id }) }) { Icon(Icons.Filled.Delete, "Borrar descarga") }
            }
        }
    }
}

/** Como Loadable, pero muestra ya la primera página y sigue cargando el resto en segundo plano (barra fina arriba mientras tanto). */
@Composable
private fun <T> ProgressiveLoadable(key: Any, load: suspend ((List<T>) -> Unit) -> Unit, content: @Composable (List<T>) -> Unit) {
    var items by remember(key) { mutableStateOf<List<T>?>(null) }
    var loading by remember(key) { mutableStateOf(true) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val cacheVersion = ListCache.version
    LaunchedEffect(key, retry, cacheVersion) {
        items = null; error = null; loading = true
        attempt { load { items = it } }.onFailure { error = it.message ?: "Error de conexión" }
        loading = false
        if (items == null && error == null) items = emptyList()
    }
    val l = items
    when {
        l != null -> Box(Modifier.fillMaxSize()) {
            content(l)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter))
            error?.let { e -> Text(e, Modifier.align(Alignment.BottomCenter).padding(8.dp), color = MaterialTheme.colorScheme.error) }
        }
        error != null -> Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Text(error!!, color = MaterialTheme.colorScheme.error); Spacer(Modifier.height(12.dp)); Button({ retry++ }) { Text("Reintentar") }; OfflineOffer()
        }
        else -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
    }
}

@Composable
private fun Cover(url: Any, size: Dp, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(6.dp), modifier: Modifier = Modifier) {
    CoverImage(url, modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant))
}

/** Inicial para agrupar: primera letra sin acento en mayúscula; números y símbolos van a «#». */
private fun initialOf(name: String): String {
    val c = java.text.Normalizer.normalize(name.trim(), java.text.Normalizer.Form.NFD).firstOrNull()
    return if (c != null && c.isLetter()) c.uppercaseChar().toString() else "#"
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ArtistList(genre: String?, onClick: (Artist) -> Unit) = ProgressiveLoadable<Artist>("artists:$genre", { emit -> client.artistsProgressive(genre, emit) }) { list ->
    val groups = remember(list) { list.groupBy { initialOf(it.name) }.toSortedMap(compareBy { if (it == "#") "\uFFFF" else it }) }
    val letters = groups.keys.toList()
    // posición de la cabecera de cada letra dentro del LazyColumn (cabecera + artistas)
    val positions = remember(groups) { var pos = 0; groups.entries.associate { (l, a) -> l to pos.also { pos += 1 + a.size } } }
    val state = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var active by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), state, contentPadding = PaddingValues(start = 12.dp, end = 40.dp, top = 4.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            groups.forEach { (letter, artists) ->
                item(key = "h$letter", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Text(letter, Modifier.fillMaxWidth().padding(vertical = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                }
                items(artists, key = { it.name }) { a -> ArtistCard(a, onClick) }
            }
        }
        AlphabetBar(letters, Modifier.align(Alignment.CenterEnd), onActive = { active = it }) { l ->
            positions[l]?.let { scope.launch { state.scrollToItem(it) } }
        }
        active?.let { l ->
            Box(Modifier.align(Alignment.Center).size(88.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
                Text(l, style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** Barra lateral de iniciales: toca o arrastra para saltar a una letra. */
@Composable
private fun AlphabetBar(letters: List<String>, modifier: Modifier, onActive: (String?) -> Unit, onSelect: (String) -> Unit) {
    var heightPx by remember { mutableIntStateOf(1) }
    fun pick(y: Float) {
        if (letters.isEmpty()) return
        val l = letters[(y / heightPx * letters.size).toInt().coerceIn(0, letters.lastIndex)]
        onActive(l); onSelect(l)
    }
    Column(modifier.fillMaxHeight().padding(vertical = 8.dp).width(28.dp)
        .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
        .pointerInput(letters) {
            awaitEachGesture {
                val down = awaitFirstDown(); pick(down.position.y)
                do {
                    val ev = awaitPointerEvent()
                    ev.changes.firstOrNull()?.let { pick(it.position.y); it.consume() }
                } while (ev.changes.any { it.pressed })
                onActive(null)
            }
        }, verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
        letters.forEach { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary) }
    }
}

@Composable
private fun ArtistCard(a: Artist, onClick: (Artist) -> Unit) = Column(Modifier.clickable { onClick(a) }) {
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
        Icon(Icons.Filled.Person, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        CoverImage(client.artistCoverUrl(a.name), Modifier.fillMaxSize())
    }
    Spacer(Modifier.height(6.dp))
    Text(a.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ArtistRow(a: Artist, onClick: (Artist) -> Unit) = Row(Modifier.fillMaxWidth().clickable { onClick(a) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Cover(client.artistCoverUrl(a.name), 56.dp, CircleShape)
    Spacer(Modifier.width(16.dp)); Text(a.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun AlbumGrid(load: suspend () -> List<Album>, key: Any, onClick: (Album) -> Unit) = Loadable(key, load) { list -> AlbumGridContent(list, onClick) }

@Composable
private fun AlbumGridContent(list: List<Album>, onClick: (Album) -> Unit) {
    if (list.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Sin álbumes", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    else LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items(list, key = { it.artist + "|" + it.name }) { a -> AlbumCard(a, onClick) }
    }
}

/** Listado completo de canciones, cargado por páginas de 200 al llegar al final. */
@Composable
private fun SongsTab(genre: String?, initialMode: Int = 0) {
    var mode by remember { mutableIntStateOf(initialMode) }
    val labels = listOf("Todas", "Favoritas", "Recientes", "Más escuchadas")
    Column(Modifier.fillMaxSize()) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            labels.forEachIndexed { i, l -> item { FilterChip(mode == i, { mode = i }, { Text(l) }) } }
        }
        if (mode == 0) RemoteSongsTab(genre) else {
            val v = LocalLibrary.version
            val off = Services.settings.offline
            val list = remember(mode, v, off) { when (mode) { 1 -> LocalLibrary.favorites(); 2 -> LocalLibrary.recents(); else -> LocalLibrary.top() }.filter { !off || Downloads.isDownloaded(it.id) } }
            LazyColumn(Modifier.fillMaxSize()) {
                if (list.isEmpty()) item { Text(if (mode == 1) "Aún no hay favoritas: pulsa el corazón en el reproductor" else "Aún no hay datos: se rellenan al reproducir", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(list.size) { i ->
                    val s = list[i]
                    Row(Modifier.fillMaxWidth().clickable { PlayerConnection.play(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id)) }.padding(start = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(client.songCoverUrl(s.id), 48.dp); Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOf(s.artist, s.album).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteSongsTab(genre: String?) {
    val items = remember(genre) { mutableStateListOf<Song>() }
    var total by remember(genre) { mutableIntStateOf(-1) }
    var loading by remember(genre) { mutableStateOf(false) }
    var error by remember(genre) { mutableStateOf<String?>(null) }
    var done by remember(genre) { mutableStateOf(false) }
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun loadMore() {
        if (loading || done) return
        loading = true; error = null
        scope.launch {
            attempt { if (genre == null) client.songsPage(items.size, 200) else client.songsFamily(genre) to -1 }.fold({ (l, t) ->
                items.addAll(l); if (t >= 0) total = t
                if (l.size < 200 || (total >= 0 && items.size >= total)) done = true
            }, { error = it.message ?: "Error al cargar las canciones" })
            loading = false
        }
    }
    LaunchedEffect(genre) { loadMore() }
    val nearEnd by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= items.size - 20 } }
    LaunchedEffect(nearEnd, items.size) { if (nearEnd) loadMore() }
    LazyColumn(Modifier.fillMaxSize(), state) {
        item { Text(if (total >= 0) "$total canciones" else if (done) "${items.size} canciones" else "Canciones", Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        items(items.size) { i ->
            val s = items[i]
            Row(Modifier.fillMaxWidth().clickable { PlayerConnection.play(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id)) }.padding(start = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(client.songCoverUrl(s.id), 48.dp); Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(s.artist, s.album).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                QueueMenu({ PlayerConnection.enqueue(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id), next = true) },
                    { PlayerConnection.enqueue(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id)) },
                    { PlayerConnection.startRadio(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id)) })
            }
        }
        if (loading) item { Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) } }
        error?.let { e -> item { Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(e, color = MaterialTheme.colorScheme.error); Button({ loadMore() }) { Text("Reintentar") } } } }
        if (!loading && error == null && items.isEmpty()) item { Text("No hay canciones", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun GenreList(onClick: (String) -> Unit) = Loadable("genres", { client.families() }) { list ->
    if (list.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Tu biblioteca no tiene estilos definidos", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    else LazyColumn(Modifier.fillMaxSize()) {
        items(list, key = { it.name }) { f ->
            val g = f.name
            val count by produceState<Int?>(null, g) { value = attempt { client.albumsFamily(g).size }.getOrNull() }
            Row(Modifier.fillMaxWidth().clickable { onClick(g) }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Category, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(g, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(count?.let { "$it álbumes" } ?: "…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun GenreScreen(genre: String, onAlbum: (Album) -> Unit) = Loadable("genre-screen:$genre", {
    client.albumsFamily(genre) to client.albums().size
}) { (list, total) ->
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize()) {
        if (total == list.size && total > 1)
            Text("Aviso: el NAS parece ignorar el filtro de estilo (devuelve todos los álbumes).", Modifier.padding(12.dp, 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ PlayerConnection.play(Ids.SHUFFLE + Ids.genre(genre), genre, "Aleatorio", null) }, shape = CircleShape, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Aleatorio")
            }
            OutlinedButton({ PlayerConnection.enqueue(Ids.genre(genre), genre, "Estilo", null); android.widget.Toast.makeText(ctx, "Estilo añadido a la cola", android.widget.Toast.LENGTH_SHORT).show() },
                shape = CircleShape, modifier = Modifier.weight(1f)) { Icon(Icons.Filled.QueueMusic, null); Spacer(Modifier.width(6.dp)); Text("A la cola") }
        }
        AlbumGridContent(list, onAlbum)
    }
}

/** Álbumes con filtros: estilo (en el NAS), década y orden (en el móvil, sobre los datos ya cargados). */
@Composable
private fun AlbumsTab(genre: String?, onClick: (Album) -> Unit) = ProgressiveLoadable<Album>("albums:$genre", { emit -> client.albumsProgressive(genre, emit) }) { list ->
    var total by remember(genre) { mutableIntStateOf(-1) }
    LaunchedEffect(genre) { if (genre != null && total < 0) total = attempt { client.albums().size }.getOrDefault(-1) }
    var sort by remember { mutableIntStateOf(0) }
    var decade by remember { mutableStateOf<Int?>(null) }
    val decades = list.filter { it.year > 0 }.map { it.year / 10 * 10 }.distinct().sortedDescending()
    val shown = list.filter { decade == null || it.year / 10 * 10 == decade }.let {
        when (sort) { 1 -> it.sortedByDescending { a -> a.year }; 2 -> it.sortedBy { a -> a.artist.lowercase() }; else -> it }
    }
    Column(Modifier.fillMaxSize()) {
        if (genre != null && total == list.size && total > 0)
            Text("Aviso: el NAS parece ignorar el filtro de estilo (devuelve todos los álbumes).", Modifier.padding(12.dp, 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(12.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Ordenar:", Modifier.padding(top = 8.dp, end = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            listOf("Nombre", "Año", "Artista").forEachIndexed { i, l -> item { FilterChip(sort == i, { sort = i }, { Text(l) }) } }
        }
        if (decades.isNotEmpty()) androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(12.dp, 0.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(decade == null, { decade = null }, { Text("Todas las épocas") }) }
            items(decades) { d -> FilterChip(decade == d, { decade = if (decade == d) null else d }, { Text("${d}s") }) }
        }
        AlbumGridContent(shown, onClick)
    }
}

@Composable
private fun AlbumCard(a: Album, onClick: (Album) -> Unit) = Column(Modifier.clickable { onClick(a) }) {
    CoverImage(client.albumCoverUrl(a.name, a.artist), Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
    Spacer(Modifier.height(6.dp))
    Text(a.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(a.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun AlbumScreen(album: Album) = Loadable(album, { client.songs(album.name, album.artist) }) { songs ->
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Cover(client.albumCoverUrl(album.name, album.artist), 240.dp, RoundedCornerShape(10.dp))
                Spacer(Modifier.height(14.dp))
                Text(album.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(album.artist, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                Button({ PlayerConnection.play(Ids.album(album), album.name, album.artist, client.albumCoverUrl(album.name, album.artist)) },
                    shape = CircleShape, modifier = Modifier.height(48.dp)) { Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Reproducir") }
                Spacer(Modifier.height(8.dp))
                val ctx = androidx.compose.ui.platform.LocalContext.current
                if (!Services.settings.demo && songs.isNotEmpty()) {
                    val v = Downloads.version
                    val done = remember(v, songs) { songs.all { Downloads.isDownloaded(it.id) } }
                    OutlinedButton({ if (done) Downloads.delete(songs.map { it.id }) else Downloads.download(client, songs) },
                        shape = CircleShape, modifier = Modifier.height(44.dp)) {
                        Icon(if (done) Icons.Filled.DownloadDone else Icons.Filled.Download, null); Spacer(Modifier.width(6.dp)); Text(if (done) "Descargado · Quitar" else "Descargar álbum") }
                    DownloadProgress()
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedButton({ PlayerConnection.enqueue(Ids.album(album), album.name, album.artist, client.albumCoverUrl(album.name, album.artist)); android.widget.Toast.makeText(ctx, "Álbum añadido a la cola", android.widget.Toast.LENGTH_SHORT).show() },
                    shape = CircleShape, modifier = Modifier.height(44.dp)) { Icon(Icons.Filled.QueueMusic, null); Spacer(Modifier.width(6.dp)); Text("Añadir álbum a la cola") }
            }
        }
        itemsIndexed(songs) { i, s -> SongRow(s, i + 1) { PlayerConnection.play(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id)) } }
    }
}

private fun <T> androidx.compose.foundation.lazy.LazyListScope.itemsIndexed(list: List<T>, row: @Composable (Int, T) -> Unit) =
    items(list.size) { row(it, list[it]) }

@Composable
private fun SongRow(s: Song, n: Int, onClick: () -> Unit) {
    val playing = PlayerConnection.current?.mediaId?.let { Ids.songId(it) == s.id } == true
    SongRowContent(s, n, playing, onClick)
}

@Composable
private fun SongRowContent(s: Song, n: Int, playing: Boolean, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    if (playing) Box(Modifier.width(32.dp)) { Icon(Icons.Filled.GraphicEq, "Sonando", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) }
    else Text("${s.track.takeIf { it > 0 } ?: n}", Modifier.width(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Column(Modifier.weight(1f)) {
        Text(s.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        Text(s.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (s.durationMs > 0) Text(fmt(s.durationMs), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    QueueMenu({ PlayerConnection.enqueue(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id), next = true) },
        { PlayerConnection.enqueue(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id)) },
        { PlayerConnection.startRadio(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id)) })
}

@Composable
private fun SearchTab(onArtist: (Artist) -> Unit, onAlbum: (Album) -> Unit) {
    var q by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Result<SearchResult>?>(null) }
    LaunchedEffect(q) {
        if (q.length < 2) { result = null; return@LaunchedEffect }
        delay(400); result = attempt { client.search(q) }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true, shape = CircleShape,
            placeholder = { Text("Artistas, álbumes o canciones") }, leadingIcon = { Icon(Icons.Filled.Search, null) })
        result?.fold({ r ->
            LazyColumn(Modifier.fillMaxSize()) {
                if (r.artists.isNotEmpty()) { item { Header("Artistas") }; items(r.artists) { ArtistRow(it, onArtist) } }
                if (r.albums.isNotEmpty()) { item { Header("Álbumes") }; items(r.albums) { a ->
                    Row(Modifier.fillMaxWidth().clickable { onAlbum(a) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(client.albumCoverUrl(a.name, a.artist), 56.dp); Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) { Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(a.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        QueueMenu({ PlayerConnection.enqueue(Ids.album(a), a.name, a.artist, client.albumCoverUrl(a.name, a.artist), next = true) }, { PlayerConnection.enqueue(Ids.album(a), a.name, a.artist, client.albumCoverUrl(a.name, a.artist)) }) } } }
                if (r.songs.isNotEmpty()) { item { Header("Canciones") }; items(r.songs) { s ->
                    Row(Modifier.fillMaxWidth().clickable { PlayerConnection.play(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id)) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(client.songCoverUrl(s.id), 48.dp); Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) { Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${s.artist} · ${s.album}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        QueueMenu({ PlayerConnection.enqueue(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id), next = true) }, { PlayerConnection.enqueue(Ids.song(s), s.title, s.artist, client.songCoverUrl(s.id)) }) } } }
                if (r.artists.isEmpty() && r.albums.isEmpty() && r.songs.isEmpty()) item { Text("Sin resultados", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }, { Text(it.message ?: "Error de búsqueda", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error) })
    }
}

@Composable private fun Header(t: String) = Text(t, Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp), style = MaterialTheme.typography.titleMedium)

// ---------------- Reproductor ----------------
@Composable
private fun MiniPlayer(onOpen: () -> Unit) {
    val item = PlayerConnection.current ?: return
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(PlayerConnection.isPlaying, item.mediaId) { pos = PlayerConnection.positionMs; while (PlayerConnection.isPlaying) { delay(1000); pos = PlayerConnection.positionMs } }
    val dur = PlayerConnection.durationMs
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(artOf(item.mediaMetadata) ?: "", 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.mediaMetadata.title?.toString().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Text(item.mediaMetadata.artist?.toString().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton({ haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); PlayerConnection.toggle() }) { Icon(if (PlayerConnection.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (PlayerConnection.isPlaying) "Pausar" else "Reproducir") }
            IconButton(PlayerConnection::next) { Icon(Icons.Filled.SkipNext, "Siguiente") }
        }
        // Progreso fino en la parte inferior, como en las apps de música de referencia
        LinearProgressIndicator(progress = { if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(2.dp), color = MaterialTheme.colorScheme.primary, trackColor = androidx.compose.ui.graphics.Color.Transparent, drawStopIndicator = {})
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FullPlayer(onClose: () -> Unit, onAlbum: (Album) -> Unit) {
    val item = PlayerConnection.current
    var pos by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(PlayerConnection.isPlaying, dragging) { if (!dragging) pos = PlayerConnection.positionMs; while (!dragging && PlayerConnection.isPlaying) { delay(500); pos = PlayerConnection.positionMs } }
    val dur = PlayerConnection.durationMs
    var showQueue by remember { mutableStateOf(false) }
    var artistView by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = artistView != null) { artistView = null }
    artistView?.let { ArtistPanel(it, onAlbum = onAlbum) { artistView = null }; return }
    BackHandler(enabled = showQueue) { showQueue = false }
    if (showQueue) { QueuePanel { showQueue = false }; return }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth()) { IconButton(onClose) { Icon(Icons.Filled.KeyboardArrowDown, "Cerrar", Modifier.size(32.dp)) } }
        Spacer(Modifier.weight(1f))
        CoverImage(item?.mediaMetadata?.let { artOf(it) } ?: "", Modifier.fillMaxWidth().aspectRatio(1f).shadow(20.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
        Spacer(Modifier.height(28.dp))
        Text(item?.mediaMetadata?.title?.toString().orEmpty(), style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1500, repeatDelayMillis = 1500))
        val artistName = (item?.mediaMetadata?.albumArtist ?: item?.mediaMetadata?.artist)?.toString().orEmpty()
        Text(item?.mediaMetadata?.artist?.toString().orEmpty(), color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().clickable(enabled = artistName.isNotEmpty()) { artistView = artistName })
        Spacer(Modifier.height(12.dp))
        Slider(value = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
            onValueChange = { dragging = true; pos = (it * dur).toLong() },
            onValueChangeFinished = { PlayerConnection.seekTo(pos); dragging = false })
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(fmt(pos), style = MaterialTheme.typography.bodySmall); Text(fmt(dur), style = MaterialTheme.typography.bodySmall) }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            IconButton(PlayerConnection::toggleRepeatOnce) {
                Icon(Icons.Filled.RepeatOne, "Repetir canción una vez",
                    tint = if (PlayerConnection.repeatOnce) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(PlayerConnection::previous) { Icon(Icons.Filled.SkipPrevious, "Anterior", Modifier.size(40.dp)) }
            val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            FilledIconButton({ haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); PlayerConnection.toggle() }, Modifier.size(76.dp)) { Icon(if (PlayerConnection.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Reproducir/pausar", Modifier.size(40.dp)) }
            IconButton(PlayerConnection::next) { Icon(Icons.Filled.SkipNext, "Siguiente", Modifier.size(40.dp)) }
            IconButton(PlayerConnection::toggleRepeatList) {
                Icon(Icons.Filled.Repeat, "Repetir lista",
                    tint = if (PlayerConnection.repeatList) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        run {
            val v = LocalLibrary.version
            val song = item?.let(::songFromItem)
            val fav = song != null && LocalLibrary.isFavorite(song.id)
            IconButton({ song?.let { LocalLibrary.toggleFavorite(it) } }, enabled = song != null) {
                Icon(if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (fav) "Quitar de favoritas" else "Añadir a favoritas",
                    tint = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        AssistChip({ showQueue = true }, { Text("Cola (${PlayerConnection.queue.size})") }, leadingIcon = { Icon(Icons.Filled.QueueMusic, null, Modifier.size(18.dp)) })
        FilterChip(PlayerConnection.radio, { PlayerConnection.toggleRadio() }, { Text(if (PlayerConnection.radio) "Radio activada" else "Radio por estilo", maxLines = 1, softWrap = false) },
            leadingIcon = { Icon(Icons.Filled.Radio, null, Modifier.size(18.dp)) })
        }
        PlayerConnection.radioError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall) }
        PlayerConnection.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
        Spacer(Modifier.weight(1f))
    }
}

/** Álbumes del artista que suena, con opciones para añadirlos a la cola sin cortar la reproducción. */
@Composable
private fun ArtistPanel(artist: String, onAlbum: (Album) -> Unit, onBack: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
            Text(artist, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Loadable("artist-panel:$artist", { client.albums(artist) }) { albums ->
            if (albums.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("No hay álbumes de este artista", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Button({ PlayerConnection.enqueue(Ids.artist(artist), artist, null, client.artistCoverUrl(artist)); android.widget.Toast.makeText(ctx, "Todo de $artist añadido a la cola", android.widget.Toast.LENGTH_SHORT).show() },
                        Modifier.fillMaxWidth().padding(16.dp, 4.dp).height(48.dp), shape = CircleShape) {
                        Icon(Icons.Filled.QueueMusic, null); Spacer(Modifier.width(8.dp)); Text("Añadir todos los álbumes a la cola")
                    }
                }
                items(albums, key = { it.artist + "|" + it.name }) { a ->
                    Row(Modifier.fillMaxWidth().clickable { onAlbum(a) }.padding(start = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(client.albumCoverUrl(a.name, a.artist), 56.dp); Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (a.year > 0) Text("${a.year}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        QueueMenu({ PlayerConnection.enqueue(Ids.album(a), a.name, a.artist, client.albumCoverUrl(a.name, a.artist), next = true) },
                            { PlayerConnection.enqueue(Ids.album(a), a.name, a.artist, client.albumCoverUrl(a.name, a.artist)) })
                    }
                }
            }
        }
    }
}

@Composable
private fun QueuePanel(onBack: () -> Unit) {
    val q = PlayerConnection.queue
    val cur = PlayerConnection.queueIndex
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(Unit) { if (cur in q.indices) state.scrollToItem((cur - 1).coerceAtLeast(0)) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
            Text("En cola (${q.size})", style = MaterialTheme.typography.titleLarge)
        }
        if (q.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("La cola está vacía", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        else LazyColumn(Modifier.fillMaxSize(), state) {
            items(q.size, key = { it }) { i ->
                val m = q[i].mediaMetadata
                val active = i == cur
                Row(Modifier.fillMaxWidth().clickable { PlayerConnection.skipTo(i) }.padding(start = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(artOf(m) ?: "", 48.dp); Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.title?.toString().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground)
                        Text(listOfNotNull(m.artist, m.albumTitle).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (active) Icon(Icons.Filled.GraphicEq, "Sonando", tint = MaterialTheme.colorScheme.primary)
                    IconButton({ PlayerConnection.removeFromQueue(i) }) { Icon(Icons.Filled.Close, "Quitar de la cola") }
                }
            }
        }
    }
}

private fun artOf(m: androidx.media3.common.MediaMetadata): Any? = m.artworkUri?.toString() ?: m.artworkData

private fun fmt(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }
