package com.irvingguerra.litedash.feature.map

import java.util.Locale

/**
 * HERE (opcional y apagado de fábrica): el mapa y las rutas con tráfico de HERE, con la clave de API de quien usa
 * LiteDash (Ajustes → Navegación → Aspecto del mapa). Sin clave nada de esto corre ni sale un solo pedido a HERE;
 * LiteDash no trae ninguna. La app pone aquí lo guardado al arrancar y al cambiarlo.
 */
object HereMaps {
    /** La clave de API ya revisada ([cleanHereKey]); null = sin HERE. */
    @Volatile var apiKey: String? = null
        private set

    /** Con clave: ¿las rutas salen primero de HERE (con el tráfico de ahora)? */
    @Volatile var routes: Boolean = true
        private set

    /** Las rutas de HERE, ¿sin carreteras de cuota (peaje)? Si no hay otro camino, HERE igual da el que hay. */
    @Volatile var avoidTolls: Boolean = false
        private set

    /** ¿Las rutas van por HERE? */
    val routing: Boolean get() = routes && apiKey != null

    /** Lo guardado en Ajustes: la clave tal como se escribió ([key]) y si las rutas van por HERE. */
    fun set(key: String?, routes: Boolean, avoidTolls: Boolean = false) {
        apiKey = cleanHereKey(key)
        this.routes = routes
        this.avoidTolls = avoidTolls
    }

    /**
     * Quién lleva la cuenta de los pedidos a HERE (la app: los suma por mes y los muestra en Ajustes); null = nadie.
     * HERE cobra por pedido pasado el cupo gratis de cada servicio: sin esta cuenta no hay cómo saber cuánto llevas.
     */
    @Volatile var meter: ((HereService) -> Unit)? = null

    /** Se hizo un pedido a [service] (contestado por HERE: también cuenta el «no ha cambiado»). */
    fun count(service: HereService) {
        meter?.invoke(service)
    }

    /** A dónde llevan los créditos del mapa de HERE. */
    const val TERMS_URL = "https://legal.here.com/terms"
}

/** Los servicios de HERE que usa LiteDash, cada uno con su propio cupo: las imágenes del mapa, los nombres y las rutas. */
enum class HereService { MAP, NAMES, ROUTES }

/** De dónde sale el dibujo del mapa: el minimalista de LiteDash (de fábrica) o las teselas de HERE, de calles o de satélite. */
enum class MapSource(val stored: String) { LITEDASH("litedash"), HERE("here"), HERE_SATELLITE("here_sat") }

/**
 * Los estilos del mapa de calles de HERE (Raster Tile API v3), cada uno con su versión de día y de noche: el normal
 * (`explore`, de colores vivos), el sobrio (`lite`, pensado como fondo: grises y las calles menos marcadas) y el de
 * relieve (`topo`).
 */
enum class HereStyle(val stored: String) { EXPLORE("explore"), LITE("lite"), TOPO("topo") }

/**
 * Qué tan vivos van los colores de las imágenes de HERE ([saturation]: 1 = tal cual, 0 = en gris). HERE no deja cambiar
 * sus colores uno por uno: esto los apaga todos por igual al leer cada imagen.
 */
enum class HereTone(val stored: String, val saturation: Float) { FULL("full", 1f), SOFT("soft", 0.6f), FAINT("faint", 0.3f), GREY("grey", 0f) }

/**
 * La clave de API de HERE como va en los pedidos: sin espacios ni saltos (al pegarla suelen venir) y solo si tiene la
 * forma de una (letras, números, guion y guion bajo; de 40 a 128: las de HERE miden 43); null si no. El mínimo es alto a
 * propósito: quien la escribe a mano no dispara pedidos con cada letra.
 */
fun cleanHereKey(text: String?): String? =
    text?.filterNot { it.isWhitespace() }?.takeIf { key -> key.length in 40..128 && key.all { it.isHereKeyChar() } }

private fun Char.isHereKeyChar() = this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9' || this == '-' || this == '_'

/** Lo más cerca que se piden teselas a HERE; del 19 en adelante se amplía el pedazo que toca de la del 18. */
internal const val HERE_DATA_ZOOM = 18

/**
 * Lo más cerca que se piden con el ahorro de datos: un nivel antes, y del 18 en adelante se amplía el pedazo que toca.
 * Cada imagen cubre entonces el cuádruple de terreno: al manejar, cerca de la cuarta parte de los pedidos; las líneas
 * salen algo más suaves (los nombres no: esos los escribe LiteDash).
 */
const val HERE_SAVER_ZOOM = 17

/** Cuánto guarda en disco cada estilo del mapa de HERE y sus nombres: con poco, el camino de ayer se volvía a bajar hoy. */
internal const val HERE_DISK_BYTES = 300L * 1024 * 1024
internal const val HERE_NAMES_DISK_BYTES = 80L * 1024 * 1024

/**
 * Lo que se guarda una tesela de HERE: 30 días desde que se bajó, lo más que dejan sus términos («storing or caching for
 * no more than thirty (30) days only to the extent necessary for enabling or improving an end user's use»). Solo lo que
 * viste al usar el mapa: nada se baja por adelantado. Pasados, se vuelve a pedir o se borra.
 */
internal const val HERE_KEEP_MS = 30L * 24 * 60 * 60 * 1000

/** El zoom de la cámara al manejar con el mapa de HERE (el minimalista se acerca más: sus calles no traen letreros dibujados). */
internal const val HERE_DRIVE_ZOOM = 18

/** Idiomas (ISO 639-1) que acepta `lang` en las teselas de HERE; con otro no se manda y los letreros salen en el idioma del lugar. */
private val HERE_TILE_LANGUAGES = setOf(
    "ar", "as", "az", "be", "bg", "bn", "bs", "ca", "cs", "cy", "da", "de", "el", "en", "es", "et", "eu", "fi", "fo", "fr", "ga",
    "gl", "gn", "gu", "he", "hi", "hr", "hu", "hy", "id", "is", "it", "ja", "ka", "kk", "km", "kn", "ko", "ky", "lt", "lv", "mk",
    "ml", "mr", "ms", "mt", "my", "nl",
)

/** La tesela que se pide a HERE para dibujar [key]: la misma hasta [dataZoom]; más cerca, la de ese zoom que la contiene. */
internal fun hereOrigin(key: Long, dataZoom: Int = HERE_DATA_ZOOM): Long {
    val z = keyZ(key)
    if (z <= dataZoom) return withoutDrop(key)
    val shift = z - dataZoom
    return tileKey(dataZoom, keyX(key) shr shift, keyY(key) shr shift)
}

/**
 * La tesela de nombres (HERE Vector Tile API v2) que hay que bajar para escribir sobre [key]: ella misma hasta el zoom
 * [HERE_LABEL_ZOOM] (el más cercano que da HERE: ahí vienen todos los sitios y números de casa); más cerca, su ancestro en él.
 */
internal fun hereLabelOrigin(key: Long): Long {
    val z = keyZ(key)
    if (z <= HERE_LABEL_ZOOM) return withoutDrop(key)
    val shift = z - HERE_LABEL_ZOOM
    return tileKey(HERE_LABEL_ZOOM, keyX(key) shr shift, keyY(key) shr shift)
}

/** La dirección de la tesela de nombres [origin] en HERE Vector Tile API v2 (formato OMV). */
internal fun hereLabelUrl(origin: Long, apiKey: String): String =
    "https://vector.hereapi.com/v2/vectortiles/base/mc/${keyZ(origin)}/${keyX(origin)}/${keyY(origin)}/omv?apikey=$apiKey"

/** El zoom más cercano de HERE Vector Tile API v2 (acepta del 1 al 17). */
internal const val HERE_LABEL_ZOOM = 17

/** El estilo de HERE Raster Tile API v3: calles de día o de noche, o la foto de satélite sola (no tiene de noche). */
internal fun hereStyle(night: Boolean, satellite: Boolean, style: HereStyle = HereStyle.EXPLORE): String = when {
    satellite -> "satellite.day"
    else -> style.stored + if (night) ".night" else ".day"
}

/**
 * La dirección de la tesela [origin] en HERE Raster Tile API v3. [large] = de 512 px con letreros al doble (pantallas
 * densas); si no, de 256 px. Satélite va en JPEG (HERE lo manda así aunque se pida PNG); calles, en PNG de 8 bits (pesa menos).
 */
internal fun hereTileUrl(
    origin: Long, apiKey: String, night: Boolean, satellite: Boolean, large: Boolean, language: String?, style: HereStyle = HereStyle.EXPLORE,
): String = buildString {
    // Sin letreros: las teselas son imágenes y el mapa gira con tu rumbo, así que los nombres pintados en ellas salían
    // de cabeza. Calles: el recurso `background` (líneas y áreas, sin nombres). Satélite: `base` con el estilo de la foto
    // sola, que tampoco trae nombres.
    append("https://maps.hereapi.com/v3/").append(if (satellite) "base" else "background").append("/mc/")
    append(keyZ(origin)).append('/').append(keyX(origin)).append('/').append(keyY(origin))
    append(if (satellite) "/jpeg" else "/png8")
    append("?style=").append(hereStyle(night, satellite, style))
    append(if (large) "&size=512&ppi=200" else "&size=256&ppi=100")
    language?.lowercase(Locale.ROOT)?.takeIf { it in HERE_TILE_LANGUAGES }?.let { append("&lang=").append(it) }
    append("&apiKey=").append(apiKey)
}

/** Los créditos que pide HERE en sus mapas. */
internal fun hereAttribution(year: Int) = "© $year HERE"
